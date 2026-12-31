package id.mlcontroller.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LateFramesTest {
    private val late = LateFrames()
    private var now = 0L

    private fun frame(ageMs: Long, waitedMs: Long = 0, bytes: Int = 10_000, shown: Boolean = true): LateFrames.Episode? {
        now += 16_000_000
        return late.add(now, ageMs * 1_000_000, waitedMs * 1_000_000, bytes, shown)
    }

    @Test
    fun `episode dilaporkan sekali, setelah gambarnya normal lagi`() {
        repeat(50) { assertNull(frame(12)) }
        frame(40)
        frame(65, waitedMs = 20, bytes = 90_000)
        frame(50, shown = false)
        frame(35)
        val reports = (1..50).mapNotNull { frame(12) }
        assertEquals(listOf(LateFrames.Episode(48, 65, 20, 4, 1, 90_000)), reports)
    }

    @Test
    fun `satu dua gambar yang telat tidak terasa, jadi tidak dilaporkan`() {
        frame(80)
        frame(80)
        repeat(50) { assertNull(frame(12)) }
    }

    @Test
    fun `episode berikutnya mulai dari nol`() {
        repeat(5) { frame(100, waitedMs = 90) }
        repeat(20) { frame(12) }
        repeat(3) { frame(40) }
        val report = (1..20).firstNotNullOf { frame(12) }
        assertEquals(40, report.worstMs)
        assertEquals(0, report.queuedMs)
        assertEquals(3, report.frames)
    }

    @Test
    fun `yang terus-menerus telat dilaporkan tiap sepuluh detik, dan sisanya saat ditutup`() {
        val reports = (1..1500).mapNotNull { frame(45) }
        assertEquals(2, reports.size)
        assertEquals(45, reports[0].worstMs)
        assertEquals(1500 - reports.sumOf { it.frames }, late.end()?.frames)
        assertNull(late.end())
    }
}
