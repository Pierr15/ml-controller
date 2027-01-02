package id.mlcontroller.pad

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class ProfileFileTest {
    private val phone = DefaultLayout.create(1612, 720)
    private val custom = phone.copy(background = PadBackground(BackgroundKind.CUSTOM, 0.3f))
    private val one = listOf(NamedLayout("Utama", phone))
    private val several = one + NamedLayout("Mage \uD83D\uDD25", custom) + NamedLayout("Kosong", phone.copy(controls = emptyList()))

    /** Berkas ekspor dengan satu bagian diubah. */
    private fun broken(from: List<NamedLayout> = several, change: JSONObject.() -> Unit) =
        JSONObject(ProfileFile.write(from)).apply(change).toString()

    private fun JSONObject.layoutAt(index: Int) = getJSONArray("profil").getJSONObject(index).getJSONObject("layout")

    private fun assertBroken(text: String) {
        val error = assertThrows(text.take(200), JSONException::class.java) { ProfileFile.read(text) }
        assertFalse(text.take(200), error is NewerFileException)
    }

    @Test
    fun `satu profil dan semua profil kembali utuh`() {
        assertEquals(one, ProfileFile.read(ProfileFile.write(one)))
        assertEquals(several, ProfileFile.read(ProfileFile.write(several)))
        assertEquals(several, ProfileFile.read(ProfileFile.write(several).byteInputStream()))
    }

    @Test
    fun `impor menambah ke daftar tanpa mengubah profil yang ada`() {
        val before = Profiles.first(custom).add("Tank", phone).use(2)
        val after = before.addAll(ProfileFile.read(ProfileFile.write(several)))
        assertEquals(before.all, after.all.take(2))
        assertEquals(before.active, after.active)
        assertEquals(listOf("Utama (2)", "Mage \uD83D\uDD25", "Kosong"), after.all.drop(2).map { it.name })
        assertEquals(several.map { it.layout }, after.all.drop(2).map { it.layout })
        assertEquals(after.all.size, after.all.map { it.id }.toSet().size)
    }

    @Test
    fun `mengimpor berkas yang sama dua kali tidak menimpa hasil yang pertama`() {
        val once = Profiles.first(phone).addAll(several)
        val twice = once.addAll(several)
        assertEquals(once.all, twice.all.take(once.all.size))
        assertEquals(twice.all.size, twice.all.map { it.name }.toSet().size)
    }

    @Test
    fun `pilihan latar ikut tetapi gambarnya tidak`() {
        val text = ProfileFile.write(listOf(NamedLayout("A", custom)))
        assertEquals(custom.background, ProfileFile.read(text).single().layout.background)
        assertTrue("ada isi yang bukan layout: ${text.length} huruf", text.length < 20_000)
    }

    @Test
    fun `berkas lain dan berkas yang terpotong ditolak`() {
        val whole = ProfileFile.write(several)
        val files = listOf("", " ", "null", "[]", "{}", "bukan json", "\u0000\u0001", phone.toJson(), Profiles.first(phone).toJson())
        for (text in files) assertBroken(text)
        for (length in 1 until whole.length - 1 step 97) assertBroken(whole.take(length))
    }

    @Test
    fun `satu profil yang rusak menolak seluruh berkas`() {
        assertBroken(broken { layoutAt(1).remove("batal") })
        assertBroken(broken { layoutAt(1).getJSONArray("tombol").getJSONObject(3).put("jenis", "makro") })
        assertBroken(broken { layoutAt(1).getJSONArray("tombol").getJSONObject(3).put("x", "kiri") })
        assertBroken(broken { layoutAt(1).getJSONArray("tombol").getJSONObject(3).put("x", "NaN") })
        assertBroken(broken { layoutAt(1).getJSONArray("tombol").getJSONObject(3).put("id", 1) })
        assertBroken(broken { layoutAt(1).getJSONObject("latar").put("jenis", "video") })
        assertBroken(broken { getJSONArray("profil").getJSONObject(2).remove("nama") })
        assertBroken(broken { getJSONArray("profil").put(2, "teks") })
        assertBroken(broken { put("profil", JSONArray()) })
        assertBroken(broken { remove("versi") })
    }

    @Test
    fun `angka di luar batas dijepit seperti layout biasa`() {
        val text = broken(one) { layoutAt(0).getJSONArray("tombol").getJSONObject(0).put("x", 9).put("r", 1e300) }
        val control = ProfileFile.read(text).single().layout.controls.first()
        assertEquals(1f, control.x)
        assertEquals(PadControl.RADIUS_RANGE.endInclusive, control.radius)
    }

    @Test
    fun `berkas dari aplikasi yang lebih baru dibedakan dari yang rusak`() {
        assertThrows(NewerFileException::class.java) { ProfileFile.read(broken { put("versi", 2) }) }
    }

    @Test
    fun `berkas besar ditolak tanpa dibaca sampai habis`() {
        var given = 0L
        val endless = object : InputStream() {
            override fun read() = '{'.code

            override fun read(target: ByteArray, offset: Int, length: Int): Int {
                target.fill('{'.code.toByte(), offset, offset + length)
                given += length
                return length
            }
        }
        assertThrows(JSONException::class.java) { ProfileFile.read(endless) }
        assertEquals(ProfileFile.MAX_BYTES + 1L, given)
    }

    @Test
    fun `isi yang datang sepotong-sepotong tetap terbaca utuh`() {
        val slow = object : ByteArrayInputStream(ProfileFile.write(several).encodeToByteArray()) {
            override fun read(target: ByteArray, offset: Int, length: Int) = super.read(target, offset, minOf(length, 7))
        }
        assertEquals(several, ProfileFile.read(slow))
    }

    @Test
    fun `daftar yang penuh dengan banyak tombol tetap bisa diimpor lagi`() {
        val crowded = phone.copy(controls = List(60) { phone.controls[it % phone.controls.size].copy(id = it + 1) })
        val many = List(Profiles.MAX) { NamedLayout("Profil $it", crowded) }
        assertEquals(many, ProfileFile.read(ProfileFile.write(many).byteInputStream()))
        assertBroken(ProfileFile.write(many + one))
    }

    @Test
    fun `nama berkas aman di penyimpanan mana pun`() {
        assertEquals("ML-Controller-Utama.json", ProfileFile.nameFor("Utama"))
        assertEquals("ML-Controller-Mage-(2).json", ProfileFile.nameFor("Mage (2)"))
        assertEquals("ML-Controller-a-b-c.json", ProfileFile.nameFor("../a/b:c*?"))
        assertEquals("ML-Controller-profil.json", ProfileFile.nameFor("\uD83D\uDD25"))
    }
}
