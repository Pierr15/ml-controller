package id.mlcontroller.store

import id.mlcontroller.pad.PadLayout
import id.mlcontroller.pad.Profiles
import org.json.JSONException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** Menyimpan semua profil layout di [dir], penyimpanan pribadi aplikasi. */
class LayoutStore(private val dir: File) {
    private val file = File(dir, "profil.json")

    /** Seperti yang terakhir berhasil disimpan. */
    var profiles: Profiles = load()
        private set

    /** @throws IOException kalau gagal ditulis; [profiles] dan berkasnya tidak berubah. */
    fun save(next: Profiles) {
        val temp = File(dir, file.name + ".tmp")
        FileOutputStream(temp).use {
            it.write(next.toJson().encodeToByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE)
        profiles = next
    }

    private fun load(): Profiles {
        if (!file.exists()) return fromSingleLayout()
        return try {
            Profiles.fromJson(file.readText())
        } catch (_: IOException) {
            setAside()
        } catch (_: JSONException) {
            setAside()
        }
    }

    /** Yang tidak terbaca disisihkan, supaya tidak tertimpa saat menyimpan berikutnya. */
    private fun setAside(): Profiles {
        file.renameTo(File(dir, file.name + ".rusak"))
        return fromSingleLayout()
    }

    /**
     * Sampai 1.8.x hanya ada satu layout, di layout.json. Berkas itu dibiarkan, jadi tidak ada yang hilang kalau
     * pemindahannya terputus. Di Android 9 dan 10, penulisan yang terputus meninggalkan isi terakhir yang utuh di .bak.
     */
    private fun fromSingleLayout(): Profiles {
        val old = listOf("layout.json.bak", "layout.json").map { File(dir, it) }.firstOrNull(File::exists)
        return Profiles.first(
            try {
                old?.let { PadLayout.fromJson(it.readText()) }
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            },
        )
    }
}
