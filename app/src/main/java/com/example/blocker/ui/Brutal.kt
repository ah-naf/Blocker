package com.example.blocker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ─────────────────────────── Modifiers ───────────────────────────

/** A hard, un-blurred offset shadow — the signature of the whole app. */
fun Modifier.hardShadow(
    offset: Dp = 5.dp,
    color: Color = Ink,
    shape: Shape = RectangleShape,
): Modifier = drawBehind {
    val o = offset.toPx()
    translate(o, o) {
        drawOutline(shape.createOutline(size, layoutDirection, this@drawBehind), color)
    }
}

/** Filled box + ink border + hard shadow. Remember to leave room (≥ shadow) on the right/bottom. */
fun Modifier.brutal(fill: Color = Receipt, shadow: Dp = 5.dp, border: Dp = 2.5.dp): Modifier =
    this.hardShadow(shadow).background(fill).border(border, Ink)

/** Diagonal pencil hatching — used to mark things that are "sealed". */
fun Modifier.hatch(
    color: Color = Ink.copy(alpha = 0.13f),
    gap: Dp = 10.dp,
    stroke: Dp = 1.5.dp,
): Modifier = this.clipToBounds().drawBehind {
    val g = gap.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), stroke.toPx())
        x += g
    }
}

/** Bottom edge cut like a torn till receipt. */
class ZigZagShape(private val tooth: Dp = 9.dp) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val t = with(density) { tooth.toPx() }
        val n = (size.width / (t * 1.6f)).toInt().coerceAtLeast(2)
        val step = size.width / n
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - t)
            var x = size.width
            repeat(n) {
                x -= step / 2f
                lineTo(x, size.height)
                x -= step / 2f
                lineTo(x, size.height - t)
            }
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

// ─────────────────────────── Buttons & chips ───────────────────────────

/** Physical button: on press it sinks into its own shadow. */
@Composable
fun BrutalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = Lime,
    content: Color = Ink,
    shadowColor: Color = Ink,
    shadow: Dp = 5.dp,
    style: TextStyle = SealType.Label.copy(fontSize = 13.sp),
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val d by animateDpAsState(if (pressed) shadow else 0.dp, tween(60), label = "press")
    Box(modifier.padding(end = shadow, bottom = shadow)) {
        Box(
            Modifier
                .fillMaxWidth()
                .offset(d, d)
                .hardShadow(shadow - d, shadowColor)
                .background(fill)
                .border(2.5.dp, Ink)
                .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = style, color = content, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun BrutalChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.93f else 1f, tween(60), label = "chipPress")
    Box(
        modifier
            .graphicsLayer { scaleX = press; scaleY = press }
            .background(if (selected) Ink else Color.Transparent)
            .border(2.5.dp, Ink)
            .clickable(interactionSource = source, indication = null, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = SealType.Label,
            color = if (selected) Lime else Ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
fun Tag(text: String, fill: Color = Lime, color: Color = Ink, modifier: Modifier = Modifier) {
    Text(
        text,
        style = SealType.Label,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .background(fill)
            .border(2.dp, Ink)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** The on/off control. Not a switch: a rubber stamp that wobbles into place. */
@Composable
fun StampToggle(
    sealed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onLabel: String = "SEALED",
    offLabel: String = "OPEN",
    enabled: Boolean = true,
) {
    val rot by animateFloatAsState(
        if (sealed) -6f else 0f,
        spring(dampingRatio = 0.3f, stiffness = 380f),
        label = "stampRot",
    )
    val scale by animateFloatAsState(
        if (sealed) 1f else 0.92f,
        spring(dampingRatio = 0.4f, stiffness = 500f),
        label = "stampScale",
    )
    Box(
        modifier
            .graphicsLayer { rotationZ = rot; scaleX = scale; scaleY = scale }
            .background(if (sealed) Vermilion else Color.Transparent)
            .border(2.5.dp, if (sealed) Ink else Ink.copy(alpha = 0.45f))
            .toggleable(value = sealed, enabled = enabled, role = Role.Switch) { onToggle() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (sealed) onLabel else offLabel,
            style = SealType.Label.copy(fontSize = 12.sp),
            color = if (sealed) Ink else Ink.copy(alpha = 0.6f),
        )
    }
}

// ─────────────────────────── Small pieces ───────────────────────────

@Composable
fun AppGlyph(name: String, tint: Color, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier
            .size(size)
            .background(tint)
            .border(2.5.dp, Ink),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.firstOrNull()?.uppercase() ?: "?",
            style = SealType.Title.copy(fontSize = (size.value * 0.5f).sp),
            color = if (tint.luminance() > 0.35f) Ink else Paper,
        )
    }
}

/** Hollow headline with a solid hard shadow behind it. */
@Composable
fun OutlineTitle(text: String, modifier: Modifier = Modifier, fill: Color = Lime, fontSize: Int = 56) {
    val style = SealType.Headline.copy(fontSize = fontSize.sp, lineHeight = (fontSize - 4).sp)
    Box(modifier.padding(end = 5.dp, bottom = 5.dp)) {
        Text(text, style = style, color = Ink, modifier = Modifier.offset(4.dp, 4.dp))
        Text(text, style = style, color = fill)
        Text(text, style = style.copy(drawStyle = Stroke(width = 5f)), color = Ink)
    }
}

/** A tape-measure rule: ticks hanging from a line. */
@Composable
fun Ruler(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val step = 6.dp.toPx()
        var x = 0f
        var i = 0
        while (x <= size.width) {
            val tall = i % 5 == 0
            drawLine(Ink, Offset(x, 0f), Offset(x, if (tall) size.height else size.height * 0.5f), 1.5.dp.toPx())
            x += step
            i++
        }
        drawLine(Ink, Offset(0f, 0f), Offset(size.width, 0f), 2.5.dp.toPx())
    }
}

/** Dotted leader between a name and a value, like a till receipt. */
@Composable
fun Leader(modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(16.dp)
            .drawBehind {
                val y = size.height - 4.dp.toPx()
                drawLine(
                    Ink.copy(alpha = 0.6f),
                    Offset(0f, y),
                    Offset(size.width, y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 8.dp.toPx())),
                )
            },
    )
}

