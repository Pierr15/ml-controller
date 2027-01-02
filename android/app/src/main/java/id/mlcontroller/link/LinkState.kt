package id.mlcontroller.link

sealed interface LinkState {
    /** Tidak tersambung dan tidak sedang mencoba. */
    data object Off : LinkState

    /** [problem] berisi penyebab percobaan sebelumnya gagal; [slow] kalau sudah lama belum juga berhasil. */
    data class Connecting(val problem: Problem?, val slow: Boolean = false) : LinkState

    /**
     * [video] false kalau server di PC masih versi lama yang hanya bisa mengirim gambar diam, [keyboard] false kalau
     * belum bisa menerima ketikan.
     */
    data class Connected(val emulator: EmulatorStatus, val video: Boolean, val keyboard: Boolean) : LinkState

    /**
     * Server menolak, jadi tidak ada gunanya mencoba lagi tanpa tindakan pemakai. [until] adalah waktu
     * SystemClock.elapsedRealtime() blokirnya selesai, untuk [Refusal.TOO_MANY_TRIES].
     */
    data class Refused(val reason: Refusal, val until: Long = 0) : LinkState
}

enum class Problem { UNREACHABLE, LOST }

enum class Refusal {
    WRONG_CODE,
    WRONG_VERSION,
    TOO_MANY_TRIES,
    REPLACED,

    /** Aplikasi PC-nya belum bisa memberi kode lewat kabel, jadi kodenya harus diketik. */
    CODE_NOT_GIVEN,
}

/** Keadaan MuMu menurut server. [message] terisi kalau belum siap. */
data class EmulatorStatus(val ready: Boolean, val width: Int, val height: Int, val message: String)
