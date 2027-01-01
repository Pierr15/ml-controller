package id.mlcontroller.ui

import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.core.view.isVisible
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.link.LinkState
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.Refusal
import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.DefaultLayout
import id.mlcontroller.pad.PadBackground
import id.mlcontroller.pad.PadLayout
import id.mlcontroller.store.BarPlacement
import id.mlcontroller.store.KeyboardChoice
import id.mlcontroller.store.SavedAddress
import org.json.JSONException

/** Layar bermain: tombol di seluruh layar, bilah kontrol, dan pintu masuk ke mode edit dan Layar ML. */
class ControllerActivity : ComponentActivity(), PcLink.Listener, PadView.Listener {
    private val app get() = application as MlcApp
    private val link get() = app.link
    private val editOnly by lazy { intent.getBooleanExtra(EXTRA_EDIT_ONLY, false) }
    private lateinit var ui: ActivityControllerBinding
    private lateinit var editMode: EditMode
    private lateinit var screenMode: ScreenMode
    private lateinit var live: LiveScreen
    private lateinit var bar: ControlBar
    private lateinit var typing: TypingBar

    /** Null sampai pemakai menyimpan; selama itu layout awal mengikuti ukuran layar. */
    private var saved: PadLayout? = null
    private var layout: PadLayout? = null
    var screenAspect = DEFAULT_ASPECT
        private set

    /** Bentuk layar ML yang dilaporkan MuMu; null selama belum pernah tersambung dengan ML terbuka. */
    var knownAspect: Float? = null
        private set
    private var restoredEdit: PadLayout? = null
    private var delayMs: Int? = null

    /** Latar yang terakhir diminta dan gambarnya, supaya menggeser peredup tidak mendekode ulang. */
    private var background: PadBackground? = null
    private var picture: Pair<BackgroundKind, Bitmap?>? = null
    private var pictureLoading: BackgroundKind? = null
    private var pictureRequest = 0
    var playable = false
        private set

    /** Server di PC bisa mengirim video. Diingat selama putus, supaya tampilannya tidak berganti-ganti. */
    private var videoOffered = false

    /** Server di PC bisa menerima ketikan. */
    private var typingOffered = false

    /** Layar ML terlihat di HP, di mode Layar ML atau sebagai latar. */
    private val showsGame
        get() = playable && !editMode.active && (screenMode.active || background?.kind == BackgroundKind.LIVE)

    /** Layar ML ditampilkan sebagai video; false berarti memakai gambar diam. */
    val usesVideo get() = videoOffered && live.state != LiveScreen.State.FAILED
    val videoStarting get() = live.state == LiveScreen.State.STARTING

    private var onImagePicked: ((Uri) -> Unit)? = null
    private val imagePicker = registerForActivityResult(PickVisualMedia()) { uri ->
        // Aplikasi yang sempat dimatikan sistem selama galeri terbuka tidak tahu lagi gambarnya untuk apa.
        val use = onImagePicked
        if (uri != null) {
            if (use != null) use(uri) else Toast.makeText(this, R.string.pick_again, Toast.LENGTH_LONG).show()
        }
        onImagePicked = null
    }

    /** Mematikan mode hemat daya WiFi, penyebab utama delay yang melonjak-lonjak. Tidak berpengaruh lewat USB. */
    private val wifiLock by lazy {
        applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(wifiMode(), "mlcontroller:kontrol")
            ?.apply { setReferenceCounted(false) }
    }

    /** Android 9 belum mengenal mode latensi rendah, dan memintanya di sana menutup aplikasi. */
    @Suppress("DEPRECATION")
    private fun wifiMode() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(DARK_BARS, DARK_BARS)
        ui = ActivityControllerBinding.inflate(layoutInflater)
        setContentView(ui.root)

        saved = app.layouts.load()
        restoredEdit = savedInstanceState?.getString(STATE_EDIT)?.let {
            try {
                PadLayout.fromJson(it)
            } catch (_: JSONException) {
                null
            }
        }

