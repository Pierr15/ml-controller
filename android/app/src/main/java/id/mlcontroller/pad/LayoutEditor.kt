package id.mlcontroller.pad

/** Salinan kerja layout selama mode edit. Tidak ada yang tersimpan sampai pemakai menekan Simpan. */
class LayoutEditor(private val saved: PadLayout, working: PadLayout = saved) {
    var layout = working
        private set

    var selectedId: Int? = null
        private set

    val selected: PadControl? get() = layout.control(selectedId)

    val changed: Boolean get() = layout != saved

    fun select(id: Int?) {
        selectedId = id?.takeIf { layout.control(it) != null }
    }

    fun updateSelected(change: (PadControl) -> PadControl) {
        val id = selectedId ?: return
        layout = layout.copy(controls = layout.controls.map { if (it.id == id) change(it).copy(id = id) else it })
    }

    fun add(control: PadControl) {
        val added = control.copy(id = layout.nextId())
        layout = layout.copy(controls = layout.controls + added)
        selectedId = added.id
    }

    fun removeSelected() {
        layout = layout.copy(controls = layout.controls.filterNot { it.id == selectedId })
        selectedId = null
    }

    fun setBackground(background: PadBackground) {
        layout = layout.copy(background = background)
    }

    fun setCancel(cancel: CancelArea) {
        layout = layout.copy(cancel = cancel)
    }

    /**
     * Arahkan tombol ke ikon yang ditemukan di screenshot. Letak tombol di HP tidak berubah, begitu juga
     * tombol buatan sendiri dan tombol yang ikonnya tidak ada di [matches].
     */
    fun aimAt(matches: List<IconMatch>) {
        val found = matches.associateBy { it.icon }
        layout = layout.copy(
            controls = layout.controls.map { control ->
                val match = found[control.icon] ?: return@map control
                val travel = (PadControl.DEFAULT_TRAVEL * match.scale).coerceIn(PadControl.TRAVEL_RANGE)
                control.copy(
                    targetX = match.x,
                    targetY = match.y,
                    travel = if (match.icon == HudIcon.MOVE) travel else control.travel,
                )
            },
            cancel = found[HudIcon.CANCEL]?.let {
                CancelArea(it.x, it.y, (DefaultLayout.cancel.radius * it.scale).coerceIn(CancelArea.RADIUS_RANGE))
            } ?: layout.cancel,
        )
    }

    /** Ganti semua tombol dengan [initial]; pilihan latar dipertahankan. */
    fun reset(initial: PadLayout) {
        layout = initial.copy(background = layout.background)
        selectedId = null
    }
}
