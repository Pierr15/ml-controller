package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import id.mlcontroller.R
import kotlin.math.abs

/**
 * Gagang tipis di tepi kiri, pengganti bilah kontrol yang disembunyikan. Diketuk atau ditarik ke kanan untuk
 * membuka bilahnya, digeser naik turun untuk memindahkannya. Bidang sentuhnya lebih lebar dari gambarnya.
 */
class SideHandle(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    /** Bilahnya diminta terbuka. */
    var onOpen: (() -> Unit)? = null

    /** Digeser sejauh ini sejak kabar sebelumnya, dalam piksel; [finished] saat jarinya diangkat. */
    var onDragged: ((dy: Float, finished: Boolean) -> Unit)? = null

    /** Delay sedang tinggi. Gagangnya memerah, karena angkanya tidak terlihat. */
    var slow = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val body = context.getColor(R.color.bar)
    private val bodyPressed = context.getColor(R.color.raised_strong)
    private val accent = context.getColor(R.color.accent)
    private val danger = context.getColor(R.color.danger)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private var downX = 0f
    private var lastY = 0f
    private var downY = 0f
    private var dragging = false

    /** Sentuhan ini sudah membuka bilah; sisanya diabaikan. */
    private var opened = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    // Posisinya dihitung dari layar, bukan dari view ini, karena view ini ikut bergeser bersama jari.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                lastY = downY
                dragging = false
                opened = false
                isPressed = true
            }
            MotionEvent.ACTION_MOVE -> move(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> {
                isPressed = false
                if (dragging) onDragged?.invoke(0f, true) else if (!opened) performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (dragging) onDragged?.invoke(0f, true)
            }
        }
        return true
    }

    private fun move(x: Float, y: Float) {
        if (opened) return
        val dx = x - downX
        val dy = y - downY
        if (!dragging && abs(dy) > slop && abs(dy) > abs(dx)) dragging = true
        if (dragging) {
            onDragged?.invoke(y - lastY, false)
            lastY = y
        } else if (dx > slop) {
            opened = true
            isPressed = false
            onOpen?.invoke()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        onOpen?.invoke()
        return true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val right = TAB_WIDTH_DP * density
        val radius = right * 0.8f
        val half = TAB_HEIGHT_DP * density / 2
        val top = height / 2f - half
        val bottom = height / 2f + half
        // Sisi kirinya digambar di luar layar, jadi yang terlihat hanya sudut kanannya.
        fill.color = if (isPressed) bodyPressed else body
        canvas.drawRoundRect(-right, top, right, bottom, radius, radius, fill)
        line.color = if (slow) danger else accent
        val inset = line.strokeWidth / 2
        canvas.drawRoundRect(-right, top + inset, right - inset, bottom - inset, radius, radius, line)
    }

    companion object {
        private const val TAB_WIDTH_DP = 10f

        /** Tinggi yang terlihat. */
        const val TAB_HEIGHT_DP = 44f
    }
}
