// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los medidores de nivel: una barra por canal, en dBFS de −60 a 0, que sube
 * al instante y baja despacio; una marca del pico, que se queda un momento;
 * y a la derecha, el pico más alto desde que se tocó el medidor, que se
 * vuelve «CLIP» en rojo si alguna muestra llegó al tope. El aviso se queda
 * hasta que se toca, para que no pase sin verse.
 */
package io.github.nivaca.pyrecord

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.util.Locale

object Palette {
    val GREEN = Color.rgb(76, 175, 80)
    val AMBER = Color.rgb(255, 193, 7)
    val RED = Color.rgb(244, 67, 54)
    // the red button and the dot of the icon
    val RECORD = Color.rgb(211, 47, 47)
}

class MeterView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    companion object {
        // Lo que baja la barra por segundo, y cuánto se queda la marca del pico
        private const val FALL_DB = 24f
        private const val HOLD_S = 1.5f
        private val TICKS = listOf(-60, -40, -30, -20, -12, -6, 0)
    }

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private var channels = 2
    private var shown = FloatArray(2) { Samples.FLOOR_DB }
    private var hold = FloatArray(2) { Samples.FLOOR_DB }
    private var holdAge = FloatArray(2)
    // (el pico más alto, sin el piso de −60: el recuadro lo dice aunque la barra no llegue)
    private var highest = FloatArray(2)
    private var clipped = BooleanArray(2)
    private var active = false
    var comma = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * scaled }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * scaled; isFakeBoldText = true }
    private val rect = RectF()

    init {
        isClickable = true
        text.color = themeTextColor()
        big.color = text.color
        contentDescription = context.getString(R.string.meters_help)
    }

    /** N channels, all at rest. */
    fun setChannels(n: Int) {
        if (n == channels) return
        channels = n
        shown = FloatArray(n) { Samples.FLOOR_DB }
        hold = FloatArray(n) { Samples.FLOOR_DB }
        holdAge = FloatArray(n)
        highest = FloatArray(n)
        clipped = BooleanArray(n)
        invalidate()
    }

    /** The levels LEVELS (0 to 1) and clips CLIPS of the last DT seconds; null when nothing is listening. */
    fun show(levels: FloatArray?, clips: BooleanArray?, dt: Float) {
        active = levels != null
        if (levels == null) {
            shown.fill(Samples.FLOOR_DB)
            hold.fill(Samples.FLOOR_DB)
            invalidate()
            return
        }
        for (c in 0 until minOf(channels, levels.size)) {
            val db = Samples.db(levels[c])
            shown[c] = maxOf(db, shown[c] - FALL_DB * dt)
            holdAge[c] += dt
            if (db >= hold[c] || holdAge[c] > HOLD_S) {
                hold[c] = db
                holdAge[c] = 0f
            }
            if (levels[c] > highest[c]) highest[c] = levels[c]
            if (clips != null && clips[c]) clipped[c] = true
        }
        invalidate()
    }

    /** Clears the clip warnings and the highest peaks. */
    fun reset() {
        highest.fill(0f)
        clipped.fill(false)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        reset()
        return super.performClick()
    }

    private fun x(db: Float, left: Float, right: Float) =
        left + (right - left) * ((db - Samples.FLOOR_DB) / -Samples.FLOOR_DB).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val label = 18 * density
        val box = 64 * density
        val gap = 8 * density
        val left = label
        val right = width - box - gap
        val scale = 18 * density
        // Las barras ocupan el alto que quede, cada una con su espacio
        val rowH = minOf(64 * density, (height - scale) / channels)
        val barH = rowH * 0.7f
        val top0 = (height - scale - rowH * channels) / 2
        for (c in 0 until channels) {
            val top = top0 + c * rowH + (rowH - barH) / 2
            // the channel's letter
            val name = if (channels == 1) "M" else if (c == 0) "L" else "R"
            canvas.drawText(name, 0f, top + barH / 2 + text.textSize / 3, text)
            // Los tres tramos de color, apagados, y encima lo que suena
            for ((from, to, color) in listOf(Triple(-60f, -12f, Palette.GREEN), Triple(-12f, -3f, Palette.AMBER),
                Triple(-3f, 0f, Palette.RED))) {
                paint.color = color
                paint.alpha = 45
                rect.set(x(from, left, right), top, x(to, left, right), top + barH)
                canvas.drawRect(rect, paint)
                val level = shown[c]
                if (active && level > from) {
                    paint.alpha = 255
                    rect.set(x(from, left, right), top, x(minOf(level, to), left, right), top + barH)
                    canvas.drawRect(rect, paint)
                }
            }
            // La marca del pico
            if (active && hold[c] > Samples.FLOOR_DB) {
                paint.color = text.color
                paint.alpha = 255
                val hx = x(hold[c], left, right)
                canvas.drawRect(hx - density, top, hx + density, top + barH, paint)
            }
            // A la derecha: CLIP en rojo, o el pico más alto
            rect.set(width - box, top, width.toFloat(), top + barH)
            if (clipped[c]) {
                paint.color = Palette.RED
                paint.alpha = 255
                canvas.drawRoundRect(rect, 4 * density, 4 * density, paint)
                big.color = Color.WHITE
                drawCentered(canvas, "CLIP", rect, big)
                big.color = text.color
            } else {
                paint.color = text.color
                paint.alpha = 60
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = density
                canvas.drawRoundRect(rect, 4 * density, 4 * density, paint)
                paint.style = Paint.Style.FILL
                val t = if (highest[c] <= 0f) "−∞" else
                    String.format(Locale.ROOT, "%.1f", 20 * Math.log10(highest[c].toDouble())).replace('-', '−')
                        .let { if (comma) it.replace('.', ',') else it }
                drawCentered(canvas, t, rect, big)
            }
        }
        // La escala, debajo
        val y = top0 + rowH * channels + scale * 0.8f
        text.textAlign = Paint.Align.CENTER
        for (t in TICKS) canvas.drawText(if (t == 0) "0" else "−${-t}", x(t.toFloat(), left, right), y, text)
        text.textAlign = Paint.Align.LEFT
    }

    private fun drawCentered(canvas: Canvas, s: String, r: RectF, p: Paint) {
        p.textAlign = Paint.Align.CENTER
        canvas.drawText(s, r.centerX(), r.centerY() + p.textSize / 3, p)
        p.textAlign = Paint.Align.LEFT
    }

    // El color del texto del tema (claro u oscuro)
    private fun themeTextColor(): Int {
        val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        val color = a.getColor(0, Color.GRAY)
        a.recycle()
        return color
    }
}
