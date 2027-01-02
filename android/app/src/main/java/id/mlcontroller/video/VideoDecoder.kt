package id.mlcontroller.video

import android.annotation.SuppressLint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Surface
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Mendekode H.264 langsung ke [surface]; setiap gambar ditampilkan begitu selesai, kecuali yang sudah basi
 * karena gambar yang lebih baru menyusul di belakangnya. Semua fungsi boleh
 * dipanggil dari thread mana pun. [onFirstFrame] dan [onFailed] dipanggil di thread decoder.
 *
 * [hurried] meminta chip bekerja secepat mungkin. Chip lama bisa menolaknya sebagai beban yang terlalu berat, dan
 * decodernya mati; pakai false untuk mencoba lagi.
 */
class VideoDecoder(
    private val surface: Surface,
    private val hurried: Boolean,
    private val onFirstFrame: () -> Unit,
    private val onFailed: () -> Unit,
) {
    private val lock = Any()
    private val thread = HandlerThread("video", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val queue = PacketQueue()
    private val inputs = ArrayDeque<Int>()

    /** Gambar yang sudah masuk decoder dan belum keluar. */
    private class Sent(val stampUs: Long, val waited: Long, val bytes: Int)

    private val decoding = ArrayDeque<Sent>()
    private val timing = Timing()
    private val lateFrames = LateFrames()
    private var lastStampUs = 0L
    private var shownAt = 0L

    private val strain = Strain()

    /** HP sedang kewalahan, atau baru saja. Yang lain sebaiknya mengalah supaya decodernya kebagian tenaga. */
    val strained get() = strain.active(System.nanoTime())

    private var codec: MediaCodec? = null
    private var config: ByteArray? = null
    private var shown = false
    private var closed = false

    fun feed(packet: VideoPacket) = guarded {
        if (packet.config) {
            val next = packet.copy()
            // Isi yang berbeda berarti ukuran layarnya berubah, jadi decodernya disiapkan ulang.
            if (!next.contentEquals(config)) open(next)
        } else {
            timing.arrived(packet)
            queue.offer(packet)
            pump()
        }
    }

    /** Setelah ini [surface] tidak disentuh lagi, jadi aman dipanggil dari surfaceDestroyed. */
    fun release() {
        synchronized(lock) {
            lateFrames.end()?.let(::logLate)
            closed = true
            codec?.release()
            codec = null
        }
        thread.quitSafely()
    }

    private fun guarded(action: () -> Unit) {
        synchronized(lock) {
            if (closed) return
            try {
                action()
            } catch (error: IOException) {
                fail(error)
            } catch (error: RuntimeException) {
                // MediaCodec melaporkan hampir semua masalahnya sebagai IllegalStateException.
                fail(error)
            }
        }
    }

    private fun fail(error: Exception) {
        Log.w(TAG, "decoder gagal", error)
        lateFrames.end()?.let(::logLate)
        closed = true
        codec?.release()
        codec = null
        handler.post(onFailed)
    }

    @SuppressLint("InlinedApi") // kunci latensi rendah hanya teks; Android 9 dan 10 mengabaikannya
    private fun open(config: ByteArray) {
        codec?.release()
        inputs.clear()
        decoding.clear()
        queue.restart()
        this.config = config

        // Ukuran sebenarnya dibaca decoder dari SPS di dalam config.
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(config))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_PACKET)
            setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            // Selebihnya diabaikan chip yang tidak mengenalnya. Di Oppo A38 (MediaTek), laju dan dorongan CPU ini
            // memendekkan decode dari sekitar 21 menjadi 15 ms.
            setInteger("vdec-lowlatency", 1)
            setInteger("vendor.mtk.vdec.cpu.boost.mode.value", 1)
            if (hurried) {
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_OPERATING_RATE, OPERATING_RATE)
            }
        }
        // Dicatat sebelum diatur, supaya yang ditolak chip tetap dilepas dan tidak menghalangi percobaan berikutnya.
        val next = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec = next
        next.setCallback(callback, handler)
        next.configure(format, surface, null, 0)
        next.setOnFrameRenderedListener({ _, _, _ -> onRendered() }, handler)
        next.start()
        Log.i(TAG, "decoder ${next.name}, low latency ${supportsLowLatency(next)}, dikebut $hurried")
    }

    @SuppressLint("InlinedApi") // Android 9 dan 10 menjawab tidak
    private fun supportsLowLatency(codec: MediaCodec) =
        codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)

    private fun pump() {
        val codec = codec ?: return
        while (inputs.isNotEmpty()) {
            val packet = queue.poll() ?: return
            val index = inputs.removeFirst()
            codec.getInputBuffer(index)?.let(packet::writeTo)
            // Waktu tiba dipakai sebagai pts, jadi umurnya bisa dihitung saat gambarnya keluar. Harus selalu naik,
            // sedangkan paket yang datang berbarengan bisa punya waktu yang sama.
            lastStampUs = max(lastStampUs + 1, packet.arrivedAt / 1000)
            decoding.addLast(Sent(lastStampUs, System.nanoTime() - packet.arrivedAt, packet.size))
            codec.queueInputBuffer(index, 0, packet.size, lastStampUs, 0)
        }
    }

    /**
     * Setelah tersendat, gambar yang tertahan keluar beruntun. Menampilkan semuanya hanya memutar ulang yang
     * sudah lewat, jadi langsung melompat ke yang terbaru. Decoder yang terus-menerus tertinggal tetap
     * menampilkan sesuatu.
     */
    private fun deliver(codec: MediaCodec, index: Int, stampUs: Long) {
        var sent: Sent? = null
        while (decoding.isNotEmpty() && decoding.first().stampUs <= stampUs) sent = decoding.removeFirst()
        val now = System.nanoTime()
        val show = decoding.size + queue.size <= MAX_BEHIND || now - shownAt > LONGEST_SKIP_NANOS
        codec.releaseOutputBuffer(index, show)
        if (sent != null) lateFrames.add(now, now - stampUs * 1000, sent.waited, sent.bytes, show)?.let(::logLate)
        strain.add(now, now - stampUs * 1000)
        if (!show) return
        timing.shown(now, stampUs, sinceLast = if (shownAt == 0L) 0L else now - shownAt)
        shownAt = now
    }

    private fun logLate(episode: LateFrames.Episode) = with(episode) {
        Log.w(
            TAG,
            "gambar tertahan di HP sampai $worstMs ms selama $durationMs ms: antre $queuedMs ms, $frames gambar, " +
                "$skipped dilewati, terbesar ${biggestBytes / 1024} KB",
        )
    }

    private fun onRendered() {
        if (shown) return
        shown = true
        onFirstFrame()
    }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(source: MediaCodec, index: Int) = guarded {
            if (source === codec) {
                inputs.addLast(index)
                pump()
            }
        }

        override fun onOutputBufferAvailable(source: MediaCodec, index: Int, info: MediaCodec.BufferInfo) = guarded {
            if (source === codec) deliver(source, index, info.presentationTimeUs)
        }

        override fun onError(source: MediaCodec, error: MediaCodec.CodecException) = guarded {
            if (source === codec) throw error
        }

        override fun onOutputFormatChanged(source: MediaCodec, format: MediaFormat) = Unit
    }

    /**
     * Catatan di logcat untuk memeriksa delay dan freeze: adb logcat -s MlcVideo. Hanya sampai gambarnya keluar dari
     * decoder, karena waktu tampil yang dilaporkan onFrameRendered tidak benar di sebagian chip.
     */
    private class Timing {
        private val samples = ArrayList<Long>()
        private var since = System.nanoTime()
        private var lastArrival = 0L

        /** Jeda terpanjang antar paket sejak gambar terakhir tampil. */
        private var longestWait = 0L

        fun arrived(packet: VideoPacket) {
            if (lastArrival != 0L) longestWait = max(longestWait, packet.arrivedAt - lastArrival)
            lastArrival = packet.arrivedAt
        }

        fun shown(now: Long, stampUs: Long, sinceLast: Long) {
            // Paket yang terlambat berarti PC, kabel, atau WiFi; selain itu HP-nya sendiri.
            if (sinceLast > FREEZE_NANOS) {
                Log.w(TAG, "gambar berhenti ${sinceLast / 1_000_000} ms, paket sempat berjeda ${longestWait / 1_000_000} ms")
            }
            longestWait = 0L
            samples += now / 1000 - stampUs
            val elapsed = (now - since) / 1e9
            if (elapsed < LOG_EVERY_SECONDS) return
            samples.sort()
            val median = samples[samples.size / 2] / 1000
            val slow = samples[samples.size * 95 / 100] / 1000
            Log.i(TAG, "${(samples.size / elapsed).toInt()} fps, decode p50 $median ms, p95 $slow ms")
            samples.clear()
            since = now
        }
    }

    private companion object {
        const val TAG = "MlcVideo"
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val MAX_PACKET = 1024 * 1024
        const val OPERATING_RATE = 240

        /** Gambar di belakang yang masih wajar: satu sampai dua selalu ada di dalam decoder. */
        const val MAX_BEHIND = 3
        const val LONGEST_SKIP_NANOS = 50_000_000L
        const val FREEZE_NANOS = 250_000_000L
        const val LOG_EVERY_SECONDS = 5
    }
}
