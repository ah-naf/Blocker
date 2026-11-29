package com.example.blocker

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal fun Context.font(file: String, weight: Int): Typeface =
    Typeface.Builder(assets, "fonts/$file").setFontVariationSettings("'wght' $weight").build() ?: Typeface.DEFAULT

/** Live view of the unlock cooldown / window. Opened from the notification and the Unlock card. */
class CooldownActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = INK
        window.navigationBarColor = INK
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = resources.displayMetrics.density
        val close = Button(this).apply {
            text = "Close"
            isAllCaps = false
            typeface = font("Inter.ttf", 600)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(PAPER)
            stateListAnimator = null
            background = GradientDrawable().apply {
                setColor(0)
                setStroke((1.5f * d).toInt(), HATCH)
                cornerRadius = 6 * d
            }
            minHeight = (52 * d).toInt()
            setOnClickListener { finish() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(INK)
            addView(CooldownView(context), LinearLayout.LayoutParams(-1, 0, 1f))
            addView(close, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins((28 * d).toInt(), 0, (28 * d).toInt(), (28 * d).toInt())
            })
        })
        window.insetsController?.setSystemBarsAppearance(
            0,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }
}

/**
 * A watch-bezel ring of 120 ticks. Cooldown: ticks light up (5 s each) with the leading tick glowing orange.
 * Open window: ring refills in orange, then drains. One entry sweep per phase; everything else is driven by the clock.
 */
class CooldownView(c: Context) : View(c) {
    private val d = resources.displayMetrics.density
    private val animate = ValueAnimator.areAnimatorsEnabled()
    private val grotesk = c.font("SpaceGrotesk.ttf", 700)
    private val mono = c.font("JetBrainsMono.ttf", 500)
    private val inter = c.font("Inter.ttf", 400)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 2.5f * d }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val time = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = PAPER; typeface = grotesk; textSize = sp(72f); textAlign = Paint.Align.CENTER; letterSpacing = -0.02f; fontFeatureSettings = "tnum" }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono; textSize = sp(12f); letterSpacing = 0.1f; textAlign = Paint.Align.CENTER }
    private val caption = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = DIM; typeface = mono; textSize = sp(13f); textAlign = Paint.Align.CENTER }
    private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = SUB; typeface = inter; textSize = sp(16f) }
    private var started = SystemClock.uptimeMillis()
    private var lastPhase: Phase? = null
    private var subLayout: StaticLayout? = null
    private var subText = ""

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    override fun onDraw(cv: Canvas) {
        val now = System.currentTimeMillis()
        val u = unlockState(now, context.prefs().getLong(KEY_UNLOCK_REQ, 0))
        val up = SystemClock.uptimeMillis()
        if (u.phase != lastPhase) { lastPhase = u.phase; started = up } // restart the entry sweep on every phase change

        val open = u.phase == Phase.OPEN
        val frac = when (u.phase) {
            Phase.WAITING -> 1f - u.msLeft / WAIT_MS.toFloat()
            Phase.OPEN -> u.msLeft / OPEN_MS.toFloat()
            Phase.LOCKED -> 0f
        }
        val t = if (animate) ((up - started) / 1300f).coerceIn(0f, 1f) else 1f
        val shown = frac * (1f - (1f - t) * (1f - t) * (1f - t)) // ease-out sweep to the real value
        val pulse = if (animate) 0.5f + 0.5f * sin(up / 380.0).toFloat() else 1f

        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h * 0.40f
        val r = min(w * 0.40f, h * 0.31f)
        val lit = if (open) ACCENT else PAPER
        val n = 120
        val edge = shown * n
        for (i in 0 until n) {
            val a = (edge - i).coerceIn(0f, 1f)
            val leading = a > 0f && a < 1f || (a == 1f && i == n - 1 && frac >= 1f)
            val len = (if (leading) 34f else 18f + 6f * a) * d
            tick.color = blend(HATCH, lit, a)
            if (leading && u.phase != Phase.LOCKED) tick.color = ACCENT
            val ang = Math.toRadians(-90.0 + 360.0 * i / n)
            val ca = cos(ang).toFloat(); val sa = sin(ang).toFloat()
            cv.drawLine(cx + ca * (r - len), cy + sa * (r - len), cx + ca * r, cy + sa * r, tick)
            if (leading && u.phase != Phase.LOCKED) {
                glow.color = ACCENT; glow.alpha = (50 + 90 * pulse).toInt()
                cv.drawCircle(cx + ca * r, cy + sa * r, (9f + 7f * pulse) * d, glow)
            }
        }

        val s = (u.msLeft / 1000).let { "%02d:%02d".format(it / 60, it % 60) }
        val (head, big, cap, text) = when (u.phase) {
            Phase.WAITING -> Four("COOLDOWN", s, "until the window opens", "Lists and Settings stay locked until the ring is full. Then they open for 5 minutes.")
            Phase.OPEN -> Four("WINDOW OPEN", s, "left in the window", "Lists and Settings are open. They lock again when the ring is empty.")
            Phase.LOCKED -> Four("LOCKED", "Locked", "", "Request an unlock on the main screen to start a 10 minute cooldown.")
        }
        label.color = if (open) ACCENT else DIM
        cv.drawText(head, cx, 56 * d, label)
        val fm = time.fontMetrics
        if (u.phase == Phase.LOCKED) time.textSize = sp(56f) else time.textSize = sp(72f)
        cv.drawText(big, cx, cy - (fm.ascent + fm.descent) / 2, time)
        cv.drawText(cap, cx, cy + 0.42f * r + 24 * d, caption)

        val sw = (w - 56 * d).toInt()
        if (text != subText || subLayout?.width != sw) {
            subText = text
            subLayout = StaticLayout.Builder.obtain(text, 0, text.length, sub, sw)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.3f).build()
        }
        cv.save(); cv.translate(28 * d, h - subLayout!!.height - 24 * d); subLayout!!.draw(cv); cv.restore()
        postInvalidateOnAnimation()
    }

    private data class Four(val a: String, val b: String, val c: String, val d: String)

    private fun blend(from: Int, to: Int, a: Float) = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * a).toInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * a).toInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * a).toInt(),
    )
}
