package id.mlcontroller.video

import java.nio.ByteBuffer

/**
 * Satu paket H.264 dari PC. Isinya [bytes] mulai dari [offset], supaya pesan jaringan tidak perlu disalin.
 *
 * [config] adalah pengaturan decoder (SPS dan PPS), dikirim di awal dan saat layar MuMu berputar.
 * [key] adalah gambar kunci, yang bisa didekode tanpa gambar sebelumnya.
 */
class VideoPacket(val config: Boolean, val key: Boolean, private val bytes: ByteArray, private val offset: Int) {
    val size get() = bytes.size - offset

    /** Saat paket ini tiba di HP, dari System.nanoTime. */
    val arrivedAt = System.nanoTime()

    fun writeTo(buffer: ByteBuffer) {
        buffer.put(bytes, offset, size)
    }

    fun copy(): ByteArray = bytes.copyOfRange(offset, bytes.size)
}
