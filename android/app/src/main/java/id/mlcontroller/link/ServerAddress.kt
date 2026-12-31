package id.mlcontroller.link

import java.net.URI
import java.util.Locale

/** Alamat server di PC. [hosts] berisi semua alamat IP PC itu; yang pertama menjawab dipakai. */
data class ServerAddress(val hosts: List<String>, val port: Int, val code: String) {

    fun url(host: String) = "ws://$host:$port/?v=${Wire.VERSION}&kode=$code"

    companion object {
        const val DEFAULT_PORT = 8765
        const val CODE_LENGTH = 6

        private val HOST = Regex("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?")
        private val CODE = Regex("[0-9A-Z]{$CODE_LENGTH}")

        /** Baca teks QR dari terminal server. Null kalau QR itu bukan milik ML Controller. */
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
            return if (HOST.matches(host) && port in 1..65535) host to port else null
        }

        fun parseCode(text: String): String? =
            text.filterNot { it.isWhitespace() }.uppercase(Locale.ROOT).takeIf { CODE.matches(it) }
    }
}
