package id.mlcontroller.ui

import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.Window
import androidx.activity.SystemBarStyle
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Bilah sistem tembus pandang dengan ikon terang, karena semua layar aplikasi ini gelap. */
internal val DARK_BARS = SystemBarStyle.dark(Color.TRANSPARENT)

/** Sembunyikan bilah status dan navigasi. Usapan dari tepi hanya memunculkannya sebentar. */
internal fun Window.hideSystemBars() {
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

/**
 * Pakai kecepatan layar tertinggi yang didukung HP. Tombol jadi mengikuti jari lebih halus, dan gambar ML lebih sebentar
 * menunggu giliran tampil: rata-rata 6 ms di 90 Hz, 8 ms di 60 Hz. Di Oppo A38 sesudah itu masih ada 26 ms tetap dari
 * sistem, yang tidak bisa diubah aplikasi.
 */
internal fun Window.useFastestScreen() {
    val display = ContextCompat.getDisplayOrDefault(context)
    val now = display.mode
    val fastest = display.supportedModes
        .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    if (attributes.preferredDisplayModeId != fastest.modeId) {
        attributes = attributes.apply { preferredDisplayModeId = fastest.modeId }
    }
}

/** Usapan dari tepi layar di atas view ini bukan gestur kembali. Android 9 belum punya gestur itu, jadi tidak berpengaruh. */
internal fun View.blockBackGesture() {
    ViewCompat.setSystemGestureExclusionRects(this, listOf(Rect(0, 0, width, height)))
}
