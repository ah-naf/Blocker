package com.example.blocker

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService

const val DNS_HOST = "adult-filter-dns.cleanbrowsing.org"
const val KEY_APPS = "apps"
const val KEY_DOMAINS = "domains"
const val KEY_UNLOCK_ELAPSED = "unlockElapsed"
const val KEY_UNLOCK_BOOT = "unlockBoot"

/** Cooldown before the unlock window: 5 s in debug builds, 10 min in release (see build.gradle.kts). */
const val WAIT_MS = BuildConfig.WAIT_MS
const val OPEN_MS = 5 * 60_000L

val PRESET_APPS = setOf(
    "com.instagram.android", "com.facebook.katana", "com.facebook.orca", "com.snapchat.android",
    "com.twitter.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.reddit.frontpage", "com.google.android.youtube", "com.pinterest", "com.linkedin.android",
)

val PRESET_DOMAINS = setOf(
    "instagram.com", "facebook.com", "x.com", "twitter.com", "tiktok.com",
    "snapchat.com", "reddit.com", "youtube.com", "pinterest.com",
)

// The first keyword is stored reversed so the word itself never appears in the source or UI.
// It is a substring match, so it also covers site names that contain it.
val ADULT_KEYWORDS = listOf("nrop".reversed(), "xxx", "xvideos", "xnxx", "xhamster", "redtube", "porn")

/** Host-suffix match for domains (so "x.com" doesn't hit "netflix.com"); substring match for keywords. */
fun isBlockedUrl(text: String, domains: Set<String>, keywords: List<String> = ADULT_KEYWORDS): Boolean {
    val t = text.trim().lowercase()
    if (t.isEmpty()) return false
    val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')
    return domains.any { host == it || host.endsWith(".$it") } || keywords.any { it in t }
}

enum class Phase { LOCKED, WAITING, OPEN }
data class Unlock(val phase: Phase, val msLeft: Long)

// Timestamps use SystemClock.elapsedRealtime() + BOOT_COUNT so clock changes cannot skip the wait,
// and reboots (which reset elapsedRealtime) invalidate any active cooldown or open window.
fun unlockState(
    nowElapsed: Long, requestedElapsed: Long, nowBoot: Int = 0, requestedBoot: Int = 0,
    waitMs: Long = WAIT_MS, openMs: Long = OPEN_MS,
): Unlock {
    if (requestedElapsed <= 0 || nowElapsed < requestedElapsed || nowBoot != requestedBoot) return Unlock(Phase.LOCKED, 0)
    val e = nowElapsed - requestedElapsed
    return when {
        e < waitMs -> Unlock(Phase.WAITING, waitMs - e)
        e < waitMs + openMs -> Unlock(Phase.OPEN, waitMs + openMs - e)
        else -> Unlock(Phase.LOCKED, 0)
    }
}

/** "10 min" or "5 sec", for labels that name a duration. */
fun durationLabel(ms: Long): String = if (ms >= 60_000) "${ms / 60_000} min" else "${ms / 1000} sec"

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000
    return "%02d:%02d".format(s / 60, s % 60)
}

fun isBlockedSettingsTitle(title: String, appName: String): Boolean =
    title.contains(appName, ignoreCase = true) ||
        title.contains("Private DNS", ignoreCase = true) ||
        title.contains("Date & time", ignoreCase = true) ||
        title.contains("Date and time", ignoreCase = true) ||
        title.contains("Set date", ignoreCase = true) ||
        title.contains("Set time", ignoreCase = true)

fun Context.prefs(): SharedPreferences = getSharedPreferences("blocker", Context.MODE_PRIVATE)
fun SharedPreferences.strings(k: String): Set<String> = getStringSet(k, emptySet()) ?: emptySet()
fun SharedPreferences.put(k: String, v: Set<String>) = edit().putStringSet(k, v).apply()
fun Context.bootCount(): Int = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

fun Context.unlock(): Unlock {
    val p = prefs()
    return unlockState(
        SystemClock.elapsedRealtime(),
        p.getLong(KEY_UNLOCK_ELAPSED, 0),
        bootCount(),
        p.getInt(KEY_UNLOCK_BOOT, -2),
        waitMs(),
        openMs(),
    )
}

/** Starts the cooldown and counts it against today's limit. False (and nothing starts) when no unlocks are left today. */
fun Context.requestUnlock(): Boolean {
    if (unlocksLeft(unlockLimit(), unlocksToday()) == 0) return false
    prefs().edit()
        .putLong(KEY_UNLOCK_ELAPSED, maxOf(1L, SystemClock.elapsedRealtime()))
        .putInt(KEY_UNLOCK_BOOT, bootCount())
        .putInt(KEY_UNLOCK_REQ_DAY, dayKey())
        .putInt(KEY_UNLOCK_REQS, unlocksToday() + 1)
        .apply()
    requestTileUpdate(this)
    return true
}

