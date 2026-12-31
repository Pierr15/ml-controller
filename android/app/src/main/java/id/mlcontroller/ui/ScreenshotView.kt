package id.mlcontroller.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import id.mlcontroller.R
import kotlin.math.min

/** Screenshot ML utuh dengan titik-titik di atasnya. Letak titik ditulis sebagai pecahan lebar dan tinggi gambar. */
abstract class ScreenshotView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var image: Bitmap? = null
        set(value) {
            field = value
            placeImage()
            invalidate()
        }

    protected val density = resources.displayMetrics.density
    protected val accent = context.getColor(R.color.accent)
    protected val ink = context.getColor(R.color.pad_ink)
    protected val frame = RectF()
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    protected val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = 11 * density
        typeface = resources.getFont(R.font.plex_condensed_medium)
        setShadowLayer(3 * density, 0f, 0f, Color.BLACK)
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val lens = Path()
    private val lensSource = Rect()
    private val lensTarget = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = placeImage()

    private fun placeImage() {
        val image = image ?: return
        val scale = min(width.toFloat() / image.width, height.toFloat() / image.height)
        val w = image.width * scale
        val h = image.height * scale
        frame.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    protected fun px(fraction: Float) = frame.left + fraction * frame.width()
    protected fun py(fraction: Float) = frame.top + fraction * frame.height()

    override fun onDraw(canvas: Canvas) {
        image?.let { canvas.drawBitmap(it, null, frame, bitmapPaint) }
    }

    /** Label di kanan atas titik, atau di kirinya kalau tidak muat. */
    protected fun drawLabel(canvas: Canvas, label: String, x: Float, y: Float) {
        val gap = 6 * density
        val width = text.measureText(label)
        val left = if (x + gap + width > frame.right) x - gap - width else x + gap
        canvas.drawText(label, left, y - 5 * density, text)
    }

    protected fun crosshair(canvas: Canvas, x: Float, y: Float) = outlined(canvas) {
        val inner = 4 * density
        val outer = 16 * density
        it.drawLine(x - outer, y, x - inner, y, line)
        it.drawLine(x + inner, y, x + outer, y, line)
        it.drawLine(x, y - outer, x, y - inner, line)
        it.drawLine(x, y + inner, x, y + outer, line)
    }

    /** Garis dengan tepi gelap, jadi terbaca di atas bagian screenshot mana pun. */
    protected fun outlined(canvas: Canvas, color: Int = accent, draw: (Canvas) -> Unit) {
        line.color = Color.argb(170, 0, 0, 0)
        line.strokeWidth = 5 * density
        draw(canvas)
        line.color = color
        line.strokeWidth = 2 * density
        draw(canvas)
    }

    /** Kaca pembesar untuk titik yang tertutup jari, di sudut yang berseberangan dengannya. */
    protected fun drawLens(canvas: Canvas, targetX: Float, targetY: Float) {
        val image = image ?: return
        val radius = 56 * density
        val margin = 16 * density
        val onLeft = px(targetX) < frame.centerX()
        val cx = if (onLeft) frame.right - margin - radius else frame.left + margin + radius
        val cy = frame.top + margin + radius

        // Bagian gambar selebar lensa dibagi pembesaran, dihitung dalam piksel gambar asli.
        val reach = radius / LENS_ZOOM / frame.width() * image.width
        val centerX = targetX * image.width
        val centerY = targetY * image.height
        lensSource.set(
            (centerX - reach).toInt(), (centerY - reach).toInt(), (centerX + reach).toInt(), (centerY + reach).toInt(),
        )
        lensTarget.set(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.save()
        lens.rewind()
        lens.addCircle(cx, cy, radius, Path.Direction.CW)
        canvas.clipPath(lens)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(image, lensSource, lensTarget, bitmapPaint)
        canvas.restore()

        outlined(canvas) { it.drawCircle(cx, cy, radius, line) }
        crosshair(canvas, cx, cy)
    }

    private companion object {
        const val LENS_ZOOM = 2.5f
    }
}
