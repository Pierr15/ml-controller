package id.mlcontroller.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import id.mlcontroller.R
import id.mlcontroller.pad.Profiles
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/** Gambarnya terbaca, tetapi bentuknya berbeda dari layar ML, jadi titik di atasnya pasti meleset. */
class WrongShapeException(val width: Int, val height: Int) : IOException("bentuk gambar tidak cocok")

/**
 * Screenshot ML dan gambar latar milik pemakai. Gambar baru disimpan sebagai draf sampai pemakai
 * menekan Simpan, sama seperti layoutnya. Screenshot ML dipakai bersama; gambar latar milik satu profil, dan
 * profil yang diimpor belum punya.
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

        /** Salinan yang terputus tidak boleh terlihat seperti gambar yang ada, jadi namanya diberikan paling akhir. */
        fun copyTo(other: Picture) {
            if (!saved.exists()) return
            val temp = File(other.saved.path + ".tmp")
            saved.copyTo(temp, overwrite = true)
            temp.renameTo(other.saved)
        }

        fun delete() {
            draft.delete()
            saved.delete()
        }
    }

    private val screenshot = Picture("screenshot_ml")

    /** Nama tanpa nomor berasal dari sebelum ada profil, jadi gambar lama tetap milik profil pertama. */
    private fun customOf(profile: Int) =
        Picture(if (profile == Profiles.FIRST_ID) "latar_sendiri" else "latar_sendiri_$profile")

    fun hasCustom(profile: Int) = customOf(profile).exists

    /** False selama yang dipakai masih gambar bawaan aplikasi. */
    val hasScreenshot get() = screenshot.exists

    /** Ada gambar baru yang belum disimpan. */
    fun hasDrafts(profile: Int) = screenshot.hasDraft || customOf(profile).hasDraft

    /** Screenshot terakhir yang diambil atau dipilih; kalau belum ada, gambar skema bawaan aplikasi. */
    fun screenshot(): Bitmap =
        screenshot.load() ?: decode(ImageDecoder.createSource(context.resources, R.drawable.ml_default))

    /** Null kalau profilnya tidak punya gambar, atau gambarnya tidak terbaca. */
    fun custom(profile: Int): Bitmap? = customOf(profile).load()

    fun replaceScreenshot(png: ByteArray, aspect: Float? = null): Bitmap =
        screenshot.replace(ImageDecoder.createSource(ByteBuffer.wrap(png)), aspect)

    fun replaceScreenshot(uri: Uri, aspect: Float? = null): Bitmap =
        screenshot.replace(ImageDecoder.createSource(context.contentResolver, uri), aspect)

    fun replaceCustom(profile: Int, uri: Uri): Bitmap =
        customOf(profile).replace(ImageDecoder.createSource(context.contentResolver, uri))

    fun copyCustom(from: Int, to: Int) = customOf(from).copyTo(customOf(to))

    fun deleteCustom(profile: Int) = customOf(profile).delete()

    /** Gambar sekali pakai untuk mode Layar ML; tidak ditulis ke berkas. */
    fun read(png: ByteArray): Bitmap = decode(ImageDecoder.createSource(ByteBuffer.wrap(png)))

    fun keepDrafts(profile: Int) {
        screenshot.keepDraft()
        customOf(profile).keepDraft()
    }

    fun dropDrafts(profile: Int) {
        screenshot.dropDraft()
        customOf(profile).dropDraft()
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