        // Draf gambar dari mode edit yang tidak sempat ditutup, misalnya aplikasinya digeser dari layar terbaru.
        if (restoredEdit == null) app.inBackground({ app.images.dropDrafts() }) {}

        editMode = EditMode(this, ui, app)
        screenMode = ScreenMode(this, ui, app)
        live = LiveScreen(ui, link, window, ::onLiveChanged)
        bar = ControlBar(
            ui, BarPlacement(this),
            onScreen = { useScreenMode(true) }, onEdit = { startEditing() }, onDisconnect = ::askDisconnect,
        )
        typing = TypingBar(ui, link, window, KeyboardChoice(this), ::arrangeBars)
        ui.type.setOnClickListener { if (typing.open) typing.close() else typing.show() }
        ui.type.setOnLongClickListener {
            typing.chooseKeyboard(it)
            true
        }
        ui.pad.listener = this
        ui.pad.onSized = { width, height -> ui.pad.post { onPadSized(width, height) } }
        ui.buttons.setOnClickListener { useScreenMode(false) }
        onBackPressedDispatcher.addCallback(this) {
            when {
                editMode.active -> editMode.goBack()
                typing.open -> typing.close()
                bar.close() -> Unit
                screenMode.active -> useScreenMode(false)
                else -> askDisconnect()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        link.listener = this
        if (!editOnly) link.resume(SavedAddress(this).load())
        wifiLock?.acquire()
    }

    override fun onPause() {
        ui.pad.releaseTouches()
        link.releaseTouches()
        super.onPause()
    }

    override fun onStop() {
        wifiLock?.release()
        if (link.listener === this) link.listener = null
        playable = false
        typing.close()
        bar.close()
        arrangeLive()
        screenMode.onHidden()
        // Saat ditutup lewat tombol Putuskan, koneksi sudah diurus; di sini hanya untuk aplikasi diminimalkan.
        // Penolakan dibiarkan, supaya layar sambungkan masih bisa menjelaskannya setelah mode edit ditutup.
        if (!isFinishing && link.state !is LinkState.Refused) link.pause()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (editMode.workingCopy ?: restoredEdit)?.let { outState.putString(STATE_EDIT, it.toJson()) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        window.hideSystemBars()
        typing.onWindowFocused()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        bar.closeIfOutside(event)
        return handled
    }

    // ---- layout ----

    private fun onPadSized(width: Int, height: Int) {
        // Saat layar baru berputar, ukuran pertama bisa masih potret.
        if (width <= height || editMode.active) return
        useLayout(saved ?: DefaultLayout.create(width, height))
        placeScreen()
        bar.placeAside()

        val unfinished = restoredEdit
        restoredEdit = null
        if (editOnly || unfinished != null) startEditing(unfinished)
        typeIfWanted()
    }

    private fun useLayout(next: PadLayout) {
        layout = next
        ui.pad.show(next, screenAspect)
        showBackground(next.background, reload = true)
    }

    private fun startEditing(unfinished: PadLayout? = null) {
        val current = layout ?: return
        editMode.start(current, unfinished ?: current)
        arrangeBars()
    }

    fun onEditFinished(result: PadLayout?) {
        if (result != null) saved = result
        arrangeBars()
        layout?.let { useLayout(result ?: it) }
        // Off berarti kodenya sudah ditolak sebelum aplikasi ini dimatikan sistem; tidak ada yang akan menyambung lagi.
        if (editOnly || link.state is LinkState.Refused || link.state == LinkState.Off) finish()
    }

    private fun arrangeBars() {
        if (!showsGame) typing.close()
        // Kotak ketik memakai tempat yang sama dengan bilah kontrol.
        bar.arrange(playing = !editMode.active && !typing.open, wholeScreen = screenMode.active, reachable = playable)
        ui.screenTools.isVisible = screenMode.active
        ui.type.isVisible = typingOffered && playable
    }

    private fun useScreenMode(on: Boolean) {
        if (on) {
            live.retry()
            screenMode.start()
        } else {
            screenMode.stop()
            background?.let(::showBackground)
        }
        arrangeLive()
        arrangeBars()
        if (on) typeIfWanted()
    }

    // ---- video ----

    /** Video hanya jalan selama ada yang menampilkannya: mode Layar ML, atau latar ML langsung. */
    private fun arrangeLive() {
        val behind = background?.takeIf { it.kind == BackgroundKind.LIVE && !editMode.showsScreenshot }
        val visible = screenMode.active || behind != null
        if (playable && videoOffered && visible && ui.pad.width > ui.pad.height) {
            live.show(ui.pad.screenFrame, dim = if (screenMode.active) 0f else behind?.dim ?: 0f)
        } else {
            live.hide()
        }
    }

    private fun onLiveChanged() {
        if (live.state == LiveScreen.State.FAILED) {
            val reason = live.problem
            val text = getString(R.string.video_failed)
            Toast.makeText(this, if (reason.isNullOrEmpty()) text else "$text. $reason", Toast.LENGTH_LONG).show()
        }
        screenMode.onLiveChanged()
    }

    /** Samakan bingkai layar ML dengan ukuran layar HP dan layar MuMu yang sekarang. */
    private fun placeScreen() {
        screenMode.place()
        if (!screenMode.active) background?.let(::showBackground) else arrangeLive()
    }

    // ---- latar ----

    /**
     * Gambar dibaca di latar belakang, jadi menyusul sesaat setelah tombolnya. [reload] dipakai kalau
     * berkas gambarnya baru berubah. Selama tombol ditata, yang tampil screenshot ML di letak yang sama
     * dengan latar bermainnya.
     */
    fun showBackground(next: PadBackground, reload: Boolean = false) {
        background = next
        if (reload) {
            picture = null
            pictureLoading = null
        }
        // Latar bermain dipasang lagi setelah keluar dari mode Layar ML.
        if (screenMode.active) return
        arrangeLive()
        val editing = editMode.showsScreenshot
        val kind = if (editing) BackgroundKind.SCREENSHOT else next.kind
        val dim = if (kind == next.kind) next.dim else EDIT_DIM
        val ready = picture
        when {
            kind == BackgroundKind.BLACK -> ui.backdrop.show(kind, null, 0f)
            kind == BackgroundKind.LIVE -> ui.backdrop.showScreen(null, ui.pad.screenFrame)
            ready == null || ready.first != kind -> if (pictureLoading != kind) loadPicture(kind)
            next.kind == BackgroundKind.LIVE -> ui.backdrop.showScreen(ready.second, ui.pad.screenFrame, dim)
            else -> ui.backdrop.show(kind, ready.second, dim, soft = !editing)
        }
    }

    private fun loadPicture(kind: BackgroundKind) {
        pictureLoading = kind
        val request = ++pictureRequest
        app.inBackground({ if (kind == BackgroundKind.CUSTOM) app.images.custom() else app.images.screenshot() }) {
            if (request != pictureRequest) return@inBackground
            pictureLoading = null
            picture = kind to it.getOrNull()
            background?.let(::showBackground)
        }
    }

    fun pickImage(onPicked: (Uri) -> Unit) {
        onImagePicked = onPicked
        imagePicker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }

    // ---- sentuhan ----

    override fun onTouches(frame: ByteArray) = link.sendTouches(frame)

    override fun onControlSelected() = editMode.showSelection()

    override fun onControlDragged(finished: Boolean) = editMode.onDragged(finished)

    override fun onTouchesDropped() = ui.pad.releaseTouches()

    // ---- mengetik ----

    override fun onTextWanted(wanted: Boolean) {
        if (wanted) typeIfWanted() else typing.end()
    }

    /** ML bisa sudah meminta tulisan sebelum layarnya terlihat di HP. */
    private fun typeIfWanted() {
        if (link.textWanted && showsGame) typing.show()
    }

    // ---- status ----

    override fun onLinkState(state: LinkState) {
        if (state !is LinkState.Connected) delayMs = null
        // Tombol yang ditekan selama PC atau MuMu putus tidak pernah sampai ke game, jadi jangan ditampilkan aktif.
        val ready = state is LinkState.Connected && state.emulator.ready
        if (ready && !playable) ui.pad.releaseTouches()
        playable = ready
        if (state is LinkState.Connected) {
            videoOffered = state.video
            typingOffered = state.keyboard
        }
        arrangeBars()
        when (state) {
            LinkState.Off -> showStatus(R.string.status_offline, R.color.text_muted)
            is LinkState.Connecting -> showStatus(
                if (state.problem == null) R.string.status_connecting else R.string.status_reconnecting,
                R.color.danger,
                if (state.attempt > HINT_AFTER_ATTEMPTS) getString(R.string.status_reconnect_hint) else null,
            )
            is LinkState.Refused -> {
                if (state.reason == Refusal.WRONG_CODE) SavedAddress(this).forgetCode()
                showStatus(R.string.status_offline, R.color.danger)
                // Alasannya ditampilkan di layar sambungkan. Layout yang sedang ditata tidak dibuang.
                if (!editMode.active && restoredEdit == null) finish()
            }
            is LinkState.Connected -> {
                val emulator = state.emulator
                if (emulator.ready) {
                    showStatus(R.string.status_connecting, R.color.positive)
                    showDelay()
                    useAspect(emulator.width, emulator.height)
                } else {
                    showStatus(R.string.status_mumu_waiting, R.color.danger, emulator.message)
                }
            }
        }
        arrangeLive()
        if (ready) screenMode.onReachable()
    }

    override fun onDelay(ms: Int) {
        delayMs = ms
        val state = link.state
        if (state is LinkState.Connected && state.emulator.ready) showDelay()
    }

    private fun showDelay() {
        val ms = delayMs ?: return
        val text = getString(R.string.status_delay, ms)
        ui.sideHandle.slow = ms > SLOW_MS
        for (view in listOf(ui.statusText, ui.sideDelay, ui.screenDelay)) {
            // Mengganti teks menggambar ulang lapisan di atas video, dan kabar ini datang dua kali per detik.
            if (view.text.toString() == text) continue
            view.text = text
            view.contentDescription = getString(R.string.status_delay_description, ms)
            view.setTextColor(getColor(if (ms > SLOW_MS) R.color.danger_text else R.color.text))
        }
    }

    private fun showStatus(text: Int, dot: Int, detail: String? = null) {
        ui.statusText.setText(text)
        ui.statusText.contentDescription = null
        ui.statusText.setTextColor(getColor(R.color.text))
        ui.statusDot.setColorFilter(getColor(dot))
        ui.statusDetail.text = detail
        ui.statusDetail.isVisible = !detail.isNullOrEmpty()
        ui.screenDelay.text = null
        ui.sideDelay.text = null
    }

    private fun useAspect(width: Int, height: Int) {
        // MuMu yang masih potret berarti ML belum dibuka; titik tujuan tetap dihitung untuk lanskap.
        val aspect = if (width > height) width.toFloat() / height else DEFAULT_ASPECT
        if (width > height) knownAspect = aspect
        if (aspect == screenAspect) return
        screenAspect = aspect
        layout?.let { ui.pad.show(it, aspect) }
        placeScreen()
    }

    private fun askDisconnect() = confirm(R.string.disconnect_question, R.string.disconnect, R.string.stay) {
        link.pause()
        finish()
    }

    companion object {
        const val EXTRA_EDIT_ONLY = "edit_only"
        private const val STATE_EDIT = "layout_sedang_ditata"
        private const val DEFAULT_ASPECT = 16f / 9f
        private const val EDIT_DIM = 0.5f
        private const val SLOW_MS = 60
        private const val HINT_AFTER_ATTEMPTS = 4
    }
}
