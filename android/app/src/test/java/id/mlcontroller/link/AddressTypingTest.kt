package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AddressTypingTest {
    private fun typed(keys: String, from: String = "") = keys.fold(from, AddressTyping::type)

    @Test
    fun `titik muncul sendiri setelah tiga angka, kecuali di bagian terakhir`() {
        assertEquals("192.", typed("192"))
        assertEquals("192.168.100.100", typed("192168100100"))
    }

    @Test
    fun `titik muncul kalau angka berikutnya tidak muat lagi`() {
        assertEquals("25.6", typed("256"))
        assertEquals("10.0.0.5", typed("10.005"))
        assertEquals("192.168.1.255", typed("6", from = "192.168.1.255"))
    }

    @Test
    fun `titik yang ikut diketik tidak menjadi ganda`() {
        assertEquals("192.168.1.20", typed("192.168.1.20"))
        assertEquals("10.0.0.5", typed("10.0.0.5"))
        assertEquals("", typed("."))
        assertEquals("1.2.3.4", typed("1.2.3.4."))
    }

    @Test
    fun `port hanya setelah empat bagian, tanpa titik di dalamnya, dan paling besar 65535`() {
        assertEquals("192.168.1.20:9000", typed("192.168.1.20:9000"))
        assertEquals("1.2.3", typed("1.2.3:"))
        assertEquals("1.2.3.4:6553", typed("1.2.3.4:65536"))
        assertEquals("1.2.3.4:80", typed("1.2.3.4:0.8:0"))
    }

    @Test
    fun `hapus membuang titik otomatis bersama angkanya, jadi bisa diketik ulang`() {
        assertEquals("19", AddressTyping.delete("192."))
        assertEquals("192.", typed("2", from = AddressTyping.delete("192.")))
        assertEquals("192.168.1", AddressTyping.delete("192.168.1."))
        assertEquals("192.168.1.2", AddressTyping.delete("192.168.1.20"))
        assertEquals("", AddressTyping.delete(""))
    }

    @Test
    fun `nama komputer hasil tempel tidak diutak-atik`() {
        assertEquals("pc-rumah2", typed("2", from = "pc-rumah"))
        assertEquals("pc-rumah", AddressTyping.delete("pc-rumah2"))
    }

    @Test
    fun `isi yang aneh dari tempelan atau sisipan di tengah tidak membuat galat`() {
        assertEquals("081234567890.1", typed("1", from = "081234567890"))
        assertEquals("1.2.3.99999999999", typed("9", from = "1.2.3.99999999999"))
        assertEquals("192.168.1.3::8", typed("7", from = "192.168.1.3::8"))
        assertEquals("1.2.3.4:99999999999", typed("9", from = "1.2.3.4:99999999999"))
    }

    @Test
    fun `hasil ketikan yang lengkap selalu alamat yang sah`() {
        for (keys in listOf("192168120", "10.005", "127001", "2552552552551", "19216842100:8765")) {
            val text = typed(keys)
            if (text.count { it == '.' } == 3 && !text.endsWith('.')) assertNotNull(text, ServerAddress.parseHostPort(text))
        }
    }
}
