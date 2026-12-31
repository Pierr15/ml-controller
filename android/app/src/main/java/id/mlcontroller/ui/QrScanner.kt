package id.mlcontroller.ui

import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import id.mlcontroller.link.QrReader
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Kamera belakang + pembaca QR. Berhenti sendiri mengikuti siklus hidup [activity]. */
internal class QrScanner(
    private val activity: ComponentActivity,
    private val preview: PreviewView,
    private val onText: (String) -> Unit,
) {
    private val reader = QrReader()
    private val analyzer = Executors.newSingleThreadExecutor()
    private var luminance = ByteArray(0)

    fun start(onFailed: () -> Unit) {
        val pending = ProcessCameraProvider.getInstance(activity)
        pending.addListener({
            try {
                bind(pending.get())
            } catch (_: ExecutionException) {
                onFailed()
            } catch (_: IllegalArgumentException) { // tidak ada kamera belakang
                onFailed()
            } catch (_: IllegalStateException) { // layar keburu ditutup
                onFailed()
            }
        }, activity.mainExecutor)
    }

    fun shutdown() = analyzer.shutdown()

    private fun bind(provider: ProcessCameraProvider) {
        val view = Preview.Builder().build().apply { surfaceProvider = preview.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder().setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                ).build(),
            )
            .build()
        analysis.setAnalyzer(analyzer) { frame -> frame.use(::read) }
        provider.unbindAll()
        provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, view, analysis)
    }

    /** Bidang Y dari gambar kamera sudah berupa kecerahan, jadi langsung dipakai tanpa konversi warna. */
    private fun read(frame: ImageProxy) {
        val plane = frame.planes[0]
        val size = plane.buffer.remaining()
        if (luminance.size < size) luminance = ByteArray(size)
        plane.buffer.get(luminance, 0, size)

        val rows = minOf(frame.height, size / plane.rowStride)
        val text = reader.read(luminance, plane.rowStride, frame.width, rows) ?: return
        activity.runOnUiThread { onText(text) }
    }
}
