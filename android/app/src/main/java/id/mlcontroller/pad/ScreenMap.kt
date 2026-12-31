package id.mlcontroller.pad

import kotlin.math.min

/** Menerjemahkan titik di layar HP menjadi titik di layar ML. */
interface ScreenMap {
    /** Ukuran layar ML di HP, dalam piksel HP. */
    val imageWidth: Float
    val imageHeight: Float

    /** Pecahan lebar dan tinggi layar ML di bawah titik HP ini. Di luar gambar hasilnya di luar 0..1. */
    fun xAt(x: Float): Float
    fun yAt(y: Float): Float
}

/**
 * Layar ML utuh di tengah layar HP, dipakai mode Layar ML. [sideRoom] adalah ruang paling sempit di kiri
 * dan kanan untuk ikon; di layar 20:9 ruangnya sudah ada tanpa mengecilkan gambar.
 */
class ScreenFrame(width: Float, height: Float, aspect: Float, sideRoom: Float) : ScreenMap {
    override val imageWidth = min(height * aspect, width - 2 * sideRoom).coerceAtLeast(1f)
    override val imageHeight = imageWidth / aspect

    val left = (width - imageWidth) / 2f
    val top = (height - imageHeight) / 2f

    override fun xAt(x: Float) = (x - left) / imageWidth

    override fun yAt(y: Float) = (y - top) / imageHeight
}
