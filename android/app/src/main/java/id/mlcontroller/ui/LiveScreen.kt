package id.mlcontroller.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.Window
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.VideoFeed
import id.mlcontroller.pad.ScreenFrame
import id.mlcontroller.video.VideoDecoder
import id.mlcontroller.video.VideoPacket
import kotlin.math.roundToInt

/**
 * Video layar ML di atas latar dan di bawah tombol, dipakai mode Layar ML dan latar ML langsung.
 * Koneksi dan decodernya hanya hidup selama videonya terlihat.
 */
internal class LiveScreen(
    private val ui: ActivityControllerBinding,
    private val link: PcLink,
    private val window: Window,
    private val onChanged: () -> Unit,
) : SurfaceHolder.Callback {
    enum class State { OFF, STARTING, PLAYING, FAILED }

    var state = State.OFF
        private set

    /** Alasan dari server saat [State.FAILED], kalau ada. */
    var problem: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val restart = Runnable { startIfReady() }
    private var wanted = false
    private var surface: Surface? = null
    private var session: Session? = null
    private var failures = 0
    private var playingSince = 0L

    /**
     * Menjadi false kalau decodernya gagal sebelum ada gambar, atau gagal berturut-turut: chip lama tidak selalu
     * sanggup dikebut, tapi bisa memutar videonya.
     */
    private var hurried = true

    init {
        ui.live.holder.addCallback(this)
    }

    /** [dim] 0 = gambar apa adanya, 1 = hitam. Boleh dipanggil berulang; videonya tidak dimulai ulang. */
    fun show(frame: ScreenFrame, dim: Float) {
        for (view in listOf(ui.live, ui.liveDim)) {
            view.updateLayoutParams<FrameLayout.LayoutParams> {
                width = frame.imageWidth.roundToInt()
                height = frame.imageHeight.roundToInt()
                leftMargin = frame.left.roundToInt()
                topMargin = frame.top.roundToInt()
            }
        }
        ui.liveDim.alpha = dim
        if (wanted) return
        wanted = true
        failures = 0
        ui.live.isVisible = true
        change(State.STARTING)
        startIfReady()
    }

    fun hide() {
        if (!wanted) return
        wanted = false
        stop()
        hideViews()
        change(State.OFF)
    }

    /** Beri kesempatan lagi setelah gagal, misalnya saat pemakai membuka Layar ML lagi. */
    fun retry() {
        if (state != State.FAILED) return
        failures = 0
        ui.live.isVisible = true
        change(State.STARTING)
        startIfReady()
    }

    private fun startIfReady() {
        val surface = surface ?: return
        if (!wanted || state == State.FAILED || session != null) return
        session = Session(surface).also { it.open() }
    }

    private fun stop() {
        main.removeCallbacks(restart)
        session?.close()
        session = null
    }

    private fun hideViews() {
        ui.live.isVisible = false
        ui.liveDim.isVisible = false
    }

    private fun change(next: State) {
        if (state == next) return
        state = next
        if (next != State.FAILED) problem = null
        useFastestScreen(next == State.STARTING || next == State.PLAYING)
        onChanged()
    }

    /**
     * Makin cepat layarnya, makin sebentar gambar menunggu giliran: rata-rata 6 ms di 90 Hz, 8 ms di 60 Hz. Di
     * Oppo A38 sesudah itu masih ada 26 ms tetap dari sistem, yang tidak bisa diubah aplikasi. Hanya selama ada
     * video, karena lebih boros baterai.
     */
    private fun useFastestScreen(on: Boolean) {
        val display = ui.root.display ?: return
        val now = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate }
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = if (on && fastest != null) fastest.modeId else 0
        }
    }

    private fun onPlaying() {
        playingSince = SystemClock.elapsedRealtime()
        ui.liveDim.isVisible = true
        change(State.PLAYING)
    }

    private fun onEnded(reason: String?) {
        if (state == State.PLAYING && SystemClock.elapsedRealtime() - playingSince > STABLE_MS) failures = 0
        stop()
        failures++
        if (failures < MAX_FAILURES) {
            change(State.STARTING)
            main.postDelayed(restart, RETRY_MS)
        } else {
            hideViews()
            problem = reason
            change(State.FAILED)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surface = holder.surface
        startIfReady()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surface = null
        stop()
    }

    /** Satu koneksi video dengan decodernya. Kabar dari sesi yang sudah diganti diabaikan. */
    private inner class Session(surface: Surface) : VideoFeed.Listener {
        private val decoder = VideoDecoder(
            surface,
            hurried,
            onFirstFrame = { ifCurrent { onPlaying() } },
            onFailed = {
                ifCurrent {
                    // Yang sempat menampilkan gambar mungkin gagal karena hal lain, kecuali kalau terulang.
                    val sawPicture = state == State.PLAYING
                    onEnded(null)
                    if (!sawPicture || failures > 1) hurried = false
                }
            },
        )
        private var feed: VideoFeed? = null

        fun open() {
            feed = link.openVideo(this)
            if (feed == null) onVideoEnded(null)
        }

        fun close() {
            feed?.close()
            decoder.release()
        }

        override fun onVideoPacket(packet: VideoPacket) = decoder.feed(packet)

        override fun onVideoEnded(problem: String?) = ifCurrent { onEnded(problem) }

        private fun ifCurrent(action: () -> Unit) {
            main.post { if (session === this) action() }
        }
    }

    private companion object {
        const val MAX_FAILURES = 3
        const val RETRY_MS = 1000L
        const val STABLE_MS = 10_000L
    }
}
