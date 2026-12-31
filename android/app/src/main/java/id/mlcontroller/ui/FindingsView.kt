package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import id.mlcontroller.pad.IconMatch
import kotlin.math.hypot

/**
 * Hasil deteksi di atas screenshot ML. Lingkaran penuh akan dipakai, lingkaran putus-putus dilewati.
 * Ketukan menukar keduanya; geseran memindahkan titiknya dan sekaligus memakainya.
 */
class FindingsView(context: Context, attrs: AttributeSet?) : ScreenshotView(context, attrs) {
    /** [ring] adalah jarak geser joystick atau area batal, pecahan dari tinggi screenshot. */
    data class Point(val match: IconMatch, val label: String, val ring: Float?, val used: Boolean)

    var onChanged: (() -> Unit)? = null

    var points: List<Point> = emptyList()
        set(value) {
            field = value
            held = -1
            invalidate()
        }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val dashes = DashPathEffect(floatArrayOf(4 * density, 4 * density), 0f)

    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var held = -1
    private var dragged = false
    private var downX = 0f
    private var downY = 0f
    private var offsetX = 0f
    private var offsetY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> grab(event, 0)
            // Jempol yang memegang HP di luar titik tidak boleh menghalangi jari lainnya.
            MotionEvent.ACTION_POINTER_DOWN -> if (held < 0) grab(event, event.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointer)
                if (i >= 0 && held >= 0) drag(event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointer) lift()
            MotionEvent.ACTION_UP -> lift()
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun grab(event: MotionEvent, index: Int) {
        pointer = event.getPointerId(index)
        downX = event.getX(index)
        downY = event.getY(index)
        dragged = false
        held = points.indices.minByOrNull { distance(points[it], downX, downY) } ?: -1
        if (held < 0) return
        val point = points[held]
        if (distance(point, downX, downY) > TOUCH_DP * density) {
            held = -1
            return
        }
        offsetX = px(point.match.x) - downX
        offsetY = py(point.match.y) - downY
    }

    private fun distance(point: Point, x: Float, y: Float) = hypot(px(point.match.x) - x, py(point.match.y) - y)

    private fun drag(x: Float, y: Float) {
        if (!dragged && hypot(x - downX, y - downY) <= slop) return
        dragged = true
        change(held) {
            it.copy(
                match = it.match.copy(
                    x = ((x + offsetX - frame.left) / frame.width()).coerceIn(0f, 1f),
                    y = ((y + offsetY - frame.top) / frame.height()).coerceIn(0f, 1f),
                    sure = true,
                ),
                used = true,
            )
        }
    }

    private fun lift() {
        if (held >= 0 && !dragged) change(held) { it.copy(used = !it.used) }
        release()
    }

    private fun release() {
        pointer = MotionEvent.INVALID_POINTER_ID
        held = -1
        invalidate()
    }

    private fun change(index: Int, change: (Point) -> Point) {
        val keep = held
        points = points.mapIndexed { i, point -> if (i == index) change(point) else point }
        held = keep
        onChanged?.invoke()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (point in points) {
            val x = px(point.match.x)
            val y = py(point.match.y)
            line.pathEffect = if (point.used) null else dashes
            outlined(canvas, if (point.used) accent else ink) {
                it.drawCircle(x, y, MARK_DP * density, line)
                if (point.ring != null && point.used) it.drawCircle(x, y, point.ring * frame.height(), line)
            }
            line.pathEffect = null
            canvas.drawCircle(x, y, 2 * density, dot)
            drawLabel(canvas, if (point.match.sure) point.label else "${point.label}?", x + MARK_DP * density / 2, y - MARK_DP * density / 2)
        }
        val moving = points.getOrNull(held)
        if (moving != null && dragged) drawLens(canvas, moving.match.x, moving.match.y)
    }

    private companion object {
        const val MARK_DP = 9f
        const val TOUCH_DP = 28f
    }
}
