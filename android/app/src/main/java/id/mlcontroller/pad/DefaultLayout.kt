package id.mlcontroller.pad

import id.mlcontroller.pad.ControlKind.DRAG
import id.mlcontroller.pad.ControlKind.JOYSTICK
import id.mlcontroller.pad.ControlKind.TAP
import kotlin.math.hypot

/**
 * Layout awal, diukur dari screenshot HUD ML 1920×1080. Gambar bawaannya (ml_default.jpg) hanya skema letaknya.
 * Titik tujuan adalah pusat ikon di screenshot itu; posisi di HP mengikuti [HudMapping].
 */
object DefaultLayout {
    private const val EDGE_MARGIN = 0.012f

    /** [radius] adalah ukuran tombol di HP, dalam piksel screenshot. */
    private class Spot(val kind: ControlKind, val label: String, val icon: HudIcon, val radius: Int)

    /** Urutannya menentukan id tombol. Layout lama dikenali dari id itu, jadi tombol baru ditambah di akhir. */
    private val spots = listOf(
        Spot(JOYSTICK, "Gerak", HudIcon.MOVE, 190),
        Spot(DRAG, "Attack", HudIcon.ATTACK, 114),
        Spot(DRAG, "S1", HudIcon.SKILL1, 78),
        Spot(DRAG, "S2", HudIcon.SKILL2, 78),
        Spot(DRAG, "Ulti", HudIcon.ULTIMATE, 84),
        Spot(DRAG, "Ekstra", HudIcon.EXTRA, 56),
        Spot(DRAG, "Spell", HudIcon.SPELL, 58),
        Spot(TAP, "Regen", HudIcon.REGEN, 54),
        Spot(TAP, "Recall", HudIcon.RECALL, 54),
        Spot(TAP, "Item", HudIcon.ITEM, 54),
        Spot(TAP, "+1", HudIcon.PLUS1, 52),
        Spot(TAP, "+2", HudIcon.PLUS2, 52),
        Spot(TAP, "+Ulti", HudIcon.PLUS_ULTIMATE, 52),
        Spot(TAP, "Minion", HudIcon.MINION, 50),
        Spot(TAP, "Turret", HudIcon.TURRET, 50),
        Spot(TAP, "Toko", HudIcon.SHOP, 46),
        Spot(TAP, "Serang", HudIcon.CALL_ATTACK, 46),
        Spot(TAP, "Mundur", HudIcon.CALL_RETREAT, 46),
        Spot(TAP, "Kumpul", HudIcon.CALL_GATHER, 46),
    )

    val cancel = CancelArea(
        x = HudIcon.CANCEL.x / HudIcon.SOURCE_WIDTH,
        y = HudIcon.CANCEL.y / HudIcon.SOURCE_HEIGHT,
        radius = 82 / HudIcon.SOURCE_HEIGHT,
    )

    /**
     * Ikon untuk tombol dari layout sebelum 1.3.0, yang belum mencatatnya: labelnya masih bawaan, atau titik
     * tujuannya masih di sekitar ikon bawaan. Kalau keduanya sudah diganti, tombolnya bisa saja sudah dipakai
     * untuk hal lain, jadi dianggap buatan sendiri dan deteksi tidak menyentuhnya.
     */
    fun iconOf(id: Int, label: String, targetX: Float, targetY: Float): HudIcon? {
        val spot = spots.getOrNull(id - 1) ?: return null
        val dx = targetX * HudIcon.SOURCE_WIDTH - spot.icon.x
        val dy = targetY * HudIcon.SOURCE_HEIGHT - spot.icon.y
        return spot.icon.takeIf { label == spot.label || hypot(dx, dy) < spot.radius }
    }

    fun create(width: Int, height: Int): PadLayout {
        val hud = HudMapping(width.toFloat(), height.toFloat(), HudIcon.SOURCE_WIDTH / HudIcon.SOURCE_HEIGHT)
        return PadLayout(
            controls = spots.mapIndexed { index, spot -> place(index + 1, spot, hud) },
            cancel = cancel,
            background = PadBackground(BackgroundKind.BLACK, dim = 0.65f),
        )
    }

    /** Posisi di HP untuk titik tujuan tertentu, dijaga supaya lingkarannya tidak terpotong tepi layar. */
    fun phonePosition(hud: HudMapping, targetX: Float, targetY: Float, radius: Float): Pair<Float, Float> {
        val room = (radius + EDGE_MARGIN) * hud.height
        val x = hud.x(targetX).coerceIn(room, hud.width - room)
        val y = hud.y(targetY).coerceIn(room, hud.height - room)
        return Pair(x / hud.width, y / hud.height)
    }

    private fun place(id: Int, spot: Spot, hud: HudMapping): PadControl {
        val targetX = spot.icon.x / HudIcon.SOURCE_WIDTH
        val targetY = spot.icon.y / HudIcon.SOURCE_HEIGHT
        val radius = spot.radius / HudIcon.SOURCE_HEIGHT * hud.imageHeight / hud.height
        val (x, y) = phonePosition(hud, targetX, targetY, radius)
        return PadControl(
            id = id,
            kind = spot.kind,
            label = spot.label,
            x = x,
            y = y,
            radius = radius,
            targetX = targetX,
            targetY = targetY,
            icon = spot.icon,
        )
    }
}
