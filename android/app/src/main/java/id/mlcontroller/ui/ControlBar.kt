package id.mlcontroller.ui

import android.graphics.Rect
import android.os.Build
import android.view.DisplayCutout
import android.view.MotionEvent
import android.view.View
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.store.BarPlacement
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bilah kontrol saat bermain: di tengah atas, atau disembunyikan menjadi gagang di tepi kiri yang mengeluarkan
 * bilahnya di samping. Menunya bagian dari layout ini, bukan jendela sendiri, supaya joystick yang sedang
 * ditahan tetap jalan selama bilahnya dibuka atau ditutup.
 */
internal class ControlBar(
    private val ui: ActivityControllerBinding,
    private val placement: BarPlacement,
    onScreen: () -> Unit,
    onProfiles: () -> Unit,
    onEdit: () -> Unit,
    onDisconnect: () -> Unit,
) {
    private var minimized = placement.minimized
    private var handleY = placement.handleY
    private var menuOpen = false
    private var sideOpen = false
    private var dragging = false

    // Keadaan layar, diisi arrange().
    private var playing = false
    private var wholeScreen = false
    private var reachable = false

    init {
        fun choose(view: View, action: () -> Unit) = view.setOnClickListener {
            close()
            action()
        }
        choose(ui.wholeScreen, onScreen)
        choose(ui.sideScreen, onScreen)
        choose(ui.profiles, onProfiles)
        choose(ui.sideProfiles, onProfiles)
        choose(ui.edit, onEdit)
        choose(ui.sideEdit, onEdit)
        choose(ui.disconnect, onDisconnect)
        choose(ui.sideDisconnect, onDisconnect)
        ui.minimize.setOnClickListener { minimize(true) }
        ui.sideTop.setOnClickListener { minimize(false) }
        ui.menu.setOnClickListener { openMenu() }
        ui.closeMenu.setOnClickListener { close() }
        ui.sideHandle.onOpen = {
            sideOpen = true
            render()
        }
        ui.sideHandle.onDragged = ::onHandleDragged
        // Putaran 180 derajat memindahkan lekukan kamera tanpa mengubah ukuran layar.
        ui.root.setOnApplyWindowInsetsListener { _, insets ->
            placeAside()
            insets
        }
    }

    /**
     * [playing] false selama tombol ditata. Selama MuMu belum terjangkau ([reachable]), bilahnya selalu di atas:
     * di situlah penyebabnya dijelaskan, juga di mode Layar ML ([wholeScreen]).
     */
    fun arrange(playing: Boolean, wholeScreen: Boolean, reachable: Boolean) {
        this.playing = playing
        this.wholeScreen = wholeScreen
        this.reachable = reachable
        render()
    }

    private fun render() {
        val away = minimized && reachable
        val onTop = playing && !(wholeScreen && reachable) && !away
        val aside = playing && !wholeScreen && away
        if (!onTop) resetMenu()
        if (!aside) sideOpen = false

        ui.statusBar.isVisible = onTop
        ui.statusMain.isVisible = !menuOpen
        ui.statusMenu.isVisible = menuOpen
        ui.minimize.isVisible = reachable
        ui.wholeScreen.isVisible = reachable
        ui.menu.isVisible = !wholeScreen
        // Tanpa tombol bulat di ujungnya, isi bilah butuh jarak dari sudut yang membulat.
        ui.statusMain.updatePadding(left = if (reachable) 0 else dp(8), right = if (wholeScreen) dp(8) else 0)

        ui.sideHandle.isVisible = aside && !sideOpen
        ui.sideBar.isVisible = aside && sideOpen
        if (aside) placeAside()
    }

    private fun minimize(on: Boolean) {
        minimized = on
        placement.minimized = on
        sideOpen = false
        render()
    }

    private fun openMenu() {
        val closed = ui.statusRow.width
        menuOpen = true
        render()
        // Tepi kanannya tidak bergeser, jadi tombol tutup jatuh di tempat tombol menu. Kalau bilahnya melebar
        // dari tengah, ketukan kedua yang tidak sengaja mengenai Putuskan.
        // Yang digeser seluruh wadahnya, karena isi yang keluar dari wadah terpotong dan tidak bisa disentuh.
        ui.statusRow.doOnNextLayout { ui.statusBar.translationX = (closed - it.width) / 2f }
    }

    private fun resetMenu() {
        menuOpen = false
        ui.statusBar.translationX = 0f
    }

    /** Kembali ke bilah atau gagang yang biasa. False kalau memang tidak ada yang terbuka. */
    fun close(): Boolean {
        if (!menuOpen && !sideOpen) return false
        resetMenu()
        sideOpen = false
        render()
        return true
    }

    /**
     * Dipanggil untuk setiap sentuhan, sesudah dibagikan. Kalau sebelumnya, gagang yang baru muncul lagi di bawah
     * jari menerima sentuhan yang sama dan langsung membuka bilahnya kembali.
     */
    fun closeIfOutside(event: MotionEvent) {
        if (!menuOpen && !sideOpen) return
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_POINTER_DOWN) return
        val index = event.actionIndex
        val area = Rect()
        (if (menuOpen) ui.statusRow else ui.sideBar).getGlobalVisibleRect(area)
        if (!area.contains(event.getX(index).toInt(), event.getY(index).toInt())) close()
    }

    // ---- gagang ----

    private fun onHandleDragged(dy: Float, finished: Boolean) {
        val height = ui.root.height
        if (height == 0) return
        // Mulai dari letak yang terlihat, yang bisa berbeda dari yang tersimpan karena lekukan kamera.
        if (!dragging) handleY = (ui.sideHandle.translationY + dp(HANDLE_HEIGHT_DP) / 2f) / height
        dragging = !finished
        handleY = limited(handleY * height + dy) / height
        placeAside()
        if (finished) placement.handleY = handleY
    }

    /** Dipanggil juga setelah ukuran layar berubah. */
    fun placeAside() {
        val height = ui.root.height
        if (height == 0) return
        val notch = ui.root.rootWindowInsets?.displayCutout?.let(::leftNotch)
        val center = besideNotch(limited(handleY * height), notch)
        ui.sideHandle.translationY = center - dp(HANDLE_HEIGHT_DP) / 2f
        val top = center - dp(BAR_HEIGHT_DP) / 2f
        ui.sideBar.translationY = top
        val covered = notch != null && top < notch.bottom && top + dp(BAR_HEIGHT_DP) > notch.top
        ui.sideBar.updatePadding(left = dp(BAR_PADDING_DP) + if (covered) notch.right else 0)
    }

    private fun leftNotch(cutout: DisplayCutout): Rect? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return cutout.boundingRectLeft.takeUnless { it.isEmpty }
        return cutout.boundingRects.firstOrNull { it.right < ui.root.width / 2 }
    }

    /** Gagang yang tertutup lekukan kamera digeser ke sisi terdekatnya; letak yang disimpan tidak berubah. */
    private fun besideNotch(center: Float, notch: Rect?): Float {
        if (notch == null) return center
        val room = dp(SideHandle.TAB_HEIGHT_DP.roundToInt()) / 2f + dp(NOTCH_GAP_DP)
        if (center + room <= notch.top || center - room >= notch.bottom) return center
        // Lekukan di pojok hanya menyisakan satu sisi.
        return listOf(notch.top - room, notch.bottom + room)
            .filter { it == limited(it) }
            .minByOrNull { abs(it - center) } ?: center
    }

    private fun limited(center: Float): Float {
        val room = dp(HANDLE_HEIGHT_DP) / 2f
        return center.coerceIn(room, (ui.root.height - room).coerceAtLeast(room))
    }

    private fun dp(value: Int) = (value * ui.root.resources.displayMetrics.density).roundToInt()

    private companion object {
        const val HANDLE_HEIGHT_DP = 60
        const val BAR_HEIGHT_DP = 44
        const val BAR_PADDING_DP = 16
        const val NOTCH_GAP_DP = 4
    }
}
