package com.example.blocker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.blocker.ui.Cobalt
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.Paper
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.Vermilion
import kotlin.math.abs

/** The three alerts a person can switch on or off (SETTINGS tab). */
enum class Alert(val key: String, val title: String) {
    NUDGE(KEY_ALERT_NUDGE, "Screen-time warning"),
    SEALED(KEY_ALERT_SEALED, "Blocked-app alert"),
    RECEIPT(KEY_ALERT_RECEIPT, "Daily summary"),
    WINS(KEY_ALERT_WINS, "Wins"),
}

/** One notification's copy and colours. Drives both the in-app preview and the real RemoteViews notification. */
data class NotifSpec(
    val badge: String,
    val badgeFill: Color,
    val badgeText: Color,
    val title: String,
    val body: String,
    val meter: Float,
    val meterLabel: String,
    val primary: String,
    val secondary: String,
)

private fun prose(min: Int) = fmtMinutes(min).lowercase()

fun nudgeSpec(used: Int, budget: Int, top: AppUsage?): NotifSpec {
    val pct = if (budget > 0) used * 100 / budget else 0
    val left = budget - used
    return NotifSpec(
        badge = "$pct%", badgeFill = Lime, badgeText = Ink,
        title = if (left > 0) "${prose(left)} left of today's goal" else "You've reached today's goal",
        body = top?.let { "${it.label} has used ${prose(it.minutes)} today. Block it to save the rest of your day." }
            ?: "Block an app to save the rest of your day.",
        meter = if (budget > 0) used.toFloat() / budget else 0f,
        meterLabel = "$used OF $budget MIN USED",
        primary = top?.let { "BLOCK ${it.label.uppercase()}" } ?: "OPEN BLOCKER",
        secondary = "NOT NOW",
    )
}

fun sealedSpec(app: String, tries: Int, focusMs: Long, focusLength: Long): NotifSpec = NotifSpec(
    badge = "×$tries", badgeFill = Vermilion, badgeText = Ink,
    title = "$app is blocked",
    body = "You tried to open it $tries ${if (tries == 1) "time" else "times"} today. " +
        if (focusMs > 0) "Focus mode ends in ${focusMs / 60_000 + 1} min." else "To use it, request an unlock in Blocker.",
    meter = if (focusMs > 0) 1f - focusMs.toFloat() / focusLength else (tries / 10f).coerceAtMost(1f),
    meterLabel = if (focusMs > 0) "FOCUS MODE · ${focusMs / 60_000 + 1} MIN LEFT" else "$tries TRIES TODAY",
    primary = "SEE HISTORY", secondary = "OK",
)

fun focusDoneSpec(minutes: Int): NotifSpec = NotifSpec(
    badge = "HELD", badgeFill = Lime, badgeText = Ink,
    title = "Focus done: $minutes min held",
    body = "Nothing got through. Nice.",
    meter = 1f, meterLabel = "FOCUS MODE · COMPLETE",
    primary = "SEE TODAY", secondary = "OK",
)

/** [clean] / [goal]: completed-day streaks that just hit a milestone (null = not this one). */
fun streakSpec(clean: Int?, goal: Int?): NotifSpec = NotifSpec(
    badge = "${clean ?: goal ?: 0}", badgeFill = Lime, badgeText = Ink,
    title = when {
        clean != null && goal != null -> "$clean days clean · $goal under goal"
        clean != null -> "$clean full days clean"
        else -> "$goal full days under your goal"
    },
    body = "Keep the streak going today.",
    meter = 1f, meterLabel = "STREAK · ${clean ?: goal} DAYS",
    primary = "SEE HISTORY", secondary = "OK",
)

fun receiptSpec(total: Int, yesterday: Int, top: AppUsage?, budget: Int): NotifSpec {
    val change = if (yesterday > 0) (total - yesterday) * 100 / yesterday else null
    return NotifSpec(
        badge = "${total / 60}H${(total % 60).toString().padStart(2, '0')}", badgeFill = Cobalt, badgeText = Paper,
        title = "Your screen time today: ${prose(total)}",
        body = (change?.let { "${abs(it)}% ${if (it <= 0) "less" else "more"} than yesterday. " } ?: "") +
            (top?.let { "Most used: ${it.label}, ${prose(it.minutes)}." } ?: "No apps used yet."),
        meter = if (budget > 0) total.toFloat() / budget else 0f,
        meterLabel = "$total OF $budget MIN GOAL",
        primary = "SEE HISTORY", secondary = "OK",
    )
}

