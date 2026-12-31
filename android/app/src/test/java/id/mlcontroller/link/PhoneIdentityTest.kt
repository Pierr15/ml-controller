package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneIdentityTest {
    @Test
    fun `nama dan versi aman di dalam alamat`() {
        assertEquals("&hp=OPPO+A38&app=1.5.0", PhoneIdentity(" OPPO A38 ", "1.5.0").query)
        assertEquals("&hp=Ani+%26+Budi%3D1&app=1.5.0", PhoneIdentity("Ani & Budi=1", "1.5.0").query)
        assertEquals("&hp=${"x".repeat(40)}&app=", PhoneIdentity("x".repeat(99), "").query)
    }

    @Test
    fun `ditambahkan di belakang kode sesi`() {
        val address = ServerAddress(listOf("192.168.1.3"), 8765, "0427")
        assertEquals("ws://192.168.1.3:8765/?v=1&kode=0427&hp=A&app=1.5.0", address.url("192.168.1.3", PhoneIdentity("A", "1.5.0")))
    }
}
