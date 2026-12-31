package id.mlcontroller.ui

import android.app.Activity
import android.app.AlertDialog
import android.view.ViewGroup
import androidx.core.view.isVisible
import id.mlcontroller.databinding.DialogConfirmBinding
import kotlin.math.roundToInt

/**
 * Pertanyaan dengan dua pilihan, dan [explained] kalau akibatnya perlu dijelaskan. [yes] adalah tindakan
 * yang tidak bisa dibatalkan.
 */
internal fun Activity.confirm(question: Int, yes: Int, no: Int, explained: Int? = null, onYes: () -> Unit) {
    val ui = DialogConfirmBinding.inflate(layoutInflater)
    val dialog = AlertDialog.Builder(this).setView(ui.root).create()
    ui.question.setText(question)
    ui.explained.isVisible = explained != null
    explained?.let(ui.explained::setText)
    ui.no.setText(no)
    ui.no.setOnClickListener { dialog.dismiss() }
    ui.yes.setText(yes)
    ui.yes.setOnClickListener {
        dialog.dismiss()
        onYes()
    }
    dialog.show()
    // Lebarnya termasuk jarak 16dp di kiri dan kanan dari bg_dialog.
    dialog.window?.setLayout((DIALOG_WIDTH_DP * resources.displayMetrics.density).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
}

private const val DIALOG_WIDTH_DP = 380
