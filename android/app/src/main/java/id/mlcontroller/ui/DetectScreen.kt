package id.mlcontroller.ui

import android.graphics.Bitmap
import androidx.core.view.isVisible
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ScreenDetectBinding
import id.mlcontroller.pad.DefaultLayout
import id.mlcontroller.pad.HudIcon
import id.mlcontroller.pad.IconMatch
import id.mlcontroller.pad.PadControl
import id.mlcontroller.pad.PadLayout
import id.mlcontroller.store.ImageStore
import id.mlcontroller.store.WrongShapeException

/**
 * Layar Deteksi: mencari ikon HUD di screenshot ML, menampilkan hasilnya untuk diperiksa, lalu menyerahkan
 * yang dipilih pemakai ke [onUse]. Ikon tanpa tombol di layout tidak ditampilkan.
 */
internal class DetectScreen(
    private val activity: ControllerActivity,
    private val ui: ScreenDetectBinding,
    private val app: MlcApp,
    private val onUse: (List<IconMatch>) -> Unit,
    private val onClosed: () -> Unit,
) {
    /** Nama tiap ikon yang dicari, memakai label tombolnya di layout ini. */
    private var wanted: Map<HudIcon, String> = emptyMap()
    private var searched = false

    /** Tombol yang tidak punya ikon untuk dicari, misalnya buatan sendiri. */
    private var others: List<String> = emptyList()
    private var onScreenshot: (Bitmap) -> Unit = {}
    private var busy = false

    /** Pekerjaan yang jawabannya masih ditunggu; yang lebih lama diabaikan. Dibaca juga oleh thread pencari. */
    @Volatile
    private var request = 0

    val visible get() = ui.root.isVisible

    /** Dibuka sebelum screenshotnya selesai dibaca. */
    val waitsForImage get() = visible && !busy && ui.findings.image == null

    init {
        ui.findings.onChanged = ::showResult
        ui.actions.capture.setOnClickListener { capture() }
        ui.actions.pick.setOnClickListener { pick() }
        ui.actions.cancel.setOnClickListener { close() }
        ui.actions.use.setOnClickListener {
            val chosen = ui.findings.points.filter { it.used }.map { it.match }
            close()
            onUse(chosen)
        }
    }

    /**
     * [screenshot] langsung diperiksa kalau itu gambar dari pemakai, bukan gambar bawaan aplikasi. Gambar baru
     * diserahkan ke [onScreenshot], bisa jadi setelah layar ini ditutup.
     */
    fun open(layout: PadLayout, screenshot: Bitmap?, onScreenshot: (Bitmap) -> Unit) {
        this.onScreenshot = onScreenshot
        others = layout.controls.filter { it.icon == null }.map { it.label }
        wanted = layout.controls.mapNotNull { control -> control.icon?.let { it to control.label } }.toMap() +
            (HudIcon.CANCEL to activity.getString(R.string.cancel_area))
        ui.findings.image = screenshot
        ui.findings.points = emptyList()
        searched = false
        ui.root.isVisible = true
        if (screenshot != null && app.images.hasScreenshot) search(screenshot) else setBusy(false)
    }

    fun close() {
        request++
        ui.root.isVisible = false
        ui.findings.image = null
        ui.findings.points = emptyList()
        onClosed()
    }

    // ---- gambar ----

    private fun capture() {
        val ticket = start(R.string.capturing)
        app.link.requestScreenshot { png, problem ->
            when {
                ticket != request -> Unit
                png == null -> fail(problem ?: activity.getString(R.string.capture_failed))
                else -> load(ticket) { app.images.replaceScreenshot(png, activity.screenAspect) }
            }
        }
    }

    private fun pick() = activity.pickImage { uri ->
        if (visible) load(start(R.string.detect_busy)) { app.images.replaceScreenshot(uri, activity.screenAspect) }
    }

    /** Hasil lama tetap ada sampai gambar barunya benar-benar terbaca. */
    private fun load(ticket: Int, read: () -> Bitmap) {
        val deliver = onScreenshot
        app.inBackground(read) { result ->
            // Gambarnya sudah tersimpan sebagai draf, jadi mode edit harus tahu walau layar ini sudah ditutup.
            result.onSuccess(deliver)
            if (ticket != request) return@inBackground
            result.onSuccess {
                ui.findings.image = it
                search(it)
            }.onFailure { fail(explain(it)) }
        }
    }

    /** Alasan sebuah gambar ditolak, untuk ditampilkan ke pemakai. */
    fun explain(error: Throwable): String = when {
        error !is WrongShapeException -> activity.getString(R.string.image_failed)
        error.height > error.width -> activity.getString(R.string.detect_portrait)
        else -> activity.getString(R.string.detect_wrong_shape, error.width, error.height)
    }

    // ---- deteksi ----

    private fun search(screenshot: Bitmap) {
        searched = false
        ui.findings.points = emptyList()
        val ticket = start(R.string.detect_busy)
        val aspect = activity.screenAspect
        app.inSearch({
            // Layarnya bisa sudah ditutup selama pencarian sebelumnya belum selesai.
            if (ticket != request) return@inSearch emptyList()
            // Gambar yang tersimpan bisa dipilih sebelum bentuk layar MuMu diketahui.
            ImageStore.requireShape(screenshot, aspect)
            app.icons.find(screenshot)
        }) { result ->
            if (ticket != request) return@inSearch
            result.onSuccess { matches ->
                searched = true
                ui.findings.points = matches.mapNotNull(::pointOf)
                setBusy(false)
            }.onFailure { fail(if (it is WrongShapeException) explain(it) else activity.getString(R.string.detect_failed)) }
        }
    }

    private fun pointOf(match: IconMatch): FindingsView.Point? {
        val label = wanted[match.icon] ?: return null
        val ring = when (match.icon) {
            HudIcon.MOVE -> PadControl.DEFAULT_TRAVEL * match.scale
            HudIcon.CANCEL -> DefaultLayout.cancel.radius * match.scale
            else -> null
        }
        return FindingsView.Point(match, label, ring, used = match.sure)
    }

    private fun start(message: Int): Int {
        setBusy(true)
        ui.note.setText(message)
        return ++request
    }

    private fun fail(problem: String) {
        setBusy(false)
        ui.note.text = problem
    }

    private fun setBusy(on: Boolean) {
        busy = on
        for (button in listOf(ui.actions.capture, ui.actions.pick)) {
            button.isEnabled = !on
            button.alpha = if (on) 0.4f else 1f
        }
        showResult()
    }

    private fun showResult() {
        val points = ui.findings.points
        val used = points.count { it.used }
        ui.actions.use.isEnabled = !busy && used > 0
        ui.actions.use.alpha = if (ui.actions.use.isEnabled) 1f else 0.4f

        ui.used.isVisible = points.isNotEmpty()
        ui.used.text = activity.getString(R.string.detect_used, used, points.size)
        // Selama sibuk, catatannya menjelaskan apa yang sedang dikerjakan.
        if (!busy) ui.note.setText(
            when {
                !searched -> R.string.detect_intro
                points.isEmpty() -> R.string.detect_nothing
                points.any { !it.match.sure } -> R.string.detect_doubt
                else -> R.string.detect_hint
            },
        )
        val missing = (wanted - points.map { it.match.icon }.toSet()).values
        val unchanged = listOfNotNull(
            missing.ifEmpty { null }?.let { activity.getString(R.string.detect_missing, it.joinToString()) },
            others.ifEmpty { null }?.let { activity.getString(R.string.detect_others, it.joinToString()) },
        )
        ui.missing.isVisible = points.isNotEmpty() && unchanged.isNotEmpty()
        ui.missing.text = unchanged.joinToString("\n\n")
    }
}
