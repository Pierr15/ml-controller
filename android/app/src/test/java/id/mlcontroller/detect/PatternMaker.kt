package id.mlcontroller.detect

import id.mlcontroller.pad.HudIcon
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Membuat ulang `res/raw/ikon_ml.bin`, misalnya kalau ML mengganti gambar ikonnya. Bukan tes: hanya jalan kalau
 * variabel `POLA_DARI` berisi screenshot layar atur HUD 1920×1080 dengan susunan bawaan (letaknya di [HudIcon]):
 *
 *     $env:POLA_DARI = "D:\gambar\hud.png"
 *     .\gradlew.bat testDebugUnitTest --tests "*PatternMaker" --rerun
 */
class PatternMaker {
    /**
     * Daerah satu ikon dalam piksel screenshot. Garis di dalam [outline], atau dalam jarak [reach] kalau
     * bentuknya bundar, boleh dipakai; [core] adalah isi ikonnya, dan [rimShare] bagian terbanyak titik di luarnya.
     */
    private class Area(
        val icon: HudIcon,
        val reach: Float,
        val core: Float,
        val rimShare: Float,
        val outline: IntArray? = null,
    ) {
        fun contains(x: Float, y: Float) =
            if (outline == null) hypot(x - icon.x, y - icon.y) <= reach else inside(outline, x, y)

        private fun inside(corners: IntArray, x: Float, y: Float): Boolean {
            var inside = false
            var j = corners.size - 2
            for (i in corners.indices step 2) {
                val crosses = (corners[i + 1] > y) != (corners[j + 1] > y)
                val slope = (corners[j] - corners[i]) / (corners[j + 1] - corners[i + 1]).toFloat()
                if (crosses && x < slope * (y - corners[i + 1]) + corners[i]) inside = !inside
                j = i
            }
            return inside
        }
    }

    private class Edge(val x: Float, val y: Float, val nx: Float, val ny: Float, val strength: Float, val onRim: Boolean)

    // Cincin emas di sekeliling Ulti dan +Ulti di screenshot dasarnya hanya tanda sedang dipilih, jadi tidak ikut.
    private val areas = listOf(
        Area(HudIcon.MOVE, 160f, 80f, 0.35f),
        Area(
            HudIcon.ATTACK, 0f, 90f, 0.4f,
            intArrayOf(1802, 786, 1810, 795, 1892, 888, 1870, 1015, 1832, 1046, 1743, 1046, 1634, 956, 1658, 862, 1700, 813),
        ),
        Area(HudIcon.SKILL1, 84f, 60f, 0.25f),
        Area(HudIcon.SKILL2, 84f, 60f, 0.25f),
        Area(HudIcon.ULTIMATE, 80f, 60f, 0.25f),
        Area(HudIcon.EXTRA, 52f, 46f, 0.2f),
        Area(HudIcon.SPELL, 52f, 46f, 0.2f),
        Area(HudIcon.REGEN, 52f, 46f, 0.2f),
        Area(HudIcon.RECALL, 52f, 46f, 0.2f),
        Area(HudIcon.ITEM, 52f, 46f, 0.2f),
        Area(HudIcon.PLUS1, 46f, 38f, 0.4f),
        Area(HudIcon.MINION, 0f, 32f, 0.45f, intArrayOf(1603, 985, 1617, 975, 1634, 979, 1702, 1036, 1690, 1080, 1578, 1080)),
        Area(HudIcon.TURRET, 0f, 32f, 0.45f, intArrayOf(1819, 786, 1830, 766, 1900, 738, 1920, 735, 1920, 885, 1895, 872, 1825, 802)),
        Area(HudIcon.SHOP, 0f, 80f, 0.6f, intArrayOf(1758, 4, 1920, 4, 1920, 97, 1758, 97)),
        Area(HudIcon.CALL_ATTACK, 38f, 28f, 0.1f),
        Area(HudIcon.CALL_RETREAT, 38f, 30f, 0.1f),
        Area(HudIcon.CALL_GATHER, 38f, 34f, 0.1f),
        Area(HudIcon.CANCEL, 86f, 60f, 0.4f),
    )