// ---- Daily unlock limit ----

const val KEY_UNLOCK_LIMIT = "unlockLimit"
const val KEY_IMAGE_SCAN = "imageScan"
const val KEY_IMAGE_SCAN_STRICT = "imageScanStrict"
const val KEY_UNLOCK_REQ_DAY = "unlockReqDay"
const val KEY_UNLOCK_REQS = "unlockReqs"

/** 0 means no limit. */
val UNLOCK_LIMIT_CHOICES = listOf(1, 2, 3, 5, 0)

fun unlockLimitLabel(limit: Int): String = if (limit == 0) "∞" else "$limit"

/** Unlock requests left today, or null when there is no limit. */
fun unlocksLeft(limit: Int, used: Int): Int? = if (limit <= 0) null else (limit - used).coerceAtLeast(0)

fun Context.unlockLimit(): Int = prefs().getInt(KEY_UNLOCK_LIMIT, 0)
fun Context.unlocksToday(): Int =
    if (prefs().getInt(KEY_UNLOCK_REQ_DAY, 0) == dayKey()) prefs().getInt(KEY_UNLOCK_REQS, 0) else 0

/** [byUser]: the person cancelled it. A cancel during the wait (not an instant one) counts as a win. */
fun Context.clearUnlock(byUser: Boolean = false) {
    if (byUser && unlock().phase == Phase.WAITING &&
        cancelCounts(SystemClock.elapsedRealtime() - prefs().getLong(KEY_UNLOCK_ELAPSED, 0), waitMs())
    ) prefs().edit().putInt(KEY_UNLOCK_CANCELS, prefs().getInt(KEY_UNLOCK_CANCELS, 0) + 1).apply()
    prefs().edit()
        .remove(KEY_UNLOCK_ELAPSED)
        .remove(KEY_UNLOCK_BOOT)
        .apply()
    requestTileUpdate(this)
}

fun requestTileUpdate(c: Context) {
    try {
        TileService.requestListeningState(c, ComponentName(c, BlockerTileService::class.java))
    } catch (_: Exception) {
    }
}

fun dnsSet(c: Context): Boolean =
    Settings.Global.getString(c.contentResolver, "private_dns_mode") == "hostname" &&
        Settings.Global.getString(c.contentResolver, "private_dns_specifier") == DNS_HOST

/** Re-applies the filter if changed. False if WRITE_SECURE_SETTINGS is missing. */
fun applyDns(c: Context): Boolean = try {
    if (!dnsSet(c)) {
        Settings.Global.putString(c.contentResolver, "private_dns_specifier", DNS_HOST)
        Settings.Global.putString(c.contentResolver, "private_dns_mode", "hostname")
    }
    true
} catch (e: SecurityException) {
    false
}

// ---- Budget, focus session, alerts ----

const val KEY_BUDGET = "budgetMin"
const val KEY_ALERT_NUDGE = "alertNudge"
const val KEY_ALERT_SEALED = "alertSealed"
const val KEY_ALERT_RECEIPT = "alertReceipt"
const val KEY_FOCUS_ELAPSED = "focusElapsed"
const val KEY_FOCUS_BOOT = "focusBoot"
const val KEY_ATTEMPT_DAY = "attemptDay"
const val KEY_ATTEMPTS = "attempts"
const val KEY_NUDGE_DAY = "nudgeDay"
const val KEY_NUDGE_LEVEL = "nudgeLevel"
const val KEY_RECEIPT_DAY = "receiptDay"

const val DEFAULT_BUDGET_MIN = 180
val BUDGET_CHOICES = listOf(60, 120, 180, 240, 300)
const val FOCUS_MS = 25 * 60_000L
const val RECEIPT_HOUR = 22

/** "1H 36M" / "42M", as on a till receipt. */
fun fmtMinutes(minutes: Int): String =
    if (minutes >= 60) "${minutes / 60}H ${(minutes % 60).toString().padStart(2, '0')}M" else "${minutes}M"

/** "01:59:07" */
fun formatHms(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000
    return "%02d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
}

