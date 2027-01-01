package id.mlcontroller.store

import android.content.Context
import androidx.core.content.edit

/** Keyboard yang dipilih pemakai untuk mengetik ke ML. */
class KeyboardChoice(context: Context) {
    private val prefs = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)

    /** True untuk keyboard buatan aplikasi ini, false untuk keyboard bawaan HP. */
    var own: Boolean
        get() = prefs.getBoolean("buatan_sendiri", false)
        set(value) = prefs.edit { putBoolean("buatan_sendiri", value) }
}
