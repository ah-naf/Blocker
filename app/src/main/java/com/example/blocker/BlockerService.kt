package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.blocker.ui.SealTheme
import java.util.Calendar
import java.util.concurrent.Executors

class AdminReceiver : DeviceAdminReceiver()

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            context.clearUnlock()
            applyDns(context)
        }
    }
}

private val WIDGET_KEYS = setOf(KEY_ATTEMPTS, KEY_NOTIFS, KEY_FOCUS_ELAPSED, KEY_FOCUS_MS, KEY_BUDGET)
private const val CHROME = "com.android.chrome"
private const val CHROME_URL_BAR = "com.android.chrome:id/url_bar"
private const val SETTINGS = "com.android.settings"
private val SETTINGS_TITLE_IDS = listOf("com.android.settings:id/action_bar", "com.android.settings:id/collapsing_app_bar", "com.android.settings:id/alertTitle")

class BlockerService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    // Once a minute: re-apply the DNS filter, then check the budget nudge and the nightly receipt off the main thread.
    private val minuteLoop = object : Runnable {
        override fun run() {
            applyDns(this@BlockerService)
            worker.execute {
                settleFocus()
                checkStreakCheer()
                checkAlerts()
            }
            h.postDelayed(this, 60_000)
        }
    }

    // Widget: redraw when something it shows changes, and once more when focus mode ends.
    private val widgetRefresh = Runnable { worker.execute { settleFocus() }; refreshWidget() }
    private fun refreshWidget() {
        worker.execute { updateWidgets(this) }
        h.removeCallbacks(widgetRefresh)
        val focus = focusLeft()
        if (focus > 0) h.postDelayed(widgetRefresh, focus + 500)
    }

    private var openPosted = false
    private val unlockTick = object : Runnable {
        override fun run() {
            if (updateUnlockNotes()) h.postDelayed(this, 1000)
        }
    }
    // Held in a field: SharedPreferences keeps only a weak reference to listeners.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in WIDGET_KEYS) refreshWidget()
        if (key == KEY_UNLOCK_ELAPSED || key == KEY_UNLOCK_BOOT) {
            h.removeCallbacks(unlockTick)
            h.post(unlockTick)
            requestTileUpdate(this)
        }
    }
    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_TIME_CHANGED) {
                h.removeCallbacks(unlockTick)
                h.post(unlockTick)
                requestTileUpdate(this@BlockerService)
            }
        }
    }

    override fun onServiceConnected() {
        Notify.ensureChannels(this)
        h.post(minuteLoop)
        prefs().registerOnSharedPreferenceChangeListener(prefListener)
        val timeFilter = IntentFilter(Intent.ACTION_TIME_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(timeReceiver, timeFilter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(timeReceiver, timeFilter)
        h.post(unlockTick)
        requestTileUpdate(this)
    }

    /** Cooldown: ongoing notification refreshed every second. Open: one alert that expires with the window. */
    private fun updateUnlockNotes(): Boolean {
        val u = unlock()
        return when (u.phase) {
            Phase.WAITING -> {
                openPosted = false
                Notify.cancel(this, Notify.ID_OPEN)
                Notify.cooldown(this, u.msLeft)
                true
            }
            Phase.OPEN -> {
                Notify.cancel(this, Notify.ID_COOLDOWN)
                if (!openPosted) {
                    openPosted = true
                    Notify.open(this, u.msLeft)
                }
                false
            }
            Phase.LOCKED -> {
                Notify.cancel(this, Notify.ID_COOLDOWN)
                Notify.cancel(this, Notify.ID_OPEN)
                openPosted = false
                false
            }
        }
    }

    /** Once a day from 07:00: a Wins notification when a completed streak hits a milestone (3, 7, 14, 21, 30, every 30). */
    private fun checkStreakCheer() {
        val p = prefs()
        val today = dayKey()
        if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 7 || p.getInt(KEY_CHEER_DAY, 0) == today) return
        p.edit().putInt(KEY_CHEER_DAY, today).apply()
        if (!alertOn(KEY_ALERT_WINS)) return
        val clean = streaks(UsageReport.EMPTY, false).cleanDone.takeIf(::isMilestone)
        // goalStreakLive keeps yesterday-and-before in "gpRun"; with usedToday = 0 it returns that + 1.
        val goal = if (hasUsageAccess()) (goalStreakLive(0) - 1).takeIf(::isMilestone) else null
        if (clean != null || goal != null) Notify.streak(this, clean, goal)
    }

    /** Screen-time warning at the two thresholds (once each per day), and the daily summary once a night after the chosen hour. */
    private fun checkAlerts() {
        if (!hasUsageAccess()) { updateWidgets(this); return }
        val p = prefs()
        val today = dayKey()
        val budget = budgetMin()
        val (used, top) = minutesToday()
        logMinutes(used, budget)
        updateWidgets(this, used)
        if (alertOn(KEY_ALERT_NUDGE)) {
            val level = nudgeLevel(used, budget, warnFirst(), warnSecond())
            val sent = if (p.getInt(KEY_NUDGE_DAY, 0) == today) p.getInt(KEY_NUDGE_LEVEL, 0) else 0
            if (level > sent) {
                p.edit().putInt(KEY_NUDGE_DAY, today).putInt(KEY_NUDGE_LEVEL, level).apply()
                Notify.nudge(this, used, budget, top)
            }
        }
        if (alertOn(KEY_ALERT_RECEIPT) && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= receiptHour() &&
            p.getInt(KEY_RECEIPT_DAY, 0) != today
        ) {
            p.edit().putInt(KEY_RECEIPT_DAY, today).apply()
            val r = usageReport()
            Notify.receipt(this, r.totalToday, r.yesterday, r.apps.firstOrNull(), budget)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideOverlay()
        h.removeCallbacks(minuteLoop)
        h.removeCallbacks(unlockTick)
        h.removeCallbacks(widgetRefresh)
        prefs().unregisterOnSharedPreferenceChangeListener(prefListener)
        try { unregisterReceiver(timeReceiver) } catch (_: IllegalArgumentException) {}
        return false
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    private val categories = HashMap<String, Int>()

    private fun sealed(pkg: String): Boolean = isSealed(pkg, categories)

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        when {
            pkg == packageName -> return
            sealed(pkg) -> block(label(pkg), pkg, "Is this what you opened your phone for?", countsAsAttempt = true)
            pkg == CHROME -> {
                val url = rootInActiveWindow?.findAccessibilityNodeInfosByViewId(CHROME_URL_BAR)
                    ?.firstOrNull()?.text?.toString() ?: return
                if (isBlockedUrl(url, prefs().strings(KEY_DOMAINS))) block("This site", CHROME, "This site is on your block list.", countsAsAttempt = true)
            }
            pkg == SETTINGS && unlock().phase != Phase.OPEN -> {
                val root = rootInActiveWindow ?: return
                // Only Blocker's own pages (App info: Clear data/Uninstall; accessibility toggle), Private DNS, and Date & time.
                val title = StringBuilder().also { sb ->
                    for (id in SETTINGS_TITLE_IDS) root.findAccessibilityNodeInfosByViewId(id).forEach { collectText(it, sb) }
                }.toString()
                val name = getString(R.string.app_name)
                // Title == app name is Blocker's own accessibility page (the on/off toggle).
                if (isBlockedSettingsTitle(title, name) || (title.contains("App info", ignoreCase = true) &&
                        StringBuilder().also { collectText(root, it) }.contains(name, ignoreCase = true))
                ) block("Settings", SETTINGS, "This settings page is locked. Request an unlock in Blocker to open it.", countsAsAttempt = false)
            }
        }
    }

    private var lastBlock = 0L

    // Go Home first, then cover the screen with the block notice. Starting an activity from the
    // background is silently dropped on HyperOS/MIUI; a global action plus an accessibility overlay needs no permission.
    private fun block(title: String, pkg: String, voice: String, countsAsAttempt: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastBlock < 1000) return
        lastBlock = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        val attempts = if (countsAsAttempt) recordAttempt() else attemptsToday()
        showOverlay(BlockInfo(title, appIcon(pkg), voice, attempts))
        if (countsAsAttempt && alertOn(KEY_ALERT_SEALED)) Notify.sealed(this, title, attempts, focusLeft())
    }

    // ---- overlay ----

    private var overlay: ComposeView? = null
    private var overlayOwner: OverlayOwner? = null
    private var blockInfo by mutableStateOf<BlockInfo?>(null)

    private fun showOverlay(info: BlockInfo) {
        blockInfo = info
        if (overlay != null) return
        val owner = OverlayOwner().also { it.start() }
        val v = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                SealTheme {
                    // key: each new block replays the stamp animation.
                    blockInfo?.let { key(it) { BlockScreen(it) { hideOverlay() } } }
                }
            }
        }
        getSystemService(WindowManager::class.java).addView(v, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ))
        overlay = v
        overlayOwner = owner
    }

    private fun hideOverlay() {
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        overlayOwner?.stop()
        overlay = null
        overlayOwner = null
        blockInfo = null
    }
}

/** Minimal lifecycle + saved-state owner so a ComposeView can live in a service-owned window. */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private fun collectText(n: AccessibilityNodeInfo, sb: StringBuilder) {
    n.text?.let { sb.append(it).append('\n') }
    for (i in 0 until n.childCount) n.getChild(i)?.let { collectText(it, sb) }
}
