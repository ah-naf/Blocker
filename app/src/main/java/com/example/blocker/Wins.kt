package com.example.blocker

import android.content.Context
import android.os.SystemClock

// ---- "Resist" moments: counted here, notified by the service, celebrated in the app on next open. ----

const val KEY_FOCUS_DONE = "focusDone"
const val KEY_FOCUS_COUNTED = "focusCountedStart"
const val KEY_UNLOCK_CANCELS = "unlockCancels"
const val KEY_CHEER_DAY = "cheerStreakDay"
const val KEY_ALERT_WINS = "alertWins"

/** Set by MainActivity: a win found while the app is on screen skips its notification; the stamp plays on next resume. */
@Volatile var appInForeground = false

/** 3, 7, 14, 21, 30, then every 30 days. */
fun isMilestone(n: Int): Boolean = n in setOf(3, 7, 14, 21) || (n >= 30 && n % 30 == 0)

/**
 * A focus session ran all the way to zero: it was started ([start] > 0), the phone didn't reboot,
 * its time is up, and it isn't the session already counted. Ending early removes [start], so it never counts.
 */
fun focusRanOut(start: Long, nowElapsed: Long, startBoot: Int, nowBoot: Int, lengthMs: Long, countedStart: Long): Boolean =
    start > 0 && startBoot == nowBoot && nowElapsed >= start + lengthMs && countedStart != start

/** An unlock cancelled after waiting at least min(10 s, half the wait). Instant "oops" cancels don't count. */
fun cancelCounts(elapsedMs: Long, waitMs: Long): Boolean = elapsedMs >= minOf(10_000L, waitMs / 2)

/** Counts a focus session that just ran out (once) and sends the Wins notification. True when it counted one now. */
fun Context.settleFocus(): Boolean {
    val p = prefs()
    val start = p.getLong(KEY_FOCUS_ELAPSED, 0)
    if (!focusRanOut(start, SystemClock.elapsedRealtime(), p.getInt(KEY_FOCUS_BOOT, -2), bootCount(), focusLengthMs(), p.getLong(KEY_FOCUS_COUNTED, 0))) return false
    p.edit().putLong(KEY_FOCUS_COUNTED, start).putInt(KEY_FOCUS_DONE, p.getInt(KEY_FOCUS_DONE, 0) + 1).apply()
    if (!appInForeground && alertOn(KEY_ALERT_WINS)) Notify.focusDone(this, (focusLengthMs() / 60_000).toInt())
    return true
}

enum class WinKind { FOCUS, CANCEL, CLEAN, GOAL }
data class Win(val kind: WinKind, val count: Int, val milestone: Boolean)

/**
 * What to celebrate since the app last did: new focus sessions and cancels, and streaks (completed days) that grew.
 * Order: focus, cancels, clean streak, goal streak.
 */
fun pendingWins(
    focusDone: Int, seenFocus: Int, cancels: Int, seenCancels: Int,
    cleanDone: Int, seenClean: Int, goalDone: Int?, seenGoal: Int,
): List<Win> = buildList {
    if (focusDone > seenFocus) add(Win(WinKind.FOCUS, focusDone - seenFocus, false))
    if (cancels > seenCancels) add(Win(WinKind.CANCEL, cancels - seenCancels, false))
    if (cleanDone > seenClean) add(Win(WinKind.CLEAN, cleanDone, isMilestone(cleanDone)))
    if (goalDone != null && goalDone > seenGoal) add(Win(WinKind.GOAL, goalDone, isMilestone(goalDone)))
}
