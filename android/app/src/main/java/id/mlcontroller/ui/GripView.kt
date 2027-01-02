package id.mlcontroller.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View

/**
 * Tombol yang sedang ditekan dan tanda jarinya, di atas [PadView]. Lapisan ini digambar ulang secepat layarnya selama
 * jari bergeser, jadi luasnya hanya sebesar isinya dan tombol lain tidak ikut: menggambar ulang satu layar penuh di
 * atas video berebut tenaga dengan decoder, dan gambar ML jadi telat.
 */
class GripView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val area = Rect()
    private var pad: PadView? = null

    /** Sudah diminta digambar ulang, tetapi gilirannya belum tiba. */
    var waiting = false
        private set

    /** Samakan letaknya dengan jari di [pad], lalu gambar ulang di giliran layar berikutnya. */
    fun follow(pad: PadView) {
        this.pad = pad
        pad.gripArea(area)
        if (area.left != left || area.top != top || area.right != right || area.bottom != bottom) layout(0, 0, 0, 0)
        waiting = true
        invalidate()
    }

    /** Letak dari induknya diabaikan: bilah kontrol meminta penataan ulang setiap kali angka delay berubah. */
    override fun layout(l: Int, t: Int, r: Int, b: Int) = super.layout(area.left, area.top, area.right, area.bottom)

    override fun onDraw(canvas: Canvas) {
        waiting = false
        canvas.translate(-left.toFloat(), -top.toFloat())
        pad?.drawGrips(canvas)
    }
}
