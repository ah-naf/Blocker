package com.example.blocker.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blocker.Win
import com.example.blocker.WinKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Full-screen "you held out" stamps, one per win. Tap to go on; after the last, [onDone]. */
@Composable
fun CelebrationOverlay(wins: List<Win>, focusMinutes: Int, onDone: () -> Unit) {
    var i by rememberSaveable { mutableIntStateOf(0) }
    val last = i >= wins.size - 1
    fun next() = if (last) onDone() else i++
    BackHandler(onBack = onDone)
    val scrim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { scrim.animateTo(1f, tween(180)) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = scrim.value }
            .background(Paper)
            .clickable(remember { MutableInteractionSource() }, indication = null) { next() }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
    ) {
        val win = wins.getOrNull(i) ?: return@Box
        Text(
            if (wins.size > 1) "WIN ${i + 1} OF ${wins.size}" else "WIN",
            style = SealType.Label,
            color = Ink.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.TopStart),
        )
        // key: each win replays the slam.
        key(i) { WinStamp(win, focusMinutes, Modifier.align(Alignment.Center)) }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            BrutalButton(if (last) "DONE" else "NEXT  →", ::next, fill = Ink, content = Lime, shadowColor = Vermilion)
        }
    }
}

private fun words(win: Win, focusMinutes: Int): Pair<String, String> = when (win.kind) {
    WinKind.FOCUS -> if (win.count == 1) "$focusMinutes" to "MIN HELD" else "${win.count}" to "FOCUS SESSIONS HELD"
    WinKind.CANCEL -> "${win.count}" to if (win.count == 1) "UNLOCK CANCELLED" else "UNLOCKS CANCELLED"
    WinKind.CLEAN -> "${win.count}" to "FULL ${if (win.count == 1) "DAY" else "DAYS"} CLEAN"
    WinKind.GOAL -> "${win.count}" to "FULL ${if (win.count == 1) "DAY" else "DAYS"} UNDER GOAL"
}

private fun voice(win: Win): String = when (win.kind) {
    WinKind.FOCUS -> "Nothing got through. That's the whole point."
    WinKind.CANCEL -> "You asked, waited, and changed your mind. That's the win."
    WinKind.CLEAN -> if (win.milestone) "A milestone. Not one try on a blocked app." else "Not one try on a blocked app."
    WinKind.GOAL -> if (win.milestone) "A milestone. Under your goal, day after day." else "Under your goal again."
}

/** The stamp: slams down with a spring, the number counts up, ink dots burst on impact. */
@Composable
private fun WinStamp(win: Win, focusMinutes: Int, modifier: Modifier = Modifier) {
    val (number, label) = words(win, focusMinutes)
    val target = number.toIntOrNull() ?: 0
    val (fill, ink) = when (win.kind) {
        WinKind.FOCUS, WinKind.CANCEL -> Lime to Ink
        WinKind.CLEAN -> Vermilion to Ink
        WinKind.GOAL -> Ink to Paper
    }
    // System "remove animations": show the final state.
    val still = Settings.Global.getFloat(LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val scale = remember { Animatable(if (still) 1f else 2.6f) }
    val alpha = remember { Animatable(if (still) 1f else 0f) }
    val count = remember { Animatable(if (still) target.toFloat() else 0f) }
    val burst = remember { Animatable(if (still) 1f else 0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        launch { alpha.animateTo(1f, tween(110)) }
        launch { count.animateTo(target.toFloat(), tween(650, easing = FastOutSlowInEasing)) }
        launch {
            delay(140)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            burst.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
        scale.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 650f))
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(contentAlignment = Alignment.Center) {
            InkBurst(burst.value, win.milestone, seed = win.kind.ordinal * 1000 + win.count)
            Column(
                Modifier
                    .graphicsLayer {
                        rotationZ = -6f
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                    }
                    .background(fill)
                    .border(6.dp, Ink)
                    .padding(6.dp)
                    .border(2.dp, Ink)
                    .padding(horizontal = 26.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (number.toIntOrNull() != null) count.value.toInt().toString() else number,
                    style = SealType.Numeral.copy(fontSize = 96.sp, lineHeight = 96.sp, letterSpacing = (-3).sp),
                    color = ink,
                    maxLines = 1,
                )
                Text(label, style = SealType.Title.copy(fontSize = 18.sp), color = ink, maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.height(36.dp))
        if (win.milestone) {
            Tag("MILESTONE", Lime)
            Spacer(Modifier.height(12.dp))
        }
        Text(voice(win), style = SealType.Voice.copy(fontSize = 22.sp, lineHeight = 28.sp), textAlign = TextAlign.Center)
    }
}

/** Ink and vermilion dots flung out from the stamp as it lands. [t] 0..1. A milestone adds a second, wider ring. */
@Composable
private fun InkBurst(t: Float, milestone: Boolean, seed: Int) {
    val dots = remember(seed, milestone) {
        val r = Random(seed)
        List(if (milestone) 26 else 13) { n ->
            val ring = if (n >= 13) 1.6f else 1f
            Dot(r.nextFloat() * 6.283f, (0.7f + r.nextFloat() * 0.5f) * ring, 4f + r.nextFloat() * 8f, if (r.nextInt(3) == 0) Vermilion else Ink)
        }
    }
    Canvas(Modifier.size(320.dp)) {
        if (t <= 0f) return@Canvas
        val c = Offset(size.width / 2, size.height / 2)
        val reach = size.minDimension / 2
        val fade = (1f - t).coerceIn(0f, 1f)
        for (d in dots) {
            val dist = reach * d.dist * t
            drawCircle(d.color.copy(alpha = fade), d.radius.dp.toPx() * (1f - 0.4f * t), c + Offset(cos(d.angle) * dist, sin(d.angle) * dist))
        }
    }
}

private class Dot(val angle: Float, val dist: Float, val radius: Float, val color: Color)
