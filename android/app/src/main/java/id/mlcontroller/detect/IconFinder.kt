package id.mlcontroller.detect

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import id.mlcontroller.R
import id.mlcontroller.pad.IconMatch
import kotlin.math.min

/** Mencari ikon HUD ML di sebuah screenshot. Butuh sampai beberapa detik, jadi panggil di luar main thread. */
class IconFinder(private val context: Context) {
    private val detector by lazy { context.resources.openRawResource(R.raw.ikon_ml).use { HudDetector(it.readBytes()) } }
    private var warm = false

    fun find(screenshot: Bitmap): List<IconMatch> = search(screenshot, screenshot.width)

    /**
     * Jalankan sekali di potongan sempit supaya pencarian sungguhan pertama tidak lambat: Android baru
     * mengompilasi kodenya setelah dipakai, dan itu terulang setiap aplikasinya diperbarui.
     */
    fun warmUp(screenshot: Bitmap) {
        if (!warm) search(screenshot, min(screenshot.width, WARM_UP_WIDTH))
    }

    /** Cari di [width] kolom paling kanan, tempat sebagian besar tombol ML. */
    private fun search(screenshot: Bitmap, width: Int): List<IconMatch> {
        val started = SystemClock.elapsedRealtime()
        val busy = SystemClock.currentThreadTimeMillis()
        val height = screenshot.height
        val pixels = IntArray(width * height)
        screenshot.getPixels(pixels, 0, width, screenshot.width - width, 0, width, height)
        val matches = detector.detect(pixels, width, height)
        warm = true
        // Waktu CPU yang jauh lebih kecil berarti HP-nya sibuk, bukan pencariannya yang berat.
        val total = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "${matches.size} ikon di ${width}x$height, $total ms, CPU ${SystemClock.currentThreadTimeMillis() - busy} ms")
        return matches
    }

    private companion object {
        const val TAG = "MlcDeteksi"
        const val WARM_UP_WIDTH = 160
    }
}
