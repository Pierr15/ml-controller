package id.mlcontroller.pad

import kotlin.math.min

/**
 * Menempatkan layar ML (16:9) di layar HP yang lebih lebar dengan cara yang sama seperti ML
 * menata HUD-nya: separuh kiri ikut tepi kiri, separuh kanan ikut tepi kanan, tanpa melar.
 * Dipakai untuk layout awal, latar screenshot, dan sentuhan di luar tombol, jadi ketiganya cocok.
 */
class HudMapping(val width: Float, val height: Float, sourceAspect: Float = 16f / 9f) : ScreenMap {
    /** Tinggi dan lebar gambar ML di layar HP, sebelum dibelah. */
    override val imageHeight = min(height, width / sourceAspect)
    override val imageWidth = imageHeight * sourceAspect

    val top = (height - imageHeight) / 2f

    /** Jarak dari tepi layar, supaya ibu jari dan gestur tepi punya ruang. Nol di layar 16:9. */
    val inset = min((width - imageWidth) / 4f, height * 0.06f)

    /** Celah di tengah layar antara dua separuh gambar. */
    val gapStart = inset + imageWidth / 2f
    val gapEnd = width - inset - imageWidth / 2f

    fun x(fraction: Float) =
        if (fraction < 0.5f) inset + fraction * imageWidth else width - inset - (1f - fraction) * imageWidth

    fun y(fraction: Float) = top + fraction * imageHeight

    /** Kebalikan [x]. Celahnya tidak ada di ML, jadi seluruhnya dianggap tengah layar. */
    override fun xAt(x: Float) = when {
        x < gapStart -> (x - inset) / imageWidth
        x > gapEnd -> 1f - (width - inset - x) / imageWidth
        else -> 0.5f
    }

    override fun yAt(y: Float) = (y - top) / imageHeight
}
