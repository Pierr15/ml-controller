package id.mlcontroller.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityControllerBinding

/**
 * Mode Layar ML: tombol disembunyikan dan bingkai di tengah HP menjadi layar ML seutuhnya, untuk toko
 * dan menu yang tertutup tombol. Isinya video dari [LiveScreen]. Kalau videonya tidak bisa dipakai,
 * penggantinya gambar diam yang diambil saat masuk dan setiap kali diminta ulang.
 */
internal class ScreenMode(
    private val activity: ControllerActivity,
    private val ui: ActivityControllerBinding,
    private val app: MlcApp,
) {
    var active = false
        private set

    private var picture: Bitmap? = null
    private var capturing = false

    /** Gambar diminta lagi selagi yang sebelumnya masih di jalan, jadi yang sedang datang sudah basi. */
    private var stale = false

    init {
        ui.refresh.setOnClickListener { capture() }
    }

    fun start() {
        active = true
        ui.pad.wholeScreen = true
        place()
        showProgress()
        capture()
    }

    fun stop() {
        active = false
        stale = false
        picture = null
        ui.pad.wholeScreen = false
        showProgress()
    }

    /** Aplikasi tidak terlihat lagi; saat dibuka kembali, layar ML pasti sudah berubah. */
    fun onHidden() {
        picture = null
        stale = active && capturing
        place()
    }

    /** MuMu terjangkau, bisa jadi setelah sempat putus. Gambar yang sudah ada tetap dipakai. */
    fun onReachable() {
        if (active && picture == null) capture()
    }

    /** Video mulai, tampil, atau gagal. */
    fun onLiveChanged() {
        if (activity.usesVideo) picture = null
        place()
        onReachable()
        showProgress()
    }

    /** Samakan bingkai, gambar, dan bilah samping dengan ukuran layar yang sekarang. */
    fun place() {
        if (!active) return
        val frame = ui.pad.screenFrame
        ui.backdrop.showScreen(picture, frame)
        ui.screenTools.updateLayoutParams { width = frame.left.toInt() }
    }

    private fun capture() {
        if (!active || !activity.playable || activity.usesVideo) return
        if (capturing) {
            stale = true
            showProgress()
            return
        }
        capturing = true
        showProgress()
        app.link.requestScreenshot { png, problem ->
            if (png == null) {
                finish(null, problem ?: activity.getString(R.string.capture_failed))
            } else {
                app.inBackground({ app.images.read(png) }) {
                    finish(it.getOrNull(), activity.getString(R.string.image_failed))
                }
            }
        }
    }

    private fun finish(bitmap: Bitmap?, problem: String) {
        capturing = false
        if (stale) {
            stale = false
            capture()
        } else if (active && bitmap != null) {
            if (!activity.usesVideo) picture = bitmap
            place()
        } else if (active && activity.playable) {
            Toast.makeText(activity, problem, Toast.LENGTH_LONG).show()
        } else if (active) {
            // Putus di tengah jalan; bilah status sudah menjelaskannya, dan onReachable mengambil gambar baru.
            picture = null
            place()
        }
        showProgress()
    }

    private fun showProgress() {
        val loading = if (activity.usesVideo) activity.videoStarting else capturing && picture == null
        ui.screenNote.isVisible = active && loading
        ui.refresh.isVisible = !activity.usesVideo
        ui.refresh.isEnabled = !capturing
        ui.refresh.alpha = if (capturing) 0.4f else 1f
    }
}
