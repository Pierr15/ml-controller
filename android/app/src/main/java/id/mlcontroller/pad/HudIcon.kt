package id.mlcontroller.pad

/**
 * Ikon HUD ML yang bisa dikenali di screenshot. [key] ditulis ke berkas layout, jadi jangan diganti.
 * [x] dan [y] adalah titik tujuannya dalam piksel di susunan bawaan ML 1920×1080.
 */
enum class HudIcon(val key: String, val x: Int, val y: Int) {
    MOVE("gerak", 234, 848),
    ATTACK("attack", 1763, 914),
    SKILL1("s1", 1467, 942),
    SKILL2("s2", 1576, 742),
    ULTIMATE("ulti", 1779, 637),
    EXTRA("ekstra", 1740, 415),
    SPELL("spell", 1284, 963),
    REGEN("regen", 1132, 963),
    RECALL("recall", 980, 963),
    ITEM("item", 828, 963),
    PLUS1("plus1", 1372, 847),
    PLUS2("plus2", 1482, 647),
    PLUS_ULTIMATE("plusulti", 1681, 537),
    MINION("minion", 1633, 1041),
    TURRET("turret", 1885, 793),
    SHOP("toko", 1840, 50),
    CALL_ATTACK("serang", 1868, 150),
    CALL_RETREAT("mundur", 1868, 244),
    CALL_GATHER("kumpul", 1869, 338),
    CANCEL("batal", 1601, 211),
    ;

    companion object {
        const val SOURCE_WIDTH = 1920f
        const val SOURCE_HEIGHT = 1080f

        fun of(key: String) = entries.find { it.key == key }
    }
}

/**
 * Satu ikon yang ditemukan di screenshot. [x] dan [y] sama satuannya dengan titik tujuan: pecahan dari
 * lebar dan tinggi. [scale] 1 berarti sebesar bawaan ML. [sure] false berarti perlu dicek pemakai.
 */
data class IconMatch(val icon: HudIcon, val x: Float, val y: Float, val scale: Float, val sure: Boolean)
