package id.mlcontroller.store

import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.DefaultLayout
import id.mlcontroller.pad.PadBackground
import id.mlcontroller.pad.Profiles
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class LayoutStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = folder.root
    private val old = DefaultLayout.create(1612, 720).copy(background = PadBackground(BackgroundKind.CUSTOM, 0.4f))
    private val new = DefaultLayout.create(2400, 1080)

    private fun write(name: String, text: String) = File(dir, name).writeText(text)
    private fun read(name: String) = File(dir, name).readText()

    @Test
    fun `layout lama menjadi profil Utama tanpa berubah`() {
        write("layout.json", old.toJson())
        assertEquals(Profiles.first(old), LayoutStore(dir).profiles)
        assertEquals("Utama", LayoutStore(dir).profiles.active.name)
    }

    @Test
    fun `layout dari sebelum ikon dicatat juga ikut`() {
        val root = JSONObject(old.toJson())
        val controls = root.getJSONArray("tombol")
        for (i in 0 until controls.length()) controls.getJSONObject(i).remove("ikon")
        write("layout.json", root.toString())
        assertEquals(old, LayoutStore(dir).profiles.active.layout)
    }

    @Test
    fun `berkas layout lama tidak disentuh`() {
        write("layout.json", old.toJson())
        val store = LayoutStore(dir)
        store.save(store.profiles.withLayout(new))
        assertEquals(old.toJson(), read("layout.json"))
        assertEquals("yang sudah dipindahkan tidak dibaca dari berkas lama lagi", new, LayoutStore(dir).profiles.active.layout)
    }

    @Test
    fun `penulisan lama yang terputus memakai cadangannya`() {
        write("layout.json", old.toJson().take(100))
        write("layout.json.bak", old.toJson())
        assertEquals(old, LayoutStore(dir).profiles.active.layout)
    }

    @Test
    fun `tanpa layout lama, profil Utama memakai layout awal`() {
        assertNull(LayoutStore(dir).profiles.active.layout)
        write("layout.json", "{rusak")
        assertEquals(Profiles.first(null), LayoutStore(dir).profiles)
        assertEquals("{rusak", read("layout.json"))
    }

    @Test
    fun `setiap penyimpanan terbaca lagi`() {
        val store = LayoutStore(dir)
        for (next in listOf<(Profiles) -> Profiles>({ it.add("Tank", old) }, { it.use(2) }, { it.withLayout(new) }, { it.remove(1) })) {
            store.save(next(store.profiles))
            assertEquals(store.profiles, LayoutStore(dir).profiles)
        }
        assertEquals(listOf("profil.json"), dir.list()?.toList())
    }

    @Test
    fun `penulisan yang terputus tidak mengubah daftar`() {
        val store = LayoutStore(dir)
        store.save(store.profiles.add("Tank", old))
        write("profil.json.tmp", "{\"versi\":1,")
        assertEquals(store.profiles, LayoutStore(dir).profiles)
    }

    @Test
    fun `yang gagal disimpan tidak dianggap berlaku`() {
        val store = LayoutStore(dir)
        store.save(store.profiles.add("Tank", old))
        val before = store.profiles
        File(dir, "profil.json.tmp").mkdir()
        assertThrows(IOException::class.java) { store.save(before.remove(2)) }
        assertEquals(before, store.profiles)
        assertEquals(before, LayoutStore(dir).profiles)
    }

    @Test
    fun `daftar yang rusak disisihkan, lalu kembali ke layout lama`() {
        write("layout.json", old.toJson())
        write("profil.json", "{\"versi\":1")
        val store = LayoutStore(dir)
        assertEquals(Profiles.first(old), store.profiles)
        store.save(store.profiles.add("Tank", new))
        assertEquals("{\"versi\":1", read("profil.json.rusak"))
        assertEquals(2, LayoutStore(dir).profiles.all.size)
        assertFalse(File(dir, "profil.json.tmp").exists())
    }
}
