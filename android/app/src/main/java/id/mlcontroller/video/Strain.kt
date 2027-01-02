package id.mlcontroller.video

import kotlin.math.max

/**
 * Menilai apakah HP sedang kewalahan: gambar tertahan di decoder jauh lebih lama daripada biasanya di HP ini. Sebagian
 * HP memang selalu butuh 40 ms, dan itu bukan tanda kewalahan. [add] dipanggil di thread decoder, [active] di mana saja.
 */
class Strain {
    /** Mengikuti nilai tengahnya pelan-pelan, jadi lonjakan sesaat hampir tidak menggesernya. */
    private var usual = TYPICAL_NANOS
    private var count = 0
    private var lastLateAt = 0L

    @Volatile
    private var strainedAt = 0L

    /** Semua waktu dalam nanodetik. */
    fun add(now: Long, age: Long) {
        val late = age > max(LATE_NANOS, usual + MARGIN_NANOS)
        usual += if (age > usual) STEP_NANOS else -STEP_NANOS
        if (!late) return
        count = if (now - lastLateAt > QUIET_NANOS) 1 else count + 1
        lastLateAt = now
        if (count >= MIN_FRAMES) strainedAt = now
    }

    /** Bertahan sebentar sesudahnya, supaya yang mengalah karenanya tidak berganti-ganti terlalu sering. */
    fun active(now: Long): Boolean = strainedAt != 0L && now - strainedAt < RECOVERY_NANOS

    private companion object {
        const val TYPICAL_NANOS = 15_000_000L
        const val LATE_NANOS = 30_000_000L
        const val MARGIN_NANOS = 15_000_000L

        /** Di 60 gambar per detik, butuh sekitar lima detik untuk terbiasa dengan decoder yang 30 ms lebih lambat. */
        const val STEP_NANOS = 100_000L
        const val QUIET_NANOS = 100_000_000L
        const val MIN_FRAMES = 3
        const val RECOVERY_NANOS = 10_000_000_000L
    }
}
