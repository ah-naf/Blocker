package com.example.blocker

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageScanTest {
    private fun s(porn: Float = 0f, hentai: Float = 0f, sexy: Float = 0f) =
        Scores(drawings = 0f, hentai = hentai, neutral = 1f - porn - hentai - sexy, porn = porn, sexy = sexy)

    @Test fun scoresFromModelOrder() =
        assertEquals(Scores(.1f, .2f, .3f, .4f, .5f), Scores.from(floatArrayOf(.1f, .2f, .3f, .4f, .5f)))

    @Test fun adultThresholds() {
        assertTrue(isAdult(s(porn = .5f, hentai = .2f), strict = false))   // 0.70 sum counts
        assertFalse(isAdult(s(porn = .69f), strict = false))
        assertFalse(isAdult(s(sexy = .9f), strict = false))                // suggestive ignored when not strict
        assertTrue(isAdult(s(sexy = .85f), strict = true))
        assertFalse(isAdult(s(sexy = .84f), strict = true))
        assertTrue(isSure(s(porn = .9f)))
        assertFalse(isSure(s(porn = .89f)))
    }

    @Test fun supportedFromApi30() { assertFalse(imageScanSupported(29)); assertTrue(imageScanSupported(30)) }

    @Test fun whichAppsAreScanned() {
        val own = "com.example.blocker"
        assertTrue(shouldScan("com.android.chrome", -1, own, false))
        assertTrue(shouldScan("com.miui.gallery", -1, own, false))
        assertTrue(shouldScan("com.sec.android.gallery3d", -1, own, false))
        assertTrue(shouldScan("org.telegram.messenger", ApplicationInfo.CATEGORY_SOCIAL, own, false))
        assertTrue(shouldScan("x.video", ApplicationInfo.CATEGORY_VIDEO, own, false))
        assertTrue(shouldScan("x.photos", ApplicationInfo.CATEGORY_IMAGE, own, false))
        assertFalse(shouldScan("com.miui.home", -1, own, false))
        assertFalse(shouldScan(own, ApplicationInfo.CATEGORY_SOCIAL, own, false))
        assertFalse(shouldScan("com.android.settings", -1, own, false))
        assertFalse(shouldScan("com.android.chrome", -1, own, overlayShowing = true))
    }

    @Test fun screenshotGap() {
        assertTrue(canShoot(now = 5_000, lastShot = 4_000, running = false))
        assertFalse(canShoot(now = 4_999, lastShot = 4_000, running = false))
        assertFalse(canShoot(now = 9_000, lastShot = 0, running = true))
    }

    @Test fun cropsFilterClampAndCap() {
        val w = 1080; val h = 2400
        // tiny icon dropped
        assertTrue(pickCrops(listOf(Box(0, 0, 40, 40), Box(0, 100, 500, 600)), w, h).none { it.width < 64 })
        // half off the bottom: 300 of 400 px on screen, kept and clamped
        assertEquals(listOf(Box(0, 2100, 400, 2400)), pickCrops(listOf(Box(0, 2100, 400, 2500)), w, h))
        // mostly off screen dropped (100 of 400 px visible) -> fallback, not this box
        assertFalse(Box(0, 2300, 400, 2400) in pickCrops(listOf(Box(0, 2300, 400, 2700)), w, h))
        // near-duplicate boxes collapse to one
        assertEquals(1, pickCrops(listOf(Box(0, 0, 500, 500), Box(2, 2, 500, 500)), w, h).size)
        // 40 images -> 12, largest first
        val many = (0 until 40).map { Box(0, it * 50, 100 + it, it * 50 + 100 + it) }
        val picked = pickCrops(many, w, h)
        assertEquals(12, picked.size)
        assertTrue(picked.zipWithNext().all { (a, b) -> a.area >= b.area })
        // zero/negative size ignored
        assertTrue(pickCrops(listOf(Box(10, 10, 10, 10), Box(50, 50, 0, 0)), w, h).let { it.size == 7 }) // fallback
    }

    @Test fun fallbackIsFullScreenPlusSixTiles() {
        val f = pickCrops(emptyList(), 1080, 2400)
        assertEquals(7, f.size)
        assertEquals(Box(0, 0, 1080, 2400), f.first())
        assertTrue(f.all { it.left >= 0 && it.top >= 0 && it.right <= 1080 && it.bottom <= 2400 })
        // neighbouring tiles overlap
        assertTrue(f[1].right > f[2].left)
    }

    @Test fun confirmSureBlocksAtOnce() =
        assertEquals(Verdict.BLOCK, Confirm().onScan("a", 0, listOf(s(), s(porn = .95f)), strict = false))

    @Test fun confirmBorderlineNeedsSecondHit() {
        val c = Confirm()
        assertEquals(Verdict.RECHECK, c.onScan("a", 0, listOf(s(porn = .75f)), false))
        assertEquals(Verdict.BLOCK, c.onScan("a", 1_000, listOf(s(porn = .75f)), false))
    }

    @Test fun confirmResets() {
        val c = Confirm()
        c.onScan("a", 0, listOf(s(porn = .75f)), false)
        assertEquals(Verdict.CLEAR, c.onScan("a", 1_000, listOf(s()), false))           // clean scan resets
        assertEquals(Verdict.RECHECK, c.onScan("a", 2_000, listOf(s(porn = .75f)), false))
        assertEquals(Verdict.RECHECK, c.onScan("b", 2_500, listOf(s(porn = .75f)), false)) // app switch resets
        assertEquals(Verdict.RECHECK, c.onScan("b", 8_000, listOf(s(porn = .75f)), false)) // outside 5 s window
    }

    @Test fun confirmEmptyScanIsClear() = assertEquals(Verdict.CLEAR, Confirm().onScan("a", 0, emptyList(), false))

    @Test fun preprocessingIsRgbOver255() {
        val px = IntArray(MODEL_INPUT * MODEL_INPUT) { 0xFF336699.toInt() }
        val out = FloatArray(MODEL_INPUT * MODEL_INPUT * 3 + 2)
        toModelInput(px, out, offset = 2)
        assertEquals(0x33 / 255f, out[2], 1e-6f)
        assertEquals(0x66 / 255f, out[3], 1e-6f)
        assertEquals(0x99 / 255f, out[4], 1e-6f)
        assertEquals(0f, out[0], 0f) // before offset untouched
    }

    @Test fun maxChannelOverPixels() {
        assertEquals(5, maxChannel(intArrayOf(0xFF000000.toInt(), 0xFF050302.toInt())))
        assertEquals(0x99, maxChannel(intArrayOf(0xFF000000.toInt(), 0xFF336699.toInt())))
        assertEquals(0, maxChannel(IntArray(0)))
    }

    @Test fun secureNeedsBlackBrowserUiAndTwoBoxes() {
        assertTrue(looksSecure(nativeMax = listOf(0), otherMax = listOf(3)))
        assertTrue(looksSecure(nativeMax = listOf(0, 8), otherMax = emptyList()))
        assertFalse(looksSecure(nativeMax = emptyList(), otherMax = listOf(0, 0, 0))) // no browser UI: fullscreen video
        assertFalse(looksSecure(nativeMax = listOf(0), otherMax = emptyList()))       // one box is not enough
        assertFalse(looksSecure(nativeMax = listOf(0), otherMax = listOf(9)))
        assertFalse(looksSecure(nativeMax = listOf(9), otherMax = listOf(0)))
        assertFalse(looksSecure(emptyList(), emptyList()))
    }
}
