package id.mlcontroller.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import id.mlcontroller.R
import id.mlcontroller.pad.ControlKind
import id.mlcontroller.pad.PadControl
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Menggambar tombol. Garis skala di tepi menandai tombol yang bisa digeser: joystick 8 garis,
 * tombol geser 4, tap tanpa garis. Tombol yang ditekan terisi warna aksen supaya terbaca dari
 * sudut mata sementara pemain melihat monitor.
 */
internal class PadPainter(context: Context) {
    /** Arah dan kekuatan dorongan jari; panjang vektor 0..1. */
    class Push(val x: Float, val y: Float) {
        val strong get() = x * x + y * y > 0.04f
    }

    private val density = context.resources.displayMetrics.density
    private val ink = context.getColor(R.color.pad_ink)
    private val accent = context.getColor(R.color.accent)
    private val onAccent = context.getColor(R.color.on_accent)
    private val danger = context.getColor(R.color.danger)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = context.resources.getFont(R.font.plex_condensed_medium)
        textAlign = Paint.Align.CENTER
    }

    fun dp(value: Float) = value * density

    /** Jari-jari tanda sentuhan di luar tombol. */
    val touchReach = dp(28f)

    /**
     * Sejauh ini dari pusat tombol yang ditekan masih ada yang digambar: busur arahnya, atau labelnya kalau tombolnya
     * lebih kecil dari tulisannya.
     */
    fun pressedReach(control: PadControl, radius: Float): Float {
        val joystick = control.kind == ControlKind.JOYSTICK
        val holder = if (joystick) radius * KNOB_SHARE else radius
        val label = radius - holder + labelWidth(control.label, holder) / 2
        return max(radius + dp(ARC_GAP_DP + ARC_WIDTH_DP), label)
    }

    /** [push] null berarti tombol tidak sedang ditekan. */
    fun draw(canvas: Canvas, control: PadControl, cx: Float, cy: Float, radius: Float, push: Push?) {
        if (control.kind == ControlKind.JOYSTICK) {
            drawJoystick(canvas, control.label, cx, cy, radius, push)
        } else {
            drawButton(canvas, control, cx, cy, radius, push)
        }
        if (push != null && push.strong) drawDirection(canvas, cx, cy, radius, push)
    }

    private fun drawButton(canvas: Canvas, control: PadControl, cx: Float, cy: Float, radius: Float, push: Push?) {
        val pressed = push != null
        circle(canvas, cx, cy, radius, if (pressed) accent else ink, if (pressed) 235 else 20)
        if (!pressed) rim(canvas, cx, cy, radius, ink, 96)
        if (control.kind == ControlKind.DRAG) {
            // Diagonal, karena label yang lebar menabrak garis di kiri dan kanan tombol kecil.
            ticks(canvas, cx, cy, radius, count = 4, startAngle = PI / 4, color = if (pressed) onAccent else ink)
        }
        label(canvas, control.label, cx, cy, radius, if (pressed) onAccent else ink)
    }

    private fun drawJoystick(canvas: Canvas, label: String, cx: Float, cy: Float, radius: Float, push: Push?) {
        circle(canvas, cx, cy, radius, ink, 12)
        rim(canvas, cx, cy, radius, ink, 96)
        ticks(canvas, cx, cy, radius, count = 8, startAngle = 0.0, color = ink)

        val knob = radius * KNOB_SHARE
        val travel = radius - knob
        val kx = cx + (push?.x ?: 0f) * travel
        val ky = cy + (push?.y ?: 0f) * travel
        val pressed = push != null
        circle(canvas, kx, ky, knob, if (pressed) accent else ink, if (pressed) 235 else 36)
        label(canvas, label, kx, ky, knob, if (pressed) onAccent else ink)
    }

    /** Busur di luar tepi yang menunjuk ke arah dorongan; tetap terlihat walau tombol tertutup ibu jari. */
    private fun drawDirection(canvas: Canvas, cx: Float, cy: Float, radius: Float, push: Push) {
        val r = radius + dp(ARC_GAP_DP)
        val angle = atan2(push.y, push.x) * 180f / PI.toFloat()
        line.color = accent
        line.strokeWidth = dp(ARC_WIDTH_DP)
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, angle - ARC_SWEEP / 2, ARC_SWEEP, false, line)
    }

    fun drawSelection(canvas: Canvas, cx: Float, cy: Float, radius: Float, handleX: Float, handleY: Float) {
        line.color = accent
        line.strokeWidth = dp(2f)
        canvas.drawCircle(cx, cy, radius + dp(3f), line)
        fill.color = accent
        canvas.drawCircle(handleX, handleY, dp(10f), fill)
        line.color = onAccent
        val arm = dp(3.5f)
        val slope = if ((handleX > cx) == (handleY > cy)) 1f else -1f
        canvas.drawLine(handleX - arm, handleY - arm * slope, handleX + arm, handleY + arm * slope, line)
    }

    /** Tempat jari harus digeser untuk membatalkan skill. [armed] true kalau jari sudah di dalamnya. */
    fun drawCancel(canvas: Canvas, cx: Float, cy: Float, radius: Float, armed: Boolean) {
        circle(canvas, cx, cy, radius, danger, if (armed) 110 else 24)
        rim(canvas, cx, cy, radius, danger, if (armed) 255 else 150)
        val arm = min(radius * 0.32f, dp(14f))
        line.strokeWidth = dp(2.5f)
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, line)
        canvas.drawLine(cx - arm, cy + arm, cx + arm, cy - arm, line)
    }

    /** Tanda sentuhan di luar tombol. Cukup besar supaya tepinya terlihat di sekeliling jari. */
    fun drawTouch(canvas: Canvas, x: Float, y: Float) = rim(canvas, x, y, touchReach, accent, 235)

    private fun circle(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, alpha: Int) {
        fill.color = color
        fill.alpha = alpha
        canvas.drawCircle(cx, cy, radius, fill)
    }

    private fun rim(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, alpha: Int) {
        line.color = color
        line.alpha = alpha
        line.strokeWidth = dp(1.5f)
        canvas.drawCircle(cx, cy, radius - line.strokeWidth / 2, line)
    }

    private fun ticks(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        count: Int,
        startAngle: Double,
        color: Int,
    ) {
        line.color = color
        line.alpha = 150
        line.strokeWidth = dp(1.5f)
        val outer = radius - dp(4f)
        for (i in 0 until count) {
            val angle = startAngle + 2 * PI * i / count
            val main = i * 4 % count == 0
            val length = (radius * 0.1f).coerceIn(dp(3f), dp(8f)) * if (main) 1f else 0.5f
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            canvas.drawLine(cx + dx * outer, cy + dy * outer, cx + dx * (outer - length), cy + dy * (outer - length), line)
        }
    }

    private fun label(canvas: Canvas, label: String, cx: Float, cy: Float, radius: Float, color: Int) {
        if (label.isEmpty()) return
        text.color = color
        labelWidth(label, radius)
        canvas.drawText(label, cx, cy - (text.ascent() + text.descent()) / 2, text)
    }

    /** Lebar label setelah ukuran hurufnya disesuaikan; [text] langsung memakai ukuran itu. */
    private fun labelWidth(label: String, radius: Float): Float {
        // Ukuran ditentukan jari-jari, bukan panjang label, supaya tombol yang sama besar terlihat seragam.
        val size = min(radius * 0.64f, dp(20f))
        text.textSize = size
        val overflow = text.measureText(label) / (radius * 1.8f)
        if (overflow > 1f) text.textSize = max(size / overflow, dp(9.5f))
        return text.measureText(label)
    }

    private companion object {
        const val KNOB_SHARE = 0.42f
        const val ARC_SWEEP = 48f
        const val ARC_GAP_DP = 6f
        const val ARC_WIDTH_DP = 4f
    }
}
