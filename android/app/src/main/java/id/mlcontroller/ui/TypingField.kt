package id.mlcontroller.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import kotlin.math.max
import kotlin.math.min

/** Isian yang mengabarkan tombol hapus saat tulisannya sudah kosong, dan tombol kembali yang menutup keyboard. */
@SuppressLint("AppCompatCustomView") // aplikasi ini tidak memakai AppCompat
class TypingField(context: Context, attrs: AttributeSet?) : EditText(context, attrs) {
    var onEraseEmpty: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null

    /** Keyboard buatan aplikasi ini yang dipakai, jadi keyboard HP tidak perlu ikut dibangunkan. */
    var ownKeyboard = false
        set(value) {
            if (field == value) return
            field = value
            showSoftInputOnFocus = !value
            context.getSystemService(InputMethodManager::class.java)?.restartInput(this)
        }

    /** Tulis di letak kursor, menggantikan tulisan yang sedang dipilih. */
    fun insert(typed: String) {
        val from = min(selectionStart, selectionEnd).coerceAtLeast(0)
        text.replace(from, max(selectionStart, selectionEnd).coerceAtLeast(0), typed)
    }

    /** Sama dengan tombol hapus di keyboard fisik. */
    fun backspace() {
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_DEL))
        }
    }

    /** Keyboard HP menghapus dengan dua cara: lewat sini, atau dengan tombol DEL di [onKeyDown]. */
    override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
        if (ownKeyboard) return null
        val connection = super.onCreateInputConnection(info) ?: return null
        return object : InputConnectionWrapper(connection, false) {
            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                if (before > 0) eraseIfEmpty()
                return super.deleteSurroundingText(before, after)
            }

            override fun deleteSurroundingTextInCodePoints(before: Int, after: Int): Boolean {
                if (before > 0) eraseIfEmpty()
                return super.deleteSurroundingTextInCodePoints(before, after)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DEL && eraseIfEmpty()) return true
        return super.onKeyDown(keyCode, event)
    }

    /** Android 9 dan 10 tidak mengabarkan keyboard yang ditutup di layar ini, tapi tombol kembalinya lewat sini dulu. */
    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        val back = keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP
        // Tanpa keyboard HP, tombol kembali sampai ke layarnya sendiri dan diurus di sana.
        if (back && !ownKeyboard) onBack?.invoke()
        return super.onKeyPreIme(keyCode, event)
    }

    private fun eraseIfEmpty(): Boolean {
        if (text.isNotEmpty()) return false
        onEraseEmpty?.invoke()
        return true
    }
}
