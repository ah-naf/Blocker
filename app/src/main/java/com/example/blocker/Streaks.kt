package com.example.blocker

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

/*
 * Daily log for streaks, keyed by dayKey in its own prefs file:
 *   "a<day>" tries on blocked apps, "m<day>" screen-time minutes, "g<day>" the goal that day,
 *   "since" the first day the log ran (no tries are known before it).
 */

private const val SINCE = "since"
private const val PRUNED = "pruned"
private const val KEEP_DAYS = 400
const val STREAK_WINDOW = 365

private fun Context.dayLog(): SharedPreferences = getSharedPreferences("daylog", Context.MODE_PRIVATE)

/** Marks today as the log's first day, if nothing has run before. */
fun Context.startDayLog() {
    val log = dayLog()
    if (!log.contains(SINCE)) log.edit().putInt(SINCE, dayKey()).apply()
}

fun Context.logAttempt(day: Int = dayKey()) {
    startDayLog()
    val log = dayLog()
    log.edit().putInt("a$day", log.getInt("a$day", 0) + 1).apply()
}

/** Called once a minute by the service: today's minutes so far and today's goal. Drops entries older than [KEEP_DAYS] once a day. */
fun Context.logMinutes(minutes: Int, goal: Int, now: Long = System.currentTimeMillis()) {
    startDayLog()
    val log = dayLog()
    val today = dayKey(now)
    val e = log.edit().putInt("m$today", minutes).putInt("g$today", goal)
    if (log.getInt(PRUNED, 0) != today) {
        val oldest = dayKeysBack(KEEP_DAYS, now).last()
        log.all.keys.filter { it.length > 1 && it[0] in "amg" && (it.substring(1).toIntOrNull() ?: Int.MAX_VALUE) < oldest }
            .forEach { e.remove(it) }
        e.putInt(PRUNED, today)
    }
    e.apply()
}

/** Day keys for today and the [n] - 1 days before it, newest first. */
fun dayKeysBack(n: Int, now: Long = System.currentTimeMillis()): List<Int> {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    return List(n) { i ->
        if (i > 0) c.add(Calendar.DAY_OF_YEAR, -1)
        dayKey(c.timeInMillis)
    }
}

/** Good days in a row, counting back from the first (newest) entry. null means unknown and ends the run. */
fun currentRun(newestFirst: List<Boolean?>): Int = newestFirst.takeWhile { it == true }.size

/** Longest run of good days anywhere in the list. */
fun bestRun(days: List<Boolean?>): Int {
    var best = 0
    var run = 0
    for (d in days) {
        run = if (d == true) run + 1 else 0
        best = maxOf(best, run)
    }
    return best
}

/** [goal] / [goalBest] are null without usage access. Today counts while it stays good. */
data class Streaks(val clean: Int, val cleanBest: Int, val goal: Int?, val goalBest: Int?) {
    companion object {
        val EMPTY = Streaks(0, 0, null, null)
    }
}

/**
 * Clean = no tries on blocked apps that day. Under goal = screen time below that day's goal.
 * Minutes come from [usage] (last 30 days) and from the log before that.
 */
fun Context.streaks(usage: UsageReport, hasUsage: Boolean, now: Long = System.currentTimeMillis()): Streaks {
    startDayLog()
    val log = dayLog()
    val since = log.getInt(SINCE, dayKey(now))
    val days = dayKeysBack(STREAK_WINDOW, now)
    val today = days.first()

    val clean = days.map { d -> if (d < since) null else log.getInt("a$d", 0) == 0 }

    var goal: Int? = null
    var goalBest: Int? = null
    if (hasUsage) {
        // dayStarts is all zeros until the report has loaded.
        val usageByDay = usage.dayStarts.zip(usage.days).filter { it.first > 0 }.associate { dayKey(it.first) to it.second }
        val budget = budgetMin()
        val underGoal = days.map { d ->
            val minutes = usageByDay[d] ?: if (log.contains("m$d")) log.getInt("m$d", 0) else null
            val g = if (d == today) budget else log.getInt("g$d", budget)
            minutes?.let { it < g }
        }
        goal = currentRun(underGoal)
        goalBest = bestRun(underGoal)
    }
    return Streaks(currentRun(clean), bestRun(clean), goal, goalBest)
}
