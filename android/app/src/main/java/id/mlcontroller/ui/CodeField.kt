package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.EditText
import id.mlcontroller.R
import id.mlcontroller.link.ServerAddress
import kotlin.math.min

/**
 * Isian kode sesi, digambar sebagai empat lingkaran yang membesar seperti ekor komet sampai ke kepalanya.
 * Tetap EditText, supaya keyboard fisik, pembaca layar, dan pemulihan setelah layar berputar berjalan sendiri.
 * Cincin terputus menandai angka berikutnya; [isActivated] berarti kodenya salah.
 */
@SuppressLint("AppCompatCustomView") // aplikasi ini tidak memakai AppCompat
class CodeField(context: Context, attrs: AttributeSet?) : EditText(context, attrs) {
    private val tail = intArrayOf(R.color.danger, R.color.tail_middle, R.color.tail_inner, R.color.accent)
        .map(context::getColor)
    private val empty = context.getColor(R.color.card)
    private val edge = context.getColor(R.color.ring)
    private val edgeOff = context.getColor(R.color.raised_strong)
    private val edgeWrong = context.getColor(R.color.danger)
    private val accent = context.getColor(R.color.accent)
    private val core = context.getColor(R.color.text)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2 * resources.displayMetrics.density
    }
    private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.on_accent)
        typeface = Typeface.create(resources.getFont(R.font.outfit), 600, false)
        textAlign = Paint.Align.CENTER
    }

    /** Server sedang memblokir HP ini. Bukan [isEnabled], supaya fokusnya tidak pindah ke isian alamat. */
    var locked = false
        set(value) {
            field = value
            invalidate()
        }

    init {
        showSoftInputOnFocus = false
        isCursorVisible = false
        isLongClickable = false
    }

    /** Lingkarannya bukan teks biasa, jadi ketukan cukup memfokuskan; tidak ada kursor untuk dipindah. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            requestFocus()
            performClick()
        }
        return true
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        val last = length()
        if (start != last || end != last) setSelection(last)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, before: Int, after: Int) {
        super.onTextChanged(text, start, before, after)
        invalidate()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(focused, direction, previous)
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val unit = height / HEIGHT
        val gap = (min(width.toFloat(), WIDTH * unit) - DIAMETERS.sum() * unit) / (DIAMETERS.size - 1)
        val cy = height / 2f
        var left = scrollX.toFloat()
        for ((i, diameter) in DIAMETERS.withIndex()) {
            val radius = diameter * unit / 2
            drawSlot(canvas, i, left + radius, cy, radius, unit)
            left += 2 * radius + gap
        }
    }

    private fun drawSlot(canvas: Canvas, i: Int, cx: Float, cy: Float, radius: Float, unit: Float) {
        val typed = text.getOrNull(i)
        fill.color = if (typed != null) tail[i] else empty
        canvas.drawCircle(cx, cy, radius, fill)
        if (typed != null) {
            if (i == DIAMETERS.lastIndex) {
                fill.color = core
                canvas.drawCircle(cx, cy, radius - RIM * unit, fill)
            }
            digit.textSize = DIGIT * unit
            canvas.drawText(typed.toString(), cx, cy - (digit.ascent() + digit.descent()) / 2, digit)
            return
        }
        val r = radius - line.strokeWidth / 2
        if (!locked && isFocused && i == length()) {
            line.color = accent
            for (start in 0 until 360 step 90) {
                canvas.drawArc(cx - r, cy - r, cx + r, cy + r, start.toFloat(), RING_SWEEP, false, line)
            }
        } else {
            line.color = if (locked) edgeOff else if (isActivated) edgeWrong else edge
            canvas.drawCircle(cx, cy, r, line)
        }
    }

    private companion object {
        /** Ukuran rancangan; semuanya mengikuti tinggi isian ini. */
        const val HEIGHT = 72f
        const val WIDTH = 318f
        val DIAMETERS = floatArrayOf(50f, 57f, 64f, 72f).also { check(it.size == ServerAddress.CODE_LENGTH) }
        const val RIM = 10f
        const val DIGIT = 36f
        const val RING_SWEEP = 63f
    }
}
