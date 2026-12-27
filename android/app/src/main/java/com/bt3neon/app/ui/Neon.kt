package com.bt3neon.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.min

/** BT3 Neon's look: deep blue-black, one bright neon blue, soft panels. */
object Neon {
    val BG = 0xFF0A0614.toInt()
    val PANEL = 0xFF150C2B.toInt()
    val PANEL_EDGE = 0xFF2D1B5E.toInt()
    val BLUE = 0xFFB86BFF.toInt()      // (the accent; the name is from the first, blue version)
    val BLUE_DIM = 0xFF5E2CA5.toInt()
    val TEXT = 0xFFF2E9FF.toInt()
    val MUTED = 0xFF9A8CBD.toInt()
    val WARN = 0xFFBB6DFF.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.text(value: String, sp: Float = 15f, color: Int = Neon.TEXT, bold: Boolean = false): TextView = TextView(this).apply {
    text = value
    textSize = sp
    setTextColor(color)
    if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
}

fun Context.vertical(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.rounded(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
}

/** A panel with a title, for a group of settings. */
fun Context.card(title: String, vararg rows: View): LinearLayout = vertical().apply {
    background = rounded(Neon.PANEL, 16, Neon.PANEL_EDGE, 1)
    setPadding(dp(16), dp(14), dp(16), dp(10))
    addView(text(title.uppercase(), 12f, Neon.BLUE, true).apply { letterSpacing = 0.12f })
    for (r in rows) addView(r)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
}

/** A row with a title (and a line under it) and an on/off switch. */
fun Context.switchRow(title: String, info: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, dp(6))
    }
    val labels = vertical().apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
    labels.addView(text(title, 15f))
    if (info.isNotEmpty()) labels.addView(text(info, 12f, Neon.MUTED))
    val sw = Switch(this).apply {
        isChecked = checked
        thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Neon.BLUE, Neon.MUTED))
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Neon.BLUE_DIM, 0xFF3A2A66.toInt()))
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }
    row.addView(labels)
    row.addView(sw)
    return row
}

/** A row of choices, one selected: tapping one calls [onSelect] with its index. */
fun Context.segmented(title: String, info: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
    val box = vertical().apply { setPadding(0, dp(10), 0, dp(6)) }
    box.addView(text(title, 15f))
    if (info.isNotEmpty()) box.addView(text(info, 12f, Neon.MUTED))
    val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
    val chips = ArrayList<TextView>()
    fun paint(sel: Int) {
        chips.forEachIndexed { i, chip ->
            val on = i == sel
            chip.background = rounded(if (on) Neon.BLUE_DIM else 0xFF1E1240.toInt(), 10, if (on) Neon.BLUE else Neon.PANEL_EDGE, 1)
            chip.setTextColor(if (on) Color.WHITE else Neon.MUTED)
        }
    }
    options.forEachIndexed { i, label ->
        val chip = text(label, 13f, Neon.MUTED, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) }
            setOnClickListener { paint(i); onSelect(i) }
        }
        chips += chip
        strip.addView(chip)
    }
    paint(selected)
    box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
    return box
}

/** A slider from [min] to [max] with its value shown as "<value><unit>". */
fun Context.sliderRow(title: String, min: Int, max: Int, value: Int, unit: String, onChange: (Int) -> Unit): View {
    val box = vertical().apply { setPadding(0, dp(10), 0, dp(6)) }
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val name = text(title, 15f).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
    val shown = text("$value$unit", 14f, Neon.BLUE, true)
    head.addView(name)
    head.addView(shown)
    val bar = SeekBar(this).apply {
        this.max = max - min
        progress = value - min
        progressTintList = ColorStateList.valueOf(Neon.BLUE)
        thumbTintList = ColorStateList.valueOf(Neon.BLUE)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                shown.text = "${p + min}$unit"
                if (fromUser) onChange(p + min)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
    }
    box.addView(head)
    box.addView(bar)
    return box
}

/** A plain outlined button. */
fun Context.pill(label: String, onClick: () -> Unit): TextView = text(label, 14f, Neon.BLUE, true).apply {
    gravity = Gravity.CENTER
    background = rounded(0xFF1A0F36.toInt(), 12, Neon.BLUE_DIM, 1)
    setPadding(dp(16), dp(11), dp(16), dp(11))
    setOnClickListener { onClick() }
}

/**
 * The big glowing button of the home screen (JUGAR, IMPORTAR ISO): a bright neon-blue outline that breathes, text with the same
 * glow. Drawn by hand, on a software layer so the glow (a blurred shadow) works on every phone.
 */
class NeonButton(context: Context, label: String) : View(context) {
    var label: String = label
        set(v) { field = v; invalidate() }

    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.18f
    }
    private val rect = RectF()
    private var phase = 0f
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1500
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulse.start()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, resolveSize(context.dp(110), heightSpec))
    }

    override fun onDraw(c: Canvas) {
        val inset = context.dp(26).toFloat()
        rect.set(inset, inset, width - inset, height - inset)
        val radius = rect.height() / 2f
        val glow = context.dp(8) + context.dp(10) * phase
        val press = if (isPressed) 0.85f else 1f
        body.color = Color.argb((50 + 40 * phase).toInt(), 184, 107, 255)
        edge.strokeWidth = context.dp(3).toFloat()
        edge.color = Neon.BLUE
        edge.setShadowLayer(glow, 0f, 0f, Neon.BLUE)
        c.save()
        c.scale(press, press, width / 2f, height / 2f)
        c.drawRoundRect(rect, radius, radius, body)
        c.drawRoundRect(rect, radius, radius, edge)
        ink.textSize = min(rect.height() * 0.38f, rect.width() / (label.length * 0.95f))
        ink.color = Color.WHITE
        ink.setShadowLayer(glow, 0f, 0f, Neon.BLUE)
        c.drawText(label, width / 2f, height / 2f + ink.textSize * 0.35f, ink)
        c.restore()
    }
}
