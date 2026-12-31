package id.mlcontroller.store

import android.content.Context
import android.util.AtomicFile
import id.mlcontroller.pad.PadLayout
import org.json.JSONException
import java.io.File
import java.io.IOException

/** Menyimpan layout tombol di penyimpanan pribadi aplikasi. */
class LayoutStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "layout.json"))

    /** Null kalau belum pernah disimpan atau isinya rusak. */
    fun load(): PadLayout? = try {
        PadLayout.fromJson(file.readFully().decodeToString())
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    fun save(layout: PadLayout) {
        val out = file.startWrite()
        try {
            out.write(layout.toJson().encodeToByteArray())
            file.finishWrite(out)
        } catch (error: IOException) {
            file.failWrite(out)
            throw error
        }
    }
}
