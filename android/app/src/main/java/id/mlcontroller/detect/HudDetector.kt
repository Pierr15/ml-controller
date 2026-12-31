package id.mlcontroller.detect

import id.mlcontroller.pad.HudIcon
import id.mlcontroller.pad.IconMatch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Mencari ikon HUD ML di screenshot layar atur HUD. Yang dicocokkan arah garis tepi ikon, bukan warnanya, jadi
 * tetap dikenali walau tembus pandang, diperbesar, atau latarnya lain; warna hanya bukti tambahan.
 *
 * [patterns] adalah isi `res/raw/ikon_ml.bin`. Tidak aman dipakai dari beberapa thread sekaligus.
 */
class HudDetector(patterns: ByteArray) {
    private val patterns = IconPattern.readAll(patterns)

    private class Decision(val icon: HudIcon, val at: Candidate, val sure: Boolean)

    /**
     * [argb] berisi piksel baris demi baris. Ikon yang tidak ditemukan tidak ada di hasilnya, begitu juga yang
     * pusatnya di luar layar, karena tidak bisa ditekan.
     */
    fun detect(argb: IntArray, width: Int, height: Int): List<IconMatch> {
        val map = EdgeMap.of(argb, width, height)
        val coarse = CoarseSearch(map)
        val candidates = patterns.filter { it.icon != HudIcon.PLUS1 }.associate { it.icon to refine(map, it, coarse) }
        return decide(map, candidates).mapNotNull {
            val x = (it.at.x + 0.5f) / map.width
            val y = (it.at.y + 0.5f) / map.height
            if (x in 0f..1f && y in 0f..1f) IconMatch(it.icon, x, y, it.at.scale, it.sure) else null
        }
    }

    /** Saring bertahap dengan sebagian titik; hanya yang menjanjikan dirapatkan sepenuhnya. */
    private fun refine(map: EdgeMap, pattern: IconPattern, coarse: CoarseSearch): List<Candidate> {
        val found = coarse.find(pattern)
        // Di kisi kasar ukurannya sering salah satu-dua langkah, jadi calon teratas dicoba juga dari ukuran lain.
        var rest = found + found.take(RESCALED).flatMap { c ->
            RESCALE.map { Candidate(pattern, c.x, c.y, c.scale * it) }
        }
        for ((reach, kept) in SIEVE) {
            for (candidate in rest) {
                align(map, candidate, reach, FEW_POINTS)
                candidate.shape = shapeOf(map, candidate, FEW_POINTS)
            }
            rest = rest.sortedByDescending { it.shape }.take(kept)
        }
        val good = rest.onEach { settle(map, it) }.sortedByDescending { it.score }.toMutableList()
        // Ukuran bisa tersangkut di garis yang salah: coba lagi dari ukuran di sekitarnya.
        for (i in 0 until min(RETRIED, good.size)) for (factor in RETRY) {
            val other = Candidate(pattern, good[i].x, good[i].y, good[i].scale * factor)
            settle(map, other)
            if (other.score > good[i].score) good[i] = other
        }
        return good.sortedByDescending { it.score }
    }

    // ---- keputusan ----

    private fun decide(map: EdgeMap, candidates: Map<HudIcon, List<Candidate>>): List<Decision> {
        val out = ArrayList<Decision>()
        for ((icon, all) in candidates) {
            if (icon !in BESIDE_ATTACK) decideAlone(map, icon, all)?.let(out::add)
        }
        val attack = out.find { it.icon == HudIcon.ATTACK }
        for (icon in BESIDE_ATTACK) decideBeside(map, icon, candidates.getValue(icon), attack)?.let(out::add)

        // Tombol + selalu menempel pada skill-nya. Tanpa skill yang dikenali, pemiliknya tidak bisa dipastikan.
        for ((skill, plus) in PLUS_OF) {
            val host = out.find { it.icon == skill } ?: continue
            expect(map, host, plus)?.let { out += Decision(plus, it, host.sure) }
        }
        return out
    }

    private fun decideAlone(map: EdgeMap, icon: HudIcon, all: List<Candidate>): Decision? {
        // Ikon sinyal juga muncul kecil di spanduk pesan ML, di antara potret dan tulisan. Itu bukan tombolnya.
        val allowed = if (icon in SIGNALS) all.filter { it.score < DOUBT || bannerAround(map, it) < 0.7f } else all
        val best = allowed.firstOrNull { it.score > DOUBT } ?: return null
        val twin = allowed.any { !near(it, best, 8f) && it.score > max(best.score - TWIN_GAP, TWIN_SCORE) }
        val inBanner = icon in SIGNALS && bannerAround(map, best) > 0.5f
        return Decision(icon, best, best.score >= enough(icon) && !twin && !inBanner)
    }

