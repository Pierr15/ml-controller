package id.mlcontroller.store

import android.content.Context
import androidx.core.content.edit

/** Pilihan pemakai untuk bilah kontrol saat bermain: di tengah atas, atau disembunyikan ke tepi kiri. */
class BarPlacement(context: Context) {
    private val prefs = context.getSharedPreferences("bilah", Context.MODE_PRIVATE)

    var minimized: Boolean
        get() = prefs.getBoolean("di_samping", false)
        set(value) = prefs.edit { putBoolean("di_samping", value) }

    /** Letak tengah gagangnya, pecahan dari tinggi layar. */
    var handleY: Float
        get() = prefs.getFloat("gagang_y", DEFAULT_Y)
        set(value) = prefs.edit { putFloat("gagang_y", value) }

    private companion object {
        /** Di antara gagang Smart Sidebar milik ColorOS dan lekukan kamera di tengah tepi layar. */
        const val DEFAULT_Y = 0.39f
    }
}
