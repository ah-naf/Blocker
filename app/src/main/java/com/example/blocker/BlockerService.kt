package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.content.SharedPreferences
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AdminReceiver : DeviceAdminReceiver()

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
        if (key == KEY_UNLOCK_REQ) {
            h.removeCallbacks(unlockTick)
            h.post(unlockTick)
        }
    }

    override fun onServiceConnected() {
        h.post(dnsLoop)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_COOLDOWN, "Unlock cooldown", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_OPEN, "Unlock window", NotificationManager.IMPORTANCE_HIGH))
        prefs().registerOnSharedPreferenceChangeListener(prefListener)
        h.post(unlockTick)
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
                val left = (u.msLeft / 1000).let { "%d:%02d".format(it / 60, it % 60) }
                nm.notify(ID_COOLDOWN, Notification.Builder(this, CH_COOLDOWN)
                    .setSmallIcon(R.drawable.ic_stat_lock).setColor(ACCENT)
                    .setContentTitle("Cooldown running")
                    .setContentText("Unlock window opens in $left")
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
        h.removeCallbacks(dnsLoop)
        h.removeCallbacks(unlockTick)
        prefs().unregisterOnSharedPreferenceChangeListener(prefListener)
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
                // Only Blocker's own pages (App info: Clear data/Uninstall; accessibility toggle), not the lists.
                val title = StringBuilder().also { sb ->
                    for (id in SETTINGS_TITLE_IDS) root.findAccessibilityNodeInfosByViewId(id).forEach { collectText(it, sb) }
                }.toString()
                val name = getString(R.string.app_name)
                // Title == app name is Blocker's own accessibility page (the on/off toggle).
                if (title.contains(name, ignoreCase = true) || title.contains("Private DNS", ignoreCase = true) || (title.contains("App info", ignoreCase = true) &&
                        StringBuilder().also { collectText(root, it) }.contains(name, ignoreCase = true))
                ) block("Locked. Request unlock in Blocker to open this page.")
            }
        }
    }

    private var lastBlock = 0L

    // The Blocked screen covers the app; its Back / "Back to home" go Home.
    private fun block(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlock < 1000) return
        lastBlock = now
        startActivity(Intent(this, BlockedActivity::class.java).putExtra(EXTRA_REASON, reason).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
