package id.mlcontroller

import android.app.Application
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import id.mlcontroller.detect.IconFinder
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.PhoneIdentity
import id.mlcontroller.store.ImageStore
import id.mlcontroller.store.LayoutStore
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class MlcApp : Application() {
    /** Satu koneksi untuk seluruh aplikasi, supaya tetap hidup saat berpindah layar. */
    val link by lazy { PcLink(identity()) }
    val layouts by lazy { LayoutStore(filesDir) }
    val images by lazy { ImageStore(this) }
    val icons by lazy { IconFinder(this) }

    private val worker = Executors.newSingleThreadExecutor()
    private val searcher = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Jalankan [work] di luar main thread, lalu serahkan hasilnya ke [done] di main thread. */
    fun <T> inBackground(work: () -> T, done: (Result<T>) -> Unit) = run(worker, work, done)

    /** Seperti [inBackground], untuk [icons]. Terpisah, supaya membaca dan menyimpan gambar tidak ikut menunggu. */
    fun <T> inSearch(work: () -> T, done: (Result<T>) -> Unit) = run(searcher, work, done)

    /** Nama yang tertulis di pengaturan HP, misalnya "OPPO A38"; [Build.MODEL] hanya nomor modelnya. */
    private fun identity() = PhoneIdentity(
        name = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL,
        version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(),
    )

    private fun <T> run(executor: Executor, work: () -> T, done: (Result<T>) -> Unit) = executor.execute {
        val result = runCatching(work)
        main.post { done(result) }
    }
}
