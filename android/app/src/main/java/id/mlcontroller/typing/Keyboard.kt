package id.mlcontroller.typing

/** Satu tuts. [units] adalah lebarnya dibanding tuts huruf; satu baris selalu 10. */
class Key(val label: String, val action: Action = Action.TYPE, val units: Float = 1f) {
    enum class Action { TYPE, SHIFT, DELETE, LETTERS, NUMBERS, SYMBOLS, DONE }
}

enum class Shift { OFF, ONCE, LOCKED }

/** Keyboard buatan aplikasi ini: halaman yang tampil, huruf besar, dan tulisan yang dihasilkan tiap tuts. */
class Keyboard {
    enum class Page(val rows: List<List<Key>>) {
        LETTERS(
            listOf(
                keys("qwertyuiop"),
                keys("asdfghjkl"),
                listOf(SHIFT) + keys("zxcvbnm") + DELETE,
                bottom(TO_NUMBERS),
            ),
        ),
        NUMBERS(
            listOf(
                keys("1234567890"),
                keys("@#$%&-+()/"),
                listOf(TO_SYMBOLS) + keys("*\"':;!?") + DELETE,
                bottom(TO_LETTERS),
            ),
        ),

        /** Bersama [NUMBERS], berisi semua tanda baca yang bisa diketikkan ke MuMu. */
        SYMBOLS(
            listOf(
                keys("1234567890"),
                keys("~`|\\^_=+-*"),
                listOf(TO_NUMBERS) + keys("[]{}<>/") + DELETE,
                bottom(TO_LETTERS),
            ),
        ),
    }

    var page = Page.LETTERS
        private set
    var shift = Shift.OFF
        private set

    private var shiftAt = 0L

    fun reset() {
        page = Page.LETTERS
        shift = Shift.OFF
    }

    fun labelOf(key: Key) =
        if (key.action == Key.Action.TYPE && shift != Shift.OFF) key.label.uppercase() else key.label

    /** Tulisan dari tuts ini, atau null kalau tutsnya tidak menulis. [atMs] untuk mengenali ketukan ganda huruf besar. */
    fun press(key: Key, atMs: Long): String? {
        when (key.action) {
            Key.Action.TYPE -> {
                val text = labelOf(key)
                if (shift == Shift.ONCE) shift = Shift.OFF
                // Sesudah angka atau tanda baca biasanya kata berikutnya.
                if (key === SPACE) page = Page.LETTERS
                return text
            }
            Key.Action.SHIFT -> {
                shift = when {
                    shift == Shift.OFF -> Shift.ONCE
                    shift == Shift.ONCE && atMs - shiftAt <= DOUBLE_TAP_MS -> Shift.LOCKED
                    else -> Shift.OFF
                }
                shiftAt = atMs
            }
            Key.Action.LETTERS -> page = Page.LETTERS
            Key.Action.NUMBERS -> page = Page.NUMBERS
            Key.Action.SYMBOLS -> page = Page.SYMBOLS
            Key.Action.DELETE, Key.Action.DONE -> Unit
        }
        return null
    }

    companion object {
        const val ROWS = 4
        const val ROW_UNITS = 10f
        private const val DOUBLE_TAP_MS = 350L
        private const val WIDE = 1.5f

        val SPACE = Key(" ", units = 5f)
        private val SHIFT = Key("", Key.Action.SHIFT, WIDE)
        private val DELETE = Key("", Key.Action.DELETE, WIDE)
        private val DONE = Key("", Key.Action.DONE, WIDE)
        private val TO_LETTERS = Key("ABC", Key.Action.LETTERS, WIDE)
        private val TO_NUMBERS = Key("?123", Key.Action.NUMBERS, WIDE)
        private val TO_SYMBOLS = Key("=\\<", Key.Action.SYMBOLS, WIDE)
        private val COMMA = Key(",")
        private val DOT = Key(".")

        private fun keys(letters: String) = letters.map { Key(it.toString()) }

        private fun bottom(switch: Key) = listOf(switch, COMMA, SPACE, DOT, DONE)
    }
}

/** Petak satu tuts, tanpa celah ke petak sebelahnya. */
class KeyCell(val key: Key, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Letak tuts satu halaman di bidang yang diberikan. Baris yang lebih pendek ditaruh di tengah. */
class KeyGrid(page: Keyboard.Page, left: Float, top: Float, right: Float, bottom: Float) {
    private val unit = (right - left) / Keyboard.ROW_UNITS
    private val rowHeight = (bottom - top) / Keyboard.ROWS
    private val rows = page.rows.mapIndexed { i, keys ->
        var x = left + (Keyboard.ROW_UNITS - keys.sumOf { it.units.toDouble() }.toFloat()) / 2 * unit
        val y = top + i * rowHeight
        keys.map { key -> KeyCell(key, x, y, x + key.units * unit, y + rowHeight).also { x = it.right } }
    }
    private val firstTop = top

    val cells = rows.flatten()

    /** Tuts di titik ini, atau yang terdekat di baris itu: jempol sering meleset ke tepi layar dan celah. */
    fun at(x: Float, y: Float): Key {
        val row = rows[((y - firstTop) / rowHeight).toInt().coerceIn(rows.indices)]
        return (row.firstOrNull { x < it.right } ?: row.last()).key
    }
}
