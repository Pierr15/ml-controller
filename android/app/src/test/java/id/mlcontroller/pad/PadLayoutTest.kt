package id.mlcontroller.pad

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PadLayoutTest {
    private val phone = DefaultLayout.create(1612, 720)

    private fun PadLayout.named(label: String) = controls.single { it.label == label }

    @Test
    fun `layout tersimpan dan terbaca lagi tanpa berubah`() {
        assertEquals(phone, PadLayout.fromJson(phone.toJson()))
    }

    @Test
    fun `isi yang tidak dikenal ditolak`() {
        for (text in listOf("", "{}", "{\"versi\":2}", phone.toJson().replace("\"tap\"", "\"makro\""))) {
            assertThrows(JSONException::class.java) { PadLayout.fromJson(text) }
        }
    }

    @Test
    fun `angka di luar batas dijepit`() {
        val broken = phone.copy(controls = listOf(phone.controls[0].copy(x = 9f, radius = 4f, sensitivity = 0f)))
        val control = PadLayout.fromJson(broken.toJson()).controls.single()
        assertEquals(1f, control.x)
        assertEquals(PadControl.RADIUS_RANGE.endInclusive, control.radius)
        assertEquals(PadControl.SENSITIVITY_RANGE.start, control.sensitivity)
    }

    @Test
    fun `titik tujuan awal tepat di ikon screenshot`() {
        val expected = mapOf(
            "Gerak" to (234 to 848), "Attack" to (1763 to 914), "S1" to (1467 to 942), "S2" to (1576 to 742),
            "Ulti" to (1779 to 637), "Spell" to (1284 to 963), "Recall" to (980 to 963), "Regen" to (1132 to 963),
        )
        for ((label, point) in expected) {
            val control = phone.named(label)
            assertEquals(label, point.first.toFloat(), control.targetX * 1920, 0.01f)
            assertEquals(label, point.second.toFloat(), control.targetY * 1080, 0.01f)
        }
    }

    @Test
    fun `tiap jenis tombol memakai cara kerja yang benar`() {
        val kinds = phone.controls.groupBy({ it.kind }, { it.label })
        assertEquals(listOf("Gerak"), kinds[ControlKind.JOYSTICK])
        assertTrue(kinds.getValue(ControlKind.DRAG).containsAll(listOf("Attack", "S1", "S2", "Ulti", "Spell")))
        assertTrue(kinds.getValue(ControlKind.TAP).containsAll(listOf("Recall", "Regen", "Item", "+1", "+2", "+Ulti")))
    }

    @Test
    fun `semua tombol utuh di layar dan pusatnya tidak saling tertutup`() {
        for ((width, height) in listOf(1612 to 720, 1920 to 1080, 2400 to 1080, 1280 to 800)) {
            val controls = DefaultLayout.create(width, height).controls
            for (control in controls) {
                val radius = control.radius * height
                val x = control.x * width
                val y = control.y * height
                assertTrue("${control.label} di $width×$height", x - radius >= 0 && x + radius <= width)
                assertTrue("${control.label} di $width×$height", y - radius >= 0 && y + radius <= height)
            }
            for (a in controls) for (b in controls) if (a.id < b.id) {
                val distance = hypot((a.x - b.x) * width, (a.y - b.y) * height)
                val larger = maxOf(a.radius, b.radius) * height
                assertTrue("${a.label} dan ${b.label} di $width×$height", distance > larger)
            }
        }
    }

    @Test
    fun `di Oppo A38 setiap tombol menutupi ikonnya di latar screenshot`() {
        val hud = HudMapping(1612f, 720f)
        for (control in phone.controls) {
            val offset = hypot(control.x * 1612 - hud.x(control.targetX), control.y * 720 - hud.y(control.targetY))
            assertTrue("${control.label} bergeser $offset px", offset < control.radius * 720 / 2)
        }
    }

    @Test
    fun `di Oppo A38 tidak ada tombol yang bersinggungan`() {
        for (a in phone.controls) for (b in phone.controls) if (a.id < b.id) {
            val distance = hypot((a.x - b.x) * 1612, (a.y - b.y) * 720)
            assertTrue("${a.label} dan ${b.label}", distance >= (a.radius + b.radius) * 720)
        }
    }

    @Test
    fun `di layar lebar kedua kelompok menempel ke tepinya, jarak antar tombol tetap`() {
        val hud = HudMapping(1612f, 720f)
        val scale = 720f / 1080f
        assertEquals(43.2f, hud.inset, 0.1f)
        assertEquals(hud.inset + 234 * scale, hud.x(234 / 1920f), 0.1f)
        assertEquals(1612 - hud.inset - (1920 - 1763) * scale, hud.x(1763 / 1920f), 0.1f)
        assertEquals((1576 - 1467) * scale, hud.x(1576 / 1920f) - hud.x(1467 / 1920f), 0.1f)
        assertTrue(hud.gapEnd > hud.gapStart)
    }

    @Test
    fun `di layar 16 banding 9 posisinya sama persis dengan screenshot`() {
        val hud = HudMapping(1280f, 720f)
        assertEquals(0f, hud.inset)
        assertEquals(hud.gapStart, hud.gapEnd, 0.01f)
        assertEquals(1280 * 0.3f, hud.x(0.3f), 0.01f)
        assertEquals(1280 * 0.7f, hud.x(0.7f), 0.01f)
    }

    @Test
    fun `editor tidak mengubah layout tersimpan`() {
        val editor = LayoutEditor(phone)
        editor.select(phone.named("S1").id)
        editor.updateSelected { it.copy(label = "Skill", x = 0.5f) }
        assertTrue(editor.changed)
        assertEquals("Skill", editor.selected?.label)
        assertEquals("S1", phone.control(editor.selectedId)?.label)
    }

    @Test
    fun `tambah, hapus, dan kembali ke awal`() {
        val editor = LayoutEditor(phone)
        editor.setBackground(PadBackground(BackgroundKind.SCREENSHOT, 0.4f))
        editor.add(phone.controls[0].copy(id = 1, label = "Baru"))
        assertEquals(phone.controls.size + 1, editor.layout.controls.size)
        assertEquals("id tidak boleh bentrok", editor.layout.controls.size, editor.layout.controls.map { it.id }.toSet().size)
        assertEquals("Baru", editor.selected?.label)

        editor.removeSelected()
        assertNull(editor.selected)
        assertEquals(phone.controls, editor.layout.controls)

        editor.select(999)
        assertNull(editor.selectedId)
        editor.reset(phone)
        assertEquals(BackgroundKind.SCREENSHOT, editor.layout.background.kind)
        assertFalse(LayoutEditor(phone).changed)
    }

    @Test
    fun `setiap jenis latar kembali utuh dari berkas`() {
        for (kind in BackgroundKind.entries) {
            val layout = phone.copy(background = PadBackground(kind, 0.25f))
            assertEquals(layout.background, PadLayout.fromJson(layout.toJson()).background)
        }
    }

    // ---- ikon tiap tombol ----

    /** Berkas seperti yang ditulis sebelum 1.3.0: tanpa catatan ikon. */
    private fun PadLayout.toOldJson(): String {
        val root = JSONObject(toJson())
        val controls = root.getJSONArray("tombol")
        for (i in 0 until controls.length()) controls.getJSONObject(i).remove("ikon")
        return root.toString()
    }

    @Test
    fun `layout lama tetap terbaca dan ikonnya dikenali`() {
        assertEquals(phone, PadLayout.fromJson(phone.toOldJson()))
    }

    @Test
    fun `di layout lama, tombol yang hanya diganti labelnya atau hanya digeser tujuannya tetap dikenali`() {
        val renamed = phone.named("S1").copy(label = "Panah")
        val moved = phone.named("Recall").copy(targetX = 0.3f, targetY = 0.2f)
        val read = PadLayout.fromJson(phone.copy(controls = listOf(renamed, moved)).toOldJson())
        assertEquals(listOf(HudIcon.SKILL1, HudIcon.RECALL), read.controls.map { it.icon })
    }

    @Test
    fun `di layout lama, tombol yang fungsinya ditukar tidak ditebak ikonnya`() {
        // Ulti dijadikan S3, dan Ekstra dijadikan Ulti: menebak dari id akan mengarahkan keduanya ke ikon yang salah.
        val third = phone.named("Ulti").copy(label = "S3", targetX = 0.3f, targetY = 0.2f)
        val extra = phone.named("Ekstra")
        val ultimate = extra.copy(label = "Ulti", targetX = phone.named("Ulti").targetX, targetY = phone.named("Ulti").targetY)
        val read = PadLayout.fromJson(phone.copy(controls = listOf(third, ultimate, phone.named("Kumpul"))).toOldJson())
        assertEquals(listOf(null, null, HudIcon.CALL_GATHER), read.controls.map { it.icon })
    }

    @Test
    fun `di layout lama, id yang dipakai ulang setelah tombol terakhir dihapus tidak dianggap bawaan`() {
        val kept = phone.controls.take(17)
        val own = (18..21).map { phone.controls[0].copy(id = it, label = "Baru", targetX = 0.45f, targetY = 0.4f, icon = null) }
        val read = PadLayout.fromJson(phone.copy(controls = kept + own).toOldJson())
        assertEquals(kept.map { it.icon } + List(4) { null }, read.controls.map { it.icon })
    }

    @Test
    fun `di layout lama, tombol buatan sendiri tidak dianggap tombol bawaan`() {
        val last = phone.controls.last()
        val reusedId = last.copy(label = "Baru", targetX = 0.4f, targetY = 0.4f, icon = null)
        val extra = last.copy(id = 20, label = "S1", icon = null)
        val read = PadLayout.fromJson(phone.copy(controls = listOf(reusedId, extra)).toOldJson())
        assertEquals(listOf(null, null), read.controls.map { it.icon })
    }

    @Test
    fun `tombol buatan sendiri tetap tanpa ikon setelah disimpan`() {
        val own = phone.controls[2].copy(icon = null)
        assertNull(PadLayout.fromJson(phone.copy(controls = listOf(own)).toJson()).controls.single().icon)
    }

    @Test
    fun `ikon dari versi yang lebih baru tidak membuat layout ditolak`() {
        val read = PadLayout.fromJson(phone.toJson().replace("\"recall\"", "\"belumada\""))
        assertEquals(phone.controls.size, read.controls.size)
        assertNull(read.named("Recall").icon)
    }

    @Test
    fun `hasil deteksi hanya mengubah titik tujuan, jarak joystick, dan area batal`() {
        val own = phone.named("Item").copy(id = 40, label = "Sendiri", icon = null)
        val start = phone.copy(controls = phone.controls + own)
        val editor = LayoutEditor(start)
        editor.aimAt(
            listOf(
                IconMatch(HudIcon.SKILL1, 0.6f, 0.7f, 1.3f, sure = true),
                IconMatch(HudIcon.MOVE, 0.2f, 0.8f, 1.2f, sure = true),
                IconMatch(HudIcon.CANCEL, 0.5f, 0.1f, 0.8f, sure = false),
            ),
        )
        val after = editor.layout
        assertEquals(phone.named("S1").copy(targetX = 0.6f, targetY = 0.7f), after.named("S1"))
        val travel = PadControl.DEFAULT_TRAVEL * 1.2f
        assertEquals(phone.named("Gerak").copy(targetX = 0.2f, targetY = 0.8f, travel = travel), after.named("Gerak"))
        assertEquals(CancelArea(0.5f, 0.1f, phone.cancel.radius * 0.8f), after.cancel)

        val untouched = start.controls.filterNot { it.label == "S1" || it.label == "Gerak" }
        assertEquals(untouched, after.controls.filterNot { it.label == "S1" || it.label == "Gerak" })
        assertEquals(after, PadLayout.fromJson(after.toJson()))
    }

    @Test
    fun `jarak geser tombol skill yang dijadikan joystick tidak ikut diubah deteksi`() {
        val own = phone.named("S1").copy(kind = ControlKind.JOYSTICK, travel = 0.08f)
        val editor = LayoutEditor(phone.copy(controls = listOf(own)))
        editor.aimAt(listOf(IconMatch(HudIcon.SKILL1, 0.6f, 0.7f, 1f, sure = true)))
        assertEquals(own.copy(targetX = 0.6f, targetY = 0.7f), editor.layout.controls.single())
    }

    @Test
    fun `deteksi tanpa hasil tidak mengubah apa pun`() {
        val editor = LayoutEditor(phone)
        editor.aimAt(emptyList())
        assertFalse(editor.changed)
    }

    @Test
    fun `setiap ikon kecuali area batal punya tepat satu tombol bawaan`() {
        assertEquals(HudIcon.entries.toSet() - HudIcon.CANCEL, phone.controls.map { it.icon }.toSet())
        assertEquals(phone.controls.size, phone.controls.map { it.icon }.toSet().size)
        assertEquals(HudIcon.entries.size, HudIcon.entries.map { it.key }.toSet().size)
    }
}
