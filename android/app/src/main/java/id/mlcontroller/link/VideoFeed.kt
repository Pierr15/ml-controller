package id.mlcontroller.link

import id.mlcontroller.video.VideoPacket
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONException
import org.json.JSONObject

/**
 * Koneksi kedua ke PC yang hanya membawa video layar ML, terpisah supaya gambar yang mengantre tidak
 * menahan sentuhan dan ping. Video berjalan selama koneksi ini terbuka.
 *
 * [Listener] dipanggil di thread jaringan.
 */
class VideoFeed internal constructor(client: OkHttpClient, request: Request, private val listener: Listener) {
    interface Listener {
        fun onVideoPacket(packet: VideoPacket)

        /** Tidak akan ada gambar lagi. [problem] berisi alasan dari server, kalau ada. */
        fun onVideoEnded(problem: String?)
    }

    private var problem: String? = null

    private val socket = client.newWebSocket(request, object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            Wire.video(bytes.toByteArray())?.let(listener::onVideoPacket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val message = JSONObject(text)
                if (message.getString("tipe") == "video_gagal") problem = message.optString("pesan")
            } catch (_: JSONException) {
                // Pesan dari versi server yang lebih baru; yang tidak dikenal dilewati.
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            listener.onVideoEnded(problem)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            listener.onVideoEnded(problem)
    })

    fun close() = socket.cancel()
}
