package id.mlcontroller.pad

import id.mlcontroller.link.Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TouchRouterTest {
    private data class Sent(val action: Int, val id: Int, val x: Float, val y: Float)

    // Oppo A38 lanskap; tombol sengaja tidak berada di tempat yang sama dengan titik tujuannya.
    private val width = 1612
    private val height = 720
    private val aspect = 1920f / 1080f

    private val stick = PadControl(1, ControlKind.JOYSTICK, "Gerak", 0.2f, 0.5f, 0.2f, 0.12f, 0.78f, travel = 0.15f)
    private val skill = PadControl(2, ControlKind.DRAG, "S1", 0.8f, 0.8f, 0.08f, 0.76f, 0.87f)
    private val fast = PadControl(3, ControlKind.DRAG, "S2", 0.6f, 0.8f, 0.08f, 0.5f, 0.5f, sensitivity = 2f)
    private val recall = PadControl(4, ControlKind.TAP, "Recall", 0.5f, 0.2f, 0.06f, 0.51f, 0.89f)

    private val sent = mutableListOf<Sent>()
    private val router = TouchRouter { action, id, x, y -> sent += Sent(action, id, x, y) }

    private val hud = HudMapping(width.toFloat(), height.toFloat(), aspect)
    private val margins = TouchRouter.Margins(hit = 24f, edge = 56f)

    private fun px(control: PadControl) = control.x * width
    private fun py(control: PadControl) = control.y * height

    private fun assertSent(index: Int, action: Int, id: Int, x: Float, y: Float) {
        val actual = sent[index]
        assertEquals("aksi ke-$index", action, actual.action)
        assertEquals("jari ke-$index", id, actual.id)
        assertEquals("x ke-$index", x, actual.x, 1e-4f)
        assertEquals("y ke-$index", y, actual.y, 1e-4f)
    }

    @Before
    fun setUp() {
        router.configure(listOf(stick, skill, fast, recall), width, height, aspect, hud, margins)
    }

    @Test
    fun `tap menekan dan melepas di titik tujuan, geseran diabaikan`() {
        router.down(0, px(recall) + 12, py(recall) - 7)
        router.move(0, px(recall) + 200, py(recall) + 90)
        router.up(0)
        assertEquals(2, sent.size)
        assertSent(0, Wire.DOWN, 0, 0.51f, 0.89f)
        assertSent(1, Wire.UP, 0, 0.51f, 0.89f)
    }

    @Test
    fun `geser dihitung dari titik sentuh pertama, bukan dari pusat tombol`() {
        val startX = px(skill) + 20
        val startY = py(skill) - 15
        router.down(3, startX, startY)
        router.move(3, startX + 72, startY - 144)
        router.up(3)
        assertSent(0, Wire.DOWN, 3, 0.76f, 0.87f)
        // 72 px = 0,1 tinggi HP = 0,1 tinggi ML = 108 px ML mendatar
        assertSent(1, Wire.MOVE, 3, 0.76f + 0.1f / aspect, 0.87f - 0.2f)
        assertSent(2, Wire.UP, 3, 0.76f + 0.1f / aspect, 0.87f - 0.2f)
    }

    @Test
    fun `sensitivitas mengalikan jarak tanpa mengubah arah`() {
        router.down(0, px(fast), py(fast))
        router.move(0, px(fast) - 36, py(fast) + 72)
        assertSent(1, Wire.MOVE, 0, 0.5f - 0.1f / aspect, 0.5f + 0.2f)
    }

    @Test
    fun `area batal tercapai tepat di titik yang ditunjukkan ke pemakai`() {
        for (control in listOf(skill, fast)) {
            sent.clear()
            router.down(0, px(control) + 5, py(control) + 9)
            val (fingerX, fingerY) = router.fingerFor(router.gripOf(control)!!, 0.83f, 0.2f)
            router.move(0, fingerX, fingerY)
            assertSent(1, Wire.MOVE, 0, 0.83f, 0.2f)
            router.up(0)
        }
    }

    @Test
    fun `di tepi layar ML geseran dipendekkan tanpa mengubah arah`() {
        // Titik tujuan S1 (0,76; 0,87): ke kanan bawah 45 derajat, tepi bawah tercapai lebih dulu.
        router.down(0, px(skill), py(skill))
        router.move(0, px(skill) + 500, py(skill) + 500)
        assertSent(1, Wire.MOVE, 0, 0.76f + 0.13f / aspect, 1f)
        // Lurus ke kiri sejauh-jauhnya: y tidak boleh ikut berubah.
        router.move(0, px(skill) - 5000, py(skill))
        assertSent(2, Wire.MOVE, 0, 0f, 0.87f)
    }

    @Test
    fun `joystick turun di pusat walau jari mendarat meleset, lalu mengikuti arah geser`() {
        val radius = stick.radius * height
        val startX = px(stick) + radius * 0.7f
        val startY = py(stick) + radius * 0.4f
        router.down(0, startX, startY)
        assertSent(0, Wire.DOWN, 0, 0.12f, 0.78f)
        router.move(0, startX, startY - radius / 2)
        assertSent(1, Wire.MOVE, 0, 0.12f, 0.78f - 0.075f)
        router.move(0, startX + radius / 2, startY)
        assertSent(2, Wire.MOVE, 0, 0.12f + 0.075f / aspect, 0.78f)
        router.move(0, startX, startY)
        assertSent(3, Wire.MOVE, 0, 0.12f, 0.78f)
    }

    @Test
    fun `joystick dibatasi ke jarak penuh, arahnya tetap`() {
        val radius = stick.radius * height
        router.down(0, px(stick), py(stick))
        router.move(0, px(stick) + 3 * radius, py(stick) + 4 * radius)
        assertSent(1, Wire.MOVE, 0, 0.12f + 0.15f * 0.6f / aspect, 0.78f + 0.15f * 0.8f)
    }

    @Test
    fun `joystick dan skill bersamaan`() {
        router.down(0, px(stick), py(stick))
        router.down(1, px(skill), py(skill))
        router.move(0, px(stick) + 30, py(stick))
        router.move(1, px(skill), py(skill) - 30)
        router.up(1)
        router.move(0, px(stick) + 40, py(stick))
        assertEquals(listOf(0, 1, 0, 1, 1, 0), sent.map { it.id })
        assertEquals(1, router.active.size)
    }

    @Test
    fun `satu tombol hanya dipegang satu jari`() {
        router.down(0, px(skill), py(skill))
        router.down(1, px(skill) + 5, py(skill))
        router.move(1, px(skill) + 50, py(skill))
        router.up(1)
        assertEquals(1, sent.size)
    }

    @Test
    fun `lepas semua mengangkat tiap jari sekali, jari lama tidak hidup lagi`() {
        router.down(0, px(stick), py(stick))
        router.down(1, px(skill), py(skill))
        router.move(1, px(skill), py(skill) - 72)
        sent.clear()

        router.releaseAll()
        assertEquals(2, sent.size)
        assertSent(1, Wire.UP, 1, 0.76f, 0.77f)

        router.move(0, px(stick) + 50, py(stick))
        router.move(1, px(skill) + 50, py(skill))
        router.up(0)
        router.releaseAll()
        assertEquals(2, sent.size)
        assertTrue(router.active.isEmpty())
    }

    @Test
    fun `ganti profil melepas semua jari di titik lama, lalu hanya tekanan baru yang memakai layout baru`() {
        router.down(0, px(stick), py(stick))
        router.down(1, px(skill), py(skill))
        router.releaseAll()
        // Di layout baru, tempat skill yang lama ditempati tombol dengan titik tujuan lain.
        val moved = recall.copy(x = skill.x, y = skill.y)
        router.configure(listOf(moved), width, height, aspect, hud, margins)
        assertTrue(router.active.isEmpty())
        assertEquals(listOf(Wire.UP, Wire.UP), sent.drop(2).map { it.action })
        assertSent(2, Wire.UP, 0, stick.targetX, stick.targetY)
        assertSent(3, Wire.UP, 1, skill.targetX, skill.targetY)

        router.move(1, px(skill) + 50, py(skill))
        router.up(1)
        router.up(0)
        assertEquals("jari lama tidak hidup lagi di layout baru", 4, sent.size)

        router.down(1, px(moved), py(moved))
        assertSent(4, Wire.DOWN, 1, recall.targetX, recall.targetY)
    }

    @Test
    fun `tepi tombol punya kelonggaran`() {
        assertNull(router.hit(10f, 10f))
        val radius = recall.radius * height
        assertEquals(recall, router.hit(px(recall) + radius + 23, py(recall)))
        assertNull(router.hit(px(recall) + radius + 25, py(recall)))
    }

    // ---- di luar tombol ----

    @Test
    fun `ketukan di luar tombol turun dan naik di titik ML yang sama dengan di gambar`() {
        router.down(5, hud.x(0.07f), hud.y(0.12f))
        router.up(5)
        assertEquals(2, sent.size)
        assertSent(0, Wire.DOWN, 5, 0.07f, 0.12f)
        assertSent(1, Wire.UP, 5, 0.07f, 0.12f)
    }

    @Test
    fun `geseran di luar tombol mengikuti jari titik demi titik`() {
        router.down(0, hud.x(0.72f), hud.y(0.3f))
        router.move(0, hud.x(0.62f), hud.y(0.45f))
        router.move(0, hud.x(0.9f), hud.y(0.1f))
        assertSent(1, Wire.MOVE, 0, 0.62f, 0.45f)
        assertSent(2, Wire.MOVE, 0, 0.9f, 0.1f)
    }

    @Test
    fun `geseran melewati celah tengah tetap rata`() {
        val startX = hud.gapStart - 100
        val y = hud.y(0.6f)
        router.down(0, startX, y)
        for (step in 1..40) router.move(0, startX + step * 10, y)
        val steps = sent.zipWithNext { a, b -> b.x - a.x }
        assertEquals(40, steps.size)
        for (step in steps) assertEquals(10 / hud.imageWidth, step, 1e-5f)
    }

    @Test
    fun `ketukan di celah tengah jatuh di tengah layar ML`() {
        for (x in listOf(hud.gapStart, (hud.gapStart + hud.gapEnd) / 2, hud.gapEnd)) {
            sent.clear()
            router.down(0, x, hud.y(0.6f))
            router.up(0)
            assertSent(0, Wire.DOWN, 0, 0.5f, 0.6f)
        }
    }

    @Test
    fun `jari yang keluar dari layar ML menyusuri tepinya, lalu kembali tepat di bawah jari`() {
        router.down(0, hud.x(0.05f), hud.y(0.1f))
        router.move(0, hud.x(0.05f) - 0.2f * hud.imageWidth, hud.y(0.3f))
        assertSent(1, Wire.MOVE, 0, 0f, 0.3f)
        router.move(0, hud.x(0.08f), hud.y(0.2f))
        assertSent(2, Wire.MOVE, 0, 0.08f, 0.2f)
    }

    @Test
    fun `jari yang mendarat sedikit di luar gambar menyentuh tepi ML`() {
        router.down(0, 0f, hud.y(0.2f))
        assertSent(0, Wire.DOWN, 0, 0f, 0.2f)
        // Begitu masuk ke gambar, sentuhannya tepat di bawah jari.
        router.move(0, hud.x(0.02f), hud.y(0.2f))
        assertSent(1, Wire.MOVE, 0, 0.02f, 0.2f)
    }

    @Test
    fun `jempol yang meleset sedikit tetap menekan tombolnya, bukan layar ML`() {
        val edge = px(recall) + recall.radius * height
        assertTrue(router.down(0, edge + 23, py(recall)))
        assertSent(0, Wire.DOWN, 0, recall.targetX, recall.targetY)
        router.up(0)
        assertTrue(router.down(1, edge + 25, py(recall)))
        assertNull(router.gripOf(recall))
    }

    /** Tombol besar dan kecil bersebelahan dengan celah 20 piksel, dan titik di celah itu yang lebih dekat ke yang kecil. */
    private val big = PadControl(10, ControlKind.TAP, "Attack", 0.5f, 0.5f, 0.1f, 0.9f, 0.9f)
    private val small = PadControl(11, ControlKind.TAP, "Turret", 0.5f + (0.14f * height + 20) / width, 0.5f, 0.04f, 0.8f, 0.8f)
    private val nearSmall = px(big) + big.radius * height + 14

    @Test
    fun `meleset di antara dua tombol menekan yang tepinya paling dekat, walau tetangganya lebih besar`() {
        router.configure(listOf(big, small), width, height, aspect, hud, margins)
        assertEquals(small, router.hit(nearSmall, py(big)))
        assertEquals(big, router.hit(px(big) + big.radius * height + 6, py(big)))
    }

    @Test
    fun `tombol yang sedang dipegang tidak menelan tekanan untuk tombol kecil di sebelahnya`() {
        router.configure(listOf(big, small), width, height, aspect, hud, margins)
        router.down(0, px(big), py(big))
        assertTrue(router.down(1, px(big) + big.radius * height + 6, py(big)))
        assertEquals(small, router.gripOf(small)?.control)
        assertFalse(router.down(2, px(big) + 5, py(big)))
    }

    @Test
    fun `jari dari luar yang melewati tombol tidak menekannya, tombolnya tetap bisa ditekan jari lain`() {
        router.down(0, px(recall), py(recall) - 100)
        router.move(0, px(recall), py(recall))
        assertNull(router.gripOf(recall))
        router.down(1, px(recall), py(recall))
        assertSent(2, Wire.DOWN, 1, recall.targetX, recall.targetY)
        assertEquals(recall, router.gripOf(recall)?.control)
    }

    @Test
    fun `jari kedua di tombol yang sedang ditekan tidak jatuh ke layar ML`() {
        router.down(0, px(skill), py(skill))
        assertFalse(router.down(1, px(skill) + 5, py(skill)))
        assertEquals(1, sent.size)
        assertEquals(1, router.active.size)
    }

    @Test
    fun `joystick, skill, dan geser map bersamaan, lalu lepas semua`() {
        router.down(0, px(stick), py(stick))
        router.down(1, px(skill), py(skill))
        router.down(2, hud.x(0.75f), hud.y(0.4f))
        router.move(2, hud.x(0.7f), hud.y(0.35f))
        router.move(0, px(stick) + stick.radius * height, py(stick))
        router.move(1, px(skill), py(skill) - 72)
        assertSent(3, Wire.MOVE, 2, 0.7f, 0.35f)
        assertSent(4, Wire.MOVE, 0, 0.12f + 0.15f / aspect, 0.78f)
        assertSent(5, Wire.MOVE, 1, 0.76f, 0.77f)

        sent.clear()
        router.releaseAll()
        assertEquals(listOf(0, 1, 2), sent.map { it.id })
        assertTrue(sent.all { it.action == Wire.UP })
        assertSent(2, Wire.UP, 2, 0.7f, 0.35f)
        router.move(2, hud.x(0.6f), hud.y(0.3f))
        assertEquals(3, sent.size)
    }

    // ---- mode Layar ML ----

    @Test
    fun `di mode Layar ML setiap titik bingkai sama dengan titik ML, juga di bekas tombol`() {
        val frame = ScreenFrame(width.toFloat(), height.toFloat(), aspect, sideRoom = 120f)
        router.configure(emptyList(), width, height, aspect, frame, margins)
        for ((x, y) in listOf(0f to 0f, 0.5f to 0.5f, 0.92f to 0.85f, 0.12f to 0.78f, 1f to 1f)) {
            sent.clear()
            router.down(0, frame.left + x * frame.imageWidth, frame.top + y * frame.imageHeight)
            router.up(0)
            assertSent(0, Wire.DOWN, 0, x, y)
            assertSent(1, Wire.UP, 0, x, y)
        }
    }

    @Test
    fun `di mode Layar ML jempol yang memegang sisi HP tidak diteruskan`() {
        val frame = ScreenFrame(width.toFloat(), height.toFloat(), aspect, sideRoom = 120f)
        router.configure(emptyList(), width, height, aspect, frame, margins)
        router.down(0, frame.left - 60, 400f)
        router.down(1, width - 20f, 400f)
        assertTrue(sent.isEmpty())
        router.down(2, frame.left - 50, 360f)
        assertSent(0, Wire.DOWN, 2, 0f, 0.5f)
    }
}
