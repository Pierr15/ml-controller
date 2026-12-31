package id.mlcontroller.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import id.mlcontroller.R
import kotlin.math.min

/** Cincin terputus dari ikon aplikasi di atas gambar kamera, tempat mengarahkan QR. */
class ScanFrameView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4 * resources.displayMetrics.density
        color = context.getColor(R.color.accent)
    }

    override fun onDraw(canvas: Canvas) {
        // Mendatar, cincinnya lebih kecil dan agak ke atas supaya tidak tertutup keterangan di bawahnya.
        val landscape = width > height
        val radius = min(width, height) * if (landscape) 0.33f else 0.375f
        val cx = width / 2f
        val cy = height * if (landscape) 0.42f else 0.5f
        for (start in 0 until 360 step 90) {
            canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, start.toFloat(), 63f, false, line)
        }
    }
}
