package id.mlcontroller

import android.app.Application
import android.os.Handler
import android.os.Looper
import id.mlcontroller.detect.IconFinder
import id.mlcontroller.link.PcLink
import id.mlcontroller.store.ImageStore
import id.mlcontroller.store.LayoutStore
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class MlcApp : Application() {
    /** Satu koneksi untuk seluruh aplikasi, supaya tetap hidup saat berpindah layar. */
    val link by lazy { PcLink() }
    val layouts by lazy { LayoutStore(this) }
    val images by lazy { ImageStore(this) }
    val icons by lazy { IconFinder(this) }

    private val worker = Executors.newSingleThreadExecutor()
    private val searcher = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Jalankan [work] di luar main thread, lalu serahkan hasilnya ke [done] di main thread. */
    fun <T> inBackground(work: () -> T, done: (Result<T>) -> Unit) = run(worker, work, done)

    /** Seperti [inBackground], untuk [icons]. Terpisah, supaya membaca dan menyimpan gambar tidak ikut menunggu. */
    fun <T> inSearch(work: () -> T, done: (Result<T>) -> Unit) = run(searcher, work, done)

    private fun <T> run(executor: Executor, work: () -> T, done: (Result<T>) -> Unit) = executor.execute {
        val result = runCatching(work)
        main.post { done(result) }
    }
}