fun cooldownSpec(msLeft: Long, waitMs: Long, openMs: Long): NotifSpec = NotifSpec(
    badge = formatTime(msLeft), badgeFill = Receipt, badgeText = Ink,
    title = "Unlocking in ${formatTime(msLeft)}",
    body = "Then you have ${durationLabel(openMs)} to unblock apps or change settings.",
    meter = 1f - msLeft.toFloat() / waitMs,
    meterLabel = "WAITING · ${formatTime(msLeft)} LEFT",
    primary = "SEE COUNTDOWN", secondary = "CANCEL",
)

fun openSpec(msLeft: Long, openMs: Long): NotifSpec = NotifSpec(
    badge = "OPEN", badgeFill = Vermilion, badgeText = Ink,
    title = "Unlocked: make your changes now",
    body = "Apps, sites and settings lock again in ${formatTime(msLeft)}.",
    meter = msLeft.toFloat() / openMs,
    meterLabel = "${formatTime(msLeft)} LEFT",
    primary = "SEE COUNTDOWN", secondary = "LOCK NOW",
)

const val EXTRA_TAB = "tab"
const val TAB_TODAY = 0
const val TAB_HISTORY = 1
const val TAB_BLOCK = 2
const val TAB_SETTINGS = 3

/**
 * Real notifications: custom RemoteViews (res/layout/notif_collapsed.xml + notif_expanded.xml) inside the
 * system DecoratedCustomViewStyle, so the system header, dark mode and accessibility stay intact.
 */
object Notify {
    const val ID_COOLDOWN = 1
    const val ID_OPEN = 2
    const val ID_NUDGE = 1001
    const val ID_SEALED = 1002
    const val ID_RECEIPT = 1003
    const val ID_FOCUS_DONE = 1004
    const val ID_STREAK = 1005

    private const val CH_NUDGE = "nudges"
    private const val CH_SEALED = "seal_alerts"
    private const val CH_RECEIPT = "receipts"
    private const val CH_COOLDOWN = "cooldown"
    private const val CH_OPEN = "window"
    private const val CH_WINS = "wins"

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CH_NUDGE, "Screen-time warnings", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When you get close to your daily goal" },
            NotificationChannel(CH_SEALED, "Blocked-app alerts", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When you open a blocked app" },
            NotificationChannel(CH_RECEIPT, "Daily summary", NotificationManager.IMPORTANCE_LOW).apply { description = "Your screen time, once a night" },
            NotificationChannel(CH_COOLDOWN, "Unlock countdown", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CH_OPEN, "Unlock window", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_WINS, "Wins", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When you finish focus mode or keep a streak" },
        ).forEach(nm::createNotificationChannel)
    }

    fun nudge(c: Context, used: Int, budget: Int, top: AppUsage?) {
        val sealTop = top != null && top.pkg !in c.prefs().strings(KEY_APPS)
        val spec = nudgeSpec(used, budget, top.takeIf { sealTop })
        val primary = if (sealTop) action(c, NotifActionReceiver.SEAL, ID_NUDGE, top!!.pkg) else openApp(c, TAB_TODAY, 11)
        post(c, ID_NUDGE, CH_NUDGE, spec, R.drawable.bg_badge_lime, primary, action(c, NotifActionReceiver.DISMISS, ID_NUDGE), openApp(c, TAB_TODAY, 10))
    }

    fun sealed(c: Context, app: String, attempts: Int, focusMs: Long) =
        post(c, ID_SEALED, CH_SEALED, sealedSpec(app, attempts, focusMs, c.focusLengthMs()), R.drawable.bg_badge_vermilion,
            openApp(c, TAB_HISTORY, 21), action(c, NotifActionReceiver.DISMISS, ID_SEALED), openApp(c, TAB_BLOCK, 20))

    fun receipt(c: Context, total: Int, yesterday: Int, top: AppUsage?, budget: Int) =
        post(c, ID_RECEIPT, CH_RECEIPT, receiptSpec(total, yesterday, top, budget), R.drawable.bg_badge_cobalt,
            openApp(c, TAB_HISTORY, 31), action(c, NotifActionReceiver.DISMISS, ID_RECEIPT), openApp(c, TAB_TODAY, 30))

    fun focusDone(c: Context, minutes: Int) =
        post(c, ID_FOCUS_DONE, CH_WINS, focusDoneSpec(minutes), R.drawable.bg_badge_lime,
            openApp(c, TAB_TODAY, 71), action(c, NotifActionReceiver.DISMISS, ID_FOCUS_DONE), openApp(c, TAB_TODAY, 70))

    fun streak(c: Context, clean: Int?, goal: Int?) =
        post(c, ID_STREAK, CH_WINS, streakSpec(clean, goal), R.drawable.bg_badge_lime,
            openApp(c, TAB_HISTORY, 73), action(c, NotifActionReceiver.DISMISS, ID_STREAK), openApp(c, TAB_HISTORY, 72))

