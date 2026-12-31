package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    @Test
    fun `QR dari server terbaca lengkap`() {
        val address = ServerAddress.fromQr("ws://192.168.42.7:8765/?v=1&kode=0427&lain=192.168.1.3,10.0.0.5")
        assertEquals(ServerAddress(listOf("192.168.42.7", "192.168.1.3", "10.0.0.5"), 8765, "0427"), address)
        assertEquals("ws://192.168.1.3:8765/?v=1&kode=0427", address!!.url("192.168.1.3"))
    }

    @Test
    fun `QR tanpa alamat cadangan`() {
        assertEquals(
            ServerAddress(listOf("192.168.1.3"), 9000, "0427"),
            ServerAddress.fromQr(" ws://192.168.1.3:9000/?v=1&kode=0427 "),
        )
    }

    @Test
    fun `QR lain ditolak`() {
        val others = listOf(
            "", "https://example.com/?kode=0427", "ws://192.168.1.3:8765/", "ws://192.168.1.3:8765/?kode=04271",
            "ws://192.168.1.3:8765/?kode=K7M2QX", "WIFI:S:rumah;T:WPA;P:rahasia;;", "ws:///?kode=0427",
        )
        for (text in others) assertNull(text, ServerAddress.fromQr(text))
    }

    @Test
    fun `alamat cadangan yang aneh dibuang`() {
        val address = ServerAddress.fromQr("ws://192.168.1.3:8765/?kode=0427&lain=,a/b,192.168.1.3,-x")
        assertEquals(listOf("192.168.1.3"), address?.hosts)
    }

    @Test
    fun `alamat ketikan`() {
        assertEquals("192.168.1.3" to 8765, ServerAddress.parseHostPort(" 192.168.1.3 "))
        assertEquals("192.168.1.3" to 9000, ServerAddress.parseHostPort("192.168.1.3:9000"))
        assertEquals("192.168.1.3" to 8765, ServerAddress.parseHostPort("ws://192.168.1.3:8765/?v=1"))
        assertEquals("pc-rumah" to 8765, ServerAddress.parseHostPort("pc-rumah"))
        val wrong = listOf(
            "", "192.168.1.3:", "192.168.1.3:0", "192.168.1.3:70000", "192.168 1.3", "http://a",
            "192.168.1", "192.168.1.", "192.168.1.3.4", "999.1.1.1", "192.168.1.1234",
        )
        for (text in wrong) assertNull(text, ServerAddress.parseHostPort(text))
    }

    @Test
    fun `kode ketikan`() {
        assertEquals("0427", ServerAddress.parseCode(" 04 27"))
        for (text in listOf("", "042", "04271", "04-7", "K7M2QX", "O427")) assertNull(text, ServerAddress.parseCode(text))
    }

    @Test
    fun `alamat USB debugging dari QR dicoba lebih dulu, dengan WiFi sebagai cadangan`() {
        val address = ServerAddress.fromQr("ws://127.0.0.1:8765/?v=1&kode=0427&lain=192.168.1.3")
        assertEquals(ServerAddress(listOf("127.0.0.1", "192.168.1.3"), 8765, "0427"), address)
        assertEquals("127.0.0.1" to 8765, ServerAddress.parseHostPort("127.0.0.1:8765"))
    }

    @Test
    fun `port bawaan tidak ditampilkan, dan hasilnya terbaca kembali`() {
        assertEquals("192.168.1.3", ServerAddress.show("192.168.1.3", 8765))
        assertEquals("192.168.1.3:9000", ServerAddress.show("192.168.1.3", 9000))
        for (port in listOf(8765, 9000)) {
            assertEquals("10.0.0.5" to port, ServerAddress.parseHostPort(ServerAddress.show("10.0.0.5", port)))
        }
    }
}
