package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import id.mlcontroller.link.Wire
import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.ControlKind
import id.mlcontroller.pad.HudMapping
import id.mlcontroller.pad.LayoutEditor
import id.mlcontroller.pad.PadControl
import id.mlcontroller.pad.PadLayout
import id.mlcontroller.pad.ScreenFrame
import id.mlcontroller.pad.TouchRouter
import id.mlcontroller.pad.fingerFor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Area sentuh satu layar penuh. Tanpa [editor] untuk bermain, dengan [editor] untuk menata tombol. Saat bermain,
 * tombol yang sedang ditekan digambar di [grips]; di sini hanya yang diam.
 * Saat bermain, sentuhan di luar tombol diteruskan ke titik yang sama di layar ML: di dalam [screenFrame]
 * kalau videonya sedang menjadi latar, selain itu mengikuti [HudMapping].
 */
class PadView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    interface Listener {
        /** Sentuhan siap kirim, satu pesan untuk satu MotionEvent. */
        fun onTouches(frame: ByteArray)

        /** Tombol diketuk, atau tempat kosong diketuk sehingga tidak ada yang terpilih. */
        fun onControlSelected()

        /** Tombol sedang digeser atau diubah ukurannya; [finished] saat jarinya diangkat. */
        fun onControlDragged(finished: Boolean)
    }

    var listener: Listener? = null
    var onSized: ((width: Int, height: Int) -> Unit)? = null

    var grips: GripView? = null

    /** True selama HP kewalahan menampilkan gambar ML. Gerakan tombolnya lalu digambar lebih jarang. */
    var yields: () -> Boolean = { false }

    var editor: LayoutEditor? = null
        set(value) {
            releaseTouches()
            field = value
            drag = null
            redrawAll()
        }

    /** Tombol disembunyikan dan [screenFrame] menjadi layar ML seutuhnya. */
    var wholeScreen = false
        set(value) {
            releaseTouches()
            field = value
            layout?.let(::configure)
            redrawAll()
        }

    val screenFrame get() = ScreenFrame(width.toFloat(), height.toFloat(), screenAspect, painter.dp(SIDE_ROOM_DP))

    private val painter = PadPainter(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val frame = Wire.TouchFrame()
    private val router = TouchRouter(frame::add)
    private val margins = TouchRouter.Margins(hit = painter.dp(HIT_MARGIN_DP), edge = painter.dp(EDGE_DP))
    private var layout: PadLayout? = null
    private var screenAspect = 16f / 9f

    init {
        isFocusable = false
    }

    fun show(layout: PadLayout, screenAspect: Float) {
        releaseTouches()
        this.layout = layout
        this.screenAspect = screenAspect
        configure(layout)
        redrawAll()
    }

    private fun redrawAll() {
        invalidate()
        grips?.follow(this)
    }

    /** Lepas semua jari di MuMu. Jari yang masih menempel tidak berlaku sampai ditekan ulang. */
    fun releaseTouches() {
        router.releaseAll()
        flush()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Geseran dikirim begitu dibaca, tidak menunggu frame layar berikutnya. Android 9 dan 10 harus diminta di
        // setiap sentuhan; lihat onPlayTouch().
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
    }

    override fun onDetachedFromWindow() {
        releaseTouches()
        removeCallbacks(redraw)
        redrawQueued = false
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        releaseTouches()
        blockBackGesture()
        layout?.let(::configure)
        onSized?.invoke(w, h)
    }

    private fun configure(layout: PadLayout) {
        if (width == 0 || height == 0) return
        val controls = if (wholeScreen) emptyList() else layout.controls
        val framed = wholeScreen || layout.background.kind == BackgroundKind.LIVE
        val screen = if (framed) screenFrame else HudMapping(width.toFloat(), height.toFloat(), screenAspect)
        router.configure(controls, width, height, screenAspect, screen, margins)
    }

    @SuppressLint("ClickableViewAccessibility") // tidak ada klik; semua sentuhan diteruskan apa adanya
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val editor = editor
        if (editor == null) onPlayTouch(event) else onEditTouch(event, editor)
        return true
    }

    // ---- bermain ----

    private fun onPlayTouch(event: MotionEvent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && event.actionMasked == MotionEvent.ACTION_DOWN) {
            requestUnbufferedDispatch(event)
        }
        val index = event.actionIndex
        val pointer = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) router.releaseAll()
                val taken = router.down(pointer, event.getX(index), event.getY(index))
                logPress(SystemClock.uptimeMillis() - event.eventTime, taken)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                router.move(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                router.move(pointer, event.getX(index), event.getY(index))
                router.up(pointer)
            }
            MotionEvent.ACTION_CANCEL -> router.releaseAll()
        }
        flush(moving = event.actionMasked == MotionEvent.ACTION_MOVE)
    }

    /** Untuk memeriksa tombol yang terasa telat: adb logcat -s MlcTouch. */
    private fun logPress(heldMs: Long, taken: Boolean) {
        if (heldMs > SLOW_PRESS_MS) Log.w(TAG, "tekanan tertahan $heldMs ms di HP")
        if (!taken) Log.i(TAG, "tekanan diabaikan")
    }

    /**
     * Sentuhan dikirim saat itu juga, lalu gambarnya menyusul di giliran layar berikutnya. Selama jari hanya bergeser,
     * tombol lain tidak berubah dan tidak digambar ulang.
     */
    private fun flush(moving: Boolean = false) {
        if (!frame.isEmpty) listener?.onTouches(frame.take())
        when {
            !moving -> redrawAll()
            !yields() -> grips?.follow(this)
            else -> {
                // Yang digambar nanti adalah letak jari saat itu, jadi luasnya harus ikut sampai gilirannya tiba.
                if (grips?.waiting == true) grips?.follow(this)
                if (!redrawQueued) {
                    redrawQueued = true
                    postDelayed(redraw, YIELDING_REDRAW_MS)
                }
            }
        }
    }

    private var redrawQueued = false
    private val redraw = Runnable {
        redrawQueued = false
        grips?.follow(this)
    }

    // ---- menata ----

    /**
     * Geseran di mode edit. [origin] adalah tombol sebelum digeser, dan selisih ke jari disimpan
     * supaya tombol tidak melompat ke bawah jari.
     */
    private class Drag(
        val resizing: Boolean,
        val origin: PadControl,
        val downX: Float,
        val downY: Float,
        val offsetX: Float,
        val offsetY: Float,
    ) {
        var started = false
    }

    private var drag: Drag? = null

    /** Jari yang sedang menata; jari lain, misalnya jempol yang memegang HP, tidak ikut campur. */
    private var editPointer = MotionEvent.INVALID_POINTER_ID

    private fun onEditTouch(event: MotionEvent, editor: LayoutEditor) {
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startDrag(event.getPointerId(0), event.x, event.y, editor)
            MotionEvent.ACTION_POINTER_DOWN ->
                if (drag == null) startDrag(event.getPointerId(index), event.getX(index), event.getY(index), editor)
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(editPointer)
                if (i >= 0) moveDrag(event.getX(i), event.getY(i), editor)
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(index) == editPointer) finishDrag()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finishDrag()
        }
    }

    private fun startDrag(pointer: Int, x: Float, y: Float, editor: LayoutEditor) {
        editPointer = pointer
        configure(editor.layout)
        val hit = router.hit(x, y)
        val selected = editor.selected
        if (selected != null && grabsHandle(selected, hit, x, y)) {
            val grabbed = hypot(x - centerX(selected), y - centerY(selected))
            drag = Drag(resizing = true, selected, x, y, offsetX = radiusOf(selected) - grabbed, offsetY = 0f)
            return
        }
        editor.select(hit?.id)
        drag = hit?.let { Drag(resizing = false, it, x, y, centerX(it) - x, centerY(it) - y) }
        invalidate()
    }

    /**
     * Pegangan ukuran menempel di tepi lingkaran. Daerah sentuhnya tidak boleh menelan bagian tengah
     * tombol kecil, dan harus mengalah kalau jari jatuh di tombol tetangga.
     */
    private fun grabsHandle(selected: PadControl, hit: PadControl?, x: Float, y: Float): Boolean {
        val (handleX, handleY) = handleOf(selected)
        val reach = if (hit == null || hit.id == selected.id) HANDLE_TOUCH_DP else HANDLE_OVER_NEIGHBOUR_DP
        return hypot(x - handleX, y - handleY) <= painter.dp(reach) &&
            hypot(x - centerX(selected), y - centerY(selected)) > radiusOf(selected) * 0.6f
    }

    private fun finishDrag() {
        if (editPointer == MotionEvent.INVALID_POINTER_ID) return
        editPointer = MotionEvent.INVALID_POINTER_ID
        val dragged = drag?.started == true
        drag = null
        if (dragged) listener?.onControlDragged(finished = true) else listener?.onControlSelected()
    }

    private fun moveDrag(x: Float, y: Float, editor: LayoutEditor) {
        val drag = drag ?: return
        if (!drag.started) {
            if (hypot(x - drag.downX, y - drag.downY) < slop) return
            drag.started = true
            listener?.onControlDragged(finished = false)
        }
        val origin = drag.origin
        editor.updateSelected {
            if (drag.resizing) {
                val wanted = (hypot(x - centerX(origin), y - centerY(origin)) + drag.offsetX) / height
                keepInside(origin.copy(radius = wanted.coerceIn(PadControl.RADIUS_RANGE)))
            } else {
                keepInside(origin.copy(x = (x + drag.offsetX) / width, y = (y + drag.offsetY) / height))
            }
        }
        invalidate()
    }

    /**
     * Jaga supaya seluruh lingkaran tombol tetap di dalam layar, dan tidak bersembunyi di balik bilah
     * di tengah atas: di sana tombolnya tidak bisa dipilih lagi, dan saat bermain jari bisa menekan
     * ikon atur atau putuskan.
     */
    fun keepInside(control: PadControl): PadControl {
        val roomX = (control.radius * height / width).coerceAtMost(0.5f)
        val roomY = control.radius.coerceAtMost(0.5f)
        val x = control.x.coerceIn(roomX, 1f - roomX)

        val barHalfWidth = if (width >= painter.dp(WIDE_SCREEN_DP)) WIDE_BAR_HALF_WIDTH_DP else BAR_HALF_WIDTH_DP
        val behindBar = abs(x - 0.5f) * width < painter.dp(barHalfWidth) + radiusOf(control)
        val belowBar = painter.dp(TOP_BAR_HEIGHT_DP + VISIBLE_BELOW_BAR_DP) / height - control.radius
        val top = if (behindBar) max(roomY, belowBar) else roomY
        return control.copy(x = x, y = control.y.coerceIn(min(top, 1f - roomY), 1f - roomY))
    }

    /** Titik di HP tempat [control] mencapai area batal ML, kalau ditekan tepat di tengahnya. */
    fun cancelPoint(control: PadControl, layout: PadLayout): Pair<Float, Float> = fingerFor(
        control, centerX(control), centerY(control), layout.cancel.x, layout.cancel.y, height.toFloat(), screenAspect,
    )

    fun canReachCancel(control: PadControl, layout: PadLayout): Boolean {
        val (x, y) = cancelPoint(control, layout)
        return x in 0f..width.toFloat() && y in 0f..height.toFloat()
    }

    /** Pegangan ukuran diletakkan di sisi yang menghadap tengah layar, jadi tidak pernah keluar tepi. */
    private fun handleOf(control: PadControl): Pair<Float, Float> {
        val reach = radiusOf(control) * DIAGONAL
        val sideX = if (control.x < 0.5f) 1 else -1
        val sideY = if (control.y < 0.5f) 1 else -1
        return Pair(centerX(control) + reach * sideX, centerY(control) + reach * sideY)
    }

    // ---- gambar ----

    override fun onDraw(canvas: Canvas) {
        val editor = editor
        if (editor != null) {
            drawEditor(canvas, editor)
            return
        }
        if (wholeScreen) return
        for (control in layout?.controls.orEmpty()) if (router.gripOf(control) == null) drawIdle(canvas, control)
    }

    private fun drawIdle(canvas: Canvas, control: PadControl) =
        painter.draw(canvas, control, centerX(control), centerY(control), radiusOf(control), push = null)

    /** Isi [grips], dalam koordinat view ini. */
    internal fun drawGrips(canvas: Canvas) {
        val layout = layout ?: return
        for (grip in router.active) if (grip is TouchRouter.ButtonGrip) {
            val (x, y) = placeOf(grip)
            painter.draw(canvas, grip.control, x, y, radiusOf(grip.control), pushOf(grip))
        }
        for (grip in router.active) {
            when (grip) {
                is TouchRouter.ScreenGrip -> painter.drawTouch(canvas, grip.x, grip.y)
                is TouchRouter.ButtonGrip -> if (showsCancel(grip)) drawCancelOf(canvas, grip, layout)
            }
        }
    }

    /** Kotak terkecil yang memuat semua yang digambar [drawGrips]; kosong kalau tidak ada jari. */
    internal fun gripArea(into: Rect) {
        into.setEmpty()
        val layout = layout ?: return
        for (grip in router.active) {
            when (grip) {
                is TouchRouter.ScreenGrip -> into.add(grip.x, grip.y, painter.touchReach)
                is TouchRouter.ButtonGrip -> {
                    val (x, y) = placeOf(grip)
                    into.add(x, y, painter.pressedReach(grip.control, radiusOf(grip.control)))
                    if (showsCancel(grip)) {
                        val (cancelX, cancelY) = router.fingerFor(grip, layout.cancel.x, layout.cancel.y)
                        into.add(cancelX, cancelY, cancelRadius(grip, layout))
                    }
                }
            }
        }
        if (!into.intersect(0, 0, width, height)) into.setEmpty()
    }

    private fun Rect.add(x: Float, y: Float, reach: Float) = union(
        floor(x - reach).toInt(), floor(y - reach).toInt(), ceil(x + reach).toInt(), ceil(y + reach).toInt(),
    )

    /** Joystick pindah ke tempat jari mendarat, sama seperti joystick bawaan ML. */
    private fun placeOf(grip: TouchRouter.ButtonGrip): Pair<Float, Float> {
        val control = grip.control
        return if (control.kind == ControlKind.JOYSTICK) Pair(grip.startX, grip.startY) else Pair(centerX(control), centerY(control))
    }

    private fun drawEditor(canvas: Canvas, editor: LayoutEditor) {
        val layout = editor.layout
        for (control in layout.controls) drawIdle(canvas, control)

        val selected = editor.selected
        if (selected != null) {
            if (selected.kind == ControlKind.DRAG) {
                val (x, y) = cancelPoint(selected, layout)
                painter.drawCancel(canvas, x, y, layout.cancel.radius * height / selected.sensitivity, armed = false)
            }
            val (hx, hy) = handleOf(selected)
            painter.drawSelection(canvas, centerX(selected), centerY(selected), radiusOf(selected), hx, hy)
        }
    }

    /** Baru muncul setelah jari benar-benar bergeser, supaya tidak berkedip pada tap biasa. */
    private fun showsCancel(grip: TouchRouter.ButtonGrip) =
        grip.control.kind == ControlKind.DRAG && distanceOf(grip) >= painter.dp(CANCEL_AFTER_DP)

    private fun cancelRadius(grip: TouchRouter.ButtonGrip, layout: PadLayout) =
        layout.cancel.radius * height / grip.control.sensitivity

    private fun drawCancelOf(canvas: Canvas, grip: TouchRouter.ButtonGrip, layout: PadLayout) {
        val (x, y) = router.fingerFor(grip, layout.cancel.x, layout.cancel.y)
        val radius = cancelRadius(grip, layout)
        painter.drawCancel(canvas, x, y, radius, armed = hypot(grip.x - x, grip.y - y) <= radius)
    }

    private fun pushOf(grip: TouchRouter.ButtonGrip): PadPainter.Push = when (grip.control.kind) {
        ControlKind.JOYSTICK -> router.deflection(grip).let { (x, y) -> PadPainter.Push(x, y) }
        ControlKind.DRAG -> {
            val reach = max(distanceOf(grip), painter.dp(FULL_PUSH_DP))
            PadPainter.Push((grip.x - grip.startX) / reach, (grip.y - grip.startY) / reach)
        }
        ControlKind.TAP -> PadPainter.Push(0f, 0f)
    }

    private fun distanceOf(grip: TouchRouter.Grip) = hypot(grip.x - grip.startX, grip.y - grip.startY)

    private fun centerX(control: PadControl) = control.x * width
    private fun centerY(control: PadControl) = control.y * height
    private fun radiusOf(control: PadControl) = control.radius * height

    companion object {
        /** Mulai lebar ini, bilah atas di mode edit cukup ruang untuk ikon di sebelah tulisannya. */
        const val WIDE_SCREEN_DP = 720f

        private const val TAG = "MlcTouch"
        private const val SLOW_PRESS_MS = 30
        private const val YIELDING_REDRAW_MS = 33L
        private const val HIT_MARGIN_DP = 12f
        private const val EDGE_DP = 28f
        private const val SIDE_ROOM_DP = 60f
        private const val HANDLE_TOUCH_DP = 24f
        private const val HANDLE_OVER_NEIGHBOUR_DP = 12f
        private const val BAR_HALF_WIDTH_DP = 240f
        private const val WIDE_BAR_HALF_WIDTH_DP = 296f
        private const val TOP_BAR_HEIGHT_DP = 56f
        private const val VISIBLE_BELOW_BAR_DP = 24f
        private const val CANCEL_AFTER_DP = 16f
        private const val FULL_PUSH_DP = 40f
        private const val DIAGONAL = 0.7071f
    }
}
