package id.mlcontroller.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import id.mlcontroller.R
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/** Gambarnya terbaca, tetapi bentuknya berbeda dari layar ML, jadi titik di atasnya pasti meleset. */
class WrongShapeException(val width: Int, val height: Int) : IOException("bentuk gambar tidak cocok")

/**
 * Screenshot ML dan gambar latar milik pemakai. Gambar baru disimpan sebagai draf sampai pemakai
 * menekan Simpan, sama seperti layoutnya.
 *
 * Semua fungsi membaca berkas atau mendekode gambar, jadi panggil di luar main thread.
 */
class ImageStore(private val context: Context) {
    private inner class Picture(name: String) {
        private val saved = File(context.filesDir, name)
        private val draft = File(context.filesDir, "$name.draf")
        private val current get() = if (draft.exists()) draft else saved

        val exists get() = current.exists()
        val hasDraft get() = draft.exists()

        fun load(): Bitmap? = try {
            if (exists) decode(ImageDecoder.createSource(current)) else null
        } catch (_: IOException) {
            null
        }

        /**
         * [aspect] adalah lebar dibagi tinggi yang diwajibkan, atau null kalau bebas.
         *
         * @throws IOException kalau [source] bukan gambar yang bisa dibaca atau bentuknya lain; gambar lama
         * tetap dipakai.
         */
        fun replace(source: ImageDecoder.Source, aspect: Float? = null): Bitmap {
            val bitmap = decode(source)
            if (aspect != null) requireShape(bitmap, aspect)
            val temp = File(draft.path + ".tmp")
            temp.outputStream().use {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IOException("gambar gagal ditulis")
            }
            if (!temp.renameTo(draft)) throw IOException("gambar gagal disimpan")
            return bitmap
        }

        fun keepDraft() {
            if (draft.exists()) draft.renameTo(saved)
        }

        fun dropDraft() {
            draft.delete()
        }
    }

    private val screenshot = Picture("screenshot_ml")
    private val custom = Picture("latar_sendiri")

    val hasCustom get() = custom.exists

    /** False selama yang dipakai masih gambar bawaan aplikasi. */
    val hasScreenshot get() = screenshot.exists

    /** Ada gambar baru yang belum disimpan. */
    val hasDrafts get() = screenshot.hasDraft || custom.hasDraft

    /** Screenshot terakhir yang diambil atau dipilih; kalau belum ada, gambar skema bawaan aplikasi. */
    fun screenshot(): Bitmap =
        screenshot.load() ?: decode(ImageDecoder.createSource(context.resources, R.drawable.ml_default))

    fun custom(): Bitmap? = custom.load()

    fun replaceScreenshot(png: ByteArray, aspect: Float? = null): Bitmap =
        screenshot.replace(ImageDecoder.createSource(ByteBuffer.wrap(png)), aspect)

    fun replaceScreenshot(uri: Uri, aspect: Float? = null): Bitmap =
        screenshot.replace(ImageDecoder.createSource(context.contentResolver, uri), aspect)

    fun replaceCustom(uri: Uri): Bitmap = custom.replace(ImageDecoder.createSource(context.contentResolver, uri))

    /** Gambar sekali pakai untuk mode Layar ML; tidak ditulis ke berkas. */
    fun read(png: ByteArray): Bitmap = decode(ImageDecoder.createSource(ByteBuffer.wrap(png)))

    fun keepDrafts() {
        screenshot.keepDraft()
        custom.keepDraft()
    }

    fun dropDrafts() {
        screenshot.dropDraft()
        custom.dropDraft()
    }

    private fun decode(source: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
        }

    companion object {
        private const val MAX_SIDE = 2400

        /** Cukup longgar untuk pembulatan ukuran, cukup ketat untuk menolak 16:10 di layar 16:9. */
        private const val ASPECT_TOLERANCE = 0.02f

        /** @throws WrongShapeException kalau lebar dibagi tinggi [image] bukan [aspect]. */
        fun requireShape(image: Bitmap, aspect: Float) {
            if (abs(image.width / (image.height * aspect) - 1f) > ASPECT_TOLERANCE) {
                throw WrongShapeException(image.width, image.height)
            }
        }
    }
}
