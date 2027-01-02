package id.mlcontroller.link

/**
 * Jeda antarpercobaan menyambung ke [hosts]. Semua waktu dalam SystemClock.elapsedRealtime().
 *
 * Kabel yang berkedip biasanya kembali dalam satu detik, dan PC butuh beberapa detik kalau adb-nya harus dijalankan
 * ulang. Percobaannya dirapatkan selama itu, karena mengetuk [ServerAddress.CABLE_HOST] yang tertutup tidak keluar dari
 * HP. Sesudahnya, dan untuk WiFi, jedanya memanjang.
 */
internal class RetryPace(hosts: List<String>, now: Long) {
    private val cable = ServerAddress.CABLE_HOST in hosts
    private var since = now
    private var lost = false
    private var failures = 0

    /** Sambungan yang tadinya hidup baru saja putus. */
    fun onLost(now: Long) {
        since = now
        lost = true
        failures = 0
    }

    /**
     * Jeda sesudah satu percobaan gagal, atau sesudah [onLost]. [reached] kalau alamatnya terbuka tapi servernya tidak
     * menjawab: jembatan kabelnya masih ada sedangkan server di PC sudah mati. Mengetuknya rapat-rapat akan menahan adb
     * di PC, yang butuh 2 detik untuk setiap ketukan ke port yang tertutup di Windows.
     */
    fun nextWait(now: Long, reached: Boolean = false): Long {
        val wait = WAITS_MS[failures.coerceAtMost(WAITS_MS.lastIndex)]
        failures++
        val hurried = cable && lost && !reached && now - since < CABLE_FOR_MS
        return if (hurried) CABLE_WAIT_MS.coerceAtMost(wait) else wait
    }

    /** Sudah cukup lama belum berhasil, jadi pemakai perlu tahu apa yang bisa dilakukan. */
    fun isSlow(now: Long) = now - since >= SLOW_AFTER_MS

    private companion object {
        val WAITS_MS = longArrayOf(200, 500, 1000, 2000)
        const val CABLE_WAIT_MS = 250L
        const val CABLE_FOR_MS = 60_000L
        const val SLOW_AFTER_MS = 4000L
    }
}
