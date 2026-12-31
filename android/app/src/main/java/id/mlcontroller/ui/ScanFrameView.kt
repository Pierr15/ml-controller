package id.mlcontroller.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import id.mlcontroller.R
import kotlin.math.min

/** Empat sudut bidik di atas gambar kamera; berubah ke warna aksen saat QR server terbaca. */
class ScanFrameView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var found = false
        set(value) {
            field = value
            line.color = context.getColor(if (value) R.color.accent else R.color.text)
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2 * density
        color = context.getColor(R.color.text)
    }

    override fun onDraw(canvas: Canvas) {
        val half = min(width, height) * 0.36f
        val arm = 20 * density
        for (sideX in SIDES) for (sideY in SIDES) {
            val x = width / 2f + half * sideX
            val y = height / 2f + half * sideY
            canvas.drawLine(x, y, x - arm * sideX, y, line)
            canvas.drawLine(x, y, x, y - arm * sideY, line)
        }
    }

    private companion object {
        val SIDES = intArrayOf(-1, 1)
    }
}
