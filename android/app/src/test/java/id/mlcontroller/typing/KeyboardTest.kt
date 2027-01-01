package id.mlcontroller.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTest {
    private val keyboard = Keyboard()

    private fun key(action: Key.Action) = keyboard.page.rows.flatten().first { it.action == action }

    private fun key(label: String) = keyboard.page.rows.flatten().first { it.label == label }

    private fun press(key: Key, atMs: Long = 0) = keyboard.press(key, atMs)

    private fun type(text: String) = text.map { press(key(it.toString())) }.joinToString("")

    @Test
    fun `semua huruf, angka, dan tanda baca yang diterima MuMu ada tutsnya`() {
        val typed = Keyboard.Page.entries.flatMap { it.rows.flatten() }
            .filter { it.action == Key.Action.TYPE }
            .flatMap { listOf(it.label, it.label.uppercase()) }.toSet()
        assertEquals((' '..'~').map { it.toString() }.toSet(), typed)
    }

    @Test
    fun `tidak ada baris yang lebih lebar dari layar`() {
        for (page in Keyboard.Page.entries) {
            assertEquals(Keyboard.ROWS, page.rows.size)
            for (row in page.rows) assertTrue(row.sumOf { it.units.toDouble() } <= Keyboard.ROW_UNITS)
        }
    }

    @Test
    fun `huruf besar berlaku untuk satu huruf, atau terus kalau diketuk dua kali`() {
        press(key(Key.Action.SHIFT), atMs = 1000)
        assertEquals("Gg", type("gg"))

        press(key(Key.Action.SHIFT), atMs = 2000)
        press(key(Key.Action.SHIFT), atMs = 2200)
        assertEquals("GG", type("gg"))
        press(key(Key.Action.SHIFT), atMs = 2300)
        assertEquals("gg", type("gg"))
    }

    @Test
    fun `ketukan kedua yang lambat membatalkan huruf besar`() {
        press(key(Key.Action.SHIFT), atMs = 1000)
        press(key(Key.Action.SHIFT), atMs = 2000)
        assertEquals("g", type("g"))
    }

    @Test
    fun `spasi mengembalikan halaman tanda baca ke huruf`() {
        assertNull(press(key(Key.Action.NUMBERS)))
        assertEquals("1!", type("1!"))
        press(key(Key.Action.SYMBOLS))
        assertEquals("[", type("["))
        assertEquals(" ", press(Keyboard.SPACE))
        assertEquals(Keyboard.Page.LETTERS, keyboard.page)
    }

    @Test
    fun `dibuka lagi selalu mulai dari huruf kecil`() {
        press(key(Key.Action.SHIFT))
        press(key(Key.Action.NUMBERS))
        keyboard.reset()
        assertEquals("a", type("a"))
    }

    @Test
    fun `jari yang meleset dari tuts mengenai tuts terdekat di baris itu`() {
        val grid = KeyGrid(Keyboard.Page.LETTERS, left = 100f, top = 10f, right = 1100f, bottom = 210f)
        assertEquals("q", grid.at(0f, 0f).label)
        assertEquals("p", grid.at(1200f, 30f).label)
        assertEquals("a", grid.at(110f, 80f).label)
        assertEquals("l", grid.at(1090f, 80f).label)
        assertEquals("g", grid.at(600f, 80f).label)
        assertEquals(Key.Action.SHIFT, grid.at(100f, 130f).action)
        assertSame(Keyboard.SPACE, grid.at(600f, 400f))
    }

    @Test
    fun `petak tuts berdempetan dan tidak keluar dari bidangnya`() {
        for (page in Keyboard.Page.entries) {
            val cells = KeyGrid(page, left = 0f, top = 0f, right = 1000f, bottom = 200f).cells
            assertEquals(1000f, cells.last().right, 0.01f)
            assertEquals(200f, cells.last().bottom, 0.01f)
            for ((a, b) in cells.zipWithNext()) if (a.top == b.top) assertEquals(a.right, b.left, 0.01f)
        }
    }
}