    /** Minion dan Turret biasanya ikut Attack: di letak yang sudah diduga, nilai lebih rendah sudah cukup. */
    private fun decideBeside(map: EdgeMap, icon: HudIcon, all: List<Candidate>, attack: Decision?): Decision? {
        val best = all.firstOrNull { it.score > EXPECTED }
        val expected = attack?.let { expect(map, it, icon) }
        val sure = best != null && best.score >= enough(icon)
        return when {
            expected != null && best != null && near(best, expected, 4f) ->
                Decision(icon, if (best.score > expected.score) best else expected, attack.sure || sure)
            expected != null && !sure -> Decision(icon, expected, attack.sure)
            best != null && best.score > DOUBT -> Decision(icon, best, sure)
            else -> null
        }
    }

    /**
     * Nilai terkecil supaya dinyatakan ditemukan, kira-kira di tengah antara nilai tertinggi benda lain dan
     * nilai terendah ikon yang benar. Kapak di spanduk dan Attack versi lama paling mirip, jadi batasnya tinggi.
     */
    private fun enough(icon: HudIcon) = when (icon) {
        HudIcon.CALL_ATTACK -> 0.79f
        HudIcon.CALL_GATHER, HudIcon.MINION, HudIcon.TURRET -> 0.76f
        HudIcon.RECALL, HudIcon.ATTACK -> 0.73f
        HudIcon.MOVE -> 0.66f
        else -> 0.7f
    }

    private fun near(a: Candidate, b: Candidate, distance: Float) =
        abs(a.x - b.x) < distance && abs(a.y - b.y) < distance

    /** Cari [icon] di letak bawaannya terhadap [host]; null kalau tidak ada di sana. */
    private fun expect(map: EdgeMap, host: Decision, icon: HudIcon): Candidate? {
        // Ketiga ikon + sama, jadi polanya cukup satu.
        val pattern = patterns.find { it.icon == icon } ?: patterns.first { it.icon == HudIcon.PLUS1 }
        val x = host.at.x + (icon.x - host.icon.x) * PATTERN_SCALE * host.at.scale
        val y = host.at.y + (icon.y - host.icon.y) * PATTERN_SCALE * host.at.scale
        val candidate = Candidate(pattern, x, y, host.at.scale)
        // Ukurannya ikut [host]. Kalau dibiarkan bebas, ia tertarik ke cincin emas tanda sedang dipilih.
        settle(map, candidate, RIGID)
        return candidate.takeIf { it.score > EXPECTED && abs(it.x - x) < 4f && abs(it.y - y) < 4f }
    }

    /**
     * Bukti bahwa ikon sinyal ini ada di spanduk pesan: 0 kalau tidak ada tulisan di kanannya, selain itu
     * seberapa utuh lingkaran potret di kirinya.
     */
    private fun bannerAround(map: EdgeMap, at: Candidate): Float {
        val s = at.scale
        var pixels = 0
        var edges = 0
        for (y in (at.y - 9 * s).toInt()..(at.y + 9 * s).toInt()) {
            for (x in (at.x + 54 * s).toInt()..(at.x + 95 * s).toInt()) {
                pixels++
                val i = map.indexOf(x.toFloat(), y.toFloat())
                if (i >= 0 && (map.edges[i].toInt() and 0xffff) > TEXT_EDGE shl 6) edges++
            }
        }
        if (edges < 0.35f * pixels) return 0f

        // Jarak dan jari-jari potret beda sedikit antar versi ML.
        var best = 0
        for (distance in 54..78 step 2) for (dy in -2..2) for (share in 34..42 step 2) {
            best = max(best, circleAt(map, at.x - distance * s, at.y + dy, distance * s * share / 100))
        }
        return best / CIRCLE_POINTS.toFloat()
    }

    /** Berapa dari [CIRCLE_POINTS] titik di lingkaran ini yang tepinya memang menghadap ke pusat. */
    private fun circleAt(map: EdgeMap, x: Float, y: Float, radius: Float): Int {
        var count = 0
        for (k in 0 until CIRCLE_POINTS) {
            val i = map.indexOf(x + radius * EdgeMap.COS[2 * k], y + radius * EdgeMap.COS[2 * k + 48 and 63])
            val edge = if (i < 0) 0 else map.edges[i].toInt()
            if (edge != 0 && abs(EdgeMap.COS[edge - 2 * k and 63]) > 0.85f) count++
        }
        return count
    }

    // ---- merapatkan dan menilai ----

    /** Rapatkan [candidate] ke gambar, lalu nilai. [stiffness] yang besar menahan ukurannya. */
    private fun settle(map: EdgeMap, candidate: Candidate, stiffness: Float = FLEXIBLE) {
        for (reach in SETTLE_REACH) align(map, candidate, reach, candidate.pattern.size, stiffness)
        candidate.shape = shapeOf(map, candidate, candidate.pattern.size)
        candidate.contrast = contrastOf(map, candidate)
        candidate.color = colorOf(map, candidate)
    }

