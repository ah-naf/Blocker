package com.example.blocker

import android.content.pm.ApplicationInfo

const val ADULT_LINE = 0.70f
const val SURE_LINE = 0.90f
const val SEXY_LINE = 0.85f
const val MIN_CROP_PX = 64
const val MAX_CROPS = 12
const val SCAN_DEBOUNCE_MS = 300L
const val MIN_SHOT_GAP_MS = 1000L
const val RESCAN_MS = 2000L
const val RECHECK_MS = 1000L
const val CONFIRM_WINDOW_MS = 5000L
const val MODEL_INPUT = 224
/** Text drawn in a non-secure window is never this dark at its brightest pixel. */
const val SECURE_BLACK_MAX = 8
const val MAX_TEXT_BOXES = 6
const val MIN_TEXT_BOX_PX = 8

val SCAN_BROWSERS: Set<String> = setOf(
    "com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.brave.browser",
    "com.microsoft.emmx", "com.opera.browser", "com.duckduckgo.mobile.android", "com.mi.globalbrowser",
)
val SCAN_GALLERIES: Set<String> = setOf(
    "com.miui.gallery", "com.google.android.apps.photos", "com.sec.android.gallery3d",
)
val NEVER_SCAN: Set<String> = setOf("com.android.settings", "com.android.systemui")

/** Model output order: drawings, hentai, neutral, porn, sexy. */
data class Scores(val drawings: Float, val hentai: Float, val neutral: Float, val porn: Float, val sexy: Float) {
    companion object {
        fun from(out: FloatArray) = Scores(out[0], out[1], out[2], out[3], out[4])
    }
}

/** Own rectangle type: android.graphics.Rect is stubbed in JVM unit tests. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val area: Long get() = width.toLong() * height
}

fun imageScanSupported(sdk: Int) = sdk >= 30

fun isAdult(s: Scores, strict: Boolean) = s.porn + s.hentai >= ADULT_LINE || (strict && s.sexy >= SEXY_LINE)

fun isSure(s: Scores) = s.porn + s.hentai >= SURE_LINE

fun shouldScan(pkg: String, category: Int, ownPkg: String, overlayShowing: Boolean): Boolean {
    if (overlayShowing || pkg == ownPkg || pkg in NEVER_SCAN) return false
    return pkg in SCAN_BROWSERS || pkg in SCAN_GALLERIES ||
        category == ApplicationInfo.CATEGORY_SOCIAL ||
        category == ApplicationInfo.CATEGORY_VIDEO ||
        category == ApplicationInfo.CATEGORY_IMAGE
}

fun canShoot(now: Long, lastShot: Long, running: Boolean) = !running && now - lastShot >= MIN_SHOT_GAP_MS

private fun overlap(a: Box, b: Box): Long {
    val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    return if (w <= 0 || h <= 0) 0 else w.toLong() * h
}

fun pickCrops(rects: List<Box>, screenW: Int, screenH: Int): List<Box> {
    val kept = ArrayList<Box>()
    rects.filter { it.width > 0 && it.height > 0 }
        .mapNotNull { r ->
            val c = Box(maxOf(r.left, 0), maxOf(r.top, 0), minOf(r.right, screenW), minOf(r.bottom, screenH))
            if (c.width < MIN_CROP_PX || c.height < MIN_CROP_PX || c.area * 2 < r.area) null else c
        }
        .sortedByDescending { it.area }
        .forEach { c -> if (kept.none { overlap(it, c) * 10 >= minOf(it.area, c.area) * 8 }) kept.add(c) }
    if (kept.isNotEmpty()) return kept.take(MAX_CROPS)

    val tiles = ArrayList<Box>()
    tiles.add(Box(0, 0, screenW, screenH))
    val tw = screenW / 2
    val th = screenH / 3
    for (row in 0 until 3) for (col in 0 until 2) {
        val cx = col * tw + tw / 2
        val cy = row * th + th / 2
        val hw = (tw * 6) / 10
        val hh = (th * 6) / 10
        tiles.add(Box(maxOf(cx - hw, 0), maxOf(cy - hh, 0), minOf(cx + hw, screenW), minOf(cy + hh, screenH)))
    }
    return tiles
}

enum class Verdict { CLEAR, RECHECK, BLOCK }

/** Blocks at once on a sure hit; a borderline hit must repeat in the same app within the window. */
class Confirm {
    private var pendingPkg: String? = null
    private var pendingAt = 0L

    fun onScan(pkg: String, now: Long, scores: List<Scores>, strict: Boolean): Verdict {
        if (scores.none { isAdult(it, strict) }) { reset(); return Verdict.CLEAR }
        if (scores.any { isSure(it) }) { reset(); return Verdict.BLOCK }
        if (pendingPkg == pkg && now - pendingAt <= CONFIRM_WINDOW_MS) { reset(); return Verdict.BLOCK }
        pendingPkg = pkg
        pendingAt = now
        return Verdict.RECHECK
    }

    fun reset() { pendingPkg = null; pendingAt = 0L }
}

/** Brightest R, G or B value across [argb] (0..255); 0 when empty. */
fun maxChannel(argb: IntArray): Int {
    var m = 0
    for (p in argb) m = maxOf(m, (p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
    return m
}

/**
 * A FLAG_SECURE window (e.g. a browser's private tab) screenshots as pure black, its toolbar included.
 * [nativeMax]: [maxChannel] of each visible text node of the browser's own UI (resource id with ":id/");
 * [otherMax]: of web-content text nodes. Needs the browser UI black too, so black web content alone
 * (fullscreen or DRM video) never counts.
 */
fun looksSecure(nativeMax: List<Int>, otherMax: List<Int>): Boolean =
    nativeMax.isNotEmpty() && nativeMax.size + otherMax.size >= 2 &&
        (nativeMax + otherMax).all { it <= SECURE_BLACK_MAX }
