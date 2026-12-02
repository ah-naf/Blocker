package com.example.blocker

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.ui.AppIcon
import com.example.blocker.ui.BrutalButton
import com.example.blocker.ui.Ink
import com.example.blocker.ui.Lime
import com.example.blocker.ui.Paper
import com.example.blocker.ui.Receipt
import com.example.blocker.ui.SealType
import com.example.blocker.ui.Vermilion
import com.example.blocker.ui.brutal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What got blocked: an app, a site in Chrome, or a locked Settings page. */
data class BlockInfo(val title: String, val icon: ImageBitmap?, val voice: String, val attempts: Int)

/**
 * Full-screen block notice, drawn by the accessibility service as an overlay (see BlockerService).
 * Slamming BLOCKED stamp, marching hazard tape, and a ticket: focus countdown, or how many tries today.
 */
@Composable
fun BlockScreen(info: BlockInfo, onHome: () -> Unit) {
    val ctx = LocalContext.current
    val focusMs by produceState(ctx.focusLeft()) {
        while (true) {
            value = ctx.focusLeft()
            delay(1000)
        }
    }

    Box(Modifier.fillMaxSize().background(Vermilion)) {
        HazardBand(Modifier.align(Alignment.TopCenter).padding(top = 36.dp))
        HazardBand(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), reverse = true)

        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 29.dp, top = 96.dp, bottom = 76.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SealedStamp()
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(info.icon, info.title, size = 40.dp)
                    Text(
                        "  ${info.title.uppercase()}",
                        style = SealType.Headline.copy(fontSize = 30.sp, lineHeight = 32.sp),
                        maxLines = 2,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(info.voice, style = SealType.Voice.copy(fontSize = 24.sp, lineHeight = 30.sp), textAlign = TextAlign.Center)
            }

            Column(
                Modifier.fillMaxWidth().brutal(Receipt, shadow = 6.dp).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (focusMs > 0) {
                    Text("FOCUS MODE ENDS IN", style = SealType.Label, color = Ink.copy(alpha = 0.7f))
                    Text(
                        formatHms(focusMs),
                        style = SealType.Numeral.copy(fontSize = 54.sp, lineHeight = 58.sp, letterSpacing = (-2).sp),
                        maxLines = 1,
                    )
                } else {
                    Text("TRIES TODAY", style = SealType.Label, color = Ink.copy(alpha = 0.7f))
                    Text(
                        "#${info.attempts}",
                        style = SealType.Numeral.copy(fontSize = 54.sp, lineHeight = 58.sp, letterSpacing = (-2).sp),
                        maxLines = 1,
                    )
                }
                Text(
                    "TO USE IT, REQUEST AN UNLOCK IN BLOCKER",
                    style = SealType.Label.copy(fontSize = 10.sp),
                    color = Ink.copy(alpha = 0.7f),
                )
            }

            // Going back is the win: a quick GOOD CALL stamp, then the overlay closes.
            var leaving by remember { mutableStateOf(false) }
            val haptic = LocalHapticFeedback.current
            LaunchedEffect(leaving) {
                if (!leaving) return@LaunchedEffect
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(700)
                onHome()
            }
            if (leaving) GoodCallStamp() else BrutalButton(
                text = "GO BACK HOME  →",
                onClick = { leaving = true },
                fill = Ink,
                content = Lime,
                shadowColor = Paper,
                style = SealType.Label.copy(fontSize = 14.sp),
            )
        }
    }
}

/** "BLOCKED" rubber stamp that slams down: overshoots in scale, lands at a tilt, buzzes the phone. */
@Composable
private fun SealedStamp() {
    val scale = remember { Animatable(2.6f) }
    val alpha = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) {
        launch { alpha.animateTo(1f, tween(110)) }
        scale.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 650f))
    }
    LaunchedEffect(Unit) {
        delay(140)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    Box(
        Modifier.graphicsLayer {
            rotationZ = -9f
            scaleX = scale.value
            scaleY = scale.value
            this.alpha = alpha.value
        },
    ) {
        Box(
            Modifier
                .border(6.dp, Ink)
                .padding(5.dp)
                .border(2.dp, Ink)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Text(
                "BLOCKED",
                style = SealType.Numeral.copy(fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-2).sp),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Small lime stamp that pops in where the button was. */
@Composable
private fun GoodCallStamp() {
    val scale = remember { Animatable(1.8f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 700f)) }
    Box(
        Modifier
            .graphicsLayer { rotationZ = 4f; scaleX = scale.value; scaleY = scale.value }
            .background(Lime)
            .border(4.dp, Ink)
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        Text("GOOD CALL", style = SealType.Numeral.copy(fontSize = 34.sp, lineHeight = 38.sp), maxLines = 1, softWrap = false)
    }
}

/** Slowly marching hazard tape. */
@Composable
fun HazardBand(modifier: Modifier = Modifier, reverse: Boolean = false) {
    val t = rememberInfiniteTransition(label = "hazard")
    val shift by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "shift",
    )
    Canvas(modifier.fillMaxWidth().height(26.dp).background(Ink).clipToBounds()) {
        val period = 36.dp.toPx()
        val h = size.height
        val s = if (reverse) 1f - shift else shift
        var x = -h - period + s * period
        while (x < size.width + h) {
            val p = Path().apply {
                moveTo(x, h)
                lineTo(x + h, 0f)
                lineTo(x + h + period / 2f, 0f)
                lineTo(x + period / 2f, h)
                close()
            }
            drawPath(p, Lime)
            x += period
        }
    }
}