    /** Ikon bergambar penuh. Warna isinya bisa dipercaya karena latar tidak menembus. */
    private val opaque = setOf(
        HudIcon.SKILL1, HudIcon.SKILL2, HudIcon.ULTIMATE, HudIcon.EXTRA,
        HudIcon.SPELL, HudIcon.REGEN, HudIcon.RECALL, HudIcon.ITEM,
    )

    @Test
    fun `tulis pola ikon`() {
        val source = System.getenv("POLA_DARI")
        assumeTrue("POLA_DARI tidak diisi", source != null)
        val bytes = make(Picture.read(File(source!!)))
        File("src/main/res/raw/ikon_ml.bin").writeBytes(bytes)
        println("ikon_ml.bin: ${bytes.size} byte")
    }

    fun make(picture: Picture): ByteArray {
        val map = EdgeMap.of(picture.argb, picture.width, picture.height)
        val sizes = floatArrayOf(0.66f, 0.82f, 1.22f, 1.5f).map { factor ->
            val height = (EdgeMap.HEIGHT * factor).roundToInt()
            height / EdgeMap.HEIGHT.toFloat() to EdgeMap.of(picture.argb, picture.width, picture.height, height)
        }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(areas.size)
            for (area in areas) {
                out.writeUTF(area.icon.key)
                writeEdges(out, map, area, choose(edgesOf(map, sizes, area), area))
                writeColors(out, map, area)
            }
        }
        return bytes.toByteArray()
    }

    private fun EdgeMap.strengthAt(i: Int) = ((edges[i].toInt() and 0xffff) shr 6).toFloat()

    private fun centerX(area: Area) = area.icon.x / 2f - 0.5f
    private fun centerY(area: Area) = area.icon.y / 2f - 0.5f
    private fun span(area: Area) = if (area.outline == null) (area.reach / 2 + 2).toInt() else 75

    /** Puncak tepi yang arahnya tetap sama waktu gambarnya dikecilkan dan dibesarkan; sisanya tidak bisa diandalkan. */
    private fun edgesOf(map: EdgeMap, sizes: List<Pair<Float, EdgeMap>>, area: Area): List<Edge> {
        val cx = centerX(area)
        val cy = centerY(area)
        val span = span(area)
        val found = ArrayList<Edge>()
        for (y in max(2, (cy - span).toInt())..min(map.height - 3, (cy + span).toInt())) {
            for (x in max(2, (cx - span).toInt())..min(map.width - 3, (cx + span).toInt())) {
                if (!area.contains(2 * x + 1f, 2 * y + 1f)) continue
                val i = y * map.width + x
                val strength = map.strengthAt(i)
                if (strength == 0f) continue
                val direction = map.edges[i].toInt() and 63
                val nx = EdgeMap.COS[direction]
                val ny = EdgeMap.COS[direction + 48 and 63]
                if (map.strengthAt(map.indexOf(x + nx, y + ny)) > strength) continue
                if (map.strengthAt(map.indexOf(x - nx, y - ny)) >= strength) continue
                val lasting = sizes.minOf { (factor, other) -> strongestNear(other, x, y, factor, direction) }
                if (lasting <= 0) continue

                // Puncak di antara piksel, dengan cara yang sama seperti detektor, supaya ukurannya tidak bias.
                val before = map.slopeAt(x.toFloat(), y.toFloat(), -1, nx, ny, direction)
                val middle = map.slopeAt(x.toFloat(), y.toFloat(), 0, nx, ny, direction)
                val after = map.slopeAt(x.toFloat(), y.toFloat(), 1, nx, ny, direction)
                val bend = before + after - 2 * middle
                val shift = if (bend < -1e-3f) ((before - after) / (2 * bend)).coerceIn(-0.5f, 0.5f) else 0f
                val onRim = hypot(2 * x + 1f - area.icon.x, 2 * y + 1f - area.icon.y) > area.core
                found += Edge(x + shift * nx - cx, y + shift * ny - cy, nx, ny, min(strength, lasting), onRim)
            }
        }
        return found.sortedByDescending { it.strength }
    }

    private fun strongestNear(map: EdgeMap, x: Int, y: Int, factor: Float, direction: Int): Float {
        val column = ((x + 0.5f) * factor - 0.5f).roundToInt()
        val row = ((y + 0.5f) * factor - 0.5f).roundToInt()
        var best = 0f
        for (b in row - 1..row + 1) for (a in column - 1..column + 1) {
            if (a !in 0 until map.width || b !in 0 until map.height) continue
            val i = b * map.width + a
            val match = EdgeMap.COS[map.edges[i] - direction and 63]
            if (match > 0.85f) best = max(best, match * map.strengthAt(i))
        }
        return best
    }

    /** Ambil yang terkuat dulu dengan jarak lebar, lalu makin rapat, supaya titik pertama sudah menyebar. */
    private fun choose(edges: List<Edge>, area: Area): List<Edge> {
        val chosen = ArrayList<Edge>()
        var spacing = span(area) * 0.5f
        var onRim = 0
        while (chosen.size < POINTS && spacing > CLOSEST) {
            for (edge in edges) {
                if (chosen.size == POINTS) break
                if (edge.onRim && onRim >= (chosen.size + 8) * area.rimShare) continue
                val crowded = chosen.any {
                    val distance = hypot(it.x - edge.x, it.y - edge.y)
                    distance < CLOSEST || distance < spacing && it.nx * edge.nx + it.ny * edge.ny > 0.2f
                }
                if (crowded) continue
                chosen += edge
                if (edge.onRim) onRim++
            }
            spacing *= 0.85f
        }
        return chosen
    }

    private fun writeEdges(out: DataOutputStream, map: EdgeMap, area: Area, edges: List<Edge>) {
        out.writeShort(edges.size)
        for (edge in edges) {
            out.writeShort((edge.x * IconPattern.POSITION_STEPS).roundToInt())
            out.writeShort((edge.y * IconPattern.POSITION_STEPS).roundToInt())
            out.writeByte((edge.nx * IconPattern.DIRECTION_STEPS).roundToInt())
            out.writeByte((edge.ny * IconPattern.DIRECTION_STEPS).roundToInt())
            val x = centerX(area) + edge.x
            val y = centerY(area) + edge.y
            val dx = IconPattern.SIDE * edge.nx
            val dy = IconPattern.SIDE * edge.ny
            val a = 3 * ((y + dy).roundToInt() * map.width + (x + dx).roundToInt())
            val b = 3 * ((y - dy).roundToInt() * map.width + (x - dx).roundToInt())
            for (k in 0..2) out.writeByte(((map.rgb[a + k].toInt() and 255) - (map.rgb[b + k].toInt() and 255)) / 2)
        }
    }

    /** Contoh warna di kisi sekitar 11×11 di dalam isi ikon. */
    private fun writeColors(out: DataOutputStream, map: EdgeMap, area: Area) {
        val cx = centerX(area)
        val cy = centerY(area)
        val radius = area.core / 2
        val spacing = radius * 1.7725f / 11
        val spots = ArrayList<Pair<Int, Int>>()
        if (area.icon in opaque) for (row in -8..8) for (column in -8..8) {
            if (hypot(column * spacing, row * spacing) > radius) continue
            spots += (cx + column * spacing).roundToInt() to (cy + row * spacing).roundToInt()
        }
        out.writeShort(spots.size)
        for ((x, y) in spots) {
            out.writeShort(((x - cx) * IconPattern.POSITION_STEPS).roundToInt())
            out.writeShort(((y - cy) * IconPattern.POSITION_STEPS).roundToInt())
            out.write(map.rgb, 3 * (y * map.width + x), 3)
        }
    }

    private companion object {
        const val POINTS = 110
        const val CLOSEST = 1.4f
    }
}
