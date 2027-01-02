package id.mlcontroller.pad

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.max

/** Layout bernama. [layout] null selama belum pernah disimpan; yang dipakai layout awal seukuran layar HP. */
data class Profile(val id: Int, val name: String, val layout: PadLayout?)

/**
 * Semua profil dan yang sedang dipakai; selalu ada minimal satu. Setiap perubahan menghasilkan daftar baru, jadi daftar
 * yang lama tetap utuh kalau yang baru gagal disimpan.
 */
data class Profiles(
    val all: List<Profile>,
    val activeId: Int,
    /** Id tidak pernah dipakai ulang: nama berkas gambar latar tiap profil memakai id-nya. */
    val nextId: Int,
) {
    val active: Profile get() = all.first { it.id == activeId }

    fun hasRoom(count: Int) = all.size + count <= MAX

    fun use(id: Int): Profiles = if (all.any { it.id == id }) copy(activeId = id) else this

    /** Ditaruh paling bawah. Nama yang sudah dipakai diberi nomor, jadi profil lama tidak pernah tertimpa. */
    fun add(name: String, layout: PadLayout?): Profiles =
        copy(all = all + Profile(nextId, freeName(name), layout), nextId = nextId + 1)

    fun addAll(imported: List<NamedLayout>): Profiles = imported.fold(this) { all, it -> all.add(it.name, it.layout) }

    fun duplicate(id: Int): Profiles = all.find { it.id == id }?.let { add(it.name, it.layout) } ?: this

    fun rename(id: Int, name: String): Profiles = change(id) { it.copy(name = freeName(name, except = id)) }

    /** Profil terakhir tidak bisa dihapus. Kalau yang dihapus sedang dipakai, penggantinya profil di sebelahnya. */
    fun remove(id: Int): Profiles {
        val index = all.indexOfFirst { it.id == id }
        if (index < 0 || all.size == 1) return this
        val rest = all.filterNot { it.id == id }
        return copy(all = rest, activeId = if (id == activeId) rest[index.coerceAtMost(rest.lastIndex)].id else activeId)
    }

    /** Ganti layout profil yang sedang dipakai. */
    fun withLayout(layout: PadLayout): Profiles = change(activeId) { it.copy(layout = layout) }

    private fun change(id: Int, change: (Profile) -> Profile) = copy(all = all.map { if (it.id == id) change(it) else it })

    private fun freeName(wanted: String, except: Int? = null): String {
        val taken = all.filter { it.id != except }.map { it.name.lowercase() }.toSet()
        val name = tidy(wanted)
        if (name.lowercase() !in taken) return name
        val base = name.replace(NUMBER, "")
        return generateSequence(2) { it + 1 }
            .map { number -> " ($number)".let { base.cut(MAX_NAME - it.length).trimEnd() + it } }
            .first { it.lowercase() !in taken }
    }

    fun toJson(): String = JSONObject()
        .put("versi", FORMAT)
        .put("aktif", activeId)
        .put("berikutnya", nextId)
        .put("profil", JSONArray(all.map(::profileToJson)))
        .toString(2)

    companion object {
        const val FIRST_ID = 1
        const val FIRST_NAME = "Utama"
        const val MAX_NAME = 24

        /** Jauh di atas yang masuk akal dipakai, dan semuanya masih muat di satu berkas ekspor. */
        const val MAX = 100
        private const val FORMAT = 1
        private const val UNNAMED = "Profil"
        private val SPACES = Regex("[\\s\\p{Cntrl}]+")
        private val NUMBER = Regex("(?<=\\S) \\(\\d+\\)$")

        /** Keadaan sebelum ada profil: satu layout, atau belum ada yang tersimpan. */
        fun first(layout: PadLayout?) = Profiles(listOf(Profile(FIRST_ID, FIRST_NAME, layout)), FIRST_ID, FIRST_ID + 1)

        /** @throws JSONException kalau isinya bukan daftar profil yang dikenal. */
        fun fromJson(text: String): Profiles {
            val root = JSONObject(text)
            if (root.getInt("versi") != FORMAT) throw JSONException("versi daftar profil tidak dikenal")

            val items = root.getJSONArray("profil")
            val all = List(items.length()) { profileFromJson(items.getJSONObject(it)) }
            if (all.isEmpty() || all.distinctBy { it.id }.size != all.size) throw JSONException("daftar profil rusak")
            val active = root.getInt("aktif")
            return Profiles(
                all = all,
                activeId = (all.find { it.id == active } ?: all.first()).id,
                nextId = max(root.getInt("berikutnya"), all.maxOf { it.id } + 1),
            )
        }

        private fun profileToJson(profile: Profile) = JSONObject()
            .put("id", profile.id)
            .put("nama", profile.name)
            .put("layout", profile.layout?.let { JSONObject(it.toJson()) } ?: JSONObject.NULL)

        private fun profileFromJson(json: JSONObject) = Profile(
            id = json.getInt("id"),
            name = json.getString("nama"),
            layout = if (json.isNull("layout")) null else PadLayout.fromJson(json.getJSONObject("layout").toString()),
        )

        private fun tidy(name: String) = name.replace(SPACES, " ").trim().cut(MAX_NAME).trimEnd().ifEmpty { UNNAMED }

        /** Emoji terdiri dari dua karakter; kalau terpotong di tengahnya, sisanya tidak terbaca. */
        private fun String.cut(length: Int) = when {
            this.length <= length -> this
            this[length - 1].isHighSurrogate() -> take(length - 1)
            else -> take(length)
        }
    }
}
