package com.example.blocker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 24 vertical punch-marks, one per hour — reads like a barcode of your day.
 * Heavy hours (>= 36 min) are punched in vermilion.
 */
@Composable
fun PunchStrip(values: List<Int>, nowHour: Int, modifier: Modifier = Modifier) {
    val grow = growIn(values, values.size)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            val slot = size.width / values.size
            val bw = slot * 0.56f
            val baseY = size.height
            values.forEachIndexed { i, v ->
                val x = i * slot + (slot - bw) / 2f
                if (i > nowHour) {
                    drawCircle(Ink.copy(alpha = 0.3f), 1.5.dp.toPx(), Offset(x + bw / 2f, baseY - 3.dp.toPx()))
                } else {
                    val h = (v / 60f).coerceIn(0f, 1f) * (size.height - 8.dp.toPx()) * barProgress(grow.value, i, values.size)
                    val barH = maxOf(h, 2.dp.toPx())
                    drawRect(
                        if (v >= 36) Vermilion else Ink,
                        Offset(x, baseY - barH - 2.dp.toPx()),
                        Size(bw, barH),
                    )
                }
            }
            drawLine(Ink, Offset(0f, baseY), Offset(size.width, baseY), 2.dp.toPx())
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("00", "06", "12", "18", "23").forEach {
                Text(it, style = SealType.Label.copy(fontSize = 10.sp), color = Ink.copy(alpha = 0.7f))
            }
        }
    }
}

private const val BAR_MS = 420
private const val STAGGER_MS = 28

/**
 * 0..1 clock for bars growing from the baseline, restarted when [values] change (equal lists don't restart it).
 * Read it inside the Canvas so only the drawing repeats, not composition.
 */
@Composable
private fun growIn(values: List<Int>, count: Int): Animatable<Float, AnimationVector1D> {
    val t = remember(values) { Animatable(0f) }
    LaunchedEffect(values) { t.animateTo(1f, tween(BAR_MS + STAGGER_MS * count, easing = LinearEasing)) }
    return t
}

/** How far bar [i] of [count] has grown at clock [t]: each starts [STAGGER_MS] after the last, eased out. */
private fun barProgress(t: Float, i: Int, count: Int): Float {
    val total = BAR_MS + STAGGER_MS * count
    val local = ((t * total - i * STAGGER_MS) / BAR_MS).coerceIn(0f, 1f)
    return 1f - (1f - local) * (1f - local)
}

/** Short minute label for the value axis: 0, 15M, 1H, 1H30. */
fun axisMinutes(m: Int): String = when {
    m == 0 -> "0"
    m < 60 -> "${m}M"
    m % 60 == 0 -> "${m / 60}H"
    else -> "${m / 60}H${(m % 60).toString().padStart(2, '0')}"
}

/** Value-axis step (minutes) so the top of the chart sits on a round number with at most 4 steps. */
fun axisStep(maxMinutes: Int): Int =
    listOf(5, 10, 15, 30, 60, 120, 180, 240, 360).firstOrNull { maxMinutes <= it * 4 } ?: 480

/**
 * Bar chart drawn on one canvas so labels line up with their bars and never leave the card.
 * Left: minute axis with light gridlines. Bottom: x axis with a tick per bar, a longer tick where [labels] has text.
 * Bars: [highlight] = lime, over [budget] = vermilion, else paper; hard shadows. Budget = dashed line marked GOAL.
 */
@Composable
fun BarChart(
    values: List<Int>,
    labels: List<String>,
    highlight: Int,
    budget: Int?,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
) {
    val grow = growIn(values, values.size)
    val measurer = rememberTextMeasurer()
    val axisStyle = SealType.Label.copy(fontSize = 10.sp, letterSpacing = 0.5.sp, color = Ink)
    val goalStyle = axisStyle.copy(color = Vermilion)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val dataMax = maxOf(values.maxOrNull() ?: 0, budget ?: 0, 1)
        val step = axisStep(dataMax)
        val top = ((dataMax + step - 1) / step) * step
        val ticks = (0..top step step).toList()
        val yLabels = ticks.map { measurer.measure(axisMinutes(it), axisStyle) }
        val xLabels = labels.map { if (it.isEmpty()) null else measurer.measure(it, axisStyle) }

        val gutter = (yLabels.maxOf { it.size.width }) + 6.dp.toPx()
        val labelH = xLabels.firstNotNullOfOrNull { it }?.size?.height ?: 0
        val shadow = 4.dp.toPx()
        val plotLeft = gutter
        val plotRight = size.width - shadow
        val plotTop = yLabels.first().size.height / 2f
        val baseY = size.height - labelH - 10.dp.toPx()
        val plotH = baseY - plotTop
        fun y(m: Int) = baseY - m.toFloat() / top * plotH

        // value axis: labels + light gridlines
        ticks.forEachIndexed { i, m ->
            val ty = y(m)
            val l = yLabels[i]
            drawText(l, topLeft = Offset(gutter - 6.dp.toPx() - l.size.width, ty - l.size.height / 2f))
            if (m > 0) drawLine(Ink.copy(alpha = 0.12f), Offset(plotLeft, ty), Offset(plotRight, ty), 1.dp.toPx())
        }

        // bars
        val slot = (plotRight - plotLeft) / values.size
        val bw = slot * (if (values.size > 12) 0.62f else 0.56f)
        val sh = minOf(shadow, bw * 0.35f)
        values.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val p = barProgress(grow.value, i, values.size)
            if (p <= 0f) return@forEachIndexed
            val x = plotLeft + i * slot + (slot - bw) / 2f
            val by = baseY - (baseY - y(v)) * p
            val h = baseY - by
            drawRect(Ink, Offset(x + sh, by + sh), Size(bw, h - sh))
            val fill = when {
                i == highlight -> Lime
                budget != null && v > budget -> Vermilion
                else -> Receipt
            }
            drawRect(fill, Offset(x, by), Size(bw, h))
            drawRect(Ink, Offset(x, by), Size(bw, h), style = Stroke(2.dp.toPx()))
        }

        // goal line
        budget?.let {
            val gy = y(it)
            drawLine(Vermilion, Offset(plotLeft, gy), Offset(plotRight, gy), 2.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            // Label at the left end on a paper patch, so a tall bar never runs through it.
            val g = measurer.measure("GOAL", goalStyle)
            val gl = Offset(plotLeft + 4.dp.toPx(), gy - g.size.height - 3.dp.toPx())
            drawRect(Receipt, gl - Offset(2.dp.toPx(), 0f), Size(g.size.width + 4.dp.toPx(), g.size.height.toFloat()))
            drawText(g, topLeft = gl)
        }

        // x axis: line, a tick per bar, labels centred under their bar but kept inside the canvas
        drawLine(Ink, Offset(plotLeft, baseY), Offset(plotRight, baseY), 2.5.dp.toPx())
        drawLine(Ink, Offset(plotLeft, plotTop), Offset(plotLeft, baseY), 2.dp.toPx())
        values.indices.forEach { i ->
            val cx = plotLeft + i * slot + slot / 2f
            val l = xLabels.getOrNull(i)
            drawLine(Ink, Offset(cx, baseY), Offset(cx, baseY + (if (l != null) 6.dp else 3.dp).toPx()), 1.5.dp.toPx())
            if (l != null) {
                val lx = (cx - l.size.width / 2f).coerceIn(0f, size.width - l.size.width)
                drawText(l, topLeft = Offset(lx, baseY + 8.dp.toPx()))
            }
        }
    }
}
