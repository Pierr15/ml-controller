package id.mlcontroller.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrainTest {
    private val strain = Strain()
    private var now = 1_000_000_000L

    private fun frames(seconds: Int, ageMs: Long) = repeat(seconds * 60) { frame(ageMs) }

    private fun frame(ageMs: Long) {
        now += 1_000_000_000L / 60
        strain.add(now, ageMs * 1_000_000)
    }

    private val active get() = strain.active(now)

    @Test
    fun `decoder yang lancar tidak dianggap kewalahan`() {
        assertFalse(active)
        frames(30, ageMs = 13)
        assertFalse(active)
    }

    @Test
    fun `gambar yang tiba-tiba tertahan terdeteksi, lalu dianggap pulih sepuluh detik kemudian`() {
        frames(30, ageMs = 13)
        repeat(3) { frame(45) }
        assertTrue(active)
        frames(9, ageMs = 13)
        assertTrue("belum sepuluh detik", active)
        frames(2, ageMs = 13)
        assertFalse(active)
    }

    @Test
    fun `satu dua gambar yang telat diabaikan`() {
        frames(10, ageMs = 13)
        repeat(20) {
            repeat(2) { frame(80) }
            frames(1, ageMs = 13)
        }
        assertFalse(active)
    }

    @Test
    fun `HP yang selalu lambat dianggap biasa, tapi yang lebih lambat lagi tetap terdeteksi`() {
        frames(30, ageMs = 45)
        assertFalse(active)
        repeat(3) { frame(70) }
        assertTrue(active)
    }

    @Test
    fun `kewalahan yang singkat tidak mengubah ukuran biasanya`() {
        frames(30, ageMs = 13)
        frames(1, ageMs = 90)
        frames(20, ageMs = 13)
        assertFalse(active)
        repeat(3) { frame(40) }
        assertTrue(active)
    }
}
