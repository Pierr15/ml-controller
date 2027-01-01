package id.mlcontroller.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.text.method.DigitsKeyListener
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityConnectBinding
import id.mlcontroller.databinding.ViewScannerBinding
import id.mlcontroller.link.AddressTyping
import id.mlcontroller.link.LinkState
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.Refusal
import id.mlcontroller.link.ServerAddress
import id.mlcontroller.store.SavedAddress
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Layar pertama: tekan Kabel USB, ketik alamat dan kode sesi di keypad, atau pindai QR di layar PC. */
class ConnectActivity : ComponentActivity(), PcLink.Listener {
    private val link get() = (application as MlcApp).link
    private val saved by lazy { SavedAddress(this) }
    private lateinit var ui: ActivityConnectBinding
    private lateinit var scan: ViewScannerBinding
    private lateinit var scanner: QrScanner
    private val addressField get() = ui.fields.address
    private val codeField get() = ui.fields.code

    private var address: ServerAddress? = null
    private var openingController = false

    /** Percobaan otomatis saat aplikasi dibuka: kalau gagal, cukup diam. */
    private var quiet = false

    /** Saat sambungan dimulai sendiri oleh angka keempat atau tombol Kabel USB; lihat [justStarted]. */
    private var autoStartedAt = 0L

