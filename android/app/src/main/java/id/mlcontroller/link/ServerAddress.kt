package id.mlcontroller.link

import java.net.URI

/** Alamat server di PC. [hosts] berisi semua alamat IP PC itu; yang pertama menjawab dipakai. */
data class ServerAddress(val hosts: List<String>, val port: Int, val code: String) {

    fun url(host: String, phone: PhoneIdentity? = null) =
        "ws://$host:$port/?v=${Wire.VERSION}&kode=$code${phone?.query.orEmpty()}"

    companion object {
        const val DEFAULT_PORT = 8765
        const val CODE_LENGTH = 4

        /** HP ini sendiri. Lewat kabel, PC menaruh port-nya di sini dengan "adb reverse". */
        const val CABLE_HOST = "127.0.0.1"

        private val HOST = Regex("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?")
        private val CODE = Regex("[0-9]{$CODE_LENGTH}")
        private val NUMBERS = Regex("[0-9.]+")

        /** Baca teks QR yang ditampilkan PC. Null kalau QR itu bukan milik ML Controller. */
        fun fromQr(text: String): ServerAddress? {
            val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
            if (uri.scheme != "ws" || uri.host == null) return null

            val query = uri.rawQuery.orEmpty().split('&').associate {
                it.substringBefore('=') to it.substringAfter('=', "")
            }
            val code = parseCode(query["kode"].orEmpty()) ?: return null
            val others = query["lain"].orEmpty().split(',').filter { HOST.matches(it) }
            val port = if (uri.port in 1..65535) uri.port else DEFAULT_PORT
            return ServerAddress((listOf(uri.host) + others).distinct(), port, code)
        }

        /** Baca alamat yang diketik: "192.168.1.3", "192.168.1.3:8765", atau dengan ws:// di depan. */
        fun parseHostPort(text: String): Pair<String, Int>? {
            val plain = text.trim().removePrefix("ws://").substringBefore('/')
            val host = plain.substringBefore(':')
            val port = if (':' in plain) plain.substringAfter(':').toIntOrNull() ?: return null else DEFAULT_PORT
            return if (HOST.matches(host) && isComplete(host) && port in 1..65535) host to port else null
        }

        /** Alamat angka yang belum selesai diketik, misalnya "192.168.1", bukan nama komputer. */
        private fun isComplete(host: String): Boolean {
            if (!NUMBERS.matches(host)) return true
            val parts = host.split('.')
            return parts.size == 4 && parts.all { it.length in 1..3 && it.toInt() <= 255 }
        }

        /** Port bawaan tidak ditampilkan, karena alamat tanpa port juga berarti port itu. */
        fun show(host: String, port: Int) = if (port == DEFAULT_PORT) host else "$host:$port"

        fun parseCode(text: String): String? =
            text.filterNot { it.isWhitespace() }.takeIf { CODE.matches(it) }
    }
}