/** Milliseconds left in a focus session started at [startElapsed]; 0 when none is running. Same clock rules as [unlockState]. */
fun focusLeft(nowElapsed: Long, startElapsed: Long, nowBoot: Int = 0, startBoot: Int = 0, lengthMs: Long = FOCUS_MS): Long {
    if (startElapsed <= 0 || nowElapsed < startElapsed || nowBoot != startBoot) return 0
    return (lengthMs - (nowElapsed - startElapsed)).coerceAtLeast(0)
}

/** Highest warning threshold reached: 0, [first] or [second] (percent of the daily goal). */
fun nudgeLevel(usedMin: Int, budgetMin: Int, first: Int = 80, second: Int = 95): Int {
    if (budgetMin <= 0) return 0
    val pct = usedMin * 100 / budgetMin
    return when {
        pct >= second -> second
        pct >= first -> first
        else -> 0
    }
}

/** Day key like 2026336 (year * 1000 + day of year), for "once per day" bookkeeping. */
fun dayKey(millis: Long = System.currentTimeMillis()): Int {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    return c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR)
}

fun Context.budgetMin(): Int = prefs().getInt(KEY_BUDGET, DEFAULT_BUDGET_MIN)
fun Context.alertOn(key: String): Boolean = prefs().getBoolean(key, key != KEY_ALERT_RECEIPT)
fun Context.imageScanOn(): Boolean = prefs().getBoolean(KEY_IMAGE_SCAN, false)
fun Context.imageScanStrict(): Boolean = prefs().getBoolean(KEY_IMAGE_SCAN_STRICT, false)

fun Context.focusLeft(): Long = focusLeft(
    SystemClock.elapsedRealtime(),
    prefs().getLong(KEY_FOCUS_ELAPSED, 0),
    bootCount(),
    prefs().getInt(KEY_FOCUS_BOOT, -2),
    focusLengthMs(),
)

fun Context.startFocus() {
    prefs().edit()
        .putLong(KEY_FOCUS_ELAPSED, maxOf(1L, SystemClock.elapsedRealtime()))
        .putInt(KEY_FOCUS_BOOT, bootCount())
        .apply()
}

fun Context.endFocus() {
    prefs().edit().remove(KEY_FOCUS_ELAPSED).remove(KEY_FOCUS_BOOT).apply()
}

/** Counts one blocked open for today and returns today's total. */
fun Context.recordAttempt(): Int {
    val p = prefs()
    val today = dayKey()
    val n = (if (p.getInt(KEY_ATTEMPT_DAY, 0) == today) p.getInt(KEY_ATTEMPTS, 0) else 0) + 1
    logAttempt(today)
    p.edit().putInt(KEY_ATTEMPT_DAY, today).putInt(KEY_ATTEMPTS, n).apply()
    return n
}

fun Context.attemptsToday(): Int =
    if (prefs().getInt(KEY_ATTEMPT_DAY, 0) == dayKey()) prefs().getInt(KEY_ATTEMPTS, 0) else 0

const val KEY_NOTIF_DAY = "notifDay"
const val KEY_NOTIFS = "notifs"
const val KEY_NOTIFS_TOTAL = "notifsTotal"

/** Counts one blocked notification from [pkg], for today and for all time, overall and per app. */
fun Context.recordBlockedNotification(pkg: String) {
    val today = dayKey()
    val c = notifCounts()
    val e = c.edit()
    // New day: drop yesterday's per-app counts.
    if (c.getInt(KEY_NOTIF_DAY, 0) != today) {
        c.all.keys.filter { it.startsWith("d:") }.forEach { e.remove(it) }
        e.putInt(KEY_NOTIF_DAY, today)
    }
    e.putInt("d:$pkg", c.getInt("d:$pkg", 0) + 1).putInt("t:$pkg", c.getInt("t:$pkg", 0) + 1).apply()
    // Written last: the main prefs change is what tells the screen to reload.
    prefs().edit()
        .putInt(KEY_NOTIF_DAY, today)
        .putInt(KEY_NOTIFS, notifsToday() + 1)
        .putInt(KEY_NOTIFS_TOTAL, notifsTotal() + 1)
        .apply()
}

/** Per-app blocked-notification counts: "d:<pkg>" today (for the day in [KEY_NOTIF_DAY]), "t:<pkg>" all time. */
private fun Context.notifCounts(): SharedPreferences = getSharedPreferences("notif_counts", Context.MODE_PRIVATE)

data class AppNotifs(val pkg: String, val today: Int, val total: Int)

