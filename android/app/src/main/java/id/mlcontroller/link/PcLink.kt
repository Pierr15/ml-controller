package id.mlcontroller.link

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONException
import org.json.JSONObject
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Pemilik satu-satunya koneksi ke PC. Menyambung ulang sendiri sampai [pause] dipanggil atau
 * server menolak.
 *
 * Fungsi publik dipanggil dari main thread, dan [Listener] juga selalu dipanggil di sana. Bagian
 * bawah kelas ini hanya disentuh di thread "link".
 */
class PcLink(private val phone: PhoneIdentity) {
    interface Listener {
        fun onLinkState(state: LinkState)

        /** Waktu bolak-balik HP → PC → HP. */
        fun onDelay(ms: Int) {}

        /** Sentuhan di MuMu sudah dilepas tanpa diminta; jari yang masih menempel tidak berlaku lagi. */
        fun onTouchesDropped() {}

        /** Aplikasi di MuMu meminta tulisan, atau berhenti memintanya. Bisa dikabarkan beberapa kali. */
        fun onTextWanted(wanted: Boolean) {}
    }

    var state: LinkState = LinkState.Off
        private set

    var listener: Listener? = null
        set(value) {
            field = value
            value?.onLinkState(state)
            if (textWanted) value?.onTextWanted(true)
        }

    /**
     * Aplikasi di MuMu sedang meminta tulisan. Disimpan di sini, karena kabarnya bisa datang selagi layar bermain
     * masih dibuka.
     */
    var textWanted = false
        private set

    /** Alamat yang sedang atau terakhir dipakai. Null selama [connectByCable] masih meminta kodenya. */
    var target: ServerAddress? = null
        private set

    /** Naik setiap [connect], [connectByCable], dan [pause]; kabar dari koneksi sebelumnya tidak boleh mengubah [state]. */
    private var epoch = 0

    /** Permintaan kode yang sedang berjalan, supaya bisa dihentikan. */
    private var asking: Future<*>? = null

    private val main = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("link").apply { start() }.let { Handler(it.looper) }
    private val probes = Executors.newCachedThreadPool()
    private val client = OkHttpClient.Builder()
        .socketFactory(NoDelaySocketFactory)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    /** Terisi hanya setelah server menyapa dengan "halo". */
    @Volatile
    private var live: WebSocket? = null

    @Volatile
    private var lastHeard = 0L

    fun connect(address: ServerAddress) {
        target = address
        val current = nextEpoch()
        show(LinkState.Connecting(problem = null))
        worker.post {
            session = current
            begin(address)
        }
    }

    /**
     * Minta kode sesi ke PC lewat kabel, lalu sambungkan [address] dengan kode itu. Sampai kodenya datang, [state]
     * sudah [LinkState.Connecting] dan [target] masih null.
     */
    fun connectByCable(address: ServerAddress) {
        target = null
        val current = nextEpoch()
        show(LinkState.Connecting(problem = null))
        worker.post {
            session = current
            round++
            closeSocket(polite = true)
        }
        asking = probes.submit {
            val answer = try {
                CableCode(address.port).ask()
            } catch (_: InterruptedException) {
                return@submit
            }
            main.post {
                if (current != epoch) return@post
                when (answer) {
                    is CableAnswer.Code -> connect(address.copy(code = answer.code))
                    CableAnswer.Unknown -> show(LinkState.Refused(Refusal.CODE_NOT_GIVEN))
                    CableAnswer.Silent -> show(LinkState.Connecting(Problem.UNREACHABLE))
                }
            }
        }
    }

    /**
     * Sambung lagi ke alamat terakhir setelah aplikasi dibuka kembali. [remembered] dipakai kalau
     * prosesnya sempat dimatikan sistem selama di latar belakang. Tanpa kode yang utuh tidak dicoba, karena
     * server menghitungnya sebagai salah kode.
     */
    fun resume(remembered: ServerAddress?) {
        val address = target ?: remembered ?: return
        if (state == LinkState.Off && ServerAddress.parseCode(address.code) != null) connect(address)
    }

    /** Lepas semua sentuhan dan tutup koneksi. Alamatnya diingat untuk [resume]. */
    fun pause() {
        if (state == LinkState.Off) return
        releaseTouches()
        val current = nextEpoch()
        show(LinkState.Off)
        worker.post {
            session = current
            round++
            closeSocket(polite = true)
        }
    }

    private fun nextEpoch(): Int {
        asking?.cancel(true)
        asking = null
        return ++epoch
    }

    private fun show(next: LinkState) {
        state = next
        if (next !is LinkState.Connected || !next.emulator.ready) textWanted = false // server mengabarkannya lagi
        // Kode yang ditolak jangan dikirim lagi diam-diam oleh [resume]; tiap percobaan mendekatkan ke blokir.
        if (next is LinkState.Refused && next.reason == Refusal.WRONG_CODE) target = null
        listener?.onLinkState(next)
    }

