package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.admin.DeviceAdminReceiver
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AdminReceiver : DeviceAdminReceiver()

private const val CHROME = "com.android.chrome"
private const val CHROME_URL_BAR = "com.android.chrome:id/url_bar"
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

    override fun onServiceConnected() {
        h.post(dnsLoop)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        h.removeCallbacks(dnsLoop)
        return false
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        val p = prefs()
        when {
            pkg == packageName -> return
            pkg in ALWAYS_BLOCKED || pkg in p.strings(KEY_APPS) -> home()
            pkg == CHROME -> {
                val url = rootInActiveWindow?.findAccessibilityNodeInfosByViewId(CHROME_URL_BAR)
                    ?.firstOrNull()?.text?.toString() ?: return
                if (isBlockedUrl(url, p.strings(KEY_DOMAINS))) home()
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
                ) home()
            }
        }
    }

    private fun home() = performGlobalAction(GLOBAL_ACTION_HOME)
}

private fun collectText(n: AccessibilityNodeInfo, sb: StringBuilder) {
    n.text?.let { sb.append(it).append('\n') }
    for (i in 0 until n.childCount) n.getChild(i)?.let { collectText(it, sb) }
}
