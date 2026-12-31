package id.mlcontroller.ui

import android.widget.SeekBar
import androidx.core.view.ViewCompat
import id.mlcontroller.databinding.ViewSliderBinding
import kotlin.math.roundToInt

/** Baris penggeser untuk satu angka: judul, nilai yang terbaca, dan SeekBar yang bergerak per [step]. */
internal class SliderRow(
    private val ui: ViewSliderBinding,
    title: Int,
    private val range: ClosedFloatingPointRange<Float>,
    private val step: Float,
    private val format: (Float) -> String,
    private val onChange: (Float) -> Unit,
) {
    val root get() = ui.root

    init {
        ui.title.setText(title)
        ui.bar.contentDescription = ui.root.context.getString(title)
        ui.bar.max = ((range.endInclusive - range.start) / step).roundToInt()
        ui.bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val value = (range.start + progress * step).coerceIn(range)
                show(value)
                onChange(value)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    fun set(value: Float) {
        ui.bar.progress = ((value - range.start) / step).roundToInt()
        show(value)
    }

    private fun show(value: Float) {
        ui.value.text = format(value)
        ViewCompat.setStateDescription(ui.bar, ui.value.text)
    }
}
