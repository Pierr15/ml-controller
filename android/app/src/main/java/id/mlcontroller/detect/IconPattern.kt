package id.mlcontroller.detect

import id.mlcontroller.pad.HudIcon
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import kotlin.math.max

/**
 * Pola satu ikon dalam piksel [EdgeMap], dihitung dari titik tujuannya: titik tepi ([x], [y]) dengan arah
 * ([nx], [ny]) dan beda warna di kedua sisinya ([contrast]). Titiknya diurutkan supaya beberapa yang pertama
 * saja sudah menyebar ke seluruh ikon.
 *
 * Ikon bergambar penuh juga punya contoh warna ([colorX], [colorY], [colors]). Ikon tembus pandang tidak,
 * karena latar permainan ikut terlihat.
 */
internal class IconPattern(
    val icon: HudIcon,
    val x: FloatArray,
    val y: FloatArray,
    val nx: FloatArray,
    val ny: FloatArray,
    val contrast: ByteArray,
    val colorX: FloatArray,
    val colorY: FloatArray,
    val colors: ByteArray,
) {
    val size = x.size
    val direction = IntArray(size) { EdgeMap.directionOf(nx[it], ny[it]) }

    companion object {
        /** Letak disimpan dalam 1/32 piksel dan arah dalam 1/127, supaya seluruh pola hanya sekitar 23 KB. */
        const val POSITION_STEPS = 32f
        const val DIRECTION_STEPS = 127f

        /** Jarak dari garis tepi ke tempat warna kedua sisinya diambil. */
        const val SIDE = 1.6f

        /** Isi `res/raw/ikon_ml.bin`, ditulis oleh PatternMaker di folder tes. */
        fun readAll(bytes: ByteArray): List<IconPattern> = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            List(input.readUnsignedByte()) { input.readPattern() }
        }

        private fun DataInputStream.readPattern(): IconPattern {
            val key = readUTF()
            val icon = HudIcon.of(key) ?: throw IOException("pola untuk ikon tidak dikenal: $key")
            val edges = readUnsignedShort()
            val x = FloatArray(edges)
            val y = FloatArray(edges)
            val nx = FloatArray(edges)
            val ny = FloatArray(edges)
            val contrast = ByteArray(3 * edges)
            for (i in 0 until edges) {
                x[i] = readShort() / POSITION_STEPS
                y[i] = readShort() / POSITION_STEPS
                nx[i] = readByte() / DIRECTION_STEPS
                ny[i] = readByte() / DIRECTION_STEPS
                readFully(contrast, 3 * i, 3)
            }
            val samples = readUnsignedShort()
            val colorX = FloatArray(samples)
            val colorY = FloatArray(samples)
            val colors = ByteArray(3 * samples)
            for (i in 0 until samples) {
                colorX[i] = readShort() / POSITION_STEPS
                colorY[i] = readShort() / POSITION_STEPS
                readFully(colors, 3 * i, 3)
            }
            return IconPattern(icon, x, y, nx, ny, contrast, colorX, colorY, colors)
        }
    }
}

/** Dugaan bahwa [pattern] ada di ([x], [y]) dengan ukuran [scale], beserta nilai tiap buktinya. */
internal class Candidate(val pattern: IconPattern, var x: Float, var y: Float, var scale: Float) {
    var shape = 0f
    var color = 0f
    var contrast = 0f

    /** 0..1. Tanpa contoh warna, bentuk dan beda warna di tepinya yang menentukan. */
    val score: Float
        get() = if (pattern.colorX.isEmpty()) {
            0.6f * shape + 0.4f * max(0f, contrast)
        } else {
            0.5f * shape + 0.25f * (max(0f, color) + max(0f, contrast))
        }
}
