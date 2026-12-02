package com.example.blocker.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ── Palette: paper, ink, and three signal colours. No gradients, no greys. ──
val Paper = Color(0xFFF1EADB)
val PaperDeep = Color(0xFFE3D9C0)
val Receipt = Color(0xFFFFFCF2)
val Ink = Color(0xFF16130F)
val Vermilion = Color(0xFFFF4A1C)
val Lime = Color(0xFFD2F23C)
val Cobalt = Color(0xFF2D3BFF)
val Bubblegum = Color(0xFFFF9EC4)
val Mint = Color(0xFF7DDC9A)
val Amber = Color(0xFFFFC93C)

/**
 * Three voices:
 *  - Sans Black  → shouting numerals and headlines
 *  - Monospace   → the ledger: labels and body
 *  - Serif italic → the human voice (questions, nudges)
 * All system families, so the project builds with zero font assets.
 * Swap in Space Grotesk / JetBrains Mono / Instrument Serif for even more character.
 */
object SealType {
    val Numeral = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 96.sp,
        lineHeight = 88.sp,
        letterSpacing = (-4).sp,
    )
    val Headline = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 40.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.5).sp,
    )
    val Title = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.4).sp,
    )
    val Label = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.4.sp,
    )
    val Body = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )
    val Voice = TextStyle(
        fontFamily = FontFamily.Serif,
        fontStyle = FontStyle.Italic,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    )
}

private val SealColors = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    secondary = Vermilion,
    onSecondary = Ink,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
)

@Composable
fun SealTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SealColors, content = content)
}
