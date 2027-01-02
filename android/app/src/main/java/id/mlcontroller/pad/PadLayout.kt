package id.mlcontroller.pad

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class ControlKind(val key: String) {
    /** Gerak: arah geser jari menjadi arah joystick ML, dibatasi ke jarak geser penuhnya. */
    JOYSTICK("joystick"),

    /** Skill, spell, serangan: geseran jari diteruskan sebagai geseran dari titik tujuan. */
    DRAG("geser"),

    /** Recall, regen, item, naik level: hanya tekan dan lepas di titik tujuan. */
    TAP("tap"),
}

data class PadControl(
    val id: Int,
    val kind: ControlKind,
    val label: String,
    /** Pusat tombol di layar HP, pecahan dari lebar dan tinggi. */
    val x: Float,
    val y: Float,
    /** Jari-jari tombol di layar HP, pecahan dari tinggi. */
    val radius: Float,
    /** Titik tujuan di layar ML, pecahan dari lebar dan tinggi. */
    val targetX: Float,
    val targetY: Float,
    /** Khusus joystick: jarak geser penuh di layar ML, pecahan dari tinggi. */
    val travel: Float = DEFAULT_TRAVEL,
    /** Khusus geser: 1 berarti sama seperti menyentuh ML langsung di layar HP ini. */
    val sensitivity: Float = 1f,
    /** Ikon ML yang dituju, supaya tetap dikenali saat labelnya diganti. Null untuk tombol buatan sendiri. */
    val icon: HudIcon? = null,
) {
    companion object {
        const val DEFAULT_TRAVEL = 180f / 1080f
        const val MAX_LABEL = 8
        val RADIUS_RANGE = 0.035f..0.30f
        val TRAVEL_RANGE = 0.05f..0.35f
        val SENSITIVITY_RANGE = 0.25f..3f
    }
}

/** Lingkaran X di ML; skill dibatalkan kalau jari dilepas di sini. Satuan sama dengan titik tujuan. */
data class CancelArea(val x: Float, val y: Float, val radius: Float) {
    companion object {
        val RADIUS_RANGE = 0.02f..0.3f
    }
}

enum class BackgroundKind(val key: String) { BLACK("hitam"), LIVE("langsung"), SCREENSHOT("screenshot"), CUSTOM("gambar") }

/** [dim] 0 = gambar apa adanya, 1 = hitam. */
data class PadBackground(val kind: BackgroundKind, val dim: Float) {
    companion object {
        val DIM_RANGE = 0f..0.9f
    }
}

data class PadLayout(
    val controls: List<PadControl>,
    val cancel: CancelArea,
    val background: PadBackground,
) {
    fun control(id: Int?): PadControl? = controls.find { it.id == id }

    fun nextId(): Int = (controls.maxOfOrNull { it.id } ?: 0) + 1

    fun toJson(): String = JSONObject()
        .put("versi", FORMAT)
        .put("tombol", JSONArray(controls.map(::controlToJson)))
        .put("batal", point(cancel.x, cancel.y).put("r", cancel.radius.toDouble()))
        .put("latar", JSONObject().put("jenis", background.kind.key).put("redup", background.dim.toDouble()))
        .toString(2)

    companion object {
        private const val FORMAT = 1

        /** @throws JSONException kalau isinya bukan layout yang dikenal. */
        fun fromJson(text: String): PadLayout {
            val root = JSONObject(text)
            if (root.getInt("versi") != FORMAT) throw JSONException("versi layout tidak dikenal")

            val items = root.getJSONArray("tombol")
            val cancel = root.getJSONObject("batal")
            val background = root.getJSONObject("latar")
            return PadLayout(
                controls = List(items.length()) { controlFromJson(items.getJSONObject(it)) },
                cancel = CancelArea(cancel.unit("x"), cancel.unit("y"), cancel.number("r", CancelArea.RADIUS_RANGE)),
                background = PadBackground(
                    kind = background.getString("jenis").let { key ->
                        BackgroundKind.entries.find { it.key == key } ?: throw JSONException("latar tidak dikenal: $key")
                    },
                    dim = background.number("redup", PadBackground.DIM_RANGE),
                ),
            )
        }

        private fun controlToJson(control: PadControl) = JSONObject()
            .put("id", control.id)
            .put("jenis", control.kind.key)
            .put("label", control.label)
            .put("x", control.x.toDouble())
            .put("y", control.y.toDouble())
            .put("r", control.radius.toDouble())
            .put("tujuan", point(control.targetX, control.targetY).put("r", control.travel.toDouble()))
            .put("sensitivitas", control.sensitivity.toDouble())
            .put("ikon", control.icon?.key ?: JSONObject.NULL)

        private fun controlFromJson(json: JSONObject): PadControl {
            val target = json.getJSONObject("tujuan")
            val id = json.getInt("id")
            val label = json.getString("label").take(PadControl.MAX_LABEL)
            val targetX = target.unit("x")
            val targetY = target.unit("y")
            return PadControl(
                id = id,
                kind = json.getString("jenis").let { key ->
                    ControlKind.entries.find { it.key == key } ?: throw JSONException("jenis tidak dikenal: $key")
                },
                label = label,
                x = json.unit("x"),
                y = json.unit("y"),
                radius = json.number("r", PadControl.RADIUS_RANGE),
                targetX = targetX,
                targetY = targetY,
                travel = target.number("r", PadControl.TRAVEL_RANGE),
                sensitivity = json.number("sensitivitas", PadControl.SENSITIVITY_RANGE),
                // Sebelum 1.3.0 ikonnya belum dicatat; sejak itu tombol buatan sendiri dicatat sebagai null.
                icon = if (json.has("ikon")) {
                    HudIcon.of(json.optString("ikon"))
                } else {
                    DefaultLayout.iconOf(id, label, targetX, targetY)
                },
            )
        }

        private fun point(x: Float, y: Float) = JSONObject().put("x", x.toDouble()).put("y", y.toDouble())

        private fun JSONObject.unit(key: String) = number(key, 0f..1f)

        private fun JSONObject.number(key: String, range: ClosedFloatingPointRange<Float>): Float {
            val value = getDouble(key).toFloat()
            // NaN lolos dari penjepitan, lalu menggagalkan penyimpanan berikutnya.
            if (value.isNaN()) throw JSONException("bukan angka: $key")
            return value.coerceIn(range)
        }
    }
}
