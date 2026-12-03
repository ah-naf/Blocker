package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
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
import java.util.Locale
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
/** A screenshot outstanding longer than this is treated as lost. */
private const val SHOT_STALE_MS = 5000L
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
        stopScan()
        return false
    }

    override fun onDestroy() {
        stopScan()
        worker.execute { classifier.close() }
        worker.shutdown()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    private val categories = HashMap<String, Int>()

    private fun sealed(pkg: String): Boolean = isSealed(pkg, categories)

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        onScanEvent(pkg)
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) return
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

    // ---- image scan: all fields below are touched only on h (main thread), except classifier (worker only) ----

    private val classifier = NsfwClassifier(this)
    private val confirm = Confirm()
    private val power by lazy { getSystemService(PowerManager::class.java) }
    /** Foreground package being scanned; null when not scanning. */
    private var scanPkg: String? = null
    private var lastShot = 0L
    private var running = false
    /** Consecutive scans of [securePkg] whose text came out black (a private browser tab). */
    private var secureCount = 0
    private var securePkg: String? = null
    /** Debug builds only: the live score readout. Main thread only; never created in release. */
    private var readout: TextView? = null

    private fun showReadout(text: String) {
        if (!BuildConfig.DEBUG) return
        readout?.let { it.text = text; return }
        TextView(this).apply {
            // Its own content-change events must not look like a foreground change to the scan loop.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            this.text = text
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setPadding(12, 6, 12, 6)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.END }
            try {
                getSystemService(WindowManager::class.java).addView(this, lp)
                readout = this
            } catch (ex: Exception) {
                Log.w("ImageScan", "readout failed", ex)
            }
        }
    }

    private fun hideReadout() {
        readout?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: IllegalArgumentException) {} }
        readout = null
    }

    /** The readout's on-screen box, or null when it is not showing (always null in release). */
    private fun readoutBox(): Box? {
        val v = readout ?: return null
        if (v.width <= 0 || v.height <= 0) return null
        val xy = IntArray(2)
        v.getLocationOnScreen(xy)
        return Box(xy[0], xy[1], xy[0] + v.width, xy[1] + v.height)
    }
    /** Uptime at which the pending scanTask runs; 0 when none is pending. */
    private var scanDueAt = 0L
    /** When the pending scan was first requested: debouncing may push it back at most RESCAN_MS past this. */
    private var pendingSince = 0L
    private val scanTask = Runnable {
        scanDueAt = 0L
        val pkg = scanPkg
        if (pkg != null && Build.VERSION.SDK_INT >= 30) runScan(pkg)
    }

    /**
     * Events from another package (status bar, heads-up, volume panel, keyboard) while the scanned app is still the
     * active window do not touch the loop, Blocker's own included (its readout). When Blocker's own screen becomes the active window, or the block overlay shows, the scan stops.
     */
    private fun onScanEvent(pkg: String) {
        val cur = scanPkg
        if (cur != null && pkg != cur && rootInActiveWindow?.packageName?.toString() == cur) return
        scheduleScan(pkg, SCAN_DEBOUNCE_MS)
    }

    private fun postScanAt(due: Long) {
        h.removeCallbacks(scanTask)
        h.postAtTime(scanTask, due)
        scanDueAt = due
    }

    private fun scanWanted(pkg: String): Boolean =
        // isInteractive is an IPC, so it goes last.
        imageScanSupported(Build.VERSION.SDK_INT) && imageScanOn() &&
            shouldScan(pkg, categories.getOrPut(pkg) { appCategory(pkg) }, packageName, overlayShowing = overlay != null) &&
            power.isInteractive

    /**
     * Debounced: each call moves the pending scan to now + [delayMs], but never past RESCAN_MS after it was first
     * requested, so an app that changes content every 100 ms (video, carousel, GIF) is still scanned.
     * Stops the loop when [pkg] should not be scanned.
     */
    private fun scheduleScan(pkg: String, delayMs: Long) {
        if (!scanWanted(pkg)) { stopScan(); return }
        val now = SystemClock.uptimeMillis()
        if (pkg != scanPkg || scanDueAt == 0L) pendingSince = now
        scanPkg = pkg
        postScanAt(minOf(now + delayMs, pendingSince + RESCAN_MS))
    }

    private fun stopScan() {
        scanPkg = null
        h.removeCallbacks(scanTask)
        scanDueAt = 0L
        confirm.reset()
        secureCount = 0
        securePkg = null
        hideReadout()
    }

    @RequiresApi(30)
    private fun runScan(pkg: String) {
        if (!scanWanted(pkg)) { stopScan(); return }
        val now = SystemClock.uptimeMillis()
        // A lost screenshot callback must not stop scanning for good.
        if (running && now - lastShot > SHOT_STALE_MS) running = false
        if (!canShoot(now, lastShot, running)) {
            // A running scan reschedules itself when it finishes.
            if (!running) { pendingSince = now; postScanAt(lastShot + MIN_SHOT_GAP_MS) }
            return
        }
        val root = rootInActiveWindow
        if (root == null) { pendingSince = now; postScanAt(now + RESCAN_MS); return }
        val active = root.packageName?.toString()
        // The person left without an event reaching us: follow the active window (stops unless it is scannable too).
        if (active != pkg) { if (active == null) stopScan() else scheduleScan(active, RESCAN_MS); return }
        val boxes = ArrayList<Box>().also { collectImageBoxes(root, it) }
        val mask = readoutBox()
        // Browsers only: a private tab's window is FLAG_SECURE and screenshots black. Other apps (secret chats) are left alone.
        val nativeText = ArrayList<Box>()
        val webText = ArrayList<Box>()
        if (pkg in SCAN_BROWSERS) {
            val screen = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            collectTextBoxes(root, screen.width(), screen.height(), mask, nativeText, webText)
            // Browser UI first; web text only fills the remaining slots.
            webText.subList(minOf(webText.size, MAX_TEXT_BOXES - nativeText.size), webText.size).clear()
        }
        running = true
        lastShot = now
        takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
            // Both callbacks run on worker.
            override fun onSuccess(shot: ScreenshotResult) {
                var scores: List<Scores>? = null
                var cropCount = 0
                var secure = false
                try {
                    val screen = softwareCopy(shot, mask != null)
                    if (screen != null) try {
                        // Before the mask is painted black.
                        if (nativeText.isNotEmpty()) secure = looksSecure(
                            nativeText.mapNotNull { textMax(screen, it) }, webText.mapNotNull { textMax(screen, it) },
                        )
                        // Keep the debug readout out of the classification.
                        if (mask != null) Canvas(screen).drawRect(
                            mask.left.toFloat(), mask.top.toFloat(), mask.right.toFloat(), mask.bottom.toFloat(),
                            Paint().apply { color = Color.BLACK },
                        )
                        val crops = ArrayList<Bitmap>()
                        try {
                            for (b in pickCrops(boxes, screen.width, screen.height)) {
                                crops.add(Bitmap.createBitmap(screen, b.left, b.top, b.width, b.height))
                            }
                            cropCount = crops.size
                            scores = classifier.classify(crops)
                        } finally {
                            // createBitmap may hand back screen itself for a full-screen crop.
                            crops.forEach { if (it !== screen) it.recycle() }
                        }
                    } finally {
                        screen.recycle()
                    }
                } catch (ex: Throwable) {
                    // Incl. OutOfMemoryError: an uncaught throwable on worker would kill the process and leave running = true.
                    if (BuildConfig.DEBUG) Log.w("ImageScan", "scan failed", ex)
                }
                val ms = SystemClock.uptimeMillis() - now
                val line = scores?.let { scanLine(it, cropCount, ms) + " secure=$secure" }
                if (BuildConfig.DEBUG && line != null) Log.d("ImageScan", line)
                h.post { finishScan(pkg, scores, line, secure) }
            }

            override fun onFailure(errorCode: Int) {
                if (BuildConfig.DEBUG) Log.d("ImageScan", "screenshot failed: $errorCode")
                h.post { finishScan(pkg, null, null, secure = false) }
            }
        })
    }

    /** Runs on h. Discards the result if the foreground app changed meanwhile. */
    private fun finishScan(pkg: String, scores: List<Scores>?, line: String?, secure: Boolean) {
        running = false
        if (scanPkg != pkg) return
        var next = RESCAN_MS
        if (secure) {
            if (securePkg != pkg) { securePkg = pkg; secureCount = 0 }
            secureCount++
            if (secureCount >= 2) {
                secureCount = 0
                securePkg = null
                confirm.reset()
                block("Private tab", pkg, "Private tabs are off while image scan is on.", countsAsAttempt = true)
            } else next = RECHECK_MS
            // The scores are of a black image: no adult verdict.
            if (overlay == null) line?.let { showReadout(it) }
        } else {
            secureCount = 0
            securePkg = null
        }
        if (scores != null && !secure) {
            when (confirm.onScan(pkg, SystemClock.uptimeMillis(), scores, imageScanStrict())) {
                Verdict.BLOCK -> {
                    confirm.reset()
                    block("Adult image", pkg, "Not this. Not now.", countsAsAttempt = true)
                }
                Verdict.RECHECK -> next = RECHECK_MS
                Verdict.CLEAR -> {}
            }
            if (overlay == null) line?.let { showReadout(it) }
        }
        // Re-checks everything: stops after a block (overlay showing), screen off or scan turned off.
        // A scan an event already queued meanwhile is due sooner than the rescan, so it is kept.
        if (scanPkg != pkg) return
        if (scanDueAt == 0L) scheduleScan(pkg, next) else if (!scanWanted(pkg)) stopScan()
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

private fun collectImageBoxes(n: AccessibilityNodeInfo, out: MutableList<Box>) {
    val cls = n.className
    if (cls == "android.widget.Image" || cls == "android.widget.ImageView") {
        val r = Rect().also { n.getBoundsInScreen(it) }
        out.add(Box(r.left, r.top, r.right, r.bottom))
    }
    for (i in 0 until n.childCount) n.getChild(i)?.let { collectImageBoxes(it, out) }
}

/**
 * Visible nodes with text, clamped to the screen, at least MIN_TEXT_BOX_PX square, up to MAX_TEXT_BOXES each:
 * the browser's own UI (resource id with ":id/", e.g. com.android.chrome:id/url_bar) into [native],
 * web content into [web]. Boxes touching [mask] (the debug readout, drawn over the app) are skipped.
 */
private fun collectTextBoxes(
    n: AccessibilityNodeInfo, w: Int, h: Int, mask: Box?, native: MutableList<Box>, web: MutableList<Box>,
) {
    if (native.size >= MAX_TEXT_BOXES) return
    if (n.isVisibleToUser && !n.text.isNullOrEmpty()) {
        val out = if (n.viewIdResourceName?.contains(":id/") == true) native else web
        val r = Rect().also { n.getBoundsInScreen(it) }
        val b = Box(maxOf(r.left, 0), maxOf(r.top, 0), minOf(r.right, w), minOf(r.bottom, h))
        val clearOfMask = mask == null || b.right <= mask.left || b.left >= mask.right || b.bottom <= mask.top || b.top >= mask.bottom
        if (out.size < MAX_TEXT_BOXES && b.width >= MIN_TEXT_BOX_PX && b.height >= MIN_TEXT_BOX_PX && clearOfMask) out.add(b)
    }
    for (i in 0 until n.childCount) n.getChild(i)?.let { collectTextBoxes(it, w, h, mask, native, web) }
}

/** maxChannel of [b]'s pixels in [screen], read a row at a time; null if [b] falls outside the bitmap. */
private fun textMax(screen: Bitmap, b: Box): Int? {
    val l = maxOf(b.left, 0); val t = maxOf(b.top, 0)
    val r = minOf(b.right, screen.width); val btm = minOf(b.bottom, screen.height)
    if (r - l < MIN_TEXT_BOX_PX || btm - t < MIN_TEXT_BOX_PX) return null
    val row = IntArray(r - l)
    var m = 0
    for (y in t until btm) {
        screen.getPixels(row, 0, row.size, l, y, row.size, 1)
        m = maxOf(m, maxChannel(row))
        if (m > SECURE_BLACK_MAX) break
    }
    return m
}

/** Screenshot to a software ARGB_8888 bitmap; frees the HardwareBuffer and the hardware bitmap. */
@RequiresApi(30)
private fun softwareCopy(shot: AccessibilityService.ScreenshotResult, mutable: Boolean): Bitmap? {
    val buffer = shot.hardwareBuffer
    try {
        val hw = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return null
        try {
            return hw.copy(Bitmap.Config.ARGB_8888, mutable)
        } finally {
            hw.recycle()
        }
    } finally {
        buffer.close()
    }
}

/** Numbers only: the most adult-looking crop's scores (drawings, hentai, neutral, porn, sexy), crop count, ms. */
private fun scanLine(scores: List<Scores>, crops: Int, ms: Long): String {
    val t = scores.maxByOrNull { it.porn + it.hentai } ?: return "crops=$crops ms=$ms"
    return String.format(Locale.US, "d=%.2f h=%.2f n=%.2f p=%.2f s=%.2f crops=%d ms=%d",
        t.drawings, t.hentai, t.neutral, t.porn, t.sexy, crops, ms)
}
