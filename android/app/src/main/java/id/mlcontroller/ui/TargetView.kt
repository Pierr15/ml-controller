package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import id.mlcontroller.pad.PadControl
import kotlin.math.hypot

/**
 * Menandai satu titik di screenshot ML. Ketukan memindahkan bidik ke jari; geseran yang dimulai di
 * dekat bidik menggesernya tanpa melompat, dan kaca pembesar menampilkan titik yang tertutup jari.
 */
class TargetView(context: Context, attrs: AttributeSet?) : ScreenshotView(context, attrs) {
    var onMoved: (() -> Unit)? = null

    /** Titik yang ditandai, pecahan dari lebar dan tinggi screenshot. */
    var targetX = 0.5f
        private set
    var targetY = 0.5f
        private set

    /** Lingkaran di sekeliling titik, pecahan dari tinggi screenshot. Null kalau tidak dipakai. */
    var ring: Float? = null
        set(value) {
            field = value
            invalidate()
        }

    private var others: List<PadControl> = emptyList()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var dragged = false
    private var offsetX = 0f
    private var offsetY = 0f

    fun edit(x: Float, y: Float, ring: Float?, others: List<PadControl>) {
        targetX = x
        targetY = y
        this.others = others
        this.ring = ring
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (image == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0)
                downX = event.x
                downY = event.y
                dragged = false
                val dx = px(targetX) - event.x
                val dy = py(targetY) - event.y
                val near = hypot(dx, dy) <= 40 * density
                offsetX = if (near) dx else 0f
                offsetY = if (near) dy else 0f
                moveTo(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointer)
                if (i < 0) return true
                if (hypot(event.getX(i) - downX, event.getY(i) - downY) > slop) dragged = true
                moveTo(event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointer) lift()
            MotionEvent.ACTION_UP -> lift()
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun lift() {
        if (pointer == MotionEvent.INVALID_POINTER_ID) return
        if (!dragged) {
            // Ketukan, juga yang dekat dengan bidik, memindahkan bidik tepat ke titik yang diketuk.
            offsetX = 0f
            offsetY = 0f
            moveTo(downX, downY)
        }
        release()
    }

    private fun release() {
        pointer = MotionEvent.INVALID_POINTER_ID
        invalidate()
    }

    private fun moveTo(x: Float, y: Float) {
        targetX = ((x + offsetX - frame.left) / frame.width()).coerceIn(0f, 1f)
        targetY = ((y + offsetY - frame.top) / frame.height()).coerceIn(0f, 1f)
        onMoved?.invoke()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (image == null) return

        for (control in others) {
            val x = px(control.targetX)
            val y = py(control.targetY)
            canvas.drawCircle(x, y, 3 * density, dot)
            drawLabel(canvas, control.label, x, y)
        }

        val x = px(targetX)
        val y = py(targetY)
        ring?.let { outlined(canvas) { c -> c.drawCircle(x, y, it * frame.height(), line) } }
        crosshair(canvas, x, y)
        if (pointer != MotionEvent.INVALID_POINTER_ID) drawLens(canvas, targetX, targetY)
    }
}
