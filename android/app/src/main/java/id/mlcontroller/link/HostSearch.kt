package id.mlcontroller.link

import android.os.Handler
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executor

/**
 * Mencari alamat PC yang bisa dijangkau. Semua alamat dicoba sekaligus lewat TCP biasa, karena
 * WebSocket ganda dari HP yang sama akan saling mengambil alih di server.
 *
 * Server menaruh alamat USB di urutan pertama, jadi alamat yang lebih awal di daftar diberi waktu
 * sebentar untuk menyusul sebelum alamat lain dipakai.
 */
internal class HostSearch(
    private val hosts: List<String>,
    private val port: Int,
    private val threads: Executor,
    private val handler: Handler,
    private val onDone: (String?) -> Unit,
) {
    private val reachable = sortedSetOf<Int>()
    private var pending = hosts.size
    private var finished = false

    fun start() = hosts.forEachIndexed { index, host ->
        threads.execute {
            val ok = canConnect(host)
            handler.post { onResult(index, ok) }
        }
    }

    private fun onResult(index: Int, ok: Boolean) {
        pending--
        if (ok) {
            reachable += index
            if (reachable.size == 1) handler.postDelayed(::finish, HEAD_START_MS)
        }
        if (pending == 0 || 0 in reachable) finish()
    }

    private fun finish() {
        if (finished) return
        finished = true
        onDone(reachable.firstOrNull()?.let(hosts::get))
    }

    private fun canConnect(host: String): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), TIMEOUT_MS) }
        true
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val HEAD_START_MS = 150L
        const val TIMEOUT_MS = 1500
    }
}