@Composable
fun Barcode(modifier: Modifier = Modifier, seed: Long = 7L) {
    Canvas(modifier.fillMaxWidth().height(38.dp)) {
        val rnd = java.util.Random(seed)
        val u = 1.5.dp.toPx()
        var x = 0f
        while (x < size.width) {
            val w = (1 + rnd.nextInt(4)) * u
            drawRect(Ink, Offset(x, 0f), Size(minOf(w, size.width - x), size.height))
            x += w + (1 + rnd.nextInt(3)) * u
        }
    }
}

/** Battery-style budget meter. Last 20% of segments turn vermilion. */
@Composable
fun SegmentBar(fraction: Float, modifier: Modifier = Modifier, segments: Int = 25) {
    // Fills from empty on first show, then follows the value.
    val fill = remember { Animatable(0f) }
    LaunchedEffect(fraction) { fill.animateTo(fraction, tween(700, easing = FastOutSlowInEasing)) }
    Row(
        modifier.fillMaxWidth().height(30.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(segments) { i ->
            val on = (i + 1).toFloat() / segments <= fill.value + 0.001f
            val hot = i >= (segments * 0.8f).toInt()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (on) (if (hot) Vermilion else Ink) else Color.Transparent)
                    .border(1.5.dp, if (on) Ink else Ink.copy(alpha = 0.3f)),
            )
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = SealType.Label, color = Ink.copy(alpha = 0.7f), modifier = modifier)
}

/**
 * The app's real launcher icon on an ink square. Ink, not paper: themed launchers (HyperOS, Pixel themed icons)
 * hand out white line-art icons that vanish on a light background. Falls back to the letter glyph.
 */
@Composable
fun AppIcon(icon: ImageBitmap?, name: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    if (icon == null) return AppGlyph(name, Lime, modifier, size)
    Box(modifier.size(size).background(Ink).border(2.5.dp, Ink).padding(4.dp)) {
        Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

/** Single-line text input: receipt paper, ink border, monospace. */
@Composable
fun BrutalField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onDone: () -> Unit = {},
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier
            .fillMaxWidth()
            .background(Receipt)
            .border(2.5.dp, Ink)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        textStyle = SealType.Body.copy(fontSize = 14.sp, color = Ink),
        singleLine = true,
        keyboardOptions = keyboard.copy(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        cursorBrush = SolidColor(Ink),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = SealType.Body.copy(fontSize = 14.sp), color = Ink.copy(alpha = 0.45f))
                inner()
            }
        },
    )
}

/** [target], counted up from 0 the first time and animated on every change after. */
@Composable
fun countUp(target: Int, durationMs: Int = 650): Int {
    val v = remember { Animatable(0f) }
    LaunchedEffect(target) { v.animateTo(target.toFloat(), tween(durationMs, easing = FastOutSlowInEasing)) }
    return v.value.roundToInt()
}