    /**
     * Geser dan besarkan [candidate]: tiap titik mencari puncak tepi sampai [reach] piksel di sepanjang arahnya,
     * lalu letak dan ukuran yang paling sesuai dihitung dengan kuadrat terkecil.
     */
    private fun align(map: EdgeMap, candidate: Candidate, reach: Int, points: Int, stiffness: Float = FLEXIBLE) {
        val pattern = candidate.pattern
        val edges = map.edges
        val right = map.width - reach - 2f
        val bottom = map.height - reach - 2f
        var a00 = 0.5f
        var a01 = 0f
        var a02 = 0f
        var a11 = 0.5f
        var a12 = 0f
        var a22 = stiffness
        var b0 = 0f
        var b1 = 0f
        var b2 = 0f
        for (i in 0 until min(points, pattern.size)) {
            val nx = pattern.nx[i]
            val ny = pattern.ny[i]
            val direction = pattern.direction[i]
            val x = candidate.x + pattern.x[i] * candidate.scale
            val y = candidate.y + pattern.y[i] * candidate.scale
            if (!(x > reach + 1 && y > reach + 1 && x < right && y < bottom)) continue

            var best = 0f
            var bestStep = 0
            var bestCos = 0f
            for (step in -reach..reach) {
                val at = (y + step * ny + 0.5f).toInt() * map.width + (x + step * nx + 0.5f).toInt()
                val edge = edges[at].toInt() and 0xffff
                val cos = EdgeMap.COS[edge - direction and 63]
                if (edge == 0 || cos < 0.8f) continue
                val value = cos * (edge shr 6) * (1 - 0.1f * abs(step))
                if (value > best) {
                    best = value
                    bestStep = step
                    bestCos = cos
                }
            }
            if (best == 0f) continue

            // Puncak sebenarnya ada di antara piksel: ambil dari parabola lewat tiga nilai.
            val before = map.slopeAt(x, y, bestStep - 1, nx, ny, direction)
            val middle = map.slopeAt(x, y, bestStep, nx, ny, direction)
            val after = map.slopeAt(x, y, bestStep + 1, nx, ny, direction)
            val bend = before + after - 2 * middle
            val shift = bestStep + if (bend < -1e-3f) ((before - after) / (2 * bend)).coerceIn(-0.5f, 0.5f) else 0f

            val outward = pattern.x[i] * nx + pattern.y[i] * ny
            val far = shift / (reach + 1.5f)
            val weight = (bestCos - 0.75f) * 4 * (1 - far * far)
            a00 += weight * nx * nx
            a01 += weight * nx * ny
            a02 += weight * nx * outward
            a11 += weight * ny * ny
            a12 += weight * ny * outward
            a22 += weight * outward * outward
            b0 += weight * nx * shift
            b1 += weight * ny * shift
            b2 += weight * outward * shift
        }
        val c00 = a11 * a22 - a12 * a12
        val c01 = a02 * a12 - a01 * a22
        val c02 = a01 * a12 - a02 * a11
        val c12 = a01 * a02 - a00 * a12
        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-3f) return
        candidate.x += ((c00 * b0 + c01 * b1 + c02 * b2) / det).coerceIn(-6f, 6f)
        candidate.y += ((c01 * b0 + (a00 * a22 - a02 * a02) * b1 + c12 * b2) / det).coerceIn(-6f, 6f)
        val growth = ((c02 * b0 + c12 * b1 + (a00 * a11 - a01 * a01) * b2) / det).coerceIn(-0.12f, 0.12f)
        candidate.scale = (candidate.scale + growth).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /** Bagian titik tepi yang arahnya cocok, 0..1. Titik di luar layar tidak dihitung, asal separuhnya terlihat. */
    private fun shapeOf(map: EdgeMap, candidate: Candidate, points: Int): Float {
        val pattern = candidate.pattern
        val wanted = min(points, pattern.size)
        var sum = 0f
        var visible = 0
        for (i in 0 until wanted) {
            val nx = pattern.nx[i]
            val ny = pattern.ny[i]
            val x = candidate.x + pattern.x[i] * candidate.scale
            val y = candidate.y + pattern.y[i] * candidate.scale
            if (map.indexOf(x, y) < 0) continue
            visible++
            var best = 0f
            for (step in -1..1) {
                val at = map.indexOf(x + step * nx, y + step * ny)
                if (at < 0) continue
                val edge = map.edges[at].toInt()
                if (edge != 0) best = max(best, EdgeMap.COS[edge - pattern.direction[i] and 63])
            }
            sum += max(0f, 2 * best - 1)
        }
        return sum / max(visible, wanted / 2)
    }

