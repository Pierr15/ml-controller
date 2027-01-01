package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.core.util.valueIterator
import id.mlcontroller.R
import id.mlcontroller.typing.Key
import id.mlcontroller.typing.KeyCell
import id.mlcontroller.typing.KeyGrid
import id.mlcontroller.typing.Keyboard
import id.mlcontroller.typing.Shift
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keyboard buatan aplikasi ini, untuk HP yang lambat membuka keyboard bawaannya. Semua tuts digambar di satu view supaya
 * ringan di atas video. Huruf masuk begitu tutsnya disentuh, jadi dua jempol yang bertumpuk waktunya tidak hilang.
 */
class KeyboardView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    interface Listener {
        fun onText(text: String)

        /** [again] kalau tutsnya masih ditahan sejak hapus yang pertama. */
        fun onDelete(again: Boolean)
        fun onDone()
    }

    var listener: Listener? = null

    private val keyboard = Keyboard()
    private var grid: KeyGrid? = null

    /** Tuts di bawah setiap jari. */
    private val held = SparseArray<Key>()

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(resources.getFont(R.font.outfit), 500, false)
        textAlign = Paint.Align.CENTER
    }
    private val keyColor = context.getColor(R.color.raised)
    private val sideColor = context.getColor(R.color.card)
    private val pressedColor = context.getColor(R.color.raised_strong)
    private val accent = context.getColor(R.color.accent)
    private val accentPressed = context.getColor(R.color.accent_pressed)
    private val onAccent = context.getColor(R.color.on_accent)
    private val text = context.getColor(R.color.text)
    private val done = resources.getString(R.string.typing_done)
    private val deleteIcon = icon(R.drawable.ic_delete)
    private val shiftIcon = icon(R.drawable.ic_shift)
    private val lockIcon = icon(R.drawable.ic_shift_lock)

    private val repeat = object : Runnable {
        override fun run() {
            listener?.onDelete(again = true)
            postDelayed(this, REPEAT_MS)
        }
    }

    /** Mulai dari huruf kecil lagi, misalnya setelah keyboard dibuka. */
    fun reset() {
        keyboard.reset()
        refresh()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val wanted = dp(Keyboard.ROWS * ROW_DP + 2 * EDGE_DP)
        setMeasuredDimension(
            MeasureSpec.getSize(widthSpec),
            min(wanted, MeasureSpec.getSize(heightSpec) * MAX_SHARE).roundToInt(),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        release()
        blockBackGesture()
        refresh()
    }

    /** Tuts di tepi tidak boleh tertutup lekukan kamera. */
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val cutout = insets.displayCutout
        val left = cutout?.safeInsetLeft ?: 0
        val right = cutout?.safeInsetRight ?: 0
        if (left != paddingLeft || right != paddingRight) {
            setPadding(left, 0, right, 0)
            refresh()
        }
        return insets
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) release()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun refresh() {
        val edge = dp(EDGE_DP)
        grid = if (width == 0) null else KeyGrid(
            keyboard.page, paddingLeft + edge, edge, width - paddingRight - edge, height - edge,
        )
        invalidate()
    }

    // ---- sentuhan ----

    @SuppressLint("ClickableViewAccessibility") // setiap tuts punya arti sendiri, jadi tidak ada klik untuk seluruh view
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val pointer = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) release()
                val key = grid?.at(event.getX(index), event.getY(index)) ?: return true
                held.put(pointer, key)
                press(key, event.eventTime)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val key = held.get(pointer) ?: return true
                held.remove(pointer)
                if (key.action == Key.Action.DELETE) removeCallbacks(repeat)
                // Selesai tidak bisa ditarik kembali, jadi baru berlaku saat jarinya diangkat di atasnya.
                val inside = event.getY(index) in 0f..height.toFloat() && grid?.at(event.getX(index), event.getY(index)) === key
                if (key.action == Key.Action.DONE && inside) listener?.onDone()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun press(key: Key, atMs: Long) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        keyboard.press(key, atMs)?.let { listener?.onText(it) }
        if (key.action == Key.Action.DELETE) {
            listener?.onDelete(again = false)
            removeCallbacks(repeat)
            postDelayed(repeat, REPEAT_AFTER_MS)
        }
        refresh()
    }

    private fun release() {
        removeCallbacks(repeat)
        if (held.size() == 0) return
        held.clear()
        invalidate()
    }

    // ---- gambar ----

    override fun onDraw(canvas: Canvas) {
        for (cell in grid?.cells.orEmpty()) drawKey(canvas, cell)
    }

    private fun drawKey(canvas: Canvas, cell: KeyCell) {
        val key = cell.key
        val pressed = held.valueIterator().asSequence().any { it === key }
        fill.color = when {
            key.action == Key.Action.DONE -> if (pressed) accentPressed else accent
            pressed -> pressedColor
            key.action == Key.Action.TYPE -> keyColor
            else -> sideColor
        }
        val gap = dp(GAP_DP) / 2
        val radius = dp(RADIUS_DP)
        canvas.drawRoundRect(
            cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap, radius, radius, fill,
        )

        val cx = (cell.left + cell.right) / 2
        val cy = (cell.top + cell.bottom) / 2
        when (key.action) {
            Key.Action.DELETE -> drawIcon(canvas, deleteIcon, cx, cy, text)
            Key.Action.SHIFT -> drawIcon(
                canvas, if (keyboard.shift == Shift.LOCKED) lockIcon else shiftIcon, cx, cy,
                if (keyboard.shift == Shift.OFF) text else accent,
            )
            Key.Action.DONE -> drawLabel(canvas, done, cx, cy, SMALL_DP, onAccent)
            Key.Action.TYPE -> drawLabel(canvas, keyboard.labelOf(key), cx, cy, LETTER_DP, text)
            else -> drawLabel(canvas, key.label, cx, cy, SMALL_DP, text)
        }
    }

    private fun drawLabel(canvas: Canvas, label: String, cx: Float, cy: Float, sizeDp: Float, color: Int) {
        ink.textSize = dp(sizeDp)
        ink.color = color
        // Garis dasarnya sama untuk semua huruf, jadi "g" dan "a" tidak naik turun.
        canvas.drawText(label, cx, cy + ink.textSize * BASELINE, ink)
    }

    private fun drawIcon(canvas: Canvas, icon: Drawable, cx: Float, cy: Float, color: Int) {
        icon.setTint(color)
        icon.setBounds(
            (cx - icon.intrinsicWidth / 2f).roundToInt(), (cy - icon.intrinsicHeight / 2f).roundToInt(),
            (cx + icon.intrinsicWidth / 2f).roundToInt(), (cy + icon.intrinsicHeight / 2f).roundToInt(),
        )
        icon.draw(canvas)
    }

    private fun icon(id: Int) = checkNotNull(context.getDrawable(id)).mutate()

    private fun dp(value: Float) = value * density

    private companion object {
        const val ROW_DP = 48f
        const val EDGE_DP = 4f
        const val GAP_DP = 6f
        const val RADIUS_DP = 12f
        const val LETTER_DP = 20f
        const val SMALL_DP = 14f
        const val BASELINE = 0.34f

        /** Bagian layar paling banyak yang ditutupi, supaya gambar ML di atasnya tetap terlihat. */
        const val MAX_SHARE = 0.5f
        const val REPEAT_AFTER_MS = 400L
        const val REPEAT_MS = 50L
    }
}
