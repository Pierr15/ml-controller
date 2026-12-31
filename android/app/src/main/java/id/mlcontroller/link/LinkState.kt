package id.mlcontroller.link

sealed interface LinkState {
    /** Tidak tersambung dan tidak sedang mencoba. */
    data object Off : LinkState

    /** [attempt] mulai dari 1; [problem] berisi penyebab percobaan sebelumnya gagal. */
    data class Connecting(val attempt: Int, val problem: Problem?) : LinkState

    /** [video] false kalau server di PC masih versi lama yang hanya bisa mengirim gambar diam. */
    data class Connected(val emulator: EmulatorStatus, val video: Boolean) : LinkState

    /** Server menolak, jadi tidak ada gunanya mencoba lagi tanpa tindakan pemakai. */
    data class Refused(val reason: Refusal) : LinkState
}

enum class Problem { UNREACHABLE, LOST }

enum class Refusal { WRONG_CODE, WRONG_VERSION, TOO_MANY_TRIES, REPLACED }

/** Keadaan MuMu menurut server. [message] terisi kalau belum siap. */
data class EmulatorStatus(val ready: Boolean, val width: Int, val height: Int, val message: String)
