package id.mlcontroller.link

import id.mlcontroller.video.VideoPacket
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Pesan biner HP ↔ PC. Penjelasan lengkap ada di docs/protokol.md. */
object Wire {
    const val VERSION = 1

    const val DOWN = 0
    const val UP = 1
    const val MOVE = 2

    private const val OP_TOUCH: Byte = 0x01
    private const val OP_RELEASE_ALL: Byte = 0x02
    private const val OP_PING: Byte = 0x03
    private const val OP_PONG = 0x83.toByte()
    private const val OP_SCREENSHOT = 0x84.toByte()
    private const val OP_VIDEO = 0x85.toByte()

    private const val VIDEO_KEY = 0x01
    private const val VIDEO_CONFIG = 0x02
    private const val VIDEO_HEADER = 2

    private const val PING_SIZE = 1 + Long.SIZE_BYTES

    val releaseAll: ByteArray get() = byteArrayOf(OP_RELEASE_ALL)

    fun ping(token: Long): ByteArray = ByteBuffer.allocate(PING_SIZE).put(OP_PING).putLong(token).array()

    /** Token ping yang dijawab, atau null kalau ini bukan pong. */
    fun pongToken(frame: ByteArray): Long? =
        if (frame.size == PING_SIZE && frame[0] == OP_PONG) ByteBuffer.wrap(frame, 1, Long.SIZE_BYTES).long else null

    /** Isi PNG dari pesan screenshot, atau null kalau ini pesan lain. */
    fun screenshot(frame: ByteArray): ByteArray? =
        if (frame.size > 1 && frame[0] == OP_SCREENSHOT) frame.copyOfRange(1, frame.size) else null

    /** Paket video, atau null kalau ini pesan lain. Isinya tidak disalin, jadi [frame] jangan dipakai lagi. */
    fun video(frame: ByteArray): VideoPacket? {
        if (frame.size <= VIDEO_HEADER || frame[0] != OP_VIDEO) return null
        val flags = frame[1].toInt()
        return VideoPacket(
            config = flags and VIDEO_CONFIG != 0,
            key = flags and VIDEO_KEY != 0,
            bytes = frame,
            offset = VIDEO_HEADER,
        )
    }

    /** Kumpulan sentuhan dari satu MotionEvent, dikirim sebagai satu pesan. */
    class TouchFrame {
        private val buffer = ByteBuffer.allocate(2 + MAX_ITEMS * ITEM_SIZE)
        private var count = 0

        val isEmpty get() = count == 0

        /** [x] dan [y] adalah pecahan 0..1 dari layar ML. */
        fun add(action: Int, id: Int, x: Float, y: Float) {
            if (count == MAX_ITEMS || id !in 0..MAX_ID) return
            buffer.position(2 + count * ITEM_SIZE)
            buffer.put(action.toByte()).put(id.toByte()).putShort(fraction(x)).putShort(fraction(y))
            count++
        }

        /** Ambil isi yang terkumpul lalu kosongkan. */
        fun take(): ByteArray {
            buffer.put(0, OP_TOUCH).put(1, count.toByte())
            val bytes = buffer.array().copyOf(2 + count * ITEM_SIZE)
            count = 0
            return bytes
        }

        private fun fraction(value: Float): Short = (value.coerceIn(0f, 1f) * 65535f).roundToInt().toShort()

        private companion object {
            const val ITEM_SIZE = 6
            const val MAX_ITEMS = 10
            const val MAX_ID = 31
        }
    }
}