    /** Akhir blokir dari server, dalam SystemClock.elapsedRealtime(). Nol kalau tidak diblokir. */
    private var blockedUntil = 0L
    private val countdown = Runnable { showWaiting(announce = false) }

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openScanner() else showProblem(getString(R.string.camera_denied))
    }

    private val closeScannerOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeScanner()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(DARK_BARS, DARK_BARS)
        ui = ActivityConnectBinding.inflate(layoutInflater)
        scan = ViewScannerBinding.bind(ui.scanner)
        setContentView(ui.root)
        keepClearOfSystemBars()

        scanner = QrScanner(this, scan.preview, ::onScanned)
        scan.scanClose.setOnClickListener { closeScanner() }
        onBackPressedDispatcher.addCallback(this, closeScannerOnBack)

        bindFields()
        bindKeypad()
        ui.editOffline.setOnClickListener {
            startTyping()
            link.pause()
            openController(editOnly = true)
        }

        address = saved.load()
        if (savedInstanceState == null) {
            (if (address == null) addressField else codeField).requestFocus()
            address?.let(::reconnectQuietly)
        } else {
            quiet = savedInstanceState.getBoolean(STATE_QUIET)
            if (savedInstanceState.getBoolean(STATE_SCANNING) && hasCamera()) openScanner()
        }
        updateKeys()
    }

    override fun onStart() {
        super.onStart()
        openingController = false
    }

    override fun onResume() {
        super.onResume()
        // Baru di sini, bukan di onStart: kabar pertamanya bisa berupa kode yang ditolak, dan isian lama
        // dipulihkan Android setelah onStart. Controller yang cepat ditutup juga melewati onStart.
        if (link.listener !== this) {
            openingController = false
            link.listener = this
        }
    }

    override fun onStop() {
        if (!openingController && !isChangingConfigurations) {
            if (link.state is LinkState.Connecting) cancelConnecting() else link.pause()
        }
        if (link.listener === this) link.listener = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_QUIET, quiet)
        outState.putBoolean(STATE_SCANNING, ui.scanner.isVisible)
        outState.putLong(STATE_BLOCKED, blockedUntil)
        outState.putBoolean(STATE_WRONG_CODE, codeField.isActivated)
        outState.putBoolean(STATE_WRONG_ADDRESS, addressField.isActivated)
        if (ui.fields.messageIcon.isVisible) outState.putCharSequence(STATE_PROBLEM, ui.fields.message.text)
    }

    /** Setelah isian dipulihkan, yang menghapus tanda galatnya. */
    override fun onRestoreInstanceState(state: Bundle) {
        super.onRestoreInstanceState(state)
        codeField.isActivated = state.getBoolean(STATE_WRONG_CODE)
        addressField.isActivated = state.getBoolean(STATE_WRONG_ADDRESS)
        val until = state.getLong(STATE_BLOCKED)
        if (until > SystemClock.elapsedRealtime()) {
            startBlock(until)
        } else if (until == 0L) { // selain itu pesannya hitung mundur yang sudah habis
            state.getCharSequence(STATE_PROBLEM)?.let { showMessage(it.toString(), isProblem = true) }
        }
    }

    override fun onDestroy() {
        ui.root.removeCallbacks(countdown)
        scanner.shutdown()
        super.onDestroy()
    }

    /** Mendatar, tinggi layarnya hanya cukup untuk keypad kalau bilah sistem disembunyikan. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return
        window.hideSystemBars()
    }

    // ---- isian dan keypad ----

    private fun bindFields() {
        for (field in listOf(addressField, codeField)) {
            field.showSoftInputOnFocus = false
            field.doAfterTextChanged { field.isActivated = false }
            field.setOnFocusChangeListener { _, _ -> updateKeys() }
        }
        ui.fields.addressBox.setOnClickListener {
            addressField.requestFocus()
            addressField.setSelection(addressField.length())
        }
        codeField.keyListener = DigitsKeyListener.getInstance("0123456789")
        codeField.filters = arrayOf(InputFilter.LengthFilter(ServerAddress.CODE_LENGTH))
        // Untuk keyboard fisik; di keypad, angka keempat langsung menyambung.
        codeField.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_NULL).also { if (it) connectManually() }
        }
        ui.fields.usb.setOnClickListener { if (!justStarted()) connectByCable() }
    }

    private fun bindKeypad() = with(ui.keypad) {
        val digits = listOf(key0, key1, key2, key3, key4, key5, key6, key7, key8, key9)
        digits.forEachIndexed { digit, key -> key.setOnClickListener { type('0' + digit) } }
        keyDot.setOnClickListener { type('.') }
        keyColon.setOnClickListener { type(':') }
        keyDelete.setOnClickListener { delete() }
        keyDelete.setOnLongClickListener {
            startTyping()
            if (addressField.isFocused) endBlock()
            activeField().text = null
            true
        }
        keyCamera.setOnClickListener {
            startTyping()
            askCamera.launch(Manifest.permission.CAMERA)
        }
        keyConnect.setOnClickListener {
            when {
                justStarted() -> Unit
                link.state is LinkState.Connecting -> cancelConnecting()
                else -> connectManually()
            }
        }
    }

    private fun activeField(): EditText = if (addressField.isFocused) addressField else codeField

    /**
     * Tombol Sambungkan berubah menjadi Batal begitu angka keempat diketik atau Kabel USB ditekan. Ketukan yang
     * menyusul di detik itu dimaksudkan untuk menyambung, bukan untuk membatalkan atau mengetik kode baru. Begitu
     * juga kalau PC-nya sudah menjawab dan layar bermain sedang dibuka.
     */
    private fun justStarted() = openingController ||
        link.state is LinkState.Connecting && SystemClock.elapsedRealtime() - autoStartedAt < LATE_TAP_MS

    private fun type(key: Char) {
        if (justStarted()) return
        startTyping()
        if (addressField.isFocused) {
            endBlock()
            editAddress(key.toString()) { AddressTyping.type(it, key) }
        } else {
            // Kode yang sudah lengkap diganti, bukan disambung: yang diketik pasti kode baru.
            if (codeField.length() == ServerAddress.CODE_LENGTH) codeField.text = null
            codeField.append(key.toString())
            if (codeField.length() == ServerAddress.CODE_LENGTH) {
                autoStartedAt = SystemClock.elapsedRealtime()
                connectManually()
            }
        }
    }

    private fun delete() {
        if (justStarted()) return
        startTyping()
        if (addressField.isFocused) {
            endBlock()
            editAddress("", AddressTyping::delete)
        } else {
            codeField.setText(codeField.text.dropLast(1))
        }
    }

    /** Di ujung alamat berlaku aturan [AddressTyping]; di tengah atau pada teks terpilih, [plain] disisipkan apa adanya. */
    private fun editAddress(plain: String, atEnd: (String) -> String) {
        val text = addressField.text
        // Pilihan yang ditarik ke kiri dengan keyboard fisik punya awal di belakang akhirnya.
        val start = min(addressField.selectionStart, addressField.selectionEnd).coerceAtLeast(0)
        val end = max(addressField.selectionStart, addressField.selectionEnd).coerceAtLeast(0)
        if (start == end && end == text.length) {
            addressField.setText(atEnd(text.toString()))
            addressField.setSelection(addressField.length())
        } else {
            text.replace(if (plain.isEmpty() && start == end) max(0, start - 1) else start, end, plain)
        }
    }

    /** Pemakai mulai mengetik, jadi percobaan lama dan pesan galatnya sudah tidak berlaku. */
    private fun startTyping() {
        if (link.state is LinkState.Connecting) cancelConnecting()
        quiet = false
        if (blockedUntil == 0L) showMessage(null)
    }

    private fun updateKeys() = with(ui.keypad) {
        val onAddress = addressField.isFocused
        val blocked = blockedUntil > 0
        for (key in listOf(key0, key1, key2, key3, key4, key5, key6, key7, key8, key9)) {
            key.isEnabled = onAddress || !blocked
        }
        keyDot.isEnabled = onAddress
        keyColon.isEnabled = onAddress
        keyConnect.isEnabled = !blocked
        codeField.locked = blocked
    }

    // ---- menyambung ----

    private fun reconnectQuietly(address: ServerAddress) {
        fillFields(address)
        if (ServerAddress.parseCode(address.code) == null || link.state != LinkState.Off) return
        quiet = true
        link.connect(address)
    }

    private fun connectManually() {
        val hostPort = ServerAddress.parseHostPort(addressField.text.toString())
        val code = ServerAddress.parseCode(codeField.text.toString())
        when {
            hostPort == null -> showFieldError(addressField, R.string.error_address)
            // Dari alamat ke kode, belum tentu salah: kodenya memang belum diketik.
            code == null && codeField.length() == 0 -> codeField.requestFocus()
            code == null -> showFieldError(codeField, R.string.error_code)
            else -> {
                val (host, port) = hostPort
                // Isian yang berasal dari QR tetap memakai alamat cadangan dari QR itu.
                val hosts = address?.hosts?.takeIf { it.first() == host } ?: listOf(host)
                connectTo(ServerAddress(hosts, port, code))
            }
        }
    }

    /** Kodenya diminta [PcLink] ke PC, lalu diisikan oleh [showTarget]. */
    private fun connectByCable() {
        startTyping()
        endBlock()
        // Alamat kabel yang berasal dari QR tetap membawa alamat WiFi cadangannya.
        val hosts = address?.hosts?.takeIf { it.first() == ServerAddress.CABLE_HOST } ?: listOf(ServerAddress.CABLE_HOST)
        val cable = ServerAddress(hosts, address?.port ?: ServerAddress.DEFAULT_PORT, code = "")
        fillFields(cable)
        codeField.requestFocus()
        autoStartedAt = SystemClock.elapsedRealtime()
        link.connectByCable(cable)
    }

    /**
     * Isi dan simpan alamat yang kodenya baru diberikan PC. Kodenya bisa sama dengan yang terakhir dipakai, padahal
     * isiannya sudah dikosongkan [connectByCable]. Alamat yang diketik atau dipindai sudah terisi.
     */
    private fun showTarget() {
        val current = link.target ?: return
        if (current == address && codeField.length() > 0) return
        address = current
        saved.save(current)
        fillFields(current)
    }

    private fun connectTo(address: ServerAddress) {
        quiet = false
        this.address = address
        saved.save(address)
        link.connect(address)
    }

    private fun cancelConnecting() {
        quiet = false
        link.pause()
        showMessage(null)
    }

    override fun onLinkState(state: LinkState) {
        val connecting = state is LinkState.Connecting && state.problem == null
        if (connecting || state is LinkState.Connected) showTarget()
        ui.keypad.keyConnect.isActivated = connecting
        ui.keypad.keyConnect.contentDescription = getString(if (connecting) R.string.cancel else R.string.connect)
        when (state) {
            LinkState.Off -> Unit
            is LinkState.Connecting ->
                if (state.problem == null) {
                    val host = link.target?.hosts?.first()
                    showMessage(if (host == null) getString(R.string.asking_code) else getString(R.string.connecting_to, host))
                } else {
                    // Di layar ini pemakai perlu tahu penyebabnya, bukan menunggu percobaan tanpa akhir.
                    link.pause()
                    showProblem(unreachable())
                }
            is LinkState.Connected -> {
                quiet = false
                openController(editOnly = false)
            }
            is LinkState.Refused -> {
                showRefusal(state)
                // Sudah ditampilkan; tanpa ini, penolakan yang sama datang lagi setiap layarnya berputar.
                link.pause()
            }
        }
    }

    private fun unreachable(): String {
        // Tanpa target berarti yang tidak dijawab adalah permintaan kode, yang selalu lewat kabel.
        val onlyCable = link.target?.hosts.orEmpty().all { it == ServerAddress.CABLE_HOST }
        return getString(if (onlyCable) R.string.error_unreachable_cable else R.string.error_unreachable)
    }

    private fun showRefusal(refused: LinkState.Refused) {
        when (refused.reason) {
            Refusal.WRONG_CODE -> {
                saved.forgetCode()
                // Yang belum lengkap pasti kode baru yang sedang diketik; yang lengkap adalah yang ditolak.
                if (codeField.length() == ServerAddress.CODE_LENGTH) codeField.text = null
                val message = getString(R.string.refused_code)
                if (quiet) showProblem(message) else showFieldError(codeField, message)
            }
            Refusal.TOO_MANY_TRIES -> startBlock(refused.until)
            Refusal.WRONG_VERSION -> showProblem(getString(R.string.refused_version))
            Refusal.REPLACED -> showProblem(getString(R.string.refused_replaced))
            Refusal.CODE_NOT_GIVEN -> showMessage(getString(R.string.type_code))
        }
    }

    // ---- blokir ----

    private fun startBlock(until: Long) {
        quiet = false
        blockedUntil = until
        updateKeys()
        showWaiting(announce = true)
    }

    /** Hitung mundur sampai server mau menerima lagi. Kodenya dibiarkan, karena belum tentu salah. */
    private fun showWaiting(announce: Boolean) {
        ui.root.removeCallbacks(countdown)
        val seconds = (blockedUntil - SystemClock.elapsedRealtime() + 999) / 1000
        if (blockedUntil == 0L || seconds <= 0) {
            endBlock()
            return
        }
        val wait = if (seconds < 60) {
            getString(R.string.wait_seconds, seconds)
        } else {
            getString(R.string.wait_minutes, seconds / 60, seconds % 60)
        }
        showMessage(getString(R.string.refused_tries, wait), isProblem = true, announce = announce)
        ui.root.postDelayed(countdown, 1000)
    }

    private fun endBlock() {
        if (blockedUntil == 0L) return
        ui.root.removeCallbacks(countdown)
        blockedUntil = 0L
        showMessage(null)
        updateKeys()
    }

    private fun openController(editOnly: Boolean) {
        if (openingController) return
        openingController = true
        showMessage(null)
        startActivity(
            Intent(this, ControllerActivity::class.java).putExtra(ControllerActivity.EXTRA_EDIT_ONLY, editOnly),
        )
    }

    // ---- kamera ----

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun openScanner() {
        startTyping()
        scan.scanStatus.setText(R.string.scan_hint)
        ui.scanner.isVisible = true
        closeScannerOnBack.isEnabled = true
        scanner.start(onFailed = {
            closeScanner()
            showProblem(getString(R.string.camera_failed))
        })
    }

    private fun closeScanner() {
        scanner.stop()
        ui.scanner.isVisible = false
        closeScannerOnBack.isEnabled = false
    }

    private fun onScanned(text: String) {
        // Bacaan terakhir bisa menyusul setelah pemindainya ditutup.
        if (!ui.scanner.isVisible || openingController) return
        val scanned = ServerAddress.fromQr(text)
        if (scanned == null) {
            scan.scanStatus.setText(R.string.scan_foreign)
            return
        }
        closeScanner()
        endBlock()
        fillFields(scanned)
        codeField.requestFocus()
        connectTo(scanned)
    }

    // ---- tampilan ----

    private fun showProblem(message: String) {
        if (quiet) showMessage(null) else showMessage(message, isProblem = true)
        quiet = false
    }

    private fun showFieldError(field: EditText, message: Int) = showFieldError(field, getString(message))

    private fun showFieldError(field: EditText, message: String) {
        field.isActivated = true
        field.requestFocus()
        showProblem(message)
    }

    /** Null mengosongkan pesan; tempatnya tetap ada, supaya keypad tidak bergeser. */
    private fun showMessage(message: String?, isProblem: Boolean = false, announce: Boolean = true) {
        val view = ui.fields.message
        view.accessibilityLiveRegion =
            if (announce) View.ACCESSIBILITY_LIVE_REGION_POLITE else View.ACCESSIBILITY_LIVE_REGION_NONE
        view.text = message
        view.setTextColor(getColor(if (isProblem) R.color.danger_text else R.color.text_secondary))
        view.isVisible = message != null
        ui.fields.messageIcon.isVisible = message != null && isProblem
    }

    private fun fillFields(address: ServerAddress) {
        addressField.setText(ServerAddress.show(address.hosts.first(), address.port))
        addressField.setSelection(addressField.length())
        codeField.setText(ServerAddress.parseCode(address.code))
    }

    /** Latar dan gambar kamera sampai ke tepi, tapi isinya tetap di luar bilah sistem dan lubang kamera. */
    private fun keepClearOfSystemBars() {
        val side = (SIDE_DP * resources.displayMetrics.density).roundToInt()
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val room = if (landscape) side else 0
            ui.content.setPadding(max(safe.left, room), safe.top, max(safe.right, room), safe.bottom)
            scan.scanClose.translationX = -safe.right.toFloat()
            scan.scanClose.translationY = safe.top.toFloat()
            scan.scanStatus.translationY = -safe.bottom.toFloat()
            // Di Android 9, permintaan tata letak dari sini hilang kalau datang saat bilahnya sedang disembunyikan.
            // Sesudah itu layarnya tidak pernah disusun ulang, dan pesan yang baru muncul tidak mendapat tempat.
            ui.root.post { if (ui.content.isLayoutRequested) ui.root.rootView.requestLayout() }
            WindowInsetsCompat.CONSUMED
        }
    }

    private companion object {
        const val STATE_QUIET = "diam"
        const val STATE_SCANNING = "memindai"
        const val STATE_BLOCKED = "diblokir_sampai"
        const val STATE_WRONG_CODE = "kode_salah"
        const val STATE_WRONG_ADDRESS = "alamat_salah"
        const val STATE_PROBLEM = "pesan_galat"
        const val LATE_TAP_MS = 600L
        const val SIDE_DP = 36
    }
}
