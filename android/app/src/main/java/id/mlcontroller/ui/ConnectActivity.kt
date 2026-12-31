package id.mlcontroller.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityConnectBinding
import id.mlcontroller.databinding.ViewScannerBinding
import id.mlcontroller.link.LinkState
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.Refusal
import id.mlcontroller.link.ServerAddress
import id.mlcontroller.store.SavedAddress

/** Layar pertama: pindai QR dari terminal server, atau isi alamat dan kode secara manual. */
class ConnectActivity : ComponentActivity(), PcLink.Listener {
    private val link get() = (application as MlcApp).link
    private val saved by lazy { SavedAddress(this) }
    private lateinit var ui: ActivityConnectBinding
    private lateinit var scan: ViewScannerBinding
    private lateinit var scanner: QrScanner

    private var address: ServerAddress? = null
    private var lastScan: String? = null
    private var lastScanAt = 0L
    private var openingController = false

    /** Percobaan otomatis saat aplikasi dibuka: kalau gagal, cukup diam. */
    private var quiet = false

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else showScanStatus(R.string.camera_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(DARK_BARS, DARK_BARS)
        ui = ActivityConnectBinding.inflate(layoutInflater)
        scan = ViewScannerBinding.bind(ui.scanner)
        setContentView(ui.root)
        keepClearOfSystemBars(ui.root)

        scanner = QrScanner(this, scan.preview, ::onScanned)
        scan.cameraStart.setOnClickListener { askCamera.launch(Manifest.permission.CAMERA) }

        ui.address.doAfterTextChanged { ui.address.isActivated = false }
        ui.code.doAfterTextChanged { ui.code.isActivated = false }
        ui.code.filters += InputFilter.AllCaps()
        ui.code.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_GO).also { if (it) connectManually() }
        }
        ui.connect.setOnClickListener { if (link.state is LinkState.Connecting) cancelConnecting() else connectManually() }
        ui.editOffline.setOnClickListener {
            link.pause()
            openController(editOnly = true)
        }

        address = saved.load()
        if (savedInstanceState == null) address?.let(::reconnectQuietly)
    }

    override fun onStart() {
        super.onStart()
        openingController = false
        link.listener = this
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
    }

    override fun onResume() {
        super.onResume()
        // Controller yang ditutup sebelum animasi bukanya selesai membuat Android melewati onStart.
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

    override fun onDestroy() {
        scanner.shutdown()
        super.onDestroy()
    }

    // ---- menyambung ----

    private fun reconnectQuietly(address: ServerAddress) {
        fillFields(address)
        if (ServerAddress.parseCode(address.code) == null || link.state != LinkState.Off) return
        quiet = true
        link.connect(address)
    }

    private fun connectManually() {
        val hostPort = ServerAddress.parseHostPort(ui.address.text.toString())
        val code = ServerAddress.parseCode(ui.code.text.toString())
        when {
            hostPort == null -> showFieldError(ui.address, R.string.error_address)
            code == null -> showFieldError(ui.code, R.string.error_code)
            else -> {
                val (host, port) = hostPort
                // Isian yang berasal dari QR tetap memakai alamat cadangan dari QR itu.
                val hosts = address?.hosts?.takeIf { it.first() == host } ?: listOf(host)
                connectTo(ServerAddress(hosts, port, code))
            }
        }
    }

    private fun connectTo(address: ServerAddress) {
        quiet = false
        this.address = address
        saved.save(address)
        currentFocus?.let {
            it.clearFocus()
            it.windowInsetsController?.hide(WindowInsets.Type.ime())
        }
        link.connect(address)
    }

    private fun cancelConnecting() {
        quiet = false
        link.pause()
        ui.message.isVisible = false
    }

    override fun onLinkState(state: LinkState) {
        when (state) {
            LinkState.Off -> showBusy(null)
            is LinkState.Connecting -> {
                if (state.problem == null) {
                    showBusy(address?.hosts?.firstOrNull().orEmpty())
                } else {
                    // Di layar ini pemakai perlu tahu penyebabnya, bukan menunggu percobaan tanpa akhir.
                    link.pause()
                    showProblem(getString(R.string.error_unreachable, address?.port ?: ServerAddress.DEFAULT_PORT))
                }
            }
            is LinkState.Connected -> {
                quiet = false
                openController(editOnly = false)
            }
            is LinkState.Refused -> {
                showBusy(null)
                showProblem(
                    getString(
                        when (state.reason) {
                            Refusal.WRONG_CODE -> R.string.refused_code
                            Refusal.WRONG_VERSION -> R.string.refused_version
                            Refusal.TOO_MANY_TRIES -> R.string.refused_tries
                            Refusal.REPLACED -> R.string.refused_replaced
                        },
                    ),
                )
            }
        }
    }

    private fun openController(editOnly: Boolean) {
        if (openingController) return
        openingController = true
        ui.message.isVisible = false
        startActivity(
            Intent(this, ControllerActivity::class.java).putExtra(ControllerActivity.EXTRA_EDIT_ONLY, editOnly),
        )
    }

    // ---- kamera ----

    private fun startCamera() {
        scan.cameraStart.isVisible = false
        scan.preview.isVisible = true
        showScanStatus(R.string.scan_searching)
        lastScan = null
        scan.frame.found = false
        scanner.start(onFailed = {
            scan.preview.isVisible = false
            showScanStatus(R.string.camera_failed)
        })
    }

    private fun onScanned(text: String) {
        // Kamera membaca QR yang sama belasan kali per detik. Selama tetap di depan kamera, cukup dicoba
        // sekali; setelah dijauhkan sebentar, QR yang sama boleh dicoba lagi.
        val now = SystemClock.elapsedRealtime()
        val stillInView = text == lastScan && now - lastScanAt < SCAN_AGAIN_AFTER_MS
        lastScan = text
        lastScanAt = now
        if (stillInView || openingController) return

        val scanned = ServerAddress.fromQr(text)
        scan.frame.found = scanned != null
        if (scanned == null) {
            showScanStatus(R.string.scan_foreign)
            return
        }
        showScanStatus(R.string.scan_searching)
        fillFields(scanned)
        connectTo(scanned)
    }

    private fun showScanStatus(message: Int) {
        scan.scanStatus.setText(message)
        scan.scanStatus.isVisible = true
    }

    // ---- tampilan ----

    private fun showBusy(host: String?) {
        ui.connect.setText(if (host == null) R.string.connect else R.string.cancel)
        if (host == null) return
        ui.message.text = getString(R.string.connecting_to, host)
        ui.message.setTextColor(getColor(R.color.text_secondary))
        ui.message.isVisible = true
    }

    private fun showProblem(message: String) {
        scan.frame.found = false
        ui.message.text = message
        ui.message.setTextColor(getColor(R.color.danger))
        ui.message.isVisible = !quiet
        quiet = false
    }

    private fun showFieldError(field: EditText, message: Int) {
        field.isActivated = true
        field.requestFocus()
        showProblem(getString(message))
    }

    private fun fillFields(address: ServerAddress) {
        ui.address.setText("${address.hosts.first()}:${address.port}")
        ui.code.setText(address.code)
    }

    /** Isi layar sampai ke tepi, tapi konten tetap di luar bilah sistem, takik, dan papan ketik. */
    private fun keepClearOfSystemBars(view: View) {
        view.setOnApplyWindowInsetsListener { v, insets ->
            val safe = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
            )
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            WindowInsets.CONSUMED
        }
    }

    private companion object {
        const val SCAN_AGAIN_AFTER_MS = 2000L
    }
}
