package com.example.blocker

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.res.ColorStateList
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

val BG = Color.parseColor("#ECE9E1")
val CARD = Color.parseColor("#F6F4EE")
val INK = Color.parseColor("#17160F")
val LINE = Color.parseColor("#C9C5B8")
val DIV = Color.parseColor("#DDD9CD")
val MUTED = Color.parseColor("#5E5B50")
val PAPER = Color.parseColor("#F3F0E8")
val DIM = Color.parseColor("#CFCABB")
val SUB = Color.parseColor("#E4E0D4")
val RULE = Color.parseColor("#8F8A7A")
val HATCH = Color.parseColor("#5C5848")
val ACCENT = Color.parseColor("#F26A2E")

class MainActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            h.postDelayed(this, 1000)
        }
    }

    private lateinit var inter4: Typeface
    private lateinit var inter5: Typeface
    private lateinit var inter6: Typeface
    private lateinit var grotesk: Typeface
    private lateinit var mono4: Typeface
    private lateinit var mono5: Typeface
    private lateinit var mono7: Typeface

    private lateinit var apps: List<ResolveInfo>
    private lateinit var labels: Map<String, String>
    private var shown: List<ResolveInfo> = emptyList()
    private var query = ""
    private lateinit var adapter: BaseAdapter
    private val selected = mutableSetOf<String>()
    private var lastOpen: Boolean? = null

    private class StatusRow(val led: View, val detail: TextView, val pill: TextView)
    private val rows = mutableListOf<StatusRow>()

    private lateinit var protection: View
    private lateinit var chip: TextView
    private lateinit var big: TextView
    private lateinit var caption: TextView
    private lateinit var sub: TextView
    private lateinit var bar: UnlockBar
    private lateinit var unlockBtn: Button
    private lateinit var chips: FlowLayout
    private lateinit var removeBox: LinearLayout
    private lateinit var removeLock: ImageView
    private lateinit var blockedCount: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        inter4 = font("Inter.ttf", 400); inter5 = font("Inter.ttf", 500); inter6 = font("Inter.ttf", 600)
        grotesk = font("SpaceGrotesk.ttf", 700)
        mono4 = font("JetBrainsMono.ttf", 400); mono5 = font("JetBrainsMono.ttf", 500); mono7 = font("JetBrainsMono.ttf", 700)

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        val list = ListView(this).apply {
            setBackgroundColor(BG)
            divider = null
            clipToPadding = false
            setPadding(0, 0, 0, dp(48))
        }
        list.addHeaderView(header(), null, false)
        labels = apps.associate { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
        adapter = AppAdapter()
        rebuild()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val pkg = shown[pos - list.headerViewsCount].activityInfo.packageName
            val s = prefs().strings(KEY_APPS)
            // Adding is always allowed; removing needs the unlock window.
            if (pkg in s && !canEdit()) return@setOnItemClickListener
            prefs().put(KEY_APPS, if (pkg in s) s - pkg else s + pkg)
            rebuild()
            refresh()
        }
        setContentView(list)
        renderChips()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        h.post(tick)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(tick)
    }

    // ---- sections ----

    private fun header(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(28), dp(20), dp(8))
        add(tv("Self Control", 30f, grotesk, INK, -0.02f))
        add(statusSection().also { protection = it }, top = 28)
        add(unlockPanel(), top = 28)
        add(listsSection(), top = 28)
        add(LinearLayout(context).apply {
            gravity = Gravity.BOTTOM
            addView(tv("Blocked apps", 22f, grotesk, INK, -0.01f), LinearLayout.LayoutParams(0, -2, 1f))
            blockedCount = tv("", 12f, mono4, MUTED)
            addView(blockedCount)
        }, top = 28)
        add(field("Search apps").apply {
            inputType = InputType.TYPE_CLASS_TEXT
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    query = e?.toString().orEmpty()
                    rebuild()
                }
            })
        }, top = 12)
    }

    private fun statusSection(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        add(label("Protection"))
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = box(CARD, LINE, 1f, 8f)
            setPadding(dp(16), dp(4), dp(16), 0)
        }
        for ((i, name) in listOf("Accessibility service", "Device admin", "WRITE_SECURE_SETTINGS", "Private DNS").withIndex()) {
            val led = View(context)
            val detail = tv("", 11f, mono4, MUTED)
            val pill = tv("", 12f, mono7, INK).apply { setPadding(dp(8), dp(3), dp(8), dp(3)) }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                addView(tv(name, 15f, inter5, INK))
                addView(detail, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            }
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                isClickable = true
                val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                background = ta.getDrawable(0)
                ta.recycle()
                setOnClickListener { rowTap(i) }
                addView(led, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(12) })
                addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                addView(pill)
            }
            card.add(row)
            card.add(View(context).apply { setBackgroundColor(DIV) }, h = dp(1))
            rows += StatusRow(led, detail, pill)
        }
        card.add(LinearLayout(context).apply {
            setPadding(0, dp(12), 0, dp(12))
            addView(btn("Activate admin", INK, 0, INK, 1.5f) { addAdmin() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
            addView(btn("Enforce DNS filter", INK, 0, INK, 1.5f) {
                toast(if (applyDns(context)) "DNS filter enforced" else "Grant WRITE_SECURE_SETTINGS via adb first")
                refresh()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        })
        add(card, top = 12)
    }

    private fun unlockPanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(INK, 0, 0f, 8f)
        setPadding(dp(20), dp(20), dp(20), dp(20))
        chip = tv("", 12f, mono7, PAPER, 0.06f).apply { setPadding(dp(8), dp(3), dp(8), dp(3)) }
        add(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Unlock", DIM), LinearLayout.LayoutParams(0, -2, 1f))
            addView(chip)
        })
        big = tv("", 56f, grotesk, PAPER, -0.02f).apply { fontFeatureSettings = "tnum" }
        add(big, top = 16)
        caption = tv("", 13f, mono4, DIM)
        add(caption, top = 4)
        bar = UnlockBar(context, resources.displayMetrics.density)
        add(bar, top = 24, h = dp(28))
        add(LinearLayout(context).apply {
            addView(tv("10 min wait", 12f, mono4, DIM), LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv("5 min open", 12f, mono4, DIM))
        }, top = 8)
        sub = tv("", 14f, inter4, SUB).apply { setLineSpacing(0f, 1.3f) }
        add(sub, top = 16)
        unlockBtn = btn("", INK, ACCENT, ACCENT, 1.5f, 52, 15f) {
            if (unlock().phase == Phase.LOCKED) prefs().edit().putLong(KEY_UNLOCK_REQ, System.currentTimeMillis()).apply()
            startActivity(Intent(context, CooldownActivity::class.java))
            refresh()
        }
        add(unlockBtn, top = 16)
    }

    private fun listsSection(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        add(tv("Block lists", 22f, grotesk, INK, -0.01f))
        add(btn("Block social media preset", PAPER, INK, INK, 0f, 52, 15f) {
            prefs().put(KEY_APPS, prefs().strings(KEY_APPS) + PRESET_APPS)
            prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) + PRESET_DOMAINS)
            rebuild()
            renderChips()
            refresh()
        }, top = 16)
        add(label("Domains"), top = 16)
        chips = FlowLayout(context, dp(8))
        add(chips, top = 12)
        val input = field("example.com")
        add(input, top = 12)
        add(LinearLayout(context).apply {
            addView(btn("Add domain", INK, 0, INK, 1.5f) {
                val d = input.text.toString().trim().lowercase().substringAfter("://").substringBefore('/').removePrefix("www.")
                if (d.isNotEmpty()) prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) + d)
                input.text.clear()
                renderChips()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
            removeLock = ImageView(context).apply { setImageDrawable(LockDrawable(INK, dp(14))) }
            removeBox = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                isClickable = true
                addView(removeLock, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(8) })
                addView(tv("Remove domain", 14f, inter6, INK))
                setOnClickListener {
                    if (!canEdit()) return@setOnClickListener
                    if (selected.isEmpty()) return@setOnClickListener toast("Tap domains to select them first")
                    prefs().put(KEY_DOMAINS, prefs().strings(KEY_DOMAINS) - selected)
                    selected.clear()
                    renderChips()
                }
            }
            addView(removeBox, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        }, top = 12)
    }

    // ---- state ----

    private fun renderChips() {
        chips.removeAllViews()
        for (d in prefs().strings(KEY_DOMAINS).sorted()) {
            val on = d in selected
            chips.addView(tv(d, 13f, mono4, if (on) PAPER else INK).apply {
                background = box(if (on) INK else CARD, if (on) INK else LINE, 1f, 4f)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                minimumHeight = dp(40)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setOnClickListener {
                    if (!selected.remove(d)) selected += d
                    renderChips()
                }
            })
        }
    }

    private fun refresh() {
        val a11y = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        val admin = getSystemService(DevicePolicyManager::class.java)
            .isAdminActive(ComponentName(this, AdminReceiver::class.java))
        val perm = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
        val dns = dnsSet(this)
        setRow(0, a11y, if (a11y) "" else "Tap to turn on")
        setRow(1, admin, if (admin) "" else "Tap to activate")
        setRow(2, perm, if (perm) "" else "Needs a one-time adb grant.\nTap to copy the command and open Developer options")
        setRow(3, dns, if (dns) DNS_HOST else "$DNS_HOST\nTap to enforce")
        // Nothing to fix: hide the card. It comes back as soon as any item turns off.
        protection.visibility = if (a11y && admin && perm && dns) View.GONE else View.VISIBLE

        val u = unlock()
        val open = u.phase == Phase.OPEN
        val t = (u.msLeft / 1000).let { "%02d:%02d".format(it / 60, it % 60) }
        val total = (WAIT_MS + OPEN_MS).toFloat()
        when (u.phase) {
            Phase.LOCKED -> {
                setChip("LOCKED", 0, PAPER, RULE)
                big.text = "Locked"; caption.text = ""
                sub.text = "Request unlock to untick apps, remove domains or open Settings."
                bar.marker = -1f
            }
            Phase.WAITING -> {
                setChip("COOLDOWN", 0, PAPER, RULE)
                big.text = t; caption.text = "until the window opens"
                sub.text = "Cooldown running. Lists and Settings stay locked until it reaches zero."
                bar.marker = (WAIT_MS - u.msLeft) / total
            }
            Phase.OPEN -> {
                setChip("OPEN", ACCENT, INK, ACCENT)
                big.text = t; caption.text = "left in the window"
                sub.text = "Lists and Settings are open. They lock again when this reaches zero."
                bar.marker = (WAIT_MS + OPEN_MS - u.msLeft) / total
            }
        }
        caption.visibility = if (caption.text.isEmpty()) View.GONE else View.VISIBLE
        val locked = u.phase == Phase.LOCKED
        unlockBtn.text = when (u.phase) { Phase.LOCKED -> "Request unlock"; Phase.WAITING -> "View cooldown"; Phase.OPEN -> "View window" }
        unlockBtn.setTextColor(if (locked) INK else DIM)
        unlockBtn.background = if (locked) box(ACCENT, ACCENT, 1.5f, 6f) else box(0, HATCH, 1.5f, 6f)

        if (open != lastOpen) {
            lastOpen = open
            removeBox.background = box(0, INK, 1.5f, 6f, dashed = !open)
            removeBox.alpha = if (open) 1f else 0.65f
            removeLock.visibility = if (open) View.GONE else View.VISIBLE
            adapter.notifyDataSetChanged()
        }
        val s = prefs().strings(KEY_APPS)
        blockedCount.text = "${apps.count { it.activityInfo.packageName in s }} blocked"
    }

    private fun setRow(i: Int, on: Boolean, detail: String) {
        val r = rows[i]
        r.led.background = box(if (on) INK else 0, INK, 2f)
        r.pill.text = if (on) "ON" else "OFF"
        r.pill.background = box(if (on) 0 else ACCENT, 0, 0f, 4f)
        r.detail.text = detail
        r.detail.visibility = if (detail.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun setChip(text: String, fill: Int, fg: Int, border: Int) {
        chip.text = text
        chip.setTextColor(fg)
        chip.background = box(fill, border, 1f, 4f)
    }

    private val GRANT_CMD get() = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"

    private fun rowTap(i: Int) {
        val isAdmin = getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(this, AdminReceiver::class.java))
        when (i) {
            0 -> openAccessibility()
            1 -> if (isAdmin) open(Settings.ACTION_SECURITY_SETTINGS) else addAdmin()
            2 -> {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", GRANT_CMD))
                toast("Command copied. Run it from your computer.")
                open(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            }
            else -> {
                toast(if (applyDns(this)) "DNS filter enforced" else "Grant WRITE_SECURE_SETTINGS via adb first")
                refresh()
            }
        }
    }

    private fun open(action: String) = try { startActivity(Intent(action)) } catch (e: ActivityNotFoundException) { toast("Can't open that screen on this phone") }

    private fun addAdmin() = startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, AdminReceiver::class.java)))

    /** Straight to Blocker's own accessibility page (Android 14+), else the accessibility list. */
    private fun openAccessibility() = try {
        if (Build.VERSION.SDK_INT < 34) throw ActivityNotFoundException()
        startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(this, BlockerService::class.java).flattenToString()))
    } catch (e: Exception) {
        open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }

    private fun canEdit() = (unlock().phase == Phase.OPEN).also { if (!it) toast("Locked. Request unlock first.") }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---- app list ----

    /** Blocked apps first, then the rest A-Z; filtered by the search box. */
    private fun rebuild() {
        val blocked = prefs().strings(KEY_APPS)
        val q = query.trim()
        shown = apps.filter { q.isEmpty() || labels[it.activityInfo.packageName].orEmpty().contains(q, ignoreCase = true) }
            .sortedByDescending { it.activityInfo.packageName in blocked }
        adapter.notifyDataSetChanged()
    }

    private class Holder(val icon: ImageView, val name: TextView, val lock: ImageView, val check: CheckBox)

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, p: ViewGroup): View {
            val row = v ?: LinearLayout(p.context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                val icon = ImageView(context)
                val name = tv("", 16f, inter4, INK).apply { ellipsize = android.text.TextUtils.TruncateAt.END; maxLines = 1 }
                val lock = ImageView(context).apply { setImageDrawable(LockDrawable(MUTED, dp(16))) }
                val check = CheckBox(context).apply {
                    isClickable = false; isFocusable = false
                    buttonTintList = ColorStateList(
                        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                        intArrayOf(Color.parseColor("#9917160F"), INK),
                    )
                }
                add(View(context).apply { setBackgroundColor(LINE) }, h = dp(1))
                add(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(60)
                    addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
                    addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(lock, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) })
                    addView(check, LinearLayout.LayoutParams(dp(30), dp(30)))
                })
                tag = Holder(icon, name, lock, check)
            }
            val a = shown[i]
            val hd = row.tag as Holder
            val on = a.activityInfo.packageName in prefs().strings(KEY_APPS)
            val locked = on && unlock().phase != Phase.OPEN
            hd.icon.setImageDrawable(a.loadIcon(packageManager))
            hd.name.text = labels[a.activityInfo.packageName]
            hd.check.isChecked = on
            hd.check.isEnabled = !locked
            hd.lock.visibility = if (locked) View.VISIBLE else View.GONE
            return row
        }
    }

    // ---- view helpers ----

    private fun dp(v: Float) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(v: Int) = dp(v.toFloat())

    private fun font(file: String, weight: Int): Typeface =
        Typeface.Builder(assets, "fonts/$file").setFontVariationSettings("'wght' $weight").build() ?: Typeface.DEFAULT

    private fun box(fill: Int, stroke: Int = 0, strokeDp: Float = 0f, radiusDp: Float = 0f, dashed: Boolean = false) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0f) {
                val w = maxOf(1, dp(strokeDp))
                if (dashed) setStroke(w, stroke, dp(4).toFloat(), dp(3).toFloat()) else setStroke(w, stroke)
            }
        }

    private fun tv(s: CharSequence, sp: Float, face: Typeface, color: Int, spacing: Float = 0f) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = face
        setTextColor(color)
        letterSpacing = spacing
        includeFontPadding = false
    }

    private fun field(hint: String) = EditText(this).apply {
        this.hint = hint
        setHintTextColor(MUTED)
        setTextColor(INK)
        typeface = mono4
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSingleLine()
        background = box(CARD, INK, 1.5f, 6f)
        setPadding(dp(14), 0, dp(14), 0)
        minHeight = dp(48)
    }

    private fun label(s: String, color: Int = MUTED) = tv(s.uppercase(), 12f, mono5, color, 0.1f)

    private fun btn(text: String, fg: Int, fill: Int, stroke: Int, strokeDp: Float, minDp: Int = 48, sp: Float = 14f, click: () -> Unit) =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            typeface = inter6
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(fg)
            stateListAnimator = null
            setPadding(dp(8), 0, dp(8), 0)
            background = box(fill, stroke, strokeDp, 6f)
            minHeight = dp(minDp)
            minimumHeight = dp(minDp)
            setOnClickListener { click() }
        }

    private fun LinearLayout.add(v: View, top: Int = 0, w: Int = -1, h: Int = -2): View {
        addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) })
        return v
    }
}

