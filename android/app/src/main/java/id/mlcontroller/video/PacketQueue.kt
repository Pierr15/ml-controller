package id.mlcontroller.video

/**
 * Gambar yang menunggu decoder. Setelah kabel atau MuMu tersendat, yang tertahan datang berbarengan. Semuanya
 * tetap didekode, karena membuangnya berarti berhenti sampai gambar kunci berikutnya, paling lama satu detik,
 * sedangkan decoder mengejar seperempat detik gambar dalam sekitar 0,1 detik.
 */
class PacketQueue(private val capacity: Int = CAPACITY) {
    private val packets = ArrayDeque<VideoPacket>()
    private var needsKey = true

    val size get() = packets.size

    fun offer(packet: VideoPacket) {
        // Gambar kunci tidak bergantung pada yang sebelumnya, jadi antrean yang panjang bisa dilompati.
        val shortcut = packet.key && packets.size >= WORTH_SKIPPING
        if (shortcut || packets.size >= capacity) {
            packets.clear()
            needsKey = true
        }
        if (needsKey && !packet.key) return
        needsKey = false
        packets.addLast(packet)
    }

    fun poll(): VideoPacket? = packets.removeFirstOrNull()

    /** Decoder dimulai ulang; ia hanya bisa mulai dari gambar kunci. */
    fun restart() {
        packets.clear()
        needsKey = true
    }

    private companion object {
        /** Dua detik pada 60 fps. Lebih dari ini berarti decodernya memang tidak sanggup. */
        const val CAPACITY = 120
        const val WORTH_SKIPPING = 6
    }
}
