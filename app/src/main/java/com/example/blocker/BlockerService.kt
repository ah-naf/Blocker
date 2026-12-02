package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView

class AdminReceiver : DeviceAdminReceiver()

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            context.clearUnlock()
            applyDns(context)
        }
    }
}

private const val CHROME = "com.android.chrome"
private const val CHROME_URL_BAR = "com.android.chrome:id/url_bar"
private const val CH_COOLDOWN = "cooldown"
private const val CH_OPEN = "window"
private const val ID_COOLDOWN = 1
private const val ID_OPEN = 2
private const val SETTINGS = "com.android.settings"
private val SETTINGS_TITLE_IDS = listOf("com.android.settings:id/action_bar", "com.android.settings:id/collapsing_app_bar", "com.android.settings:id/alertTitle")

class BlockerService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private val dnsLoop = object : Runnable {
        override fun run() {
            applyDns(this@BlockerService)
            h.postDelayed(this, 60_000)
        }
    }

    private var openPosted = false
    private val unlockTick = object : Runnable {
        override fun run() {
            if (updateUnlockNotes()) h.postDelayed(this, 1000)
        }
    }
    // Held in a field: SharedPreferences keeps only a weak reference to listeners.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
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
        h.post(dnsLoop)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_COOLDOWN, "Unlock cooldown", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_OPEN, "Unlock window", NotificationManager.IMPORTANCE_HIGH))
        prefs().registerOnSharedPreferenceChangeListener(prefListener)
        val timeFilter = IntentFilter(Intent.ACTION_TIME_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(timeReceiver, timeFilter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(timeReceiver, timeFilter)
        h.post(unlockTick)
        requestTileUpdate(this)
    }

    /** Cooldown: ongoing progress notification, refreshed every second. Open: one alert that expires with the window. */
    private fun updateUnlockNotes(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        val u = unlock()
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, CooldownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return when (u.phase) {
            Phase.WAITING -> {
                openPosted = false
                nm.cancel(ID_OPEN)
                nm.notify(ID_COOLDOWN, Notification.Builder(this, CH_COOLDOWN)
                    .setSmallIcon(R.drawable.ic_stat_lock).setColor(ACCENT)
                    .setContentTitle("Cooldown running")
                    .setContentText("Unlock window opens in ${formatTime(u.msLeft)}")
                    .setProgress((WAIT_MS / 1000).toInt(), ((WAIT_MS - u.msLeft) / 1000).toInt(), false)
                    .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setContentIntent(tap).build())
                true
            }
            Phase.OPEN -> {
                nm.cancel(ID_COOLDOWN)
                if (!openPosted) {
                    openPosted = true
                    nm.notify(ID_OPEN, Notification.Builder(this, CH_OPEN)
                        .setSmallIcon(R.drawable.ic_stat_lock).setColor(ACCENT)
                        .setContentTitle("Unlock window open")
                        .setContentText("Lists and Settings are open for ${(u.msLeft / 60_000) + 1} min.")
                        .setTimeoutAfter(u.msLeft).setAutoCancel(true).setContentIntent(tap).build())
                }
                false
            }
            Phase.LOCKED -> {
                nm.cancel(ID_COOLDOWN); nm.cancel(ID_OPEN); openPosted = false
                false
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideOverlay()
        h.removeCallbacks(dnsLoop)
        h.removeCallbacks(unlockTick)
        prefs().unregisterOnSharedPreferenceChangeListener(prefListener)
        try { unregisterReceiver(timeReceiver) } catch (_: IllegalArgumentException) {}
        return false
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        val p = prefs()
        when {
            pkg == packageName -> return
            pkg in p.strings(KEY_APPS) -> block("${label(pkg)} is on your block list.")
            pkg == CHROME -> {
                val url = rootInActiveWindow?.findAccessibilityNodeInfosByViewId(CHROME_URL_BAR)
                    ?.firstOrNull()?.text?.toString() ?: return
                if (isBlockedUrl(url, p.strings(KEY_DOMAINS))) block("This site is on your block list.")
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
                ) block("Locked. Request unlock in Blocker to open this page.")
            }
        }
    }

    private var lastBlock = 0L

    private var overlay: View? = null

    // Go Home first, then cover the screen with the Blocked notice. Starting an activity from the
    // background is silently dropped on HyperOS/MIUI; a global action plus an accessibility overlay needs no permission.
    private fun block(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlock < 1000) return
        lastBlock = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        val v = overlay ?: blockedView(this) { hideOverlay() }.also {
            getSystemService(WindowManager::class.java).addView(it, WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE,
            ))
            overlay = it
        }
        (v.tag as TextView).text = reason
    }

    private fun hideOverlay() {
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        overlay = null
    }

    private fun label(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}

private fun collectText(n: AccessibilityNodeInfo, sb: StringBuilder) {
    n.text?.let { sb.append(it).append('\n') }
    for (i in 0 until n.childCount) n.getChild(i)?.let { collectText(it, sb) }
}