/** Left-to-right wrapping row; the framework has none. */
class FlowLayout(c: Context, private val gap: Int) : ViewGroup(c) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec)
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
        setMeasuredDimension(maxW, y + rowH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
    }
}

/** Hatched 10 min wait (2/3) + accent 5 min open (1/3), with a marker at [marker] (0..1, <0 hides it). */
class UnlockBar(c: Context, private val d: Float) : View(c) {
    var marker = -1f
        set(v) { if (v != field) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val top = 6 * d; val bot = 22 * d; val split = w * 2 / 3
        p.style = Paint.Style.FILL; p.color = ACCENT
        cv.drawRect(split, top, w, bot, p)
        cv.save(); cv.clipRect(0f, top, split, bot)
        p.style = Paint.Style.STROKE; p.color = HATCH; p.strokeWidth = 2 * d
        var x = -(bot - top)
        while (x < split) { cv.drawLine(x, bot, x + (bot - top), top, p); x += 9.9f * d }
        cv.restore()
        p.color = RULE; p.strokeWidth = d
        cv.drawRect(d / 2, top + d / 2, split, bot - d / 2, p)
        if (marker >= 0f) {
            p.style = Paint.Style.FILL; p.color = PAPER
            val mx = (marker.coerceAtMost(1f) * w).coerceIn(1.5f * d, w - 1.5f * d)
            cv.drawRect(mx - 1.5f * d, 0f, mx + 1.5f * d, 28 * d, p)
        }
    }
}

