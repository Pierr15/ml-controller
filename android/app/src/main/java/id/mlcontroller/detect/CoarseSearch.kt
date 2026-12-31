package id.mlcontroller.detect

import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pencarian kasar di seluruh gambar: arah tepi dibulatkan ke 16 arah dan dilebarkan beberapa piksel, lalu
 * tiap ukuran pola dijumlahkan sekaligus untuk semua letak di kisi 4 piksel. Hasilnya calon yang letaknya
 * baru kira-kira; [HudDetector] yang merapatkannya.
 */
internal class CoarseSearch(map: EdgeMap) {
    private val columns = map.width / CELL
    private val rows = map.height / CELL
    private val stride = columns + 2 * PADDING

    /** Kecocokan 0..5 per arah, lalu per fase: letak ganjil atau genap dalam satuan 2 piksel. */
    private val matches = Array(DIRECTIONS) { Array(4) { ByteArray(stride * (rows + 2 * PADDING)) } }
    private val sum = ByteArray(stride * rows)
    private val best = ByteArray(stride * rows)
    private val bestScale = ByteArray(stride * rows)
    private val addend = ByteArray(stride * rows)

    init {
        val directions = spread(peaksOf(map), map.width)
        for (direction in 0 until DIRECTIONS) {
            val low = MATCH[direction]
            val high = MATCH[DIRECTIONS + direction]
            for (phase in 0 until 4) {
                val out = matches[direction][phase]
                out.fill(NEUTRAL)
                for (row in 0 until rows) {
                    var to = (row + PADDING) * stride + PADDING
                    var from = (CELL * row + 2 * (phase shr 1)) * map.width + 2 * (phase and 1)
                    for (column in 0 until columns) {
                        val seen = directions[from].toInt()
                        val a = low[seen and 255]
                        val b = high[seen shr 8 and 255]
                        out[to++] = if (a > b) a else b
                        from += CELL
                    }
                }
            }
        }
    }

    /** Satu bit per arah, hanya di puncak tepi: tepi yang tebal tidak boleh memenuhi peta. */
    private fun peaksOf(map: EdgeMap): ShortArray {
        val out = ShortArray(map.width * map.height)
        for (y in 1 until map.height - 1) {
            for (i in y * map.width + 1 until y * map.width + map.width - 1) {
                val edge = map.edges[i].toInt() and 0xffff
                if (edge == 0) continue
                val direction = (edge + 2 shr 2) and 15
                val step = STEP_X[direction] + STEP_Y[direction] * map.width
                val strength = edge shr 6
                if (strength < (map.edges[i + step].toInt() and 0xffff) shr 6) continue
                if (strength < (map.edges[i - step].toInt() and 0xffff) shr 6) continue
                out[i] = (1 shl direction).toShort()
            }
        }
        return out
    }

    /** Tiap piksel mengumpulkan arah di jendela -3..+3, mendatar lalu tegak; geser 1, 2, 3 membentuk jendela 7. */
    private fun spread(bits: ShortArray, width: Int): ShortArray {
        val other = ShortArray(bits.size)
        for (step in intArrayOf(1, width)) {
            merge(bits, other, step)
            merge(other, bits, 2 * step)
            merge(bits, other, 3 * step)
            bits.fill(0)
            System.arraycopy(other, 0, bits, 3 * step, bits.size - 3 * step)
        }
        return bits
    }

    private fun merge(from: ShortArray, to: ShortArray, shift: Int) {
        System.arraycopy(from, 0, to, 0, from.size)
        for (i in 0 until from.size - shift) to[i] = (from[i].toInt() or from[i + shift].toInt()).toShort()
    }

