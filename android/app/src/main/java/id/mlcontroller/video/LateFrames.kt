package id.mlcontroller.video

import kotlin.math.max

/**
 * Menemukan episode saat gambar sudah tiba di HP tapi lama tertahan sebelum keluar dari decoder. Videonya tetap mulus,
 * jadi yang terasa hanya tombol yang telat. Nilai tengah dan p95 per lima detik tidak memperlihatkannya.
 */
class LateFrames {
    /** [queuedMs] adalah tunggu terlama sebelum masuk decoder; sisanya terjadi di dalam decoder. */
    data class Episode(
        val durationMs: Long,
        val worstMs: Long,
        val queuedMs: Long,
        val frames: Int,
        val skipped: Int,
        val biggestBytes: Int,
    )

    private var startedAt = 0L
    private var lastLateAt = 0L
    private var worst = 0L
    private var queued = 0L
    private var frames = 0
    private var skipped = 0
    private var biggest = 0

    /**
     * Semua waktu dalam nanodetik. Mengembalikan episode begitu berakhir, atau setiap sepuluh detik selama masih
     * berlangsung, kalau cukup panjang untuk terasa.
     */
    fun add(now: Long, age: Long, waited: Long, bytes: Int, shown: Boolean): Episode? {
        val late = age > LATE_NANOS
        val over = now - lastLateAt > QUIET_NANOS || now - startedAt >= LONGEST_NANOS
        val ended = if (over) end() else null
        if (late) {
            if (frames == 0) startedAt = now
            lastLateAt = now
            frames++
            if (!shown) skipped++
            worst = max(worst, age)
            queued = max(queued, waited)
            biggest = max(biggest, bytes)
        }
        return ended
    }

    /** Tutup episode yang masih berlangsung, misalnya karena videonya dimatikan. */
    fun end(): Episode? {
        val episode = Episode(
            (lastLateAt - startedAt) / 1_000_000, worst / 1_000_000, queued / 1_000_000, frames, skipped, biggest,
        )
        worst = 0
        queued = 0
        frames = 0
        skipped = 0
        biggest = 0
        return episode.takeIf { it.frames >= MIN_FRAMES }
    }

    private companion object {
        /** Biasanya 10 sampai 15 ms. */
        const val LATE_NANOS = 30_000_000L
        const val QUIET_NANOS = 100_000_000L
        const val LONGEST_NANOS = 10_000_000_000L
        const val MIN_FRAMES = 3
    }
}
