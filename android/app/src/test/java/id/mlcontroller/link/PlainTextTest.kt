package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainTextTest {
    @Test
    fun `huruf dan tanda baca biasa tidak berubah`() {
        val keyboard = (' '..'~').joinToString("")
        assertEquals(keyboard, PlainText.of(keyboard).text)
        assertTrue(PlainText.of(keyboard).complete)
        assertEquals("", PlainText.of("").text)
    }

    @Test
    fun `tanda baca dan huruf buatan keyboard HP diganti yang biasa`() {
        val typed = PlainText.of("“ayo” ‘gas’ – café… 1\u00A0lagi\n")
        assertEquals("\"ayo\" 'gas' - cafe... 1 lagi ", typed.text)
        assertTrue(typed.complete)
    }

    @Test
    fun `emoji dibuang dan dilaporkan`() {
        for (emoji in listOf("😀", "❤️", "👍🏽", "你")) {
            val typed = PlainText.of("gg $emoji wp")
            assertEquals("gg  wp", typed.text)
            assertFalse(emoji, typed.complete)
        }
    }

    @Test
    fun `tulisan tidak melebihi batas server`() {
        assertEquals(PlainText.MAX_LENGTH, PlainText.of("…".repeat(PlainText.MAX_LENGTH)).text.length)
    }
}