    /** Calon terbaik untuk [pattern], dari yang paling cocok. */
    fun find(pattern: IconPattern): List<Candidate> {
        val points = min(pattern.size, POINTS)
        val threshold = (points * FULL_MATCH * THRESHOLD).toInt()
        best.fill(threshold.toByte())
        for (k in SCALES.indices) {
            sum.fill(0)
            for (i in 0 until points) {
                val x = (pattern.x[i] * SCALES[k] / 2).roundToInt().coerceIn(-2 * PADDING, 2 * PADDING - 1)
                val y = (pattern.y[i] * SCALES[k] / 2).roundToInt().coerceIn(-2 * PADDING, 2 * PADDING - 1)
                val direction = (pattern.direction[i] + 2 shr 2) and 15
                add(matches[direction][(y and 1) * 2 + (x and 1)], (PADDING + (y shr 1)) * stride + PADDING + (x shr 1))
            }
            for (i in sum.indices) {
                if ((sum[i].toInt() and 255) > (best[i].toInt() and 255)) {
                    best[i] = sum[i]
                    bestScale[i] = k.toByte()
                }
            }
        }
        return peaks(threshold).map { packed ->
            val cell = packed and CELL_MASK
            val x = CELL * (cell % stride)
            val y = CELL * (cell / stride)
            Candidate(pattern, x.toFloat(), y.toFloat(), SCALES[bestScale[cell].toInt()])
        }
    }

    /** Disalin dulu supaya indeks kedua larik sama; dengan begitu mesin virtual bisa menjumlah banyak letak sekaligus. */
    private fun add(from: ByteArray, start: Int) {
        val count = sum.size - 2 * PADDING
        System.arraycopy(from, start, addend, 0, count)
        for (i in 0 until count) sum[i] = (sum[i] + addend[i]).toByte()
    }

    /** Letak yang nilainya lebih tinggi dari kedelapan tetangganya, sebagai nilai shl 20 | letak. */
    private fun peaks(threshold: Int): List<Int> {
        fun value(x: Int, y: Int) =
            if (x < 0 || y < 0 || x >= columns || y >= rows) 0 else best[y * stride + x].toInt() and 255

        val found = ArrayList<Int>()
        for (y in 0 until rows) for (x in 0 until columns) {
            val v = value(x, y)
            if (v <= threshold) continue
            // Di dataran yang sama tinggi, hanya sudut kiri atasnya yang diambil.
            if (v <= value(x - 1, y) || v <= value(x, y - 1) || v <= value(x - 1, y - 1) || v <= value(x + 1, y - 1)) continue
            if (v < value(x + 1, y) || v < value(x, y + 1) || v < value(x + 1, y + 1) || v < value(x - 1, y + 1)) continue
            found += v shl 20 or (y * stride + x)
        }
        found.sortDescending()
        return found.take(MOST)
    }

    private companion object {
        const val CELL = 4
        const val CELL_MASK = 0xfffff
        const val DIRECTIONS = 16

        /** Pinggiran kosong selebar setengah pola terbesar, dan nilainya: ikon yang terpotong tepi layar tetap bisa lolos. */
        const val PADDING = 32
        const val NEUTRAL: Byte = 3

        /** Titik yang dijumlahkan; paling banyak 51 supaya jumlahnya muat di 8 bit. */
        const val POINTS = 48
        const val FULL_MATCH = 5
        const val THRESHOLD = 0.7f
        const val MOST = 250

        /** ML membolehkan ukuran 50 sampai 150 persen. */
        val SCALES = FloatArray(14) { 0.5f * 1.09.pow(it).toFloat() }

        val STEP_X = intArrayOf(1, 1, 1, 0, 0, 0, -1, -1, -1, -1, -1, 0, 0, 0, 1, 1)
        val STEP_Y = intArrayOf(0, 0, 1, 1, 1, 1, 1, 0, 0, 0, -1, -1, -1, -1, -1, 0)

        /** Kecocokan terbaik antara satu arah dan kumpulan 8 arah: 16 larik untuk arah 0..7, lalu 16 untuk 8..15. */
        val MATCH = Array(2 * DIRECTIONS) { k ->
            ByteArray(256) { seen ->
                (0..7).filter { seen shr it and 1 == 1 }.maxOfOrNull { bit ->
                    val other = if (k < DIRECTIONS) bit else bit + 8
                    val turn = (k - other) and 15
                    when (min(turn, DIRECTIONS - turn)) {
                        0 -> FULL_MATCH
                        1 -> 4
                        2 -> 1
                        else -> 0
                    }
                }?.toByte() ?: 0
            }
        }
    }
}
