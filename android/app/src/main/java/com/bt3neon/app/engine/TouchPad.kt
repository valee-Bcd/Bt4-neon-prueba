package com.bt3neon.app.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * BT3 Neon's on-screen controller, drawn and handled by this one view over the game's surface:
 *  - a floating stick on the left half (it appears where the thumb lands) that gives the analog stick and, past the middle of
 *    its travel, the four directions too (the game's menus read those);
 *  - the four face buttons in a diamond on the right, sliding from one to the next works;
 *  - L1/L2/R1/R2 as pills in the top corners, START and SELECT at the bottom centre, MENU (opens the engine's own menu) on top.
 * A touch that lands on nothing is a tap: it is handed to the engine (its menus press what is under it).
 */
class TouchPad(context: Context, private val opacity: Float, private val sizeScale: Float, private val onMenu: () -> Unit) : View(context) {

    private class Btn(val bit: Int, val kind: Kind, val color: Int, val text: String = "") {
        var cx = 0f
        var cy = 0f
        var hw = 0f // half width (the radius of a round one)
        var hh = 0f
        var down = false
        val round get() = kind != Kind.PILL
    }

    private enum class Kind { CROSS, CIRCLE, SQUARE, TRIANGLE, PILL }

    private val cross = Btn(Ps2.CROSS, Kind.CROSS, 0xFF4DA3FF.toInt())
    private val circle = Btn(Ps2.CIRCLE, Kind.CIRCLE, 0xFFFF4D8D.toInt())
    private val square = Btn(Ps2.SQUARE, Kind.SQUARE, 0xFFE066FF.toInt())
    private val triangle = Btn(Ps2.TRIANGLE, Kind.TRIANGLE, 0xFF3DFFB0.toInt())
    private val l1 = Btn(Ps2.L1, Kind.PILL, NEON, "L1")
    private val l2 = Btn(Ps2.L2, Kind.PILL, NEON, "L2")
    private val r1 = Btn(Ps2.R1, Kind.PILL, NEON, "R1")
    private val r2 = Btn(Ps2.R2, Kind.PILL, NEON, "R2")
    private val start = Btn(Ps2.START, Kind.PILL, NEON, "START")
    private val select = Btn(Ps2.SELECT, Kind.PILL, NEON, "SELECT")
    private val menu = Btn(0, Kind.PILL, 0xFFFFFFFF.toInt(), "MENU")
    private val all = listOf(cross, circle, square, triangle, l1, l2, r1, r2, start, select, menu)

    // the stick: where it rests, where the thumb put its centre, and the thumb
    private var restX = 0f
    private var restY = 0f
    private var stickR = 0f
    private var originX = 0f
    private var originY = 0f
    private var thumbX = 0f
    private var thumbY = 0f
    private var stickPointer = -1
    private var lx = 128
    private var ly = 128
    private var stickBits = 0

    private val owner = HashMap<Int, Any>()
    private val downAt = HashMap<Int, FloatArray>()
    private var sentBits = -1
    private var sentLx = -1
    private var sentLy = -1

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val u = min(w, h) / 18f * sizeScale
        val pad = 2f * u
        // face buttons
        val fx = w - 7.4f * u - pad / 2
        val fy = h - 7.2f * u
        val d = 3.5f * u
        place(cross, fx, fy + d, 2.3f * u)
        place(circle, fx + d, fy, 2.3f * u)
        place(square, fx - d, fy, 2.3f * u)
        place(triangle, fx, fy - d, 2.3f * u)
        // shoulders
        val sw = 4.4f * u
        val sh = 1.55f * u
        placePill(l2, 5.6f * u, 2.3f * u, sw, sh)
        placePill(l1, 5.6f * u, 5.6f * u, sw, sh)
        placePill(r2, w - 5.6f * u, 2.3f * u, sw, sh)
        placePill(r1, w - 5.6f * u, 5.6f * u, sw, sh)
        // system
        placePill(select, w / 2f - 4.2f * u, h - 2.1f * u, 3.4f * u, 1.3f * u)
        placePill(start, w / 2f + 4.2f * u, h - 2.1f * u, 3.4f * u, 1.3f * u)
        placePill(menu, w / 2f, 1.9f * u, 2.6f * u, 1.2f * u)
        // stick
        stickR = 4.6f * u
        restX = 7.6f * u + pad / 2
        restY = h - 7.4f * u
        if (stickPointer < 0) {
            originX = restX
            originY = restY
            thumbX = restX
            thumbY = restY
        }
        text.textSize = 1.5f * u
        line.strokeWidth = max(2f, 0.28f * u)
    }

    private fun place(b: Btn, x: Float, y: Float, r: Float) {
        b.cx = x; b.cy = y; b.hw = r; b.hh = r
    }

    private fun placePill(b: Btn, x: Float, y: Float, hw: Float, hh: Float) {
        b.cx = x; b.cy = y; b.hw = hw; b.hh = hh
    }

    private fun hit(x: Float, y: Float): Btn? {
        var best: Btn? = null
        var bestD = Float.MAX_VALUE
        for (b in all) {
            val inside = if (b.round) hypot(x - b.cx, y - b.cy) <= b.hw * 1.3f
            else abs(x - b.cx) <= b.hw * 1.15f && abs(y - b.cy) <= b.hh * 1.5f
            if (!inside) continue
            val dist = hypot(x - b.cx, y - b.cy)
            if (dist < bestD) { best = b; bestD = dist }
        }
        return best
    }

    // ---- touch --------------------------------------------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                up(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        refresh()
        return true
    }

    private fun down(id: Int, x: Float, y: Float) {
        downAt[id] = floatArrayOf(x, y)
        val b = hit(x, y)
        when {
            b != null -> {
                owner[id] = b
                if (b === menu) onMenu()
            }
            stickPointer < 0 && x < width * 0.45f && y > height * 0.25f -> {
                stickPointer = id
                owner[id] = STICK
                originX = x.coerceIn(stickR, width * 0.45f)
                originY = y.coerceIn(height * 0.3f, height - stickR * 0.6f)
                thumbX = originX
                thumbY = originY
                stickMove(x, y)
            }
            else -> owner[id] = OFF
        }
    }

    private fun move(id: Int, x: Float, y: Float) {
        when (val o = owner[id]) {
            STICK -> stickMove(x, y)
            is Btn -> { // sliding from one button to the next
                val b = hit(x, y)
                if (b !== o) owner[id] = b ?: OFF
            }
            OFF -> {
                val b = hit(x, y)
                if (b != null && b !== menu) owner[id] = b
            }
        }
    }

    private fun up(id: Int, x: Float, y: Float) {
        val o = owner.remove(id)
        val start = downAt.remove(id)
        if (o === STICK) {
            stickPointer = -1
            originX = restX; originY = restY; thumbX = restX; thumbY = restY
            lx = 128; ly = 128; stickBits = 0
        } else if (o === OFF && start != null && hypot(x - start[0], y - start[1]) < 28f * resources.displayMetrics.density) {
            TouchBridge.tap(x.roundToInt(), y.roundToInt())
        }
    }

    private fun cancelAll() {
        owner.clear()
        downAt.clear()
        stickPointer = -1
        originX = restX; originY = restY; thumbX = restX; thumbY = restY
        lx = 128; ly = 128; stickBits = 0
    }

    private fun stickMove(x: Float, y: Float) {
        var dx = x - originX
        var dy = y - originY
        val len = hypot(dx, dy)
        if (len > stickR) {
            dx *= stickR / len
            dy *= stickR / len
        }
        thumbX = originX + dx
        thumbY = originY + dy
        val nx = dx / stickR
        val ny = dy / stickR
        lx = (128 + nx * 127).roundToInt().coerceIn(0, 255)
        ly = (128 + ny * 127).roundToInt().coerceIn(0, 255)
        var bits = 0
        if (nx > 0.55f) bits = bits or Ps2.RIGHT
        if (nx < -0.55f) bits = bits or Ps2.LEFT
        if (ny > 0.55f) bits = bits or Ps2.DOWN
        if (ny < -0.55f) bits = bits or Ps2.UP
        stickBits = bits
    }

    /** What is pressed now, pushed to the engine when it changed, and the view redrawn. */
    private fun refresh() {
        for (b in all) b.down = false
        var bits = stickBits
        for (o in owner.values) {
            if (o is Btn) {
                o.down = true
                bits = bits or o.bit
            }
        }
        if (bits != sentBits || lx != sentLx || ly != sentLy) {
            sentBits = bits; sentLx = lx; sentLy = ly
            TouchBridge.setPad(bits, lx, ly, 128, 128)
        }
        invalidate()
    }

    // ---- drawing ------------------------------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        val a = (opacity * 255).roundToInt().coerceIn(20, 255)
        // stick: a ring where it rests (or where the thumb put it), and the thumb
        line.color = withAlpha(NEON, a / 2)
        fill.color = withAlpha(NEON, a / 10)
        c.drawCircle(originX, originY, stickR, fill)
        c.drawCircle(originX, originY, stickR, line)
        line.color = withAlpha(NEON, a)
        fill.color = withAlpha(NEON, if (stickPointer >= 0) a / 2 else a / 5)
        c.drawCircle(thumbX, thumbY, stickR * 0.42f, fill)
        c.drawCircle(thumbX, thumbY, stickR * 0.42f, line)

        for (b in all) {
            val base = if (b === menu) 0xFF9FB4C8.toInt() else b.color
            fill.color = withAlpha(base, if (b.down) a * 6 / 10 else a / 8)
            line.color = withAlpha(base, if (b.down) a else a * 8 / 10)
            if (b.round) {
                c.drawCircle(b.cx, b.cy, b.hw, fill)
                c.drawCircle(b.cx, b.cy, b.hw, line)
                glyph(c, b)
            } else {
                c.drawRoundRect(b.cx - b.hw, b.cy - b.hh, b.cx + b.hw, b.cy + b.hh, b.hh, b.hh, fill)
                c.drawRoundRect(b.cx - b.hw, b.cy - b.hh, b.cx + b.hw, b.cy + b.hh, b.hh, b.hh, line)
                text.color = withAlpha(base, if (b.down) a else a * 9 / 10)
                val size = text.textSize
                text.textSize = if (b.text.length > 3) size * 0.62f else size * 0.9f
                c.drawText(b.text, b.cx, b.cy + text.textSize * 0.35f, text)
                text.textSize = size
            }
        }
    }

    private fun glyph(c: Canvas, b: Btn) {
        val r = b.hw * 0.46f
        val keep = line.strokeWidth
        line.strokeWidth = keep * 1.15f
        when (b.kind) {
            Kind.CROSS -> {
                c.drawLine(b.cx - r, b.cy - r, b.cx + r, b.cy + r, line)
                c.drawLine(b.cx - r, b.cy + r, b.cx + r, b.cy - r, line)
            }
            Kind.CIRCLE -> c.drawCircle(b.cx, b.cy, r, line)
            Kind.SQUARE -> c.drawRect(b.cx - r, b.cy - r, b.cx + r, b.cy + r, line)
            Kind.TRIANGLE -> {
                path.reset()
                path.moveTo(b.cx, b.cy - r * 1.1f)
                path.lineTo(b.cx + r * 1.05f, b.cy + r * 0.8f)
                path.lineTo(b.cx - r * 1.05f, b.cy + r * 0.8f)
                path.close()
                c.drawPath(path, line)
            }
            Kind.PILL -> {}
        }
        line.strokeWidth = keep
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

    companion object {
        private const val NEON = 0xFF00D8FF.toInt()
        private val STICK = Any()
        private val OFF = Any()
    }
}
