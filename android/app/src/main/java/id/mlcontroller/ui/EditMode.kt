package id.mlcontroller.ui

import android.graphics.Bitmap
import android.net.Uri
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.CancelArea
import id.mlcontroller.pad.ControlKind
import id.mlcontroller.pad.DefaultLayout
import id.mlcontroller.pad.HudMapping
import id.mlcontroller.pad.LayoutEditor
import id.mlcontroller.pad.PadBackground
import id.mlcontroller.pad.PadControl
import id.mlcontroller.pad.PadLayout
import id.mlcontroller.store.ImageStore
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Mode menata tombol: bilah atas, panel tombol, panel latar, deteksi, dan penanda titik tujuan. */
internal class EditMode(
    private val activity: ControllerActivity,
    private val ui: ActivityControllerBinding,
    private val app: MlcApp,
) {
    private var editor: LayoutEditor? = null
    private var screenshot: Bitmap? = null
    private var picturesChanged = false

    /** Tombol saat panelnya dibuka. Ukuran dicoba dari posisi ini, jadi mengecilkan lagi mengembalikan letaknya. */
    private var origin: PadControl? = null

    /** True selama panel diisi dari kode, supaya isian itu tidak dianggap perubahan dari pemakai. */
    private var binding = false

    /** Profil yang sedang ditata. */
    private val profile get() = app.layouts.profiles.activeId

    val active get() = editor != null
    val workingCopy get() = editor?.layout

    /** Selama menata, latarnya screenshot ML; latar bermain baru terlihat saat sedang dipilih. */
    val showsScreenshot get() = active && !ui.backgroundPanel.root.isVisible

    private val detect = DetectScreen(
        activity, ui.detectScreen, app,
        onUse = { matches ->
            edit { aimAt(matches) }
            notify(activity.getString(R.string.detect_done, matches.size))
        },
        onClosed = ::showSelection,
    )

    private val sizeRow = SliderRow(
        ui.controlPanel.size, R.string.size, PadControl.RADIUS_RANGE, step = 0.005f,
        format = { "${(it * 200).roundToInt()}%" },
        onChange = { value ->
            val from = origin
            if (from != null) change { ui.pad.keepInside(it.copy(x = from.x, y = from.y, radius = value)) }
        },
    )
    private val sensitivityRow = SliderRow(
        ui.controlPanel.sensitivity, R.string.sensitivity, PadControl.SENSITIVITY_RANGE, step = 0.05f,
        format = { String.format(INDONESIAN, "%.2f×", it) },
        onChange = { value -> change { it.copy(sensitivity = value) } },
    )
    private val dimRow = SliderRow(
        ui.backgroundPanel.dim, R.string.dim, PadBackground.DIM_RANGE, step = 0.05f,
        format = { "${(it * 100).roundToInt()}%" },
        onChange = { value -> changeBackground { it.copy(dim = value) } },
    )
    private val ringRow = SliderRow(
        ui.targetScreen.ring, R.string.size, PadControl.TRAVEL_RANGE, step = 0.005f,
        format = { "${(it * SCREEN_HEIGHT).roundToInt()} px" },
        onChange = { ui.targetScreen.picker.ring = it },
    )

    init {
        // Di layar sempit, tulisannya saja, supaya bilahnya tidak menutupi tombol di sudut.
        val screen = activity.resources.configuration
        if (max(screen.screenWidthDp, screen.screenHeightDp) < PadView.WIDE_SCREEN_DP) {
            for (button in listOf(ui.add, ui.detect, ui.background, ui.more)) {
                button.setCompoundDrawablesRelative(null, null, null, null)
            }
        }
        ui.add.setOnClickListener(::askNewKind)
        ui.detect.setOnClickListener { openDetect() }
        ui.background.setOnClickListener { toggleBackgroundPanel() }
        ui.more.setOnClickListener(::showMore)
        ui.cancel.setOnClickListener { askLeave() }
        ui.save.setOnClickListener { save() }
        bindControlPanel()
        bindBackgroundPanel()
        bindTargetScreen()
    }

    /** [working] berbeda dari [saved] kalau mode edit dipulihkan setelah prosesnya dimatikan sistem. */
    fun start(saved: PadLayout, working: PadLayout = saved) {
        val owner = LayoutEditor(saved, working)
        editor = owner
        picturesChanged = false
        screenshot = null
        ui.pad.editor = editor
        showSelection()
        val profile = profile
        app.inBackground({
            if (working === saved) app.images.dropDrafts(profile)
            // Setelah dipulihkan, gambar yang belum disimpan masih ada dan membuangnya harus ditanyakan dulu.
            app.images.hasDrafts(profile) to app.images.screenshot()
        }) { result ->
            val (unsaved, bitmap) = result.getOrNull() ?: return@inBackground
            if (editor !== owner || screenshot != null) return@inBackground
            if (unsaved) picturesChanged = true
            useScreenshot(bitmap)
            if (detect.waitsForImage) openDetect()
            app.inSearch({ app.icons.warmUp(bitmap) }) {}
        }
    }

    private fun stop(result: PadLayout?) {
        hideKeyboard()
        if (detect.visible) detect.close()
        val profile = profile
        app.inBackground({
            if (result != null) app.images.keepDrafts(profile) else app.images.dropDrafts(profile)
        }) {}
        screenshot = null
        ui.targetScreen.picker.image = null
        editor = null
        ui.pad.editor = null
        ui.toolbar.isVisible = false
        ui.controlPanel.root.isVisible = false
        ui.backgroundPanel.root.isVisible = false
        ui.targetScreen.root.isVisible = false
        activity.onEditFinished(result)
    }

    private fun save() {
        val layout = editor?.layout ?: return
        if (activity.keepProfiles(app.layouts.profiles.withLayout(layout))) stop(layout)
    }

    /** Gestur kembali: tutup lapisan teratas dulu, baru keluar dari mode edit. */
    fun goBack() {
        when {
            detect.visible -> detect.close()
            ui.targetScreen.root.isVisible -> closeTarget()
            ui.backgroundPanel.root.isVisible -> toggleBackgroundPanel()
            else -> askLeave()
        }
    }

    private val hasChanges get() = editor?.changed == true || picturesChanged

    private fun askLeave() {
        if (!hasChanges) {
            stop(null)
            return
        }
        activity.confirm(R.string.discard_question, R.string.discard, R.string.keep_editing) { stop(null) }
    }

    // ---- tombol terpilih ----

    private fun bindControlPanel() = with(ui.controlPanel) {
        label.filters = arrayOf(InputFilter.LengthFilter(PadControl.MAX_LABEL))
        label.doAfterTextChanged { text -> change { it.copy(label = text.toString().trim()) } }
        label.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) hideKeyboard() }
        }
        kind.setOnCheckedChangeListener { _, checked ->
            val chosen = when (checked) {
                R.id.kind_joystick -> ControlKind.JOYSTICK
                R.id.kind_drag -> ControlKind.DRAG
                else -> ControlKind.TAP
            }
            change { it.copy(kind = chosen) }
        }
        markTarget.setOnClickListener { editor?.selected?.let(::openTargetOf) }
        delete.setOnClickListener {
            edit { removeSelected() }
            showSelection()
        }
    }

    /** Terapkan perubahan dari panel ke tombol terpilih. */
    private fun change(change: (PadControl) -> PadControl) {
        if (binding) return
        edit { updateSelected(change) }
        showDragOptions()
    }

    private inline fun edit(action: LayoutEditor.() -> Unit) {
        editor?.action()
        ui.pad.invalidate()
    }

    /** Tampilkan panel tombol di sisi layar yang berseberangan dengan tombol terpilih. */
    fun showSelection() {
        val control = editor?.selected
        hideKeyboard()
        ui.backgroundPanel.root.isVisible = false
        ui.controlPanel.root.isVisible = control != null
        if (control != null) {
            val onRight = control.x < 0.5f
            ui.controlPanel.root.updateLayoutParams<FrameLayout.LayoutParams> {
                gravity = if (onRight) Gravity.END else Gravity.START
            }
            ui.controlPanel.root.setBackgroundResource(if (onRight) R.drawable.bg_panel_end else R.drawable.bg_panel_start)
            fillControlPanel(control)
        }
        arrangeToolbar()
    }

    /** Panel disingkirkan selama tombol digeser supaya seluruh layar terlihat. */
    fun onDragged(finished: Boolean) {
        if (finished) {
            showSelection()
        } else {
            hideKeyboard()
            ui.controlPanel.root.isVisible = false
            ui.toolbar.isVisible = false
        }
    }

    private fun fillControlPanel(control: PadControl) = with(ui.controlPanel) {
        origin = control
        binding = true
        label.setText(control.label)
        kind.check(
            when (control.kind) {
                ControlKind.JOYSTICK -> R.id.kind_joystick
                ControlKind.DRAG -> R.id.kind_drag
                ControlKind.TAP -> R.id.kind_tap
            },
        )
        sizeRow.set(control.radius)
        sensitivityRow.set(control.sensitivity)
        binding = false
        showDragOptions()
    }

    private fun showDragOptions() = with(ui.controlPanel) {
        val layout = editor?.layout ?: return
        val control = editor?.selected ?: return
        val drags = control.kind == ControlKind.DRAG
        dragOptions.isVisible = drags
        val reachable = ui.pad.canReachCancel(control, layout)
        cancelNote.setText(if (reachable) R.string.cancel_reachable else R.string.cancel_unreachable)
        cancelNote.setTextColor(activity.getColor(if (reachable) R.color.text_secondary else R.color.danger_text))
    }

    private fun askNewKind(anchor: View) {
        val kinds = listOf(
            ControlKind.DRAG to R.string.kind_drag,
            ControlKind.TAP to R.string.kind_tap,
            ControlKind.JOYSTICK to R.string.kind_joystick,
        )
        showMenu(anchor, widthDp = 176, kinds.map { (kind, name) -> MenuItem(name) { openTargetOfNew(kind) } })
    }

    /** Yang jarang dipakai, dan berlaku untuk seluruh layout. */
    private fun showMore(anchor: View) = showMenu(
        anchor, widthDp = 304,
        listOf(
            MenuItem(R.string.profiles, R.drawable.ic_profiles, R.string.profiles_note, onPick = ::openProfiles),
            MenuItem(R.string.cancel_area, R.drawable.ic_cancel_area, R.string.cancel_area_note, onPick = ::openCancelArea),
            MenuItem(R.string.reset, R.drawable.ic_reset, R.string.reset_note, onPick = ::askReset),
        ),
    )

    /** Dari sini profil bisa diekspor tanpa PC. Yang diekspor dan diganti adalah layout yang sudah disimpan. */
    private fun openProfiles() {
        if (!hasChanges) {
            activity.openProfiles()
            return
        }
        activity.confirm(
            R.string.discard_question, R.string.discard, R.string.keep_editing,
            explained = R.string.profiles_discard_explained,
        ) {
            activity.startEditing()
            activity.openProfiles()
        }
    }

    private fun askReset() = activity.confirm(
        R.string.reset_question, R.string.reset_yes, R.string.no, explained = R.string.reset_explained,
    ) {
        edit { reset(DefaultLayout.create(ui.pad.width, ui.pad.height)) }
        showSelection()
    }

    // ---- latar ----

    private fun bindBackgroundPanel() = with(ui.backgroundPanel) {
        for ((chosen, button) in kindButtons()) button.setOnClickListener {
            changeBackground { it.copy(kind = chosen) }
            showBackgroundKind(chosen)
            if (chosen == BackgroundKind.CUSTOM && !app.images.hasCustom(profile)) pickCustom()
        }
        capture.setOnClickListener { captureScreenshot() }
        pick.setOnClickListener { if (kindCustom.isChecked) pickCustom() else pickScreenshot() }
    }

    private fun kindButtons() = with(ui.backgroundPanel) {
        mapOf(
            BackgroundKind.BLACK to kindBlack,
            BackgroundKind.LIVE to kindLive,
            BackgroundKind.SCREENSHOT to kindScreenshot,
            BackgroundKind.CUSTOM to kindCustom,
        )
    }

    private fun changeBackground(change: (PadBackground) -> PadBackground) {
        if (binding) return
        val background = change(editor?.layout?.background ?: return)
        edit { setBackground(background) }
        activity.showBackground(background)
    }

    private fun toggleBackgroundPanel() {
        val background = editor?.layout?.background ?: return
        val opening = !ui.backgroundPanel.root.isVisible
        edit { select(null) }
        showSelection()
        ui.backgroundPanel.root.isVisible = opening
        arrangeToolbar()
        if (!opening) return

        dimRow.set(background.dim)
        showBackgroundKind(background.kind)
    }

    private fun showBackgroundKind(kind: BackgroundKind) {
        for ((each, button) in kindButtons()) button.isChecked = each == kind
        ui.backgroundPanel.imageOptions.isVisible = kind != BackgroundKind.BLACK
        ui.backgroundPanel.liveNote.isVisible = kind == BackgroundKind.LIVE
        ui.backgroundPanel.customNote.isVisible = kind == BackgroundKind.CUSTOM && !app.images.hasCustom(profile)
        ui.backgroundPanel.capture.isVisible = kind == BackgroundKind.SCREENSHOT
        ui.backgroundPanel.pick.isVisible = kind == BackgroundKind.SCREENSHOT || kind == BackgroundKind.CUSTOM
    }

    /**
     * Saat ada panel, bilah atas cukup berisi Batal dan Simpan dan pindah ke tengah ruang yang
     * tersisa. Bilah penuh akan menutupi tombol di tepi layar.
     */
    private fun arrangeToolbar() {
        val half = activity.resources.displayMetrics.density * PANEL_WIDTH_DP / 2
        val panel = ui.controlPanel.root
        ui.toolbar.isVisible = !ui.profilePanel.root.isVisible
        ui.toolbar.translationX = when {
            ui.backgroundPanel.root.isVisible -> -half
            !panel.isVisible -> 0f
            (panel.layoutParams as FrameLayout.LayoutParams).gravity == Gravity.END -> -half
            else -> half
        }
        ui.toolbarActions.isVisible = !panel.isVisible && !ui.backgroundPanel.root.isVisible
        // Membuka atau menutup panel latar menukar latar bermain dengan screenshot.
        editor?.layout?.background?.let { activity.showBackground(it) }
    }

    // ---- deteksi ----

    private fun openDetect() {
        val layout = editor?.layout ?: return
        edit { select(null) }
        val owner = editor
        detect.open(layout, screenshot) {
            // Mode edit bisa sudah ditutup, atau ditutup lalu dibuka lagi, sebelum gambarnya selesai dibaca.
            if (editor === owner) {
                picturesChanged = true
                useScreenshot(it)
            }
        }
        ui.toolbar.isVisible = false
    }

    // ---- titik tujuan ----

    private var onTargetChosen: ((x: Float, y: Float, ring: Float) -> Unit)? = null

    private fun bindTargetScreen() = with(ui.targetScreen) {
        picker.onMoved = ::showPosition
        actions.capture.setOnClickListener { captureScreenshot(activity.knownAspect) }
        actions.pick.setOnClickListener { pickScreenshot(activity.knownAspect) }
        actions.cancel.setOnClickListener { closeTarget() }
        actions.use.setOnClickListener {
            onTargetChosen?.invoke(picker.targetX, picker.targetY, picker.ring ?: 0f)
            closeTarget()
        }
    }

    private fun openTargetOf(control: PadControl) {
        val joystick = control.kind == ControlKind.JOYSTICK
        openTarget(
            title = activity.getString(R.string.target_title, control.label),
            hint = R.string.target_hint,
            x = control.targetX,
            y = control.targetY,
            ringSize = control.travel.takeIf { joystick },
            skipId = control.id,
        ) { x, y, travel ->
            edit { updateSelected { it.copy(targetX = x, targetY = y, travel = if (joystick) travel else it.travel) } }
        }
    }

    /** Tombol baru muncul di HP pada tempat yang sama dengan ikonnya di ML; dari sana tinggal digeser. */
    private fun openTargetOfNew(kind: ControlKind) {
        openTarget(
            title = activity.getString(R.string.target_title_new),
            hint = R.string.target_hint,
            x = 0.5f,
            y = 0.5f,
            ringSize = PadControl.DEFAULT_TRAVEL.takeIf { kind == ControlKind.JOYSTICK },
            skipId = null,
        ) { x, y, travel ->
            val radius = when (kind) {
                ControlKind.JOYSTICK -> 0.17f
                ControlKind.DRAG -> 0.072f
                ControlKind.TAP -> 0.05f
            }
            val hud = HudMapping(ui.pad.width.toFloat(), ui.pad.height.toFloat())
            val (phoneX, phoneY) = DefaultLayout.phonePosition(hud, x, y, radius)
            val control = PadControl(
                id = 0,
                kind = kind,
                label = activity.getString(R.string.new_label),
                x = phoneX,
                y = phoneY,
                radius = radius,
                targetX = x,
                targetY = y,
                travel = if (kind == ControlKind.JOYSTICK) travel else PadControl.DEFAULT_TRAVEL,
            )
            edit { add(ui.pad.keepInside(control)) }
        }
    }

    private fun openCancelArea() {
        val area = editor?.layout?.cancel ?: return
        openTarget(
            title = activity.getString(R.string.cancel_area),
            hint = R.string.cancel_area_hint,
            x = area.x,
            y = area.y,
            ringSize = area.radius,
            skipId = null,
        ) { x, y, radius -> edit { setCancel(CancelArea(x, y, radius)) } }
    }

    private fun openTarget(
        title: String,
        hint: Int,
        x: Float,
        y: Float,
        ringSize: Float?,
        skipId: Int?,
        onChosen: (x: Float, y: Float, ring: Float) -> Unit,
    ) = with(ui.targetScreen) {
        hideKeyboard()
        onTargetChosen = onChosen
        this.title.text = title
        this.hint.setText(hint)
        ringRow.root.isVisible = ringSize != null
        ringSize?.let(ringRow::set)
        picker.edit(x, y, ringSize, editor?.layout?.controls.orEmpty().filter { it.id != skipId })
        picker.image = screenshot
        warnAboutShape()
        showPosition()
        root.isVisible = true
        ui.toolbar.isVisible = false
    }

    /** Gambarnya bisa dipilih dari panel latar, yang menerima bentuk apa pun. */
    private fun warnAboutShape() {
        val image = screenshot ?: return
        val aspect = activity.knownAspect ?: return
        runCatching { ImageStore.requireShape(image, aspect) }.onFailure { notify(detect.explain(it)) }
    }

    private fun closeTarget() {
        ui.targetScreen.root.isVisible = false
        onTargetChosen = null
        showSelection()
    }

    private fun showPosition() = with(ui.targetScreen) {
        val image = screenshot
        val width = image?.width ?: SCREEN_WIDTH
        val height = image?.height ?: SCREEN_HEIGHT
        position.text = activity.getString(
            R.string.target_position, (picker.targetX * width).roundToInt(), (picker.targetY * height).roundToInt(),
        )
    }

    // ---- gambar ----

    /** [aspect] diisi kalau titik akan ditandai di gambarnya; bentuk lain membuat titiknya meleset. */
    private fun captureScreenshot(aspect: Float? = null) {
        val owner = editor
        showCapturing(true)
        app.link.requestScreenshot { png, problem ->
            showCapturing(false)
            when {
                // Mode edit sudah ditutup selama gambarnya di jalan, walau mungkin sudah dibuka lagi.
                editor !== owner -> Unit
                png == null -> notify(problem ?: activity.getString(R.string.capture_failed))
                else -> store({ app.images.replaceScreenshot(png, aspect) }) {
                    useScreenshot(it)
                    // Deteksi yang telanjur dibuka memakai gambar lama; periksa yang baru datang.
                    if (detect.visible) openDetect()
                }
            }
        }
    }

    private fun showCapturing(busy: Boolean) {
        for (button in listOf(ui.targetScreen.actions.capture, ui.backgroundPanel.capture)) {
            button.isEnabled = !busy
            button.setText(if (busy) R.string.capturing else R.string.capture)
        }
    }

    private fun pickScreenshot(aspect: Float? = null) = activity.pickImage { uri ->
        store({ app.images.replaceScreenshot(uri, aspect) }, ::useScreenshot)
    }

    private fun pickCustom() = activity.pickImage { uri ->
        val profile = profile
        store({ app.images.replaceCustom(profile, uri) }) {
            editor?.layout?.background?.let { background -> showBackgroundKind(background.kind) }
            reloadBackground()
        }
    }

    /** Baca dan simpan gambar sebagai draf, lalu pakai kalau mode edit yang sama masih terbuka. */
    private fun store(read: () -> Bitmap, use: (Bitmap) -> Unit) {
        val owner = editor ?: return
        app.inBackground(read) { result ->
            if (editor !== owner) return@inBackground
            result.onSuccess {
                picturesChanged = true
                use(it)
            }.onFailure { notify(detect.explain(it)) }
        }
    }

    private fun useScreenshot(bitmap: Bitmap) {
        if (editor == null) return
        screenshot = bitmap
        ui.targetScreen.picker.image = bitmap
        showPosition()
        reloadBackground()
    }

    private fun reloadBackground() {
        editor?.layout?.background?.let { activity.showBackground(it, reload = true) }
    }

    // ---- lain-lain ----

    private fun hideKeyboard() {
        val label = ui.controlPanel.label
        if (!label.hasFocus()) return
        label.clearFocus()
        WindowCompat.getInsetsController(activity.window, label).hide(WindowInsetsCompat.Type.ime())
    }

    private fun notify(message: Int) = notify(activity.getString(message))

    private fun notify(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        val INDONESIAN: Locale = Locale.forLanguageTag("id")
        const val PANEL_WIDTH_DP = 272
        const val SCREEN_WIDTH = 1920
        const val SCREEN_HEIGHT = 1080
    }
}