/** Every app with a blocked notification, most blocked today first, then most all time. */
fun Context.notifsByApp(): List<AppNotifs> {
    val c = notifCounts()
    val isToday = c.getInt(KEY_NOTIF_DAY, 0) == dayKey()
    return c.all.keys.filter { it.startsWith("t:") }.map { k ->
        val pkg = k.removePrefix("t:")
        AppNotifs(pkg, if (isToday) c.getInt("d:$pkg", 0) else 0, c.getInt(k, 0))
    }.sortedWith(compareByDescending<AppNotifs> { it.today }.thenByDescending { it.total })
}

fun Context.notifsToday(): Int =
    if (prefs().getInt(KEY_NOTIF_DAY, 0) == dayKey()) prefs().getInt(KEY_NOTIFS, 0) else 0

fun Context.notifsTotal(): Int = prefs().getInt(KEY_NOTIFS_TOTAL, 0)

/**
 * On the block list, or a game / social / video / news app (not kept allowed) while focus mode runs.
 * [categories] caches each package's category for the caller.
 */
fun Context.isSealed(pkg: String, categories: MutableMap<String, Int>): Boolean =
    pkg in prefs().strings(KEY_APPS) ||
        (focusLeft() > 0 && pkg !in prefs().strings(KEY_FOCUS_ALLOW) && isDistracting(categories.getOrPut(pkg) { appCategory(pkg) }))

/** Categories a focus session seals on top of the block list. */
fun isDistracting(category: Int): Boolean = category in setOf(
    android.content.pm.ApplicationInfo.CATEGORY_GAME,
    android.content.pm.ApplicationInfo.CATEGORY_SOCIAL,
    android.content.pm.ApplicationInfo.CATEGORY_VIDEO,
    android.content.pm.ApplicationInfo.CATEGORY_NEWS,
)

fun Context.appCategory(pkg: String): Int = try {
    packageManager.getApplicationInfo(pkg, 0).category
} catch (e: Exception) {
    -1
}

// ---- Settings (SETTINGS tab). Defaults are the values the app shipped with. ----

const val KEY_ONBOARDED = "onboarded"
/** Game / social / video / news apps the person keeps allowed during focus mode (e.g. Chrome, WhatsApp). */
const val KEY_FOCUS_ALLOW = "focusAllow"
const val KEY_WAIT_MS = "waitMs"
const val KEY_OPEN_MS = "openMs"
const val KEY_FOCUS_MS = "focusMs"
const val KEY_WARN_FIRST = "warnFirst"
const val KEY_WARN_SECOND = "warnSecond"
const val KEY_RECEIPT_HOUR = "receiptHour"

/** Debug builds count the wait in seconds so testing doesn't take minutes. */
val WAIT_CHOICES: List<Long> = if (BuildConfig.DEBUG) listOf(5_000L, 30_000L, 60_000L, 5 * 60_000L)
else listOf(5 * 60_000L, 10 * 60_000L, 15 * 60_000L, 30 * 60_000L)
val OPEN_CHOICES = listOf(2 * 60_000L, 5 * 60_000L, 10 * 60_000L)
val FOCUS_CHOICES = listOf(15 * 60_000L, 25 * 60_000L, 45 * 60_000L, 60 * 60_000L)
val WARN_FIRST_CHOICES = listOf(50, 70, 80, 90)
val WARN_SECOND_CHOICES = listOf(90, 95, 100)
val RECEIPT_HOUR_CHOICES = listOf(20, 21, 22, 23)

fun Context.waitMs(): Long = prefs().getLong(KEY_WAIT_MS, WAIT_MS)
fun Context.openMs(): Long = prefs().getLong(KEY_OPEN_MS, OPEN_MS)
fun Context.focusLengthMs(): Long = prefs().getLong(KEY_FOCUS_MS, FOCUS_MS)
fun Context.warnFirst(): Int = prefs().getInt(KEY_WARN_FIRST, 80)
fun Context.warnSecond(): Int = prefs().getInt(KEY_WARN_SECOND, 95)
fun Context.receiptHour(): Int = prefs().getInt(KEY_RECEIPT_HOUR, RECEIPT_HOUR)
fun Context.onboarded(): Boolean = prefs().getBoolean(KEY_ONBOARDED, false)

/** A settings change that makes blocking weaker needs the unlock window; a stricter one is always allowed. */
fun weakens(key: String, old: Long, new: Long): Boolean = when (key) {
    KEY_WAIT_MS, KEY_FOCUS_MS -> new < old   // shorter wait / shorter focus
    KEY_OPEN_MS -> new > old                 // longer open window
    KEY_UNLOCK_LIMIT -> old != 0L && (new == 0L || new > old) // more unlocks per day, or no limit
    KEY_IMAGE_SCAN, KEY_IMAGE_SCAN_STRICT -> old == 1L && new == 0L // turning it off
    else -> false
}
