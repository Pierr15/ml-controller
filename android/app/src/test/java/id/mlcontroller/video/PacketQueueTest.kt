package id.mlcontroller.video

import org.junit.Assert.assertEquals
import org.junit.Test

class PacketQueueTest {
    private fun frame(id: Int, key: Boolean = false) = VideoPacket(config = false, key, byteArrayOf(id.toByte()), 0)

    private fun PacketQueue.drain() = generateSequence { poll() }.map { it.copy()[0].toInt() }.toList()

    @Test
    fun `menunggu gambar kunci pertama`() {
        val queue = PacketQueue()
        queue.offer(frame(1))
        queue.offer(frame(2, key = true))
        queue.offer(frame(3))
        assertEquals(listOf(2, 3), queue.drain())
    }

    @Test
    fun `decoder tertinggal, antrean dibuang sampai gambar kunci berikutnya`() {
        val queue = PacketQueue(capacity = 3)
        queue.offer(frame(1, key = true))
        for (id in 2..5) queue.offer(frame(id))
        assertEquals(emptyList<Int>(), queue.drain())
        queue.offer(frame(6))
        queue.offer(frame(7, key = true))
        queue.offer(frame(8))
        assertEquals(listOf(7, 8), queue.drain())
    }

    @Test
    fun `gambar kunci yang datang saat antrean penuh langsung menggantikannya`() {
        val queue = PacketQueue(capacity = 2)
        queue.offer(frame(1, key = true))
        queue.offer(frame(2))
        queue.offer(frame(3, key = true))
        assertEquals(listOf(3), queue.drain())
    }

    @Test
    fun `gambar yang datang berbarengan setelah tersendat tidak dibuang`() {
        val queue = PacketQueue()
        queue.offer(frame(0, key = true))
        for (id in 1..59) queue.offer(frame(id))
        assertEquals((0..59).toList(), queue.drain())
    }

    @Test
    fun `antrean yang panjang langsung melompat ke gambar kunci`() {
        val queue = PacketQueue()
        queue.offer(frame(1, key = true))
        for (id in 2..10) queue.offer(frame(id))
        queue.offer(frame(11, key = true))
        queue.offer(frame(12))
        assertEquals(listOf(11, 12), queue.drain())
    }

    @Test
    fun `antrean pendek tidak dilompati, supaya tidak ada gambar yang hilang tanpa perlu`() {
        val queue = PacketQueue()
        queue.offer(frame(1, key = true))
        queue.offer(frame(2))
        queue.offer(frame(3, key = true))
        assertEquals(listOf(1, 2, 3), queue.drain())
    }

    @Test
    fun `setelah decoder dimulai ulang harus mulai dari gambar kunci`() {
        val queue = PacketQueue()
        queue.offer(frame(1, key = true))
        queue.restart()
        queue.offer(frame(2))
        assertEquals(emptyList<Int>(), queue.drain())
    }
}
