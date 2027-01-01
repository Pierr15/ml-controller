package id.mlcontroller.link

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Jawaban PC atas permintaan kode sesi lewat kabel. */
internal sealed interface CableAnswer {
    data class Code(val code: String) : CableAnswer

    /** PC menjawab, tapi aplikasinya lebih lama dari 1.7.0 dan belum mengenal permintaan ini. */
    data object Unknown : CableAnswer

    data object Silent : CableAnswer
}

/**
 * Meminta kode sesi ke PC lewat kabel, supaya tidak perlu diketik. Kabelnya dikenali PC beberapa detik setelah
 * dicolok, jadi permintaannya diulang selama [limitMs].
 */
internal class CableCode(
    private val port: Int,
    private val limitMs: Long = 8000,
    private val everyMs: Long = 300,
) {
    /** Menahan thread pemanggilnya, yang boleh diinterupsi untuk membatalkan. */
    @Throws(InterruptedException::class)
    fun ask(): CableAnswer {
        val end = System.nanoTime() + limitMs * 1_000_000
        while (true) {
            askOnce()?.let { return it }
            if (System.nanoTime() + everyMs * 1_000_000 >= end) return CableAnswer.Silent
            Thread.sleep(everyMs)
        }
    }

    /** Null kalau layak dicoba lagi: belum ada yang menjawab, atau PC belum mengenali kabelnya. */
    private fun askOnce(): CableAnswer? = try {
        // Proxy WiFi tidak boleh dipakai; alamat ini hanya ada di HP ini sendiri.
        val url = URL("http://${ServerAddress.CABLE_HOST}:$port/kode")
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            // Halaman web tidak bisa mengirim header ini tanpa izin PC, jadi PC hanya menjawab yang membawanya.
            connection.setRequestProperty("X-ML-Controller", "kabel")
            connection.setRequestProperty("Connection", "close")
            when (connection.responseCode) {
                HttpURLConnection.HTTP_UNAVAILABLE -> null
                HttpURLConnection.HTTP_OK -> read(connection.inputStream.bufferedReader().use { it.readText() })
                else -> CableAnswer.Unknown
            }
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        null
    }

    private fun read(body: String): CableAnswer = try {
        ServerAddress.parseCode(JSONObject(body).getString("kode"))?.let(CableAnswer::Code) ?: CableAnswer.Unknown
    } catch (_: JSONException) {
        CableAnswer.Unknown
    }

    private companion object {
        const val TIMEOUT_MS = 2000
    }
}
