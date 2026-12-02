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
fun unlockState(nowElapsed: Long, requestedElapsed: Long, nowBoot: Int = 0, requestedBoot: Int = 0): Unlock {
    if (requestedElapsed <= 0 || nowElapsed < requestedElapsed || nowBoot != requestedBoot) return Unlock(Phase.LOCKED, 0)
    val e = nowElapsed - requestedElapsed
    return when {
        e < WAIT_MS -> Unlock(Phase.WAITING, WAIT_MS - e)
        e < WAIT_MS + OPEN_MS -> Unlock(Phase.OPEN, WAIT_MS + OPEN_MS - e)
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
    )
}

fun Context.requestUnlock() {
    prefs().edit()
        .putLong(KEY_UNLOCK_ELAPSED, maxOf(1L, SystemClock.elapsedRealtime()))
        .putInt(KEY_UNLOCK_BOOT, bootCount())
        .apply()
    requestTileUpdate(this)
}

fun Context.clearUnlock() {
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
