package com.example.blocker

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.compose.ui.graphics.asImageBitmap
import java.util.Calendar

data class AppUsage(val pkg: String, val label: String, val minutes: Int, val opens: Int, val category: Int)

/** Everything the TODAY and LEDGER tabs show. Minutes are foreground time of launcher apps (not Blocker or the home screen). */
data class UsageReport(
    val apps: List<AppUsage>,      // today, most used first
    val hourly: List<Int>,          // today, minutes per hour 0..23
    val days: List<Int>,            // last [DAYS] days, oldest first, today last
    val dayStarts: List<Long>,      // start of each day in [days]
    val weekHourly: List<Int>,      // last 7 days, minutes per hour of day
    val weekTop: AppUsage?,         // most used app over the last 7 days
    val pickups: Int,               // screen unlocks today
) {
    val totalToday: Int get() = days.lastOrNull() ?: 0
    val yesterday: Int get() = days.getOrNull(days.size - 2) ?: 0

    companion object {
        const val DAYS = 30
        val EMPTY = UsageReport(emptyList(), List(24) { 0 }, List(DAYS) { 0 }, List(DAYS) { 0L }, List(24) { 0 }, null, 0)
    }
}

fun Context.hasUsageAccess(): Boolean {
    val ops = getSystemService(AppOpsManager::class.java)
    return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) ==
        AppOpsManager.MODE_ALLOWED
}

fun startOfDay(millis: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private class Span(val pkg: String, val start: Long, val end: Long)

/** Packages that count as "apps": those with a launcher icon, minus Blocker itself and the home screen. */
private fun Context.countedPackages(): Set<String> {
    val pm = packageManager
    val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }.toMutableSet()
    pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        ?.activityInfo?.packageName?.let { launchable -= it }
    launchable -= packageName
    return launchable
}

/**
 * Foreground spans from usage events: an app is in front from ACTIVITY_RESUMED until it pauses,
 * another app resumes, or the screen turns off. Also returns the open count per package and pickups per day.
 */
private fun Context.spans(from: Long, to: Long, counted: Set<String>): Triple<List<Span>, Map<String, Int>, List<Long>> {
    val usm = getSystemService(UsageStatsManager::class.java)
    val events = usm.queryEvents(from, to)
    val e = UsageEvents.Event()
    val out = ArrayList<Span>()
    val opens = HashMap<String, Int>()
    val unlocks = ArrayList<Long>()
    var cur: String? = null
    var curStart = 0L
    var last: String? = null // last app in front; pausing (shade, screen off) doesn't reset it, so returning isn't a new open
    fun close(at: Long) {
        val p = cur ?: return
        if (at > curStart && p in counted) out += Span(p, curStart, at)
        cur = null
    }
    while (events.hasNextEvent()) {
        events.getNextEvent(e)
        when (e.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> if (e.packageName != cur) {
                close(e.timeStamp)
                cur = e.packageName; curStart = e.timeStamp
                if (e.packageName != last && e.packageName in counted && e.timeStamp >= startOfDay(to)) opens.merge(e.packageName, 1, Int::plus)
                last = e.packageName
            }
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> if (e.packageName == cur) close(e.timeStamp)
            UsageEvents.Event.SCREEN_NON_INTERACTIVE -> close(e.timeStamp)
            UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks += e.timeStamp
        }
    }
    close(to)
    return Triple(out, opens, unlocks)
}

/** Splits [start, end) at hour boundaries and calls [f] with (hourStart, millis). */
private inline fun forEachHour(start: Long, end: Long, f: (Long, Long) -> Unit) {
    var t = start
    while (t < end) {
        val hourStart = t - Math.floorMod(t - startOfDay(t), 3_600_000L)
        val next = minOf(end, hourStart + 3_600_000L)
        f(hourStart, next - t)
        t = next
    }
}

/** Builds the report. Runs a usage-events query over [UsageReport.DAYS] days, so call it off the main thread. */
fun Context.usageReport(now: Long = System.currentTimeMillis()): UsageReport {
    if (!hasUsageAccess()) return UsageReport.EMPTY
    val counted = countedPackages()
    val today = startOfDay(now)
    val dayStarts = List(UsageReport.DAYS) { i ->
        startOfDay(Calendar.getInstance().apply { timeInMillis = today; add(Calendar.DAY_OF_YEAR, i - UsageReport.DAYS + 1) }.timeInMillis)
    }
    val weekStart = dayStarts[UsageReport.DAYS - 7]
    val (spans, opens, unlocks) = spans(dayStarts.first(), now, counted)

    val dayMs = LongArray(UsageReport.DAYS)
    val hourMs = LongArray(24)
    val weekHourMs = LongArray(24)
    val appMs = HashMap<String, Long>()
    val weekAppMs = HashMap<String, Long>()
    for (s in spans) forEachHour(s.start, s.end) { hourStart, ms ->
        val day = dayStarts.indexOfLast { it <= hourStart }
        if (day >= 0) dayMs[day] += ms
        val hour = Calendar.getInstance().apply { timeInMillis = hourStart }.get(Calendar.HOUR_OF_DAY)
        if (hourStart >= today) {
            hourMs[hour] += ms
            appMs.merge(s.pkg, ms, Long::plus)
        }
        if (hourStart >= weekStart) {
            weekHourMs[hour] += ms
            weekAppMs.merge(s.pkg, ms, Long::plus)
        }
    }

    fun usage(pkg: String, ms: Long) = AppUsage(pkg, label(pkg), (ms / 60_000).toInt(), opens[pkg] ?: 0, appCategory(pkg))
    val apps = appMs.entries.filter { it.value >= 60_000 || (opens[it.key] ?: 0) > 0 }
        .map { usage(it.key, it.value) }
        .sortedByDescending { it.minutes }
    return UsageReport(
        apps = apps,
        hourly = hourMs.map { (it / 60_000).toInt() },
        days = dayMs.map { (it / 60_000).toInt() },
        dayStarts = dayStarts,
        weekHourly = weekHourMs.map { (it / 60_000).toInt() },
        weekTop = weekAppMs.maxByOrNull { it.value }?.let { usage(it.key, it.value) },
        pickups = unlocks.count { it >= today },
    )
}

/** Today's total minutes only: cheaper than [usageReport], for the service's once-a-minute checks. */
fun Context.minutesToday(now: Long = System.currentTimeMillis()): Pair<Int, AppUsage?> {
    if (!hasUsageAccess()) return 0 to null
    val counted = countedPackages()
    val (spans, opens, _) = spans(startOfDay(now), now, counted)
    val perApp = HashMap<String, Long>()
    for (s in spans) perApp.merge(s.pkg, s.end - s.start, Long::plus)
    val top = perApp.maxByOrNull { it.value }?.let { AppUsage(it.key, label(it.key), (it.value / 60_000).toInt(), opens[it.key] ?: 0, appCategory(it.key)) }
    return (perApp.values.sum() / 60_000).toInt() to top
}

fun Context.label(pkg: String): String = try {
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) {
    pkg
}

/** Launcher icon as a small bitmap for Compose; null if the package is gone. */
fun Context.appIcon(pkg: String, sizePx: Int = 128): androidx.compose.ui.graphics.ImageBitmap? = try {
    val d = packageManager.getApplicationIcon(pkg)
    val b = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, sizePx, sizePx)
    d.draw(android.graphics.Canvas(b))
    b.asImageBitmap()
} catch (e: Exception) {
    null
}
