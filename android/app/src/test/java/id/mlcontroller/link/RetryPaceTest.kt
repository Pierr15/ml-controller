package id.mlcontroller.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPaceTest {
    private val cable = listOf(ServerAddress.CABLE_HOST)
    private val wifi = listOf("192.168.1.3")

    private fun RetryPace.waits(count: Int, now: Long) = List(count) { nextWait(now) }

    @Test
    fun `kabel yang putus dicoba rapat selama satu menit, lalu jedanya memanjang`() {
        val pace = RetryPace(cable, now = 0)
        pace.onLost(now = 100_000)
        assertEquals(listOf(200L, 250L, 250L, 250L, 250L), pace.waits(5, now = 101_000))
        assertEquals(250L, pace.nextWait(now = 159_999))
        assertEquals(2000L, pace.nextWait(now = 160_000))
    }

    @Test
    fun `jembatan yang masih terbuka tanpa server tidak diketuk rapat`() {
        val pace = RetryPace(cable, now = 0)
        pace.onLost(now = 0)
        assertEquals(200L, pace.nextWait(now = 0))
        assertEquals(listOf(500L, 1000L, 2000L, 2000L), List(4) { pace.nextWait(now = 5000, reached = true) })
        assertEquals("jembatannya hilang lagi", 250L, pace.nextWait(now = 20_000))
    }

    @Test
    fun `setiap putus dihitung dari awal lagi`() {
        val pace = RetryPace(cable + wifi, now = 0)
        pace.onLost(now = 0)
        pace.waits(5, now = 90_000)
        pace.onLost(now = 200_000)
        assertEquals(listOf(200L, 250L), pace.waits(2, now = 200_500))
        assertFalse(pace.isSlow(now = 203_999))
    }

    @Test
    fun `WiFi dan kabel yang belum pernah tersambung memakai jeda yang memanjang`() {
        val onWifi = RetryPace(wifi, now = 0)
        onWifi.onLost(now = 0)
        assertEquals(listOf(200L, 500L, 1000L, 2000L, 2000L), onWifi.waits(5, now = 1000))
        assertEquals(listOf(200L, 500L, 1000L, 2000L), RetryPace(cable, now = 0).waits(4, now = 1000))
    }

    @Test
    fun `petunjuk baru muncul setelah empat detik`() {
        val pace = RetryPace(cable, now = 1000)
        assertFalse(pace.isSlow(now = 4999))
        assertTrue(pace.isSlow(now = 5000))
        pace.onLost(now = 60_000)
        assertFalse(pace.isSlow(now = 60_000))
    }
}
