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
        assertTrue(isBlockedUrl("google.com/search?q=Pornhub", emptySet()))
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
        assertEquals(Unlock(Phase.LOCKED, 0), unlockState(r - 1, r)) // clock went backwards
    }

    @Test fun proxyDomainsAlwaysBlocked() {
        assertTrue(isBlockedUrl("web.archive.org", ALWAYS_BLOCKED_DOMAINS))
        assertTrue(isBlockedUrl("https://web.archive.org/web/2020/anything", ALWAYS_BLOCKED_DOMAINS))
        assertTrue(isBlockedUrl("archive.ph/abc", ALWAYS_BLOCKED_DOMAINS))
        assertFalse(isBlockedUrl("wikipedia.org", ALWAYS_BLOCKED_DOMAINS))
    }
}
