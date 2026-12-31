package id.mlcontroller.pad

import id.mlcontroller.link.Wire
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Mengubah jari di layar HP menjadi sentuhan di layar ML. Satu jari memegang satu tombol, atau satu
 * titik di layar ML kalau mendarat di luar tombol, sampai diangkat. Karena itu joystick, skill, dan
 * geseran map berjalan sendiri-sendiri.
 *
 * Sentuhan tombol selalu turun tepat di titik tujuan, lalu bergeser sejauh jari bergeser dari tempat
 * mendaratnya. Jari yang mendarat meleset dari tengah tombol tidak membuat arah melenceng.
 */
class TouchRouter(private val emit: (action: Int, id: Int, x: Float, y: Float) -> Unit) {

    /** Jari yang sedang menempel. Posisi dalam piksel layar HP. */
    sealed class Grip(val startX: Float, val startY: Float) {
        var x = startX
            internal set
        var y = startY
            internal set
    }

    class ButtonGrip internal constructor(val control: PadControl, startX: Float, startY: Float) : Grip(startX, startY)

    /** Jari di luar tombol. [originX] dan [originY] adalah titik ML tempatnya mendarat, sebelum dijepit ke 0..1. */
    class ScreenGrip internal constructor(
        internal val originX: Float,
        internal val originY: Float,
        startX: Float,
        startY: Float,
    ) : Grip(startX, startY)

    /** Kelonggaran di sekeliling tombol dan layar ML, dalam piksel layar HP. */
    class Margins(
        /** Sejauh ini dari tepi tombol masih dianggap menekan tombol itu; jempolnya hanya meleset. */
        val hit: Float,
        /** Sejauh ini di luar gambar ML masih dianggap menyentuh tepinya. */
        val edge: Float,
    )

    private val grips = LinkedHashMap<Int, Grip>()
    private var controls: List<PadControl> = emptyList()
    private var screen: ScreenMap = HudMapping(16f, 9f)
    private var margins = Margins(0f, 0f)
    private var width = 1f
    private var height = 1f
    private var screenAspect = 16f / 9f

    val active: Collection<Grip> get() = grips.values

    /** [screenAspect] adalah lebar dibagi tinggi layar MuMu. Panggil hanya saat tidak ada jari menempel. */
    fun configure(
        controls: List<PadControl>,
        width: Int,
        height: Int,
        screenAspect: Float,
        screen: ScreenMap,
        margins: Margins,
    ) {
        this.controls = controls
        this.width = width.toFloat()
        this.height = height.toFloat()
        this.screenAspect = screenAspect
        this.screen = screen
        this.margins = margins
    }

    fun gripOf(control: PadControl): ButtonGrip? {
        for (grip in grips.values) if (grip is ButtonGrip && grip.control.id == control.id) return grip
        return null
    }

    /** False kalau tekanannya diabaikan: tombolnya sudah dipegang jari lain, atau jatuh di luar gambar ML. */
    fun down(pointer: Int, x: Float, y: Float): Boolean {
        val control = hit(x, y)
        val grip = if (control == null) {
            screenGrip(x, y) ?: return false
        } else {
            ButtonGrip(freeNear(control, x, y) ?: return false, x, y)
        }
        grips[pointer] = grip
        emitAt(Wire.DOWN, pointer, grip)
        return true
    }

    fun move(pointer: Int, x: Float, y: Float) {
        val grip = grips[pointer] ?: return
        if (grip.x == x && grip.y == y) return
        grip.x = x
        grip.y = y
        if (grip is ButtonGrip && grip.control.kind == ControlKind.TAP) return
        emitAt(Wire.MOVE, pointer, grip)
    }

    fun up(pointer: Int) {
        val grip = grips.remove(pointer) ?: return
        emitAt(Wire.UP, pointer, grip)
    }

    /** Lepas semua. Jari yang masih menempel tidak berpengaruh sampai diangkat dan ditekan lagi. */
    fun releaseAll() {
        for (pointer in grips.keys.toList()) up(pointer)
    }

    /**
     * Tombol di titik ini. Kalau ada dua yang bertumpuk, yang pusatnya relatif paling dekat menang. Di luar semua
     * lingkaran, yang tepinya paling dekat menang, supaya tombol kecil tidak kalah dari tetangganya yang besar.
     */
    fun hit(x: Float, y: Float): PadControl? = hit(controls, x, y)

    private fun hit(among: List<PadControl>, x: Float, y: Float): PadControl? =
        among.filter { outsideBy(it, x, y) <= 0f }.minByOrNull { distanceTo(it, x, y) / it.radius }
            ?: among.filter { outsideBy(it, x, y) <= margins.hit }.minByOrNull { outsideBy(it, x, y) }

