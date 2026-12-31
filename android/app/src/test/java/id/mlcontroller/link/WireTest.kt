package id.mlcontroller.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class WireTest {
    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Byte yang sama diuji di server/test/protocol.test.js. */
    @Test
    fun `contoh sentuhan di docs-protokol`() {
        val frame = Wire.TouchFrame()
        frame.add(Wire.DOWN, 1, 0.5f, 0.25f)
        assertArrayEquals(hex("0101000180004000"), frame.take())
    }

    @Test
    fun `beberapa jari dalam satu pesan, lalu kosong lagi`() {
        val frame = Wire.TouchFrame()
        frame.add(Wire.MOVE, 0, 0f, 1f)
        frame.add(Wire.UP, 31, 0f, 0f)
        assertArrayEquals(hex("01020200" + "0000ffff" + "011f" + "00000000"), frame.take())
        assertTrue(frame.isEmpty)
    }

    @Test
    fun `nilai di luar layar dijepit, id dan jumlah berlebih diabaikan`() {
        val frame = Wire.TouchFrame()
        frame.add(Wire.DOWN, 2, -3f, 7f)
        frame.add(Wire.DOWN, 32, 0f, 0f)
        assertArrayEquals(hex("010100020000ffff"), frame.take())

        repeat(12) { frame.add(Wire.DOWN, it, 0f, 0f) }
        assertEquals(2 + 10 * 6, frame.take().size)
    }

    @Test
    fun `token ping kembali utuh lewat pong`() {
        val token = 0x0102030405060708L
        val ping = Wire.ping(token)
        assertArrayEquals(hex("030102030405060708"), ping)
        assertNull(Wire.pongToken(ping))
        assertEquals(token, Wire.pongToken(ping.also { it[0] = 0x83.toByte() }))
    }

    @Test
    fun `isi screenshot dibaca tanpa byte pembuka`() {
        assertArrayEquals(hex("89504e47"), Wire.screenshot(hex("8489504e47")))
        assertNull(Wire.screenshot(hex("830102030405060708")))
        assertArrayEquals(hex("02"), Wire.releaseAll)
    }

    /** Byte yang sama diuji di server/test/phone-server.test.js. */
    @Test
    fun `paket video dibaca beserta tandanya`() {
        val config = Wire.video(hex("8502aa"))!!
        assertTrue(config.config && !config.key)
        val key = Wire.video(hex("8501bbcc"))!!
        assertTrue(key.key && !key.config)
        assertEquals(2, key.size)
        assertArrayEquals(hex("bbcc"), key.copy())
        assertArrayEquals(hex("bbcc"), ByteBuffer.allocate(2).also(key::writeTo).array())
        assertNull(Wire.video(hex("8501")))
        assertNull(Wire.video(hex("8489504e47")))
    }
}
