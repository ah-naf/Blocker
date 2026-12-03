package com.example.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val d = setOf("x.com", "instagram.com")

    @Test fun domainMatch() {
        assertTrue(isBlockedUrl("instagram.com/reels", d))
        assertTrue(isBlockedUrl("https://www.instagram.com/", d))
        assertTrue(isBlockedUrl("m.x.com", d))
        assertTrue(isBlockedUrl("INSTAGRAM.COM:443/a?b=c", d))
    }

    @Test fun domainNoFalsePositive() {
        assertFalse(isBlockedUrl("netflix.com", d))
        assertFalse(isBlockedUrl("notinstagram.com", d))
        assertFalse(isBlockedUrl("example.com/x.com", d))
        assertFalse(isBlockedUrl("", d))
    }

    @Test fun keywordMatch() {
        assertTrue(isBlockedUrl("google.com/search?q=XVideos", emptySet()))
        assertTrue(isBlockedUrl("xvideos.com", emptySet()))
        assertFalse(isBlockedUrl("wikipedia.org/wiki/Kotlin", emptySet()))
    }

    @Test fun unlockTiming() {
        val r = 1_000_000L
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r, 0))
        assertEquals(Unlock(Phase.WAITING, WAIT_MS), unlockState(r, r))
        assertEquals(Unlock(Phase.WAITING, 1), unlockState(r + WAIT_MS - 1, r))
        assertEquals(Unlock(Phase.OPEN, OPEN_MS), unlockState(r + WAIT_MS, r))
        assertEquals(Unlock(Phase.OPEN, 1), unlockState(r + WAIT_MS + OPEN_MS - 1, r))
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r + WAIT_MS + OPEN_MS, r))
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r - 1, r)) // monotonic clock went backwards
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r + 1000, r, nowBoot = 4, requestedBoot = 3)) // rebooted
    }

    @Test fun timeFormatting() {
        assertEquals("00:00", formatTime(0))
        assertEquals("00:00", formatTime(-500))
        assertEquals("04:12", formatTime(252_900))
        assertEquals("10:00", formatTime(10 * 60_000L))
    }

    @Test fun settingsTitleBlocking() {
        assertTrue(isBlockedSettingsTitle("Blocker", "Blocker"))
        assertTrue(isBlockedSettingsTitle("Private DNS", "Blocker"))
        assertTrue(isBlockedSettingsTitle("Date & time", "Blocker"))
        assertTrue(isBlockedSettingsTitle("Date and time", "Blocker"))
        assertTrue(isBlockedSettingsTitle("Set date", "Blocker"))
        assertTrue(isBlockedSettingsTitle("Set time", "Blocker"))
        assertFalse(isBlockedSettingsTitle("Display", "Blocker"))
        assertFalse(isBlockedSettingsTitle("Screen timeout", "Blocker"))
        assertFalse(isBlockedSettingsTitle("App info", "Blocker"))
    }

    @Test fun minutesFormatting() {
        assertEquals("0M", fmtMinutes(0))
        assertEquals("42M", fmtMinutes(42))
        assertEquals("1H 00M", fmtMinutes(60))
        assertEquals("4H 44M", fmtMinutes(284))
        assertEquals("01:59:07", formatHms(7_147_000))
    }

    @Test fun focusTiming() {
        val s = 5_000_000L
        assertEquals(0L, focusLeft(s, 0))
        assertEquals(FOCUS_MS, focusLeft(s, s))
        assertEquals(1L, focusLeft(s + FOCUS_MS - 1, s))
        assertEquals(0L, focusLeft(s + FOCUS_MS, s))
        assertEquals(0L, focusLeft(s - 1, s)) // clock went backwards
        assertEquals(0L, focusLeft(s + 1000, s, nowBoot = 2, startBoot = 1)) // rebooted
    }

    @Test fun nudgeThresholds() {
        assertEquals(0, nudgeLevel(143, 180))
        assertEquals(80, nudgeLevel(144, 180))
        assertEquals(80, nudgeLevel(170, 180))
        assertEquals(95, nudgeLevel(171, 180))
        assertEquals(95, nudgeLevel(500, 180))
        assertEquals(0, nudgeLevel(100, 0))
    }

    @Test fun customTimings() {
        val r = 1_000_000L
        assertEquals(Unlock(Phase.WAITING, 30_000), unlockState(r, r, waitMs = 30_000, openMs = 60_000))
        assertEquals(Unlock(Phase.OPEN, 60_000), unlockState(r + 30_000, r, waitMs = 30_000, openMs = 60_000))
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r + 90_000, r, waitMs = 30_000, openMs = 60_000))
        assertEquals(15 * 60_000L, focusLeft(r, r, lengthMs = 15 * 60_000L))
        assertEquals(70, nudgeLevel(126, 180, first = 70, second = 90))
        assertEquals(90, nudgeLevel(162, 180, first = 70, second = 90))
    }

    @Test fun turningImageScanOffWeakens() {
        for (k in listOf(KEY_IMAGE_SCAN, KEY_IMAGE_SCAN_STRICT)) {
            assertTrue(weakens(k, 1, 0))
            assertFalse(weakens(k, 0, 1))
            assertFalse(weakens(k, 1, 1))
        }
    }

    @Test fun weakeningNeedsUnlock() {
        assertTrue(weakens(KEY_WAIT_MS, 600_000, 300_000))
        assertFalse(weakens(KEY_WAIT_MS, 300_000, 600_000))
        assertTrue(weakens(KEY_OPEN_MS, 300_000, 600_000))
        assertFalse(weakens(KEY_OPEN_MS, 300_000, 120_000))
        assertTrue(weakens(KEY_FOCUS_MS, 25 * 60_000L, 15 * 60_000L))
        assertFalse(weakens(KEY_BUDGET, 100, 50))
        assertTrue(weakens(KEY_UNLOCK_LIMIT, 2, 3))
        assertTrue(weakens(KEY_UNLOCK_LIMIT, 2, 0))
        assertFalse(weakens(KEY_UNLOCK_LIMIT, 3, 1))
        assertFalse(weakens(KEY_UNLOCK_LIMIT, 0, 2))
    }

    @Test fun unlocksLeftToday() {
        assertEquals(null, unlocksLeft(0, 7))
        assertEquals(2, unlocksLeft(3, 1))
        assertEquals(0, unlocksLeft(2, 5))
    }

    @Test fun streakRuns() {
        assertEquals(0, currentRun(emptyList()))
        assertEquals(2, currentRun(listOf(true, true, false, true)))
        assertEquals(0, currentRun(listOf(false, true, true)))
        assertEquals(1, currentRun(listOf(true, null, true)))
        assertEquals(3, bestRun(listOf(true, false, true, true, true, null, true)))
        assertEquals(0, bestRun(listOf(null, false)))
    }

    @Test fun dayKeysGoBackAcrossYears() {
        val jan2 = java.util.Calendar.getInstance().apply { set(2026, 0, 2, 12, 0) }.timeInMillis
        assertEquals(listOf(2026002, 2026001, 2025365), dayKeysBack(3, jan2))
    }

    @Test fun milestones() {
        listOf(3, 7, 14, 21, 30, 60, 90).forEach { assertTrue(isMilestone(it)) }
        listOf(0, 1, 2, 4, 8, 29, 31, 45).forEach { assertFalse(isMilestone(it)) }
    }

    @Test fun focusCountsOnlyWhenItRanOut() {
        assertTrue(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 5, 25 * 60_000L, 0))
        assertFalse(focusRanOut(1_000, 1_000 + 60_000, 5, 5, 25 * 60_000L, 0))
        assertFalse(focusRanOut(0, 99_999_999, 5, 5, 25 * 60_000L, 0))
        assertFalse(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 6, 25 * 60_000L, 0))
        assertFalse(focusRanOut(1_000, 1_000 + 25 * 60_000L, 5, 5, 25 * 60_000L, 1_000))
    }

    @Test fun instantCancelsDontCount() {
        assertFalse(cancelCounts(2_000, 600_000))
        assertTrue(cancelCounts(10_000, 600_000))
        assertTrue(cancelCounts(3_000, 5_000))
        assertFalse(cancelCounts(2_000, 5_000))
    }

    @Test fun pendingWinsDiff() {
        assertEquals(
            listOf(Win(WinKind.FOCUS, 2, false), Win(WinKind.CLEAN, 7, true)),
            pendingWins(5, 3, 1, 1, 7, 6, 2, 2),
        )
        assertEquals(emptyList<Win>(), pendingWins(5, 5, 1, 1, 3, 4, 0, 2))
    }
}