    /** Dipanggil dari main thread untuk setiap MotionEvent, jadi langsung ke antrean kirim OkHttp. */
    fun sendTouches(frame: ByteArray) {
        live?.send(frame.toByteString())
    }

    fun releaseTouches() {
        live?.send(Wire.releaseAll.toByteString())
    }

    /** Ketik [text] di kolom yang aktif di MuMu, lalu tekan Enter. */
    fun type(text: String) {
        live?.send(JSONObject().put("tipe", "ketik").put("teks", text).put("enter", true).toString())
    }

    /** Hapus satu huruf di kolom yang aktif di MuMu. */
    fun erase() {
        live?.send("""{"tipe":"hapus"}""")
    }

    /** [onResult] dipanggil di main thread dengan isi PNG, atau null dan alasan gagalnya. */
    fun requestScreenshot(onResult: (png: ByteArray?, problem: String?) -> Unit) {
        worker.post {
            val socket = live
            if (socket == null) {
                main.post { onResult(null, null) }
                return@post
            }
            val earlier = screenshot
            if (earlier != null) {
                // Masih ada yang di jalan, misalnya dari mode edit yang baru ditutup; satu gambar untuk keduanya.
                screenshot = { png, problem ->
                    earlier(png, problem)
                    onResult(png, problem)
                }
                return@post
            }
            screenshot = onResult
            socket.send("""{"tipe":"screenshot"}""")
            worker.postDelayed(screenshotTimeout, SCREENSHOT_TIMEOUT_MS)
        }
    }

    /** Mulai video layar ML lewat koneksi kedua. Null kalau PC sedang tidak tersambung. */
    fun openVideo(listener: VideoFeed.Listener): VideoFeed? {
        val control = live ?: return null
        val url = control.request().url.newBuilder().encodedPath("/video").build()
        return VideoFeed(client, Request.Builder().url(url).build(), listener)
    }

    // ---- hanya di thread "link" ----

    private var session = 0
    private var address: ServerAddress? = null
    private var pace = RetryPace(hosts = emptyList(), now = 0)
    private var problem: Problem? = null
    private var video = false
    private var keyboard = false
    private var socket: WebSocket? = null

    /** Naik setiap kali percobaan baru dimulai; jawaban dari percobaan lama diabaikan. */
    private var round = 0

    private val delays = ArrayDeque<Long>()
    private var screenshot: ((ByteArray?, String?) -> Unit)? = null
    private val screenshotTimeout = Runnable { finishScreenshot(null, null) }

    private val pulse = object : Runnable {
        override fun run() {
            val socket = live ?: return
            // Screenshot beberapa megabita bisa menahan jawaban ping di belakangnya.
            val patience = if (screenshot != null) SCREENSHOT_TIMEOUT_MS else SILENCE_MS
            if (SystemClock.elapsedRealtime() - lastHeard > patience) {
                retryLater(Problem.LOST)
                return
            }
            socket.send(Wire.ping(SystemClock.elapsedRealtimeNanos()).toByteString())
            worker.postDelayed(this, PING_EVERY_MS)
        }
    }

    private fun begin(address: ServerAddress) {
        this.address = address
        pace = RetryPace(address.hosts, SystemClock.elapsedRealtime())
        problem = null
        startRound()
    }

    private fun startRound() {
        val address = address ?: return
        closeSocket(polite = false)
        val current = ++round
        publishConnecting()
        HostSearch(address.hosts, address.port, probes, worker) { host ->
            when {
                current != round -> Unit
                host == null -> retryLater(Problem.UNREACHABLE)
                else -> open(address.url(host, phone), current)
            }
        }.start()
    }

