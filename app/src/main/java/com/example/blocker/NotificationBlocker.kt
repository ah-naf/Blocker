package com.example.blocker

import android.app.Notification
import android.content.SharedPreferences
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Cancels notifications from sealed apps (same rule as [BlockerService]) and counts them. */
class NotificationBlocker : NotificationListenerService() {
    private val categories = HashMap<String, Int>()

    // Held in a field: SharedPreferences keeps only a weak reference to listeners.
    // A newly blocked app, or focus mode starting, clears what that app already has in the shade.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_APPS || key == KEY_FOCUS_ALLOW || key == KEY_FOCUS_ELAPSED) sweep()
    }

    override fun onListenerConnected() {
        prefs().registerOnSharedPreferenceChangeListener(prefListener)
        sweep()
    }

    override fun onListenerDisconnected() {
        prefs().unregisterOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (shouldBlock(sbn)) cancel(sbn)
    }

    private fun sweep() {
        val active = try { activeNotifications } catch (_: SecurityException) { null } ?: return
        active.filter(::shouldBlock).forEach(::cancel)
    }

    // Ongoing ones (music, calls, downloads) can't be dismissed, so they're left alone.
    private fun shouldBlock(sbn: StatusBarNotification): Boolean =
        sbn.packageName != packageName && sbn.isClearable && isSealed(sbn.packageName, categories)

    private fun cancel(sbn: StatusBarNotification) {
        cancelNotification(sbn.key)
        // A group summary is a header over its children, not a notification of its own.
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0) recordBlockedNotification(sbn.packageName)
    }
}