class LockDrawable(color: Int, private val size: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = color; strokeWidth = 1.8f }
    private val shackle = Path().apply { moveTo(5f, 7f); lineTo(5f, 5f); arcTo(RectF(5f, 2f, 11f, 8f), 180f, 180f); lineTo(11f, 7f) }
    override fun draw(c: Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 16f, bounds.height() / 16f)
        c.drawRoundRect(3f, 7f, 13f, 14f, 1.5f, 1.5f, p)
        c.drawPath(shackle, p)
        c.restore()
    }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

const val EXTRA_REASON = "reason"

/** Full-screen notice the service shows right after sending you Home. */
class BlockedActivity : Activity() {
    private lateinit var reason: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
        fun font(file: String, w: Int) =
            Typeface.Builder(assets, "fonts/$file").setFontVariationSettings("'wght' $w").build() ?: Typeface.DEFAULT
        window.statusBarColor = INK
        window.navigationBarColor = INK

        val title = TextView(this).apply {
            text = "Blocked"
            typeface = font("SpaceGrotesk.ttf", 700)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
            setTextColor(PAPER)
            letterSpacing = -0.02f
            includeFontPadding = false
        }
        reason = TextView(this).apply {
            typeface = font("Inter.ttf", 400)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(SUB)
            setLineSpacing(0f, 1.3f)
        }
        val home = Button(this).apply {
            text = "Back to home"
            isAllCaps = false
            typeface = font("Inter.ttf", 600)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(INK)
            stateListAnimator = null
            background = GradientDrawable().apply { setColor(ACCENT); cornerRadius = dp(6).toFloat() }
            minHeight = dp(52)
            setOnClickListener { goHome() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(INK)
            setPadding(dp(28), dp(28), dp(28), dp(28))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(title)
                addView(reason, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(home, LinearLayout.LayoutParams(-1, -2))
        })
        window.insetsController?.setSystemBarsAppearance(0,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        show(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        show(i)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goHome()

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun show(i: Intent) {
        reason.text = i.getStringExtra(EXTRA_REASON) ?: "This is on your block list."
    }
}
