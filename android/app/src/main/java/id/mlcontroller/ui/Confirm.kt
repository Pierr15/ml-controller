package id.mlcontroller.ui

import android.app.Activity
import android.app.AlertDialog
import android.widget.TextView
import id.mlcontroller.R

/** Pertanyaan satu kalimat dengan dua pilihan. [yes] adalah tindakan yang tidak bisa dibatalkan. */
internal fun Activity.confirm(question: Int, yes: Int, no: Int, onYes: () -> Unit) {
    val dialog = AlertDialog.Builder(this)
        .setMessage(question)
        .setPositiveButton(yes) { _, _ -> onYes() }
        .setNegativeButton(no, null)
        .show()
    dialog.findViewById<TextView>(android.R.id.message)?.setTextAppearance(R.style.Text_Heading)
}