    /**
     * [control], atau tombol bebas di dekatnya kalau [control] sedang dipegang dan jarinya hanya kena pinggirannya.
     * Joystick hampir selalu dipegang, dan tombol kecil di sebelahnya harus tetap bisa ditekan.
     */
    private fun freeNear(control: PadControl, x: Float, y: Float): PadControl? = when {
        gripOf(control) == null -> control
        outsideBy(control, x, y) <= 0f -> null
        else -> hit(controls.filter { gripOf(it) == null }, x, y)
    }

    /** Jarak ke tepi tombol dalam piksel; nol atau negatif di dalam lingkarannya. */
    private fun outsideBy(control: PadControl, x: Float, y: Float) = distanceTo(control, x, y) - control.radius * height

    /** Dorongan joystick dalam -1..1 pada tiap sumbu, dibatasi ke lingkaran. */
    fun deflection(grip: ButtonGrip): Pair<Float, Float> {
        val radius = grip.control.radius * height
        val dx = (grip.x - grip.startX) / radius
        val dy = (grip.y - grip.startY) / radius
        val length = max(1f, hypot(dx, dy))
        return Pair(dx / length, dy / length)
    }

    /** Titik di layar HP tempat jari harus berada supaya sentuhannya sampai ke (targetX, targetY) di ML. */
    fun fingerFor(grip: ButtonGrip, targetX: Float, targetY: Float) =
        fingerFor(grip.control, grip.startX, grip.startY, targetX, targetY, height, screenAspect)

    private fun distanceTo(control: PadControl, x: Float, y: Float) =
        hypot(x - control.x * width, y - control.y * height)

    /** Null kalau jari jatuh di luar gambar ML. */
    private fun screenGrip(x: Float, y: Float): ScreenGrip? {
        val originX = screen.xAt(x)
        val originY = screen.yAt(y)
        if (outside(originX) * screen.imageWidth > margins.edge) return null
        if (outside(originY) * screen.imageHeight > margins.edge) return null
        return ScreenGrip(originX, originY, x, y)
    }

    private fun outside(fraction: Float) = max(0f, max(-fraction, fraction - 1f))

    private fun emitAt(action: Int, pointer: Int, grip: Grip) {
        val (x, y) = when (grip) {
            is ButtonGrip -> aim(grip)
            // Dihitung dari titik mendarat, bukan dari posisi jari, supaya tidak tersendat di celah HudMapping.
            is ScreenGrip -> Pair(
                grip.originX + (grip.x - grip.startX) / screen.imageWidth,
                grip.originY + (grip.y - grip.startY) / screen.imageHeight,
            )
        }
        emit(action, pointer, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }

    private fun aim(grip: ButtonGrip): Pair<Float, Float> {
        val control = grip.control
        // Jarak dalam pecahan tinggi layar; sumbu x dibagi rasio layar supaya arahnya tidak berubah.
        val (dx, dy) = when (control.kind) {
            ControlKind.JOYSTICK -> deflection(grip).let { (x, y) -> Pair(x * control.travel, y * control.travel) }
            ControlKind.DRAG -> Pair(
                (grip.x - grip.startX) / height * control.sensitivity,
                (grip.y - grip.startY) / height * control.sensitivity,
            )
            ControlKind.TAP -> Pair(0f, 0f)
        }
        val stepX = dx / screenAspect
        // Di tepi layar ML geserannya dipendekkan, bukan dijepit per sumbu, supaya arahnya tetap.
        val share = min(1f, min(shareInside(control.targetX, stepX), shareInside(control.targetY, dy)))
        return Pair(control.targetX + stepX * share, control.targetY + dy * share)
    }

    /** Bagian dari [step] yang bisa ditempuh dari [from] sebelum keluar dari 0..1; di atas 1 berarti semuanya. */
    private fun shareInside(from: Float, step: Float): Float = when {
        step > 0f -> (1f - from) / step
        step < 0f -> from / -step
        else -> 1f
    }
}

/** Kebalikan dari hitungan geser: posisi jari untuk mencapai titik tertentu di ML dari titik tekan awalnya. */
fun fingerFor(
    control: PadControl,
    startX: Float,
    startY: Float,
    targetX: Float,
    targetY: Float,
    height: Float,
    screenAspect: Float,
): Pair<Float, Float> {
    val scale = height / control.sensitivity
    return Pair(
        startX + (targetX - control.targetX) * screenAspect * scale,
        startY + (targetY - control.targetY) * scale,
    )
}
