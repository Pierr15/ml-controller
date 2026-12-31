package id.mlcontroller.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

/**
 * ScrollView untuk isi yang biasanya muat. ScrollView bawaan menunda tampilan tombol yang ditekan 0,1 detik,
 * untuk memastikan jarinya tidak sedang menggulir; di keypad yang tidak bisa digulir itu terasa lambat.
 */
class FittingScrollView(context: Context, attrs: AttributeSet?) : ScrollView(context, attrs) {
    override fun shouldDelayChildPressedState() = canScrollVertically(1) || canScrollVertically(-1)
}
