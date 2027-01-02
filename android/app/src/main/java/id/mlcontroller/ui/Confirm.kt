package id.mlcontroller.ui

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import id.mlcontroller.databinding.DialogConfirmBinding
import id.mlcontroller.databinding.DialogNameBinding
import id.mlcontroller.pad.Profiles
import kotlin.math.roundToInt

/**
 * Pertanyaan dengan dua pilihan, dan [explained] kalau akibatnya perlu dijelaskan. [yes] adalah tindakan
 * yang tidak bisa dibatalkan.
 */
internal fun Activity.confirm(question: Int, yes: Int, no: Int, explained: Int? = null, onYes: () -> Unit) =
    confirm(getString(question), yes, no, explained, onYes)

internal fun Activity.confirm(question: String, yes: Int, no: Int, explained: Int? = null, onYes: () -> Unit) {
    val ui = DialogConfirmBinding.inflate(layoutInflater)
    val dialog = AlertDialog.Builder(this).setView(ui.root).create()
    ui.question.text = question
    ui.explained.isVisible = explained != null
    explained?.let(ui.explained::setText)
    ui.no.setText(no)
    ui.no.setOnClickListener { dialog.dismiss() }
    ui.yes.setText(yes)
    ui.yes.setOnClickListener {
        dialog.dismiss()
        onYes()
    }
    dialog.showIn(this)
}

/** Minta nama profil, dimulai dari [current] yang langsung bisa ditimpa. Nama kosong tidak diterima. */
internal fun Activity.askName(title: Int, current: String, onNamed: (String) -> Unit) {
    val ui = DialogNameBinding.inflate(layoutInflater)
    val dialog = AlertDialog.Builder(this).setView(ui.root).create()
    fun finish() {
        val name = ui.name.text.toString()
        if (name.isBlank()) return
        dialog.dismiss()
        onNamed(name)
    }
    ui.title.setText(title)
    ui.name.filters = arrayOf(InputFilter.LengthFilter(Profiles.MAX_NAME))
    ui.name.setText(current)
    ui.name.selectAll()
    ui.name.requestFocus()
    ui.name.setOnEditorActionListener { _, action, event ->
        val done = action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_NULL
        // Tombol Enter keyboard fisik dikabarkan dua kali: saat ditekan dan saat dilepas.
        if (done && event?.action != KeyEvent.ACTION_UP) finish()
        done
    }
    ui.cancel.setOnClickListener { dialog.dismiss() }
    ui.save.setOnClickListener { finish() }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.showIn(this)
}

private fun AlertDialog.showIn(activity: Activity) {
    show()
    // Lebarnya termasuk jarak 16dp di kiri dan kanan dari bg_dialog.
    val width = (DIALOG_WIDTH_DP * activity.resources.displayMetrics.density).roundToInt()
    window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
}

private const val DIALOG_WIDTH_DP = 380
