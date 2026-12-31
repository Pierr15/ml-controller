package id.mlcontroller.store

import android.content.Context
import androidx.core.content.edit
import id.mlcontroller.link.ServerAddress

/** Alamat dan kode terakhir, supaya aplikasi bisa menyambung lagi setelah ditutup sistem. */
class SavedAddress(context: Context) {
    private val prefs = context.getSharedPreferences("sambungan", Context.MODE_PRIVATE)

    fun load(): ServerAddress? {
        val hosts = prefs.getString("alamat", null)?.split(',') ?: return null
        return ServerAddress(hosts, prefs.getInt("port", ServerAddress.DEFAULT_PORT), prefs.getString("kode", "").orEmpty())
    }

    fun save(address: ServerAddress) {
        prefs.edit {
            putString("alamat", address.hosts.joinToString(","))
            putInt("port", address.port)
            putString("kode", address.code)
        }
    }

    /** Kode yang ditolak server tidak dicoba lagi; alamatnya tetap berguna. */
    fun forgetCode() = prefs.edit { remove("kode") }
}
