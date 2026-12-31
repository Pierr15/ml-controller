package id.mlcontroller.pad

import id.mlcontroller.link.Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenMapTest {
    // Oppo A38, lanskap.
    private val width = 1612
    private val height = 720
    private val hud = HudMapping(width.toFloat(), height.toFloat())
    private val layout = DefaultLayout.create(width, height)

    @Test
    fun `posisi di HP kembali ke titik ML yang sama`() {
        for (control in layout.controls) {
            assertEquals(control.label, control.targetX, hud.xAt(hud.x(control.targetX)), 1e-5f)
            assertEquals(control.label, control.targetY, hud.yAt(hud.y(control.targetY)), 1e-5f)
        }
        for (i in 0..100) assertEquals(i / 100f, hud.xAt(hud.x(i / 100f)), 1e-5f)
    }

    @Test
    fun `dari kiri ke kanan titik ML tidak pernah mundur atau melompat`() {
        val points = (0..width).map { hud.xAt(it.toFloat()) }
        for ((a, b) in points.zipWithNext()) assertTrue(b - a in -1e-6f..1.01f / hud.imageWidth)
    }

    @Test
    fun `layar 16 banding 9 dipetakan utuh tanpa celah`() {
        val full = HudMapping(1920f, 1080f)
        assertEquals(full.gapStart, full.gapEnd, 1e-3f)
        for (x in listOf(0f, 480f, 959f, 961f, 1920f)) assertEquals(x / 1920f, full.xAt(x), 1e-4f)
    }

    /** Titik di screenshot ML 1920x1080 yang tidak punya tombol di layout awal. */
    @Test
    fun `ikon ML tanpa tombol bisa disentuh langsung dengan layout awal`() {
        val icons = mapOf(
            "minimap" to (168 to 168), "gir" to (387 to 77), "suara" to (380 to 155), "mikrofon" to (384 to 243),
            "perbesar" to (389 to 318), "palu" to (474 to 91), "mata" to (1420 to 334), "rune" to (1719 to 282),
            "area batal" to (1601 to 211), "emote" to (1869 to 434), "panah" to (1877 to 530),
            "hero 1" to (1250 to 830), "hero 2" to (1295 to 696), "hero 3" to (1375 to 576),
            "hero 4" to (1486 to 485), "hero 5" to (1607 to 421),
            "regen 1" to (892 to 863), "regen 2" to (973 to 863), "regen 3" to (1054 to 863), "regen 4" to (1135 to 863),
        )
        for ((name, at) in icons) {
            val sent = mutableListOf<Pair<Float, Float>>()
            val router = TouchRouter { action, _, x, y -> if (action == Wire.DOWN) sent += x to y }
            // Kelonggaran PadView pada kepadatan layar 2x.
            router.configure(
                layout.controls, width, height, 16f / 9f, hud,
                TouchRouter.Margins(hit = 24f, edge = 56f),
            )
            val x = at.first / 1920f
            val y = at.second / 1080f
            assertNull("$name tertutup tombol", router.hit(hud.x(x), hud.y(y)))
            router.down(0, hud.x(x), hud.y(y))
            assertEquals("$name tidak diteruskan", 1, sent.size)
            assertEquals(name, x, sent[0].first, 1e-4f)
            assertEquals(name, y, sent[0].second, 1e-4f)
        }
    }

    @Test
    fun `bingkai Layar ML di A38 setinggi layar, di tengah, dan tidak melar`() {
        val frame = ScreenFrame(1612f, 720f, 16f / 9f, sideRoom = 120f)
        assertEquals(1280f, frame.imageWidth, 1e-2f)
        assertEquals(720f, frame.imageHeight, 1e-2f)
        assertEquals(166f, frame.left, 1e-2f)
        assertEquals(0f, frame.top, 1e-2f)
    }

    @Test
    fun `di HP 16 banding 9 bingkai mengecil supaya ikonnya punya tempat`() {
        val frame = ScreenFrame(1280f, 720f, 16f / 9f, sideRoom = 120f)
        assertEquals(120f, frame.left, 1e-2f)
        assertEquals(16f / 9f, frame.imageWidth / frame.imageHeight, 1e-4f)
        assertEquals(720f, frame.top * 2 + frame.imageHeight, 1e-2f)
    }
}
