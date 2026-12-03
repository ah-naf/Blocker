package com.example.blocker

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val pkg: String, val label: String, val category: Int)

/** ON/OFF for each permission. [autostart] is null when it can't be read (or the phone isn't a Xiaomi). */
data class Protection(
    val accessibility: Boolean = false,
    val admin: Boolean = false,
    val usage: Boolean = false,
    val notifications: Boolean = false,
    val notifBlock: Boolean = false,
    val autostart: Boolean? = null,
    val dnsPermission: Boolean = false,
    val dns: Boolean = false,
) {
    /** Every permission the app asks for is on. The adult DNS filter is optional and not counted. */
    val complete get() = accessibility && admin && usage && notifications && notifBlock && autostart != false
    val missing get() = listOf(accessibility, admin, usage, notifications, notifBlock, autostart != false).count { !it }
}

val isXiaomi: Boolean = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
    Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

/**
 * Xiaomi "Autostart" (MIUI app op 10008). Without it the accessibility service gets no events.
 * Read through a hidden AppOpsManager method; null if the phone isn't a Xiaomi or the read fails.
 */
fun Context.autostartAllowed(): Boolean? {
    if (!isXiaomi) return null
    return try {
        val ops = getSystemService(android.app.AppOpsManager::class.java)
        val m = ops.javaClass.getMethod("checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        m.invoke(ops, 10008, android.os.Process.myUid(), packageName) as Int == android.app.AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) {
        null
    }
}

/** Opens Xiaomi's Autostart list, or App info if that screen isn't there. */
fun Context.openAutostart() {
    val autostart = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
    try {
        startActivity(autostart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private const val SEEN_FOCUS = "seenFocusDone"
private const val SEEN_CANCELS = "seenUnlockCancels"
private const val SEEN_CLEAN = "seenClean"
private const val SEEN_GOAL = "seenGoal"

/** Screen state for the whole app. Reads prefs and usage; every write goes through prefs, so the service sees it too. */
class AppModel(private val c: Context) {
    /** Launcher apps, sorted by name. Empty until [loadApps] finishes: reading every label takes ~0.5 s. */
    var installed by mutableStateOf(emptyList<InstalledApp>()); private set
    var appsLoaded by mutableStateOf(false); private set

    // Icons are drawn into bitmaps off the main thread; [iconsVersion] makes the UI read them again when they land.
    private val icons = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<ImageBitmap>>()
    private var iconsVersion by mutableIntStateOf(0)

    /** Cached icon, or null while it loads (the row shows the letter glyph meanwhile). */
    fun icon(pkg: String): ImageBitmap? {
        iconsVersion // read so composition re-runs when a batch of icons arrives
        icons[pkg]?.let { return it.orElse(null) }
        iconLoader.execute {
            if (!icons.containsKey(pkg)) {
                icons[pkg] = java.util.Optional.ofNullable(c.appIcon(pkg))
                mainHandler.post { iconsVersion++ }
            }
        }
        return null
    }
    private val iconLoader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    fun label(pkg: String): String = installed.firstOrNull { it.pkg == pkg }?.label ?: c.label(pkg)

    suspend fun loadApps() {
        if (appsLoaded) return
        val apps = withContext(Dispatchers.IO) {
            c.packageManager
                .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != c.packageName }
                .map { InstalledApp(it, c.label(it), c.appCategory(it)) }
                .sortedBy { it.label.lowercase() }
        }
        installed = apps
        appsLoaded = true
        // Warm the icon cache in list order, so scrolling the Block tab never waits on one.
        iconLoader.execute {
            apps.forEachIndexed { i, a ->
                if (!icons.containsKey(a.pkg)) icons[a.pkg] = java.util.Optional.ofNullable(c.appIcon(a.pkg))
                if (i % 12 == 11 || i == apps.size - 1) mainHandler.post { iconsVersion++ }
            }
        }
    }

    var blocked by mutableStateOf(c.prefs().strings(KEY_APPS)); private set
    var domains by mutableStateOf(c.prefs().strings(KEY_DOMAINS)); private set
    var focusAllowed by mutableStateOf(c.prefs().strings(KEY_FOCUS_ALLOW)); private set
    var budget by mutableIntStateOf(c.budgetMin()); private set
    var alerts by mutableStateOf(Alert.entries.associateWith { c.alertOn(it.key) }); private set
    var imageScan by mutableStateOf(c.imageScanOn()); private set
    var imageScanStrict by mutableStateOf(c.imageScanStrict()); private set
    var unlock by mutableStateOf(c.unlock()); private set
    var focusMs by mutableLongStateOf(c.focusLeft()); private set
    var attempts by mutableIntStateOf(c.attemptsToday()); private set
    var notifsToday by mutableIntStateOf(c.notifsToday()); private set
    var notifsTotal by mutableIntStateOf(c.notifsTotal()); private set
    var notifsByApp by mutableStateOf(c.notifsByApp()); private set
    var protection by mutableStateOf(Protection()); private set
    var usage by mutableStateOf(UsageReport.EMPTY); private set
    var streaks by mutableStateOf(Streaks.EMPTY); private set
    /** Wins to celebrate now (focus finished, cancels, streaks that grew). Filled by [checkWins]. */
    var wins by mutableStateOf(emptyList<Win>()); private set
    var onboarded by mutableStateOf(c.onboarded()); private set
    var waitMs by mutableLongStateOf(c.waitMs()); private set
    var openMs by mutableLongStateOf(c.openMs()); private set
    var focusLength by mutableLongStateOf(c.focusLengthMs()); private set
    var warnFirst by mutableIntStateOf(c.warnFirst()); private set
    var warnSecond by mutableIntStateOf(c.warnSecond()); private set
    var receiptHour by mutableIntStateOf(c.receiptHour()); private set
    var unlockLimit by mutableIntStateOf(c.unlockLimit()); private set
    var unlocksToday by mutableIntStateOf(c.unlocksToday()); private set

    /** Unlock requests left today, or null when there is no limit. */
    val unlocksLeft: Int? get() = unlocksLeft(unlockLimit, unlocksToday)

    val open get() = unlock.phase == Phase.OPEN

    /** Installed games, social, video and news apps (by the category each app declares). */
    val distracting: List<InstalledApp> get() = installed.filter { isDistracting(it.category) }

    /** Everything focus mode blocks: the block list, plus distracting apps not kept allowed. */
    fun blockedByFocus(app: InstalledApp) = app.pkg !in blocked && isDistracting(app.category) && app.pkg !in focusAllowed
    val focusApps: List<InstalledApp> get() = installed.filter { it.pkg in blocked || blockedByFocus(it) }

    // Held in a field: SharedPreferences keeps only a weak reference to listeners.
    // Picks up writes from elsewhere, e.g. the nudge notification's "SEAL" button.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reloadPrefs() }
    init {
        c.prefs().registerOnSharedPreferenceChangeListener(prefListener)
    }

    /** Every second: timers. */
    fun tick() {
        unlock = c.unlock()
        focusMs = c.focusLeft()
        attempts = c.attemptsToday()
        notifsToday = c.notifsToday()
        unlocksToday = c.unlocksToday()
    }

    /** On resume: prefs and setup status (the person may have just changed a setting). */
    fun reload() {
        reloadPrefs()
        protection = Protection(
            accessibility = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains("${c.packageName}/") == true,
            admin = c.getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(c, AdminReceiver::class.java)),
            usage = c.hasUsageAccess(),
            autostart = c.autostartAllowed(),
            notifications = Build.VERSION.SDK_INT < 33 ||
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            notifBlock = c.getSystemService(android.app.NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(c, NotificationBlocker::class.java)),
            dnsPermission = c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED,
            dns = dnsSet(c),
        )
        streaks = c.streaks(usage, protection.usage)
        tick()
    }

    private fun reloadPrefs() {
        val p = c.prefs()
        blocked = p.strings(KEY_APPS)
        domains = p.strings(KEY_DOMAINS)
        focusAllowed = p.strings(KEY_FOCUS_ALLOW)
        budget = c.budgetMin()
        alerts = Alert.entries.associateWith { c.alertOn(it.key) }
        imageScan = c.imageScanOn()
        imageScanStrict = c.imageScanStrict()
        onboarded = c.onboarded()
        waitMs = c.waitMs()
        openMs = c.openMs()
        focusLength = c.focusLengthMs()
        warnFirst = c.warnFirst()
        warnSecond = c.warnSecond()
        receiptHour = c.receiptHour()
        unlockLimit = c.unlockLimit()
        unlocksToday = c.unlocksToday()
        notifsToday = c.notifsToday()
        notifsTotal = c.notifsTotal()
        notifsByApp = c.notifsByApp()
        streaks = c.streaks(usage, protection.usage)
    }

    /**
     * Compares counters and completed streaks with what was last celebrated. Called once per resume, after usage
     * has loaded (the goal streak needs it). First run: remembers the current values without celebrating.
     */
    fun checkWins() {
        val p = c.prefs()
        val s = streaks
        val goalDone = s.goalDone.takeIf { protection.usage && usage.dayStarts.first() > 0 }
        val e = p.edit()
        // A streak that broke resets its "seen", so the next run celebrates from day 1.
        if (s.cleanDone < p.getInt(SEEN_CLEAN, 0)) e.putInt(SEEN_CLEAN, s.cleanDone)
        if (goalDone != null && goalDone < p.getInt(SEEN_GOAL, 0)) e.putInt(SEEN_GOAL, goalDone)
        if (!p.contains(SEEN_FOCUS)) {
            e.putInt(SEEN_FOCUS, p.getInt(KEY_FOCUS_DONE, 0)).putInt(SEEN_CANCELS, p.getInt(KEY_UNLOCK_CANCELS, 0))
                .putInt(SEEN_CLEAN, s.cleanDone)
        }
        if (goalDone != null && !p.contains(SEEN_GOAL)) e.putInt(SEEN_GOAL, goalDone)
        e.commit()
        wins = pendingWins(
            p.getInt(KEY_FOCUS_DONE, 0), p.getInt(SEEN_FOCUS, 0),
            p.getInt(KEY_UNLOCK_CANCELS, 0), p.getInt(SEEN_CANCELS, 0),
            s.cleanDone, p.getInt(SEEN_CLEAN, 0),
            goalDone, p.getInt(SEEN_GOAL, Int.MAX_VALUE),
        )
    }

    /** A focus session may have run out while the service was asleep: count it before looking for wins. */
    fun settleFocusNow() { c.settleFocus() }

    fun markWinsSeen() {
        val p = c.prefs()
        val e = p.edit()
            .putInt(SEEN_FOCUS, p.getInt(KEY_FOCUS_DONE, 0))
            .putInt(SEEN_CANCELS, p.getInt(KEY_UNLOCK_CANCELS, 0))
            .putInt(SEEN_CLEAN, streaks.cleanDone)
        wins.firstOrNull { it.kind == WinKind.GOAL }?.let { e.putInt(SEEN_GOAL, it.count) }
        e.apply()
        wins = emptyList()
    }

    suspend fun loadUsage() {
        usage = withContext(Dispatchers.Default) { c.usageReport() }
        streaks = c.streaks(usage, protection.usage)
    }

    // ---- actions ----

    /** Sealing is always allowed; unsealing needs the unlock window. */
    fun toggleApp(pkg: String) {
        if (pkg in blocked && !requireOpen()) return
        c.prefs().put(KEY_APPS, if (pkg in blocked) blocked - pkg else blocked + pkg)
    }

    /** Keep a distracting app allowed during focus mode, or block it again. Allowing one mid-session needs the unlock window. */
    fun toggleFocusAllow(pkg: String) {
        val allowing = pkg !in focusAllowed
        if (allowing && focusMs > 0 && !requireOpen()) return
        c.prefs().put(KEY_FOCUS_ALLOW, if (allowing) focusAllowed + pkg else focusAllowed - pkg)
    }

    fun addDomain(raw: String) {
        val d = raw.trim().lowercase().substringAfter("://").substringBefore('/').removePrefix("www.")
        if (d.isNotEmpty()) c.prefs().put(KEY_DOMAINS, domains + d)
    }

    fun removeDomains(ds: Set<String>) {
        if (!requireOpen()) return
        c.prefs().put(KEY_DOMAINS, domains - ds)
    }

    fun addPreset() {
        c.prefs().put(KEY_APPS, blocked + PRESET_APPS)
        c.prefs().put(KEY_DOMAINS, domains + PRESET_DOMAINS)
    }

    fun chooseBudget(min: Int) = c.prefs().edit().putInt(KEY_BUDGET, min).apply()

    fun finishTutorial() = c.prefs().edit().putBoolean(KEY_ONBOARDED, true).apply()
    fun replayTutorial() = c.prefs().edit().putBoolean(KEY_ONBOARDED, false).apply()

    /** Timing settings: anything that weakens blocking (see [weakens]) needs the unlock window. */
    fun setTiming(key: String, ms: Long) {
        val old = c.prefs().getLong(key, when (key) { KEY_WAIT_MS -> WAIT_MS; KEY_OPEN_MS -> OPEN_MS; else -> FOCUS_MS })
        if (weakens(key, old, ms) && !(key == KEY_FOCUS_MS && focusMs == 0L) && !requireOpen()) return
        c.prefs().edit().putLong(key, ms).apply()
        tick()
    }

    fun setInt(key: String, v: Int) = c.prefs().edit().putInt(key, v).apply()

    fun setAlert(a: Alert, on: Boolean) = c.prefs().edit().putBoolean(a.key, on).apply()

    /** False when locked and today's unlocks are used up (says so). */
    fun requestUnlock(): Boolean {
        val ok = unlock.phase != Phase.LOCKED || c.requestUnlock()
        if (!ok) toast("No unlocks left today")
        tick()
        return ok
    }

    /** Fewer unlocks per day applies now; more (or no limit) needs the unlock window. */
    fun chooseUnlockLimit(limit: Int) {
        if (weakens(KEY_UNLOCK_LIMIT, unlockLimit.toLong(), limit.toLong()) && !requireOpen()) return
        c.prefs().edit().putInt(KEY_UNLOCK_LIMIT, limit).apply()
    }

    /** Turning image scan (or its strict mode) off needs the unlock window; turning it on is always allowed. */
    fun setImageScan(key: String, on: Boolean) {
        val old = c.prefs().getBoolean(key, false)
        if (weakens(key, if (old) 1L else 0L, if (on) 1L else 0L) && !requireOpen()) return
        c.prefs().edit().putBoolean(key, on).apply()
        reload()
    }

    fun startFocus() {
        c.startFocus()
        tick()
    }

    /** Ending a focus session early needs the unlock window, like unsealing. */
    fun endFocus() {
        if (!requireOpen()) return
        c.endFocus()
        tick()
    }

    fun applyDns() {
        toast(if (applyDns(c)) "DNS filter enforced" else "Couldn't set Private DNS")
        reload()
    }

    /** True when the unlock window is open; otherwise says so and returns false. */
    private fun requireOpen(): Boolean = open.also { if (!it) toast("Locked. Request unlock first.") }

    fun toast(s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()
}

fun categoryName(category: Int): String = when (category) {
    android.content.pm.ApplicationInfo.CATEGORY_GAME -> "GAME"
    android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "SOCIAL"
    android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "VIDEO"
    android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "NEWS"
    android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> "AUDIO"
    android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "PHOTO"
    android.content.pm.ApplicationInfo.CATEGORY_MAPS -> "MAPS"
    android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> "WORK"
    else -> "APP"
}