    private fun open(url: String, current: Int) {
        val request = Request.Builder().url(url).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            private fun ifCurrent(action: () -> Unit) {
                lastHeard = SystemClock.elapsedRealtime()
                worker.post { if (current == round) action() }
            }

            override fun onMessage(webSocket: WebSocket, text: String) = ifCurrent { onText(webSocket, text) }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val now = SystemClock.elapsedRealtimeNanos()
                val frame = bytes.toByteArray()
                ifCurrent {
                    Wire.pongToken(frame)?.let { addDelay(now - it) }
                    Wire.screenshot(frame)?.let { finishScreenshot(it, null) }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSURE, null)
                ifCurrent { if (code == CLOSE_REPLACED) refuse(Refusal.REPLACED) else retryLater(Problem.LOST) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code
                val waitSeconds = response?.header("Retry-After")?.toLongOrNull() ?: DEFAULT_WAIT_SECONDS
                ifCurrent {
                    when (status) {
                        401 -> refuse(Refusal.WRONG_CODE)
                        426 -> refuse(Refusal.WRONG_VERSION)
                        429 -> refuse(Refusal.TOO_MANY_TRIES, until = lastHeard + waitSeconds * 1000)
                        else -> retryLater(if (live != null) Problem.LOST else Problem.UNREACHABLE, reached = true)
                    }
                }
            }
        })
        worker.postDelayed(
            { if (current == round && live == null) retryLater(Problem.UNREACHABLE, reached = true) }, GREETING_MS,
        )
    }

    private fun onText(webSocket: WebSocket, text: String) {
        try {
            val message = JSONObject(text)
            when (message.getString("tipe")) {
                "halo" -> {
                    val emulator = readEmulator(message.getJSONObject("mumu"))
                    video = message.optBoolean("video")
                    keyboard = message.optBoolean("keyboard")
                    live = webSocket
                    problem = null
                    delays.clear()
                    publish(LinkState.Connected(emulator, video, keyboard))
                    worker.post(pulse)
                }
                "mumu" -> if (live != null) publish(LinkState.Connected(readEmulator(message), video, keyboard))
                "lepas" -> main.post { listener?.onTouchesDropped() }
                "keyboard" -> {
                    val wanted = message.getBoolean("buka")
                    main.post {
                        textWanted = wanted
                        listener?.onTextWanted(wanted)
                    }
                }
                "screenshot_gagal" -> finishScreenshot(null, message.optString("pesan"))
            }
        } catch (_: JSONException) {
            // Pesan dari versi server yang lebih baru; yang tidak dikenal dilewati.
        }
    }

    private fun readEmulator(json: JSONObject) = EmulatorStatus(
        ready = json.getBoolean("siap"),
        width = json.optInt("lebar"),
        height = json.optInt("tinggi"),
        message = json.optString("pesan"),
    )

    /** [reached] kalau alamatnya sempat terbuka; lihat [RetryPace.nextWait]. */
    private fun retryLater(problem: Problem, reached: Boolean = false) {
        this.problem = problem
        val current = ++round
        val now = SystemClock.elapsedRealtime()
        if (live != null) pace.onLost(now)
        // Kabar putus lebih dulu, supaya screenshot yang gagal karenanya tidak dilaporkan sebagai masalah sendiri.
        publishConnecting()
        closeSocket(polite = false)
        worker.postDelayed({ if (current == round) startRound() }, pace.nextWait(now, reached))
    }

    private fun publishConnecting() =
        publish(LinkState.Connecting(problem, slow = pace.isSlow(SystemClock.elapsedRealtime())))

    private fun refuse(reason: Refusal, until: Long = 0) {
        round++
        publish(LinkState.Refused(reason, until))
        closeSocket(polite = false)
    }

    /** [polite] mengirim sisa antrean (lepas semua) dulu; selain itu soket langsung dibuang. */
    private fun closeSocket(polite: Boolean) {
        val wasLive = live != null
        live = null
        worker.removeCallbacks(pulse)
        socket?.let { if (polite) it.close(NORMAL_CLOSURE, null) else it.cancel() }
        socket = null
        finishScreenshot(null, null)
        if (wasLive) main.post { listener?.onTouchesDropped() }
    }

    private fun finishScreenshot(png: ByteArray?, problem: String?) {
        val onResult = screenshot ?: return
        screenshot = null
        worker.removeCallbacks(screenshotTimeout)
        main.post { onResult(png, problem) }
    }

    /** Median beberapa ping terakhir, supaya satu lonjakan tidak membuat angkanya melompat. */
    private fun addDelay(nanos: Long) {
        // Yang ditampilkan adalah nilai tengahnya, jadi lonjakan sesaat hanya terlihat di logcat.
        if (nanos > SLOW_TRIP_NANOS) Log.w(TAG, "bolak-balik ke PC ${nanos / 1_000_000} ms")
        delays.addLast(nanos)
        if (delays.size > DELAY_SAMPLES) delays.removeFirst()
        val median = delays.sorted()[delays.size / 2]
        val ms = ((median + 500_000) / 1_000_000).toInt().coerceAtLeast(1)
        main.post { listener?.onDelay(ms) }
    }

    private fun publish(next: LinkState) {
        val from = session
        main.post { if (from == epoch) show(next) }
    }

    /** Tanpa TCP_NODELAY, geseran kecil ditahan sistem untuk digabung dan terasa tersendat. */
    private object NoDelaySocketFactory : SocketFactory() {
        override fun createSocket() = Socket().apply { tcpNoDelay = true }

        // OkHttp hanya memakai createSocket() tanpa argumen.
        override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) =
            throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) =
            throw UnsupportedOperationException()
    }

    private companion object {
        const val NORMAL_CLOSURE = 1000
        const val CLOSE_REPLACED = 4001

        const val PING_EVERY_MS = 500L
        const val SILENCE_MS = 2000L
        const val GREETING_MS = 4000L
        const val SCREENSHOT_TIMEOUT_MS = 15_000L
        const val TAG = "MlcTouch"
        const val SLOW_TRIP_NANOS = 50_000_000L
        const val DELAY_SAMPLES = 5
        const val DEFAULT_WAIT_SECONDS = 30L
    }
}
