package id.mlcontroller.link

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/** Meniru foto QR di terminal gelap: QR berlatar terang di tengah layar hitam, difoto miring dan berderau. */
class QrReaderTest {
    private val url = "ws://192.168.42.100:8765/?v=1&kode=K7M2QX&lain=192.168.1.3,192.168.137.1"
    private val width = 1280
    private val height = 720
    private val stride = 1344

    private fun photo(text: String, moduleSize: Float, degrees: Double, dark: Int, light: Int): ByteArray {
        val qr = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val noise = Random(7)
        val angle = Math.toRadians(degrees)
        val frame = ByteArray(stride * height) { 90 }
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x - width / 2.0
            val dy = y - height / 2.0
            val column = ((dx * cos(angle) + dy * sin(angle)) / moduleSize + qr.width / 2.0).toInt()
            val row = ((dy * cos(angle) - dx * sin(angle)) / moduleSize + qr.height / 2.0).toInt()
            val inside = column in 0 until qr.width && row in 0 until qr.height
            val value = if (inside && !qr.get(column, row)) light else dark
            frame[y * stride + x] = (value + noise.nextInt(17) - 8).coerceIn(0, 255).toByte()
        }
        return frame
    }

    private fun read(frame: ByteArray) = QrReader().read(frame, stride, width, height)

    @Test
    fun `terbaca tegak, miring, dan terbalik`() {
        for (degrees in listOf(0.0, 12.0, -35.0, 90.0, 180.0)) {
            assertEquals("$degrees derajat", url, read(photo(url, 10f, degrees, dark = 25, light = 225)))
        }
    }

    @Test
    fun `terbaca dari jauh dan di layar redup`() {
        assertEquals(url, read(photo(url, 4.2f, 8.0, dark = 25, light = 225)))
        assertEquals(url, read(photo(url, 8f, 5.0, dark = 40, light = 105)))
    }

    @Test
    fun `gambar tanpa QR menghasilkan null, pembaca tetap bisa dipakai`() {
        val reader = QrReader()
        assertNull(reader.read(ByteArray(stride * height) { 60 }, stride, width, height))
        assertEquals(url, reader.read(photo(url, 9f, 3.0, 25, 225), stride, width, height))
    }

    @Test
    fun `hasil bacaan langsung menjadi alamat server`() {
        val address = ServerAddress.fromQr(read(photo(url, 9f, -4.0, 25, 225))!!)
        assertEquals(listOf("192.168.42.100", "192.168.1.3", "192.168.137.1"), address?.hosts)
        assertEquals("K7M2QX", address?.code)
    }
}
