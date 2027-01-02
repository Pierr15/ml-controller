package id.mlcontroller.ui

import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import id.mlcontroller.R
import id.mlcontroller.databinding.ItemMenuBinding
import kotlin.math.roundToInt

/**
 * Satu baris menu. [note] menjelaskan akibatnya, kalau judulnya saja tidak cukup. [checked] untuk menu pilihan: yang
 * sedang dipakai diberi tanda centang di tempat ikon.
 */
internal class MenuItem(
    val title: Int,
    val icon: Int? = null,
    val note: Int? = null,
    val checked: Boolean? = null,
    val onPick: () -> Unit,
)

/**
 * Menu di bawah [anchor], rata dengan sisi [side]-nya. PopupMenu bawaan tidak bisa memuat ikon berwarna dan baris
 * keterangan.
 */
internal fun showMenu(anchor: View, widthDp: Int, items: List<MenuItem>, side: Int = Gravity.START) {
    val density = anchor.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).roundToInt()

    val list = LinearLayout(anchor.context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_menu)
        setPadding(dp(6), dp(6), dp(6), dp(6))
    }
    val popup = PopupWindow(list, dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT, true)
    popup.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    for (item in items) {
        val row = ItemMenuBinding.inflate(LayoutInflater.from(anchor.context), list, true)
        row.icon.isVisible = item.icon != null
        item.icon?.let(row.icon::setImageResource)
        if (item.checked != null) {
            row.icon.setImageResource(R.drawable.ic_check)
            row.icon.visibility = if (item.checked) View.VISIBLE else View.INVISIBLE
            row.root.isSelected = item.checked // dibacakan oleh pembaca layar
        }
        row.title.setText(item.title)
        row.note.isVisible = item.note != null
        item.note?.let(row.note::setText)
        row.root.setOnClickListener {
            popup.dismiss()
            item.onPick()
        }
    }
    // Tanpa tinggi yang pasti, menu yang tidak muat di bawah anchor dipotong, bukan digeser ke atas.
    list.measure(
        View.MeasureSpec.makeMeasureSpec(dp(widthDp), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
    )
    popup.height = list.measuredHeight
    popup.showAsDropDown(anchor, 0, dp(8), side)
}