    /** Kemiripan beda warna di kedua sisi tepi, -1..1. Latar yang menembus ikon saling menghapus. */
    private fun contrastOf(map: EdgeMap, candidate: Candidate): Float {
        val pattern = candidate.pattern
        val side = max(1f, IconPattern.SIDE * min(1f, candidate.scale))
        var pp = 1f
        var ii = 1f
        var pi = 0f
        for (i in 0 until pattern.size) {
            val x = candidate.x + pattern.x[i] * candidate.scale
            val y = candidate.y + pattern.y[i] * candidate.scale
            val a = map.indexOf(x + side * pattern.nx[i], y + side * pattern.ny[i])
            val b = map.indexOf(x - side * pattern.nx[i], y - side * pattern.ny[i])
            if (a < 0 || b < 0) continue
            for (k in 0..2) {
                val wanted = pattern.contrast[3 * i + k].toFloat()
                val seen = ((map.rgb[3 * a + k].toInt() and 255) - (map.rgb[3 * b + k].toInt() and 255)) / 2f
                pp += wanted * wanted
                ii += seen * seen
                pi += wanted * seen
            }
        }
        return pi / sqrt(pp * ii)
    }

    /** Korelasi warna, -1..1. Tidak peduli terang, kontras, dan latar rata yang menembus. */
    private fun colorOf(map: EdgeMap, candidate: Candidate): Float {
        val pattern = candidate.pattern
        val samples = pattern.colorX.size
        var pp = 0f
        var ii = 0f
        var pi = 0f
        for (k in 0..2) {
            var visible = 0
            var sumPattern = 0f
            var sumImage = 0f
            for (i in 0 until samples) {
                val x = candidate.x + pattern.colorX[i] * candidate.scale
                val at = map.indexOf(x, candidate.y + pattern.colorY[i] * candidate.scale)
                if (at < 0) continue
                val wanted = (pattern.colors[3 * i + k].toInt() and 255).toFloat()
                val seen = (map.rgb[3 * at + k].toInt() and 255).toFloat()
                visible++
                sumPattern += wanted
                sumImage += seen
                pp += wanted * wanted
                ii += seen * seen
                pi += wanted * seen
            }
            if (visible <= samples / 2) return 0f
            pp -= sumPattern * sumPattern / visible
            ii -= sumImage * sumImage / visible
            pi -= sumPattern * sumImage / visible
        }
        return if (ii < 1f) 0f else pi / sqrt(pp * ii)
    }

    private companion object {
        /** Piksel [EdgeMap] per piksel screenshot 1080 baris. */
        const val PATTERN_SCALE = EdgeMap.HEIGHT / HudIcon.SOURCE_HEIGHT

        /** Saringan bertahap: jangkauan geser, lalu banyaknya calon yang diteruskan. */
        val SIEVE = listOf(5 to 50, 3 to 14)
        const val FEW_POINTS = 36
        const val RESCALED = 15
        val RESCALE = floatArrayOf(0.87f, 1.15f)
        const val RETRIED = 2
        val RETRY = floatArrayOf(0.85f, 0.92f, 1.08f, 1.17f)
        val SETTLE_REACH = intArrayOf(4, 3, 2, 2)

        /** Tahanan terhadap perubahan ukuran saat merapatkan. */
        const val FLEXIBLE = 50f
        const val RIGID = 1e9f

        /** Sedikit lebih lebar dari 50 sampai 150 persen yang dibolehkan ML. */
        const val MIN_SCALE = 0.45f
        const val MAX_SCALE = 1.65f

        /** Di bawah nilai ini tidak dilaporkan sama sekali. */
        const val DOUBT = 0.6f

        /** Dua tempat dengan nilai sedekat ini, dan keduanya tinggi: tidak bisa memilih, jadi ragu. */
        const val TWIN_GAP = 0.1f
        const val TWIN_SCORE = 0.68f

        /** Batas di letak yang sudah diduga. Tanpa ikon di sana, nilainya dalam uji paling tinggi 0,38. */
        const val EXPECTED = 0.52f

        const val TEXT_EDGE = 40
        const val CIRCLE_POINTS = 32

        val SIGNALS = setOf(HudIcon.CALL_ATTACK, HudIcon.CALL_RETREAT, HudIcon.CALL_GATHER)
        val BESIDE_ATTACK = listOf(HudIcon.MINION, HudIcon.TURRET)
        val PLUS_OF = listOf(
            HudIcon.SKILL1 to HudIcon.PLUS1,
            HudIcon.SKILL2 to HudIcon.PLUS2,
            HudIcon.ULTIMATE to HudIcon.PLUS_ULTIMATE,
        )
    }
}
