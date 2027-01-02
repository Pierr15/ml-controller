package id.mlcontroller.pad

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

data class NamedLayout(val name: String, val layout: PadLayout)

/** Berkasnya dari aplikasi yang lebih baru, jadi bukan rusak. */
class NewerFileException : JSONException("versi berkas ekspor lebih baru")

/** Berkas ekspor: satu profil atau lebih. Pilihan latarnya ikut, gambarnya tidak. */
object ProfileFile {
    /** Cukup untuk [Profiles.MAX] profil yang tombolnya banyak. Yang lebih besar pasti berkas lain, misalnya video. */
    const val MAX_BYTES = 4_000_000

    /** Naikkan juga kalau format [PadLayout] berubah, supaya aplikasi lama menyebut berkasnya lebih baru. */
    private const val FORMAT = 1
    private const val KIND = "profil-ml-controller"
    private val UNSAFE = Regex("[^\\p{L}\\p{N}()_-]+")

    fun write(profiles: List<NamedLayout>): String = JSONObject()
        .put("jenis", KIND)
        .put("versi", FORMAT)
        .put("profil", JSONArray(profiles.map { JSONObject().put("nama", it.name).put("layout", JSONObject(it.layout.toJson())) }))
        .toString(2)

    /**
     * Semua profilnya, atau tidak sama sekali: satu profil yang rusak menolak seluruh berkas.
     *
     * @throws JSONException kalau isinya bukan ekspor profil atau rusak.
     * @throws NewerFileException kalau berkasnya dari aplikasi yang lebih baru.
     */
    fun read(text: String): List<NamedLayout> {
        val root = JSONObject(text)
        if (root.optString("jenis") != KIND) throw JSONException("bukan ekspor profil")
        if (root.getInt("versi") > FORMAT) throw NewerFileException()

        val items = root.getJSONArray("profil")
        if (items.length() !in 1..Profiles.MAX) throw JSONException("jumlah profil tidak wajar: ${items.length()}")
        return List(items.length()) { index ->
            val item = items.getJSONObject(index)
            val layout = PadLayout.fromJson(item.getJSONObject("layout").toString())
            // Tombol dipegang dan diubah lewat id-nya; id kembar membuat dua tombol bergerak bersama.
            if (layout.controls.distinctBy { it.id }.size != layout.controls.size) throw JSONException("id tombol kembar")
            NamedLayout(item.getString("nama"), layout)
        }
    }

    /** @throws IOException kalau [input] tidak bisa dibaca; selebihnya seperti [read] untuk teks. */
    fun read(input: InputStream): List<NamedLayout> {
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) break
            size += count
        }
        if (size > MAX_BYTES) throw JSONException("berkas terlalu besar")
        return read(bytes.decodeToString(0, size))
    }

    /** Nama berkas yang diusulkan. Tanda yang dilarang di sebagian penyimpanan diganti. */
    fun nameFor(profile: String): String =
        "ML-Controller-" + profile.replace(UNSAFE, "-").trim('-').ifEmpty { "profil" } + ".json"
}
