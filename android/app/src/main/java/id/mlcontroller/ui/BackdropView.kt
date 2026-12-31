package id.mlcontroller.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import id.mlcontroller.R
import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.HudMapping
import id.mlcontroller.pad.ScreenFrame
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Latar di belakang tombol: hitam, screenshot ML yang diredupkan, atau gambar sendiri. Untuk mode Layar ML
 * dan latar ML langsung isinya bingkai layar ML, yang ditutupi video dari LiveScreen selama videonya jalan.
 */
class BackdropView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private var kind = BackgroundKind.BLACK
    private var image: Bitmap? = null
    private var dim = 0f
    private var soft = true
    private var frame: ScreenFrame? = null

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fade = Paint()
    private val outline = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
        color = context.getColor(R.color.raised_strong)
    }
    private val source = Rect()
    private val target = RectF()

    /** [soft] memudarkan tepi screenshot yang terbelah. Tanpa itu, ikon di dekat belahannya tetap terlihat. */
    fun show(kind: BackgroundKind, image: Bitmap?, dim: Float, soft: Boolean = true) {
        this.kind = kind
        this.image = image
        this.dim = dim
        this.soft = soft
        frame = null
        invalidate()
    }

    /** [image] adalah gambar diam pengganti video; tanpa itu hanya bingkainya, yang sudah bisa disentuh. */
    fun showScreen(image: Bitmap?, frame: ScreenFrame, dim: Float = 0f) {
        this.image = image
        this.frame = frame
        this.dim = dim
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        frame?.let {
            drawScreen(canvas, it)
            return
        }
        val image = image ?: return
        when (kind) {
            BackgroundKind.BLACK, BackgroundKind.LIVE -> return
            BackgroundKind.SCREENSHOT -> drawScreenshot(canvas, image)
            BackgroundKind.CUSTOM -> drawCover(canvas, image)
        }
        drawDim(canvas)
    }

    private fun drawDim(canvas: Canvas) = canvas.drawColor(Color.argb((dim * 255).roundToInt(), 0, 0, 0))

    private fun drawScreen(canvas: Canvas, frame: ScreenFrame) {
        target.set(frame.left, frame.top, frame.left + frame.imageWidth, frame.top + frame.imageHeight)
        image?.let { canvas.drawBitmap(it, null, target, paint) }
        drawDim(canvas)
        canvas.drawRect(target, outline)
    }

    /** Dibelah dua seperti HUD ML di layar lebar, jadi ikon di gambar jatuh tepat di bawah tombolnya. */
    private fun drawScreenshot(canvas: Canvas, image: Bitmap) {
        val hud = HudMapping(width.toFloat(), height.toFloat(), image.width.toFloat() / image.height)
        val middle = image.width / 2
        val bottom = hud.top + hud.imageHeight

        source.set(0, 0, middle, image.height)
        target.set(hud.inset, hud.top, hud.gapStart, bottom)
        canvas.drawBitmap(image, source, target, paint)
        source.set(middle, 0, image.width, image.height)
        target.set(hud.gapEnd, hud.top, width - hud.inset, bottom)
        canvas.drawBitmap(image, source, target, paint)

        if (!soft || hud.gapEnd - hud.gapStart < 1f) return
        val inner = hud.imageWidth * 0.14f
        fadeOut(canvas, hud.gapStart, hud.gapStart - inner)
        fadeOut(canvas, hud.gapEnd, hud.gapEnd + inner)
        fadeOut(canvas, hud.inset, hud.inset * 2.5f)
        fadeOut(canvas, width - hud.inset, width - hud.inset * 2.5f)
    }

    /** Hitam di [edge], memudar sampai tembus pandang di [clear]. */
    private fun fadeOut(canvas: Canvas, edge: Float, clear: Float) {
        fade.shader = LinearGradient(edge, 0f, clear, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(minOf(edge, clear), 0f, maxOf(edge, clear), height.toFloat(), fade)
    }

    private fun drawCover(canvas: Canvas, image: Bitmap) {
        val scale = max(width.toFloat() / image.width, height.toFloat() / image.height)
        val w = image.width * scale
        val h = image.height * scale
        target.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        canvas.drawBitmap(image, null, target, paint)
    }
}
