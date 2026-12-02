package com.example.blocker

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.Executors

/** Home-screen widget: screen time vs goal, streaks, blocked today, and a focus mode button. */
class BlockerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) = refreshAsync(c)

    override fun onReceive(c: Context, i: Intent) {
        if (i.action == ACTION_FOCUS) {
            if (c.focusLeft() == 0L) c.startFocus()
            refreshAsync(c)
        } else {
            super.onReceive(c, i)
        }
    }

    // Usage queries are too slow for the main thread; goAsync keeps the receiver alive meanwhile.
    private fun refreshAsync(c: Context) {
        val pending = goAsync()
        bg.execute {
            try { updateWidgets(c) } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_FOCUS = "com.example.blocker.WIDGET_FOCUS"
        private val bg = Executors.newSingleThreadExecutor()
    }
}

/** Redraws every Blocker widget. Runs usage queries, so call it off the main thread. [usedToday] skips one if known. */
fun updateWidgets(c: Context, usedToday: Int? = null) {
    val mgr = AppWidgetManager.getInstance(c)
    val ids = mgr.getAppWidgetIds(ComponentName(c, BlockerWidget::class.java))
    if (ids.isEmpty()) return

    val v = RemoteViews(c.packageName, R.layout.widget)
    val budget = c.budgetMin()
    v.setTextViewText(R.id.goal, "GOAL ${fmtMinutes(budget)}")
    val hasUsage = c.hasUsageAccess()
    if (hasUsage) {
        val used = usedToday ?: c.minutesToday().first
        v.setTextViewText(R.id.time, fmtMinutes(used))
        v.setProgressBar(R.id.meter, 100, (used * 100 / budget.coerceAtLeast(1)).coerceAtMost(100), false)
        v.setTextViewText(R.id.meter_note, if (used < budget) "${fmtMinutes(budget - used)} LEFT" else "GOAL REACHED")
        val goal = c.goalStreakLive(used)
        v.setTextViewText(R.id.streak_goal, "$goal ${if (goal == 1) "DAY" else "DAYS"} UNDER GOAL")
    } else {
        v.setTextViewText(R.id.time, "--")
        v.setProgressBar(R.id.meter, 100, 0, false)
        v.setTextViewText(R.id.meter_note, "NEEDS USAGE ACCESS")
        v.setTextViewText(R.id.streak_goal, "– UNDER GOAL")
    }
    val clean = c.cleanStreak()
    v.setTextViewText(R.id.streak_clean, "$clean ${if (clean == 1) "DAY" else "DAYS"} CLEAN")
    v.setTextViewText(R.id.blocked, "BLOCKED TODAY: ${c.attemptsToday()} TRIES · ${c.notifsToday()} NOTIFS")

    val openToday = PendingIntent.getActivity(
        c, 0,
        Intent(c, MainActivity::class.java).putExtra(EXTRA_TAB, TAB_TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    v.setOnClickPendingIntent(R.id.root, openToday)

    val focus = c.focusLeft()
    if (focus > 0) {
        v.setViewVisibility(R.id.focus_start, View.GONE)
        v.setViewVisibility(R.id.focus_running, View.VISIBLE)
        v.setChronometer(R.id.focus_timer, SystemClock.elapsedRealtime() + focus, null, true)
        v.setChronometerCountDown(R.id.focus_timer, true)
        // Ending early needs an unlock, so the running button opens the app instead.
        v.setOnClickPendingIntent(R.id.focus_running, openToday)
    } else {
        v.setViewVisibility(R.id.focus_start, View.VISIBLE)
        v.setViewVisibility(R.id.focus_running, View.GONE)
        v.setTextViewText(R.id.focus_start, "START FOCUS · ${durationLabel(c.focusLengthMs()).uppercase()}")
        v.setOnClickPendingIntent(
            R.id.focus_start,
            PendingIntent.getBroadcast(
                c, 1,
                Intent(c, BlockerWidget::class.java).setAction(BlockerWidget.ACTION_FOCUS),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }
    mgr.updateAppWidget(ids, v)
}
