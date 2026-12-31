package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    @Test
    fun `QR dari server terbaca lengkap`() {
        val address = ServerAddress.fromQr("ws://192.168.42.7:8765/?v=1&kode=K7M2QX&lain=192.168.1.3,10.0.0.5")
        assertEquals(ServerAddress(listOf("192.168.42.7", "192.168.1.3", "10.0.0.5"), 8765, "K7M2QX"), address)
        assertEquals("ws://192.168.1.3:8765/?v=1&kode=K7M2QX", address!!.url("192.168.1.3"))
    }

    @Test
    fun `QR tanpa alamat cadangan`() {
        assertEquals(
            ServerAddress(listOf("192.168.1.3"), 9000, "K7M2QX"),
            ServerAddress.fromQr(" ws://192.168.1.3:9000/?v=1&kode=k7m2qx "),
        )
    }

    @Test
    fun `QR lain ditolak`() {
        val others = listOf(
            "", "https://example.com/?kode=K7M2QX", "ws://192.168.1.3:8765/", "ws://192.168.1.3:8765/?kode=PENDEK1",
            "WIFI:S:rumah;T:WPA;P:rahasia;;", "ws:///?kode=K7M2QX",
        )
        for (text in others) assertNull(text, ServerAddress.fromQr(text))
    }

    @Test
    fun `alamat cadangan yang aneh dibuang`() {
        val address = ServerAddress.fromQr("ws://192.168.1.3:8765/?kode=K7M2QX&lain=,a/b,192.168.1.3,-x")
        assertEquals(listOf("192.168.1.3"), address?.hosts)
    }

    @Test
    fun `alamat ketikan`() {
        assertEquals("192.168.1.3" to 8765, ServerAddress.parseHostPort(" 192.168.1.3 "))
        assertEquals("192.168.1.3" to 9000, ServerAddress.parseHostPort("192.168.1.3:9000"))
        assertEquals("192.168.1.3" to 8765, ServerAddress.parseHostPort("ws://192.168.1.3:8765/?v=1"))
        for (text in listOf("", "192.168.1.3:", "192.168.1.3:0", "192.168.1.3:70000", "192.168 1.3", "http://a")) {
            assertNull(text, ServerAddress.parseHostPort(text))
        }
    }

    @Test
    fun `kode ketikan`() {
        assertEquals("K7M2QX", ServerAddress.parseCode(" k7m 2qx"))
        for (text in listOf("", "K7M2Q", "K7M2QXX", "K7M-2Q")) assertNull(text, ServerAddress.parseCode(text))
    }

    @Test
    fun `alamat USB debugging dari QR dicoba lebih dulu, dengan WiFi sebagai cadangan`() {
        val address = ServerAddress.fromQr("ws://127.0.0.1:8765/?v=1&kode=K7M2QX&lain=192.168.1.3")
        assertEquals(ServerAddress(listOf("127.0.0.1", "192.168.1.3"), 8765, "K7M2QX"), address)
        assertEquals("127.0.0.1" to 8765, ServerAddress.parseHostPort("127.0.0.1:8765"))
    }
}
