package id.mlcontroller.ui

import android.text.InputFilter
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.link.PcLink
import id.mlcontroller.link.PlainText
import id.mlcontroller.store.KeyboardChoice

/**
 * Mengetik untuk ML, dengan keyboard bawaan HP atau [KeyboardView] menurut [KeyboardChoice]. Tulisannya dikumpulkan dulu di sini, karena keyboard menutupi sebagian gambar ML,
 * lalu dikirim sekaligus. Kotaknya di atas layar: Android 9 dan 10 tidak memberi tahu tinggi keyboard di layar ini.
 */
internal class TypingBar(
    private val ui: ActivityControllerBinding,
    private val link: PcLink,
    private val window: Window,
    private val choice: KeyboardChoice,
    private val onChanged: () -> Unit,
) {
    var open = false
        private set

    private val field = ui.typingText
    private val keyboard = WindowInsetsCompat.Type.ime()
    private var keyboardSeen = false

    /** Hapus yang ditahan dimulai dari kotak kosong. Kalau tidak, ia berhenti di sini dan tidak memakan tulisan di ML. */
    private var erasingGame = false

    init {
        field.filters = arrayOf(InputFilter.LengthFilter(PlainText.MAX_LENGTH))
        field.onEraseEmpty = link::erase
        field.onBack = ::close
        field.setOnEditorActionListener { _, action, event ->
            val done = action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_NULL
            // Tombol Enter keyboard fisik dikabarkan dua kali: saat ditekan dan saat dilepas.
            if (done && event?.action != KeyEvent.ACTION_UP) send()
            done
        }
        ui.typingDone.setOnClickListener { send() }
        ui.typingClose.setOnClickListener { close() }
        ui.keyboard.listener = object : KeyboardView.Listener {
            override fun onText(text: String) = field.insert(text)

            override fun onDelete(again: Boolean) {
                if (!again) erasingGame = field.text.isEmpty()
                if (erasingGame || field.text.isNotEmpty()) field.backspace()
            }

            override fun onDone() = send()
        }
        ViewCompat.setOnApplyWindowInsetsListener(ui.typingBar) { _, insets ->
            val visible = insets.isVisible(keyboard)
            if (keyboardSeen && !visible && !choice.own) close()
            keyboardSeen = visible
            insets
        }
    }

    /** Boleh dipanggil berulang; MuMu mengabarkan kolom yang sama beberapa kali. */
    fun show() {
        if (!open) {
            open = true
            ui.typingBar.isVisible = true
            onChanged()
        }
        openKeyboard()
    }

    private fun openKeyboard() {
        val own = choice.own
        field.ownKeyboard = own
        field.requestFocus()
        if (own) {
            WindowCompat.getInsetsController(window, field).hide(keyboard)
            if (!ui.keyboard.isVisible) ui.keyboard.reset()
            ui.keyboard.isVisible = true
        } else {
            ui.keyboard.isVisible = false
            // Keyboard baru bisa dibuka setelah sistem tahu isian mana yang aktif.
            field.post { if (open && !choice.own) WindowCompat.getInsetsController(window, field).show(keyboard) }
        }
    }

    /** Layar ini menerima sentuhan lagi, misalnya setelah menu pilihan keyboard ditutup. */
    fun onWindowFocused() {
        if (open) openKeyboard()
    }

    /** Pilihan keyboard di bawah [anchor]. Yang dipilih langsung dibuka, supaya bisa dicoba. */
    fun chooseKeyboard(anchor: View) {
        fun item(title: Int, note: Int, own: Boolean) = MenuItem(title, note = note, checked = choice.own == own) {
            choice.own = own
            show()
        }
        showMenu(
            anchor, CHOICE_WIDTH_DP,
            listOf(
                item(R.string.keyboard_phone, R.string.keyboard_phone_note, own = false),
                item(R.string.keyboard_own, R.string.keyboard_own_note, own = true),
            ),
        )
    }

    /** Tulisan yang belum dikirim disimpan, untuk keyboard yang tertutup tanpa sengaja. */
    fun close() {
        if (!open) return
        open = false
        keyboardSeen = false // kabar tertutupnya bisa baru datang setelah kotak ini dibuka lagi
        WindowCompat.getInsetsController(window, field).hide(keyboard)
        field.clearFocus()
        ui.keyboard.isVisible = false
        ui.typingBar.isVisible = false
        window.hideSystemBars()
        onChanged()
    }

    /** Kolomnya di ML sudah tertutup, jadi tulisan di sini tidak ada tujuannya lagi. */
    fun end() {
        field.text.clear()
        close()
    }

    private fun send() {
        val typed = PlainText.of(field.text)
        if (!typed.complete) Toast.makeText(window.context, R.string.typing_dropped, Toast.LENGTH_LONG).show()
        field.text.clear()
        if (typed.complete || typed.text.isNotBlank()) link.type(typed.text)
    }

    private companion object {
        const val CHOICE_WIDTH_DP = 288
    }
}
