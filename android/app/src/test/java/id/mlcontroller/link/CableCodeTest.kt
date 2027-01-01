package id.mlcontroller.link

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

class CableCodeTest {
    private val pc = ServerSocket(0, 50, InetAddress.getByName(ServerAddress.CABLE_HOST))
    private val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @After
    fun close() = pc.close()

    /** PC tiruan: satu jawaban untuk satu permintaan, dan yang terakhir diulang. Null menutup sambungan tanpa menjawab. */
    private fun answer(vararg answers: String?) = thread(isDaemon = true) {
        runCatching {
            var turn = 0
            while (true) pc.accept().use { socket ->
                val lines = socket.getInputStream().bufferedReader()
                requests += generateSequence { lines.readLine() }.takeWhile { it.isNotEmpty() }.joinToString("\n")
                answers[turn.coerceAtMost(answers.lastIndex)]?.let { socket.getOutputStream().write(it.toByteArray()) }
                turn++
            }
        }
    }

    private fun http(status: String, body: String = "") =
        "HTTP/1.1 $status\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    private fun ask(port: Int = pc.localPort, limitMs: Long = 3000) = CableCode(port, limitMs, everyMs = 20).ask()

    @Test
    fun `kode dari PC dipakai, dan permintaannya sesuai yang dijawab server`() {
        answer(http("200 OK", """{"kode":"0427"}"""))
        assertEquals(CableAnswer.Code("0427"), ask())
        val request = requests.single().lines()
        assertEquals("GET /kode HTTP/1.1", request.first())
        assertTrue(request.contains("X-ML-Controller: kabel"))
        assertTrue(request.contains("Host: 127.0.0.1:${pc.localPort}"))
        assertTrue(request.none { it.startsWith("Origin:", ignoreCase = true) })
    }

    @Test
    fun `dicoba lagi sampai PC mengenali kabelnya`() {
        answer(null, http("503 Service Unavailable"), null, http("200 OK", """{"kode":"7305"}"""))
        assertEquals(CableAnswer.Code("7305"), ask())
        assertTrue("${requests.size} permintaan", requests.size >= 4)
    }

    @Test
    fun `PC versi lama dan jawaban yang tidak dikenal tidak ditunggu`() {
        answer(
            http("404 Not Found", "Server ML Controller."), http("200 OK", "<html></html>"),
            http("200 OK", """{"kode":"04271"}"""), http("200 OK", "{}"), http("302 Found"),
        )
        repeat(5) { assertEquals("jawaban ke-${it + 1}", CableAnswer.Unknown, ask()) }
        assertEquals(5, requests.size)
    }

    @Test
    fun `menyerah setelah batas waktunya`() {
        pc.close()
        val started = System.nanoTime()
        assertEquals(CableAnswer.Silent, ask(limitMs = 300))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2500)
    }

    @Test
    fun `berhenti begitu dibatalkan`() {
        answer(http("503 Service Unavailable"))
        var stopped = false
        val asking = thread {
            try {
                ask(limitMs = 60_000)
                fail("seharusnya dibatalkan")
            } catch (_: InterruptedException) {
                stopped = true
            }
        }
        Thread.sleep(200)
        asking.interrupt()
        asking.join(3000)
        assertTrue(stopped)
    }
}
