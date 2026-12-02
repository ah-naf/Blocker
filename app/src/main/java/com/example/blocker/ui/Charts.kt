package com.example.blocker.ui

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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 24 vertical punch-marks, one per hour — reads like a barcode of your day.
 * Heavy hours (>= 36 min) are punched in vermilion.
 */
@Composable
fun PunchStrip(values: List<Int>, nowHour: Int, modifier: Modifier = Modifier) {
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
                    val h = (v / 60f).coerceIn(0f, 1f) * (size.height - 8.dp.toPx())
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

/** Bars with hard shadows. Today = lime, over-budget = vermilion, budget = dashed line. */
@Composable
fun BarChart(
    values: List<Int>,
    labels: List<String>,
    highlight: Int,
    budget: Int?,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
) {
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height).padding(end = 6.dp)) {
            val top = maxOf(values.max(), budget ?: 0) * 1.15f
            val slot = size.width / values.size
            val bw = slot * (if (values.size > 12) 0.62f else 0.56f)
            val sh = minOf(4.dp.toPx(), bw * 0.35f)
            val usable = size.height - sh
            values.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val h = v / top * usable
                val x = i * slot + (slot - bw) / 2f
                val y = usable - h
                drawRect(Ink, Offset(x + sh, y + sh), Size(bw, h))
                val fill = when {
                    i == highlight -> Lime
                    budget != null && v > budget -> Vermilion
                    else -> Receipt
                }
                drawRect(fill, Offset(x, y), Size(bw, h))
                drawRect(Ink, Offset(x, y), Size(bw, h), style = Stroke(2.dp.toPx()))
            }
            budget?.let {
                val y = usable - it / top * usable
                drawLine(
                    Vermilion,
                    Offset(0f, y),
                    Offset(size.width, y),
                    strokeWidth = 2.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                )
            }
            drawLine(Ink, Offset(0f, usable), Offset(size.width, usable), 2.5.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(end = 6.dp, top = 8.dp)) {
            labels.forEach { l ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        l,
                        style = SealType.Label.copy(fontSize = 10.sp),
                        softWrap = false,
                        maxLines = 1,
                        modifier = Modifier.wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
    }
}
