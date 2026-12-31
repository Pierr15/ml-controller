package id.mlcontroller.detect

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Screenshot yang sudah dikecilkan: warna ([rgb], 3 byte per piksel) dan tepinya ([edges]).
 *
 * Isi [edges] adalah kekuatan shl 6 | arah, dengan 64 arah; 0 berarti bukan tepi. Sengaja hanya 2 byte per
 * piksel: pencarian halus membacanya di letak acak, jadi kecepatannya bergantung pada muat tidaknya di cache.
 */
internal class EdgeMap(val width: Int, val height: Int, val rgb: ByteArray) {
    val edges = ShortArray(width * height)

    init {
        val stride = 3 * width
        val smooth = IntArray(stride)
        val slope = IntArray(stride)
        for (y in 1 until height - 1) {
            val row = y * stride
            for (k in 0 until stride) {
                val above = rgb[row + k - stride].toInt() and 255
                val below = rgb[row + k + stride].toInt() and 255
                smooth[k] = above + 2 * (rgb[row + k].toInt() and 255) + below
                slope[k] = below - above
            }
            for (x in 1 until width - 1) {
                // Sobel dari saluran warna yang paling kuat di piksel ini.
                var best = 16 * MIN_EDGE * MIN_EDGE - 1
                var bestX = 0
                var bestY = 0
                for (k in 3 * x..3 * x + 2) {
                    val dx = smooth[k + 3] - smooth[k - 3]
                    val dy = slope[k - 3] + 2 * slope[k] + slope[k + 3]
                    val strength = dx * dx + dy * dy
                    if (strength > best) {
                        best = strength
                        bestX = dx
                        bestY = dy
                    }
                }
                if (bestX == 0 && bestY == 0) continue
                val packed = (sqrt(best.toFloat()) / 2).toInt() shl 6 or directionOf(bestX, bestY)
                edges[y * width + x] = packed.toShort()
            }
        }
    }

    /** Kuat tepi searah [direction], [step] piksel dari ([x], [y]) ke arah itu. ([nx], [ny]) adalah vektornya. */
    fun slopeAt(x: Float, y: Float, step: Int, nx: Float, ny: Float, direction: Int): Float {
        val edge = edges[(y + step * ny + 0.5f).toInt() * width + (x + step * nx + 0.5f).toInt()].toInt() and 0xffff
        return (edge shr 6) * COS[edge - direction and 63]
    }

    /** Letak piksel di larik, atau -1 kalau di luar gambar. */
    fun indexOf(x: Float, y: Float): Int {
        val column = (x + 0.5f).toInt()
        val row = (y + 0.5f).toInt()
        return if (x < 0 || y < 0 || column >= width || row >= height) -1 else row * width + column
    }

    /** Pembagian [from] piksel ke [to] piksel: piksel asal mana saja dan bobotnya, dengan jumlah 1024. */
    private class Shares(from: Int, to: Int) {
        val start = IntArray(to + 1)
        val source: IntArray
        val weight: IntArray

        init {
            val sources = ArrayList<Int>()
            val weights = ArrayList<Int>()
            val step = from.toDouble() / to
            for (i in 0 until to) {
                val begin = i * step
                val end = (i + 1) * step
                val first = sources.size
                var rest = 1024
                for (j in begin.toInt()..min(from - 1, end.toInt())) {
                    val share = ((min(end, j + 1.0) - max(begin, j.toDouble())) / step * 1024).roundToInt()
                    if (share <= 0) continue
                    sources += j
                    weights += share
                    rest -= share
                }
                weights[first + (sources.size - first) / 2] += rest
                start[i + 1] = sources.size
            }
            source = sources.toIntArray()
            weight = weights.toIntArray()
        }
    }

    companion object {
        /** Semua gambar dikecilkan ke tinggi ini, supaya satu pola cukup untuk semua resolusi. */
        const val HEIGHT = 540

        /** Beda warna terkecil yang dianggap tepi; di bawahnya hanya derau dan sisa kompresi. */
        private const val MIN_EDGE = 5

        /** Kosinus selisih dua arah 0..63. */
        val COS = FloatArray(64) { cos(it * Math.PI / 32).toFloat() }

        private val ATAN = ByteArray(65) {
            (atan2(it.toFloat(), 64f) * (32 / Math.PI.toFloat())).roundToInt().toByte()
        }

        /** Arah vektor dalam 64 bagian lingkaran; lewat tabel karena dipanggil untuk tiap piksel tepi. */
        fun directionOf(x: Int, y: Int): Int {
            val a = abs(x)
            val b = abs(y)
            val octant = if (a >= b) ATAN[(64 * b + a / 2) / max(a, 1)].toInt() else 16 - ATAN[(64 * a + b / 2) / b]
            val turn = when {
                x >= 0 -> if (y >= 0) octant else -octant
                else -> if (y >= 0) 32 - octant else 32 + octant
            }
            return turn and 63
        }

        fun directionOf(x: Float, y: Float) = directionOf((x * 1000).toInt(), (y * 1000).toInt())

        /** [argb] baris demi baris. Dikecilkan dengan rata-rata luas, jadi tepinya sama halus dari resolusi mana pun. */
        fun of(argb: IntArray, width: Int, height: Int, toHeight: Int = HEIGHT): EdgeMap {
            val toWidth = (width.toLong() * toHeight / height.toDouble()).roundToInt().coerceAtLeast(1)
            val columns = Shares(width, toWidth)
            val rows = Shares(height, toHeight)
            val line = IntArray(3 * toWidth)
            val sum = IntArray(3 * toWidth)
            val out = ByteArray(3 * toWidth * toHeight)
            for (y in 0 until toHeight) {
                sum.fill(0)
                for (k in rows.start[y] until rows.start[y + 1]) {
                    val row = rows.source[k] * width
                    for (x in 0 until toWidth) {
                        var r = 0
                        var g = 0
                        var b = 0
                        for (q in columns.start[x] until columns.start[x + 1]) {
                            val color = argb[row + columns.source[q]]
                            val share = columns.weight[q]
                            r += (color shr 16 and 255) * share
                            g += (color shr 8 and 255) * share
                            b += (color and 255) * share
                        }
                        line[3 * x] = r
                        line[3 * x + 1] = g
                        line[3 * x + 2] = b
                    }
                    for (i in line.indices) sum[i] += (line[i] shr 4) * rows.weight[k]
                }
                for (i in sum.indices) out[3 * toWidth * y + i] = (sum[i] + 32768 shr 16).toByte()
            }
            return EdgeMap(toWidth, toHeight, out)
        }
    }
}
