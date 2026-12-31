package id.mlcontroller.detect

import id.mlcontroller.detect.Picture.Companion.missBy
import id.mlcontroller.pad.HudIcon
import id.mlcontroller.pad.IconMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Random

class HudDetectorTest {
    private val detector = Picture.detector()

    private fun assertAllFound(name: String, matches: List<IconMatch>) {
        assertEquals(name, HudIcon.entries.toSet(), matches.filter { it.sure }.map { it.icon }.toSet())
        for (match in matches) {
            val miss = match.missBy(match.icon.x.toFloat(), match.icon.y.toFloat())
            assertTrue("$name: ${match.icon} meleset $miss px", miss < 4f)
            assertEquals("$name: ukuran ${match.icon}", 1f, match.scale, 0.05f)
        }
    }

    @Test
    fun `semua ikon di screenshot dasar ditemukan di tempatnya`() =
        assertAllFound("asli", original.detectWith(detector))

    @Test
    fun `resolusi dan terang gambar tidak berpengaruh`() {
        assertAllFound("1280x720", original.resized(1280, 720).detectWith(detector))
        assertAllFound("2560x1440", original.resized(2560, 1440).detectWith(detector))
        assertAllFound("gelap", original.toned { it * 7 / 10 }.detectWith(detector))
        assertAllFound("terang", original.toned { it * 5 / 4 }.detectWith(detector))
    }

    @Test
    fun `ikon yang digeser, diubah ukurannya, dan dibuat tembus pandang tetap diikuti`() {
        val moves = listOf(
            Triple(HudIcon.RECALL, 1.4f, 1f), Triple(HudIcon.SPELL, 0.6f, 1f),
            Triple(HudIcon.SKILL1, 1f, 0.6f), Triple(HudIcon.REGEN, 1.5f, 0.5f),
        )
        for ((icon, scale, opacity) in moves) {
            val radius = if (icon == HudIcon.SKILL1) 80 else 52
            val matches = original.moving(icon, radius, 560, 800, scale, opacity).detectWith(detector)
            val match = matches.single { it.icon == icon }
            assertTrue("$icon ditemukan", match.sure)
            assertTrue("$icon meleset ${match.missBy(560f, 800f)} px", match.missBy(560f, 800f) < 5f)
            assertEquals("ukuran $icon", scale, match.scale, 0.05f * scale)
        }
    }

    @Test
    fun `ikon yang tidak ada tidak dinyatakan ditemukan`() {
        for (icon in listOf(HudIcon.RECALL, HudIcon.ITEM, HudIcon.EXTRA, HudIcon.CANCEL)) {
            val matches = original.without(icon, if (icon == HudIcon.CANCEL) 95 else 54).detectWith(detector)
            assertFalse("$icon", matches.any { it.icon == icon && it.sure })
            assertTrue("yang lain tetap ditemukan", matches.count { it.sure } >= HudIcon.entries.size - 2)
        }
    }

    @Test
    fun `tanpa skill yang dikenali, tombol + tidak dinyatakan ditemukan`() {
        val matches = original.without(HudIcon.SKILL2, 88).detectWith(detector)
        assertFalse(matches.any { it.icon == HudIcon.PLUS2 && it.sure })
        assertTrue(matches.any { it.icon == HudIcon.PLUS1 && it.sure })
    }

    @Test
    fun `gambar tanpa HUD tidak menghasilkan ikon`() {
        val random = Random(7)
        val noise = Picture(1920, 1080, IntArray(1920 * 1080) { random.nextInt() or (255 shl 24) })
        assertFalse("derau", noise.detectWith(detector).any { it.sure })
        assertEquals("polos", emptyList<IconMatch>(), Picture(1280, 720, IntArray(1280 * 720) { -0x1000000 }).detectWith(detector))
    }

    @Test
    fun `ukuran gambar yang aneh tidak membuatnya gagal`() {
        for ((width, height) in listOf(1 to 1, 40 to 1080, 1080 to 40, 1080 to 1920, 3000 to 700)) {
            original.resized(width, height).detectWith(detector)
        }
    }

    @Test
    fun `tombol + yang keluar layar tidak dilaporkan`() {
        // Pusat S1 di x 80, jadi tombol + miliknya jatuh di sekitar x -15.
        val matches = original.moving(HudIcon.SKILL1, 80, 80, 600).detectWith(detector)
        assertTrue(matches.any { it.icon == HudIcon.SKILL1 && it.sure })
        assertFalse(matches.any { it.icon == HudIcon.PLUS1 })
        for (match in matches) assertTrue("${match.icon}", match.x in 0f..1f && match.y in 0f..1f)
    }

    @Test(expected = IOException::class)
    fun `berkas pola yang terpotong ditolak`() {
        HudDetector(byteArrayOf(2, 0, 5))
    }

    private companion object {
        val original by lazy { Picture.original() }
    }
}
