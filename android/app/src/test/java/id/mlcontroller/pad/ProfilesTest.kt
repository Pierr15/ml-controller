package id.mlcontroller.pad

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {
    private val phone = DefaultLayout.create(1612, 720)
    private val other = phone.copy(background = PadBackground(BackgroundKind.LIVE, 0.2f))
    private val first = Profiles.first(phone)

    private val Profiles.names get() = all.map { it.name }

    @Test
    fun `daftar profil kembali utuh dari berkas`() {
        val profiles = first.add("Tank", other).add("Belum diatur", null).use(2)
        assertEquals(profiles, Profiles.fromJson(profiles.toJson()))
        assertNull(Profiles.fromJson(profiles.toJson()).all.last().layout)
    }

    @Test
    fun `menambah dan menduplikat tidak mengganti yang sedang dipakai`() {
        val profiles = first.add("Tank", other).duplicate(1)
        assertEquals(first.active, profiles.active)
        assertEquals(listOf(phone, other, phone), profiles.all.map { it.layout })
    }

    @Test
    fun `layout yang disimpan masuk ke profil yang sedang dipakai saja`() {
        val profiles = first.duplicate(1).use(2).withLayout(other)
        assertEquals(listOf(phone, other), profiles.all.map { it.layout })
    }

    @Test
    fun `nama yang sudah dipakai diberi nomor`() {
        val profiles = first.add("utama", other).duplicate(1).duplicate(3)
        assertEquals(listOf("Utama", "utama (2)", "Utama (3)", "Utama (4)"), profiles.names)
        assertEquals("Tank", profiles.rename(2, "  Tank\n ").all[1].name)
        assertEquals("Utama (2)", profiles.rename(2, "Utama").all[1].name)
        assertEquals("nama sendiri boleh dipakai lagi", "UTAMA", first.rename(1, "UTAMA").active.name)
    }

    @Test
    fun `nama dirapikan dan dibatasi`() {
        val long = "a".repeat(60)
        val profiles = first.add(long, null).add(long, null).add(" \t ", null)
        assertEquals("a".repeat(Profiles.MAX_NAME), profiles.names[1])
        assertEquals("a".repeat(Profiles.MAX_NAME - 4) + " (2)", profiles.names[2])
        assertEquals("Profil", profiles.names[3])

        val emoji = "a".repeat(Profiles.MAX_NAME - 1) + "\uD83D\uDE00"
        assertEquals("emoji tidak terpotong di tengah", "a".repeat(Profiles.MAX_NAME - 1), first.add(emoji, null).names[1])
    }

    @Test
    fun `menghapus yang sedang dipakai pindah ke sebelahnya`() {
        val profiles = first.add("A", phone).add("B", other)
        assertEquals("B", profiles.use(2).remove(2).active.name)
        assertEquals("A", profiles.use(3).remove(3).active.name)
        assertEquals("Utama", profiles.remove(3).active.name)
    }

    @Test
    fun `profil terakhir tidak bisa dihapus`() {
        assertEquals(first, first.remove(1))
        assertEquals(1, first.add("A", null).remove(1).remove(2).all.size)
    }

    @Test
    fun `id profil yang dihapus tidak dipakai lagi`() {
        val profiles = first.add("A", null).remove(2)
        assertEquals(3, profiles.add("B", null).all.last().id)
        assertEquals(3, Profiles.fromJson(profiles.toJson()).add("B", null).all.last().id)
    }

    @Test
    fun `jumlah profil dibatasi`() {
        val full = first.addAll(List(Profiles.MAX - 1) { NamedLayout("A", phone) })
        assertTrue(first.hasRoom(Profiles.MAX - 1))
        assertTrue(!first.hasRoom(Profiles.MAX) && !full.hasRoom(1))
        assertEquals(Profiles.MAX, full.all.map { it.name }.toSet().size)
    }

    @Test
    fun `id yang tidak ada diabaikan`() {
        for (same in listOf(first.use(9), first.remove(9), first.duplicate(9), first.rename(9, "A"))) assertEquals(first, same)
    }

    @Test
    fun `daftar yang tidak dikenal ditolak`() {
        fun broken(change: JSONObject.() -> Unit) = JSONObject(first.add("A", null).toJson()).apply(change).toString()
        val twins = first.copy(all = first.all + first.all)
        val files = listOf(
            "", "{}", "[]", first.toJson().dropLast(20), twins.toJson(),
            broken { put("versi", 2) }, broken { put("profil", emptyList<Any>()) }, broken { remove("berikutnya") },
        )
        for (text in files) assertThrows(text, JSONException::class.java) { Profiles.fromJson(text) }
    }

    @Test
    fun `profil aktif yang tidak ada diganti yang pertama`() {
        val read = Profiles.fromJson(first.add("A", null).copy(activeId = 7).toJson())
        assertEquals("Utama", read.active.name)
        assertTrue(read.all.size == 2)
    }
}