    fun cooldown(c: Context, msLeft: Long) = post(
        c, ID_COOLDOWN, CH_COOLDOWN, cooldownSpec(msLeft, c.waitMs(), c.openMs()), R.drawable.bg_badge_receipt,
        openCooldown(c), action(c, NotifActionReceiver.RELOCK, ID_COOLDOWN), openCooldown(c), ongoing = true,
    )

    fun open(c: Context, msLeft: Long) = post(
        c, ID_OPEN, CH_OPEN, openSpec(msLeft, c.openMs()), R.drawable.bg_badge_vermilion,
        openCooldown(c), action(c, NotifActionReceiver.RELOCK, ID_OPEN), openCooldown(c), timeout = msLeft,
    )

    /** Preview from the ALERTS tab: the real layout with the current numbers. */
    fun test(c: Context, alert: Alert, spec: NotifSpec) {
        val (id, ch, bg) = when (alert) {
            Alert.NUDGE -> Triple(ID_NUDGE, CH_NUDGE, R.drawable.bg_badge_lime)
            Alert.SEALED -> Triple(ID_SEALED, CH_SEALED, R.drawable.bg_badge_vermilion)
            Alert.RECEIPT -> Triple(ID_RECEIPT, CH_RECEIPT, R.drawable.bg_badge_cobalt)
            Alert.WINS -> Triple(ID_FOCUS_DONE, CH_WINS, R.drawable.bg_badge_lime)
        }
        post(c, id, ch, spec, bg, openApp(c, TAB_TODAY, 40 + alert.ordinal), action(c, NotifActionReceiver.DISMISS, id), openApp(c, TAB_TODAY, 50 + alert.ordinal))
    }

    fun cancel(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)

    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS is requested in MainActivity
    private fun post(
        c: Context, id: Int, channel: String, spec: NotifSpec, badgeBg: Int,
        primary: PendingIntent, secondary: PendingIntent, tap: PendingIntent,
        ongoing: Boolean = false, timeout: Long = 0,
    ) {
        ensureChannels(c)
        fun bind(v: RemoteViews) {
            v.setTextViewText(R.id.badge, spec.badge)
            v.setInt(R.id.badge, "setBackgroundResource", badgeBg)
            v.setTextColor(R.id.badge, spec.badgeText.toArgb())
            v.setTextViewText(R.id.title, spec.title)
            v.setTextViewText(R.id.body, spec.body)
        }
        val collapsed = RemoteViews(c.packageName, R.layout.notif_collapsed).also(::bind)
        val expanded = RemoteViews(c.packageName, R.layout.notif_expanded).also { v ->
            bind(v)
            v.setTextViewText(R.id.meter_label, spec.meterLabel)
            v.setProgressBar(R.id.meter, 100, (spec.meter.coerceIn(0f, 1f) * 100).toInt(), false)
            v.setTextViewText(R.id.action_primary, spec.primary)
            v.setTextViewText(R.id.action_secondary, spec.secondary)
            v.setOnClickPendingIntent(R.id.action_primary, primary)
            v.setOnClickPendingIntent(R.id.action_secondary, secondary)
        }
        val n = Notification.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_blocker)
            .setColor(spec.badgeFill.toArgb())
            .setContentTitle(spec.title) // fallback + accessibility
            .setContentText(spec.body)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setContentIntent(tap)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setShowWhen(!ongoing)
            .apply { if (timeout > 0) setTimeoutAfter(timeout) }
            .build()
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    private fun openApp(c: Context, tab: Int, code: Int): PendingIntent = PendingIntent.getActivity(
        c, code,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_TAB, tab),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openCooldown(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 60, Intent(c, CooldownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(c: Context, what: String, id: Int, pkg: String? = null): PendingIntent = PendingIntent.getBroadcast(
        c, what.hashCode() * 31 + id,
        Intent(c, NotifActionReceiver::class.java).setAction(what).putExtra("id", id).putExtra("pkg", pkg),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Buttons on the notifications: seal an app, end the unlock early, or dismiss. */
class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            SEAL -> i.getStringExtra("pkg")?.let { c.prefs().put(KEY_APPS, c.prefs().strings(KEY_APPS) + it) }
            RELOCK -> {
                c.clearUnlock(byUser = true)
                Notify.cancel(c, Notify.ID_COOLDOWN)
                Notify.cancel(c, Notify.ID_OPEN)
            }
        }
        Notify.cancel(c, i.getIntExtra("id", 0))
    }

    companion object {
        const val SEAL = "com.example.blocker.SEAL"
        const val RELOCK = "com.example.blocker.RELOCK"
        const val DISMISS = "com.example.blocker.DISMISS"
    }
}
