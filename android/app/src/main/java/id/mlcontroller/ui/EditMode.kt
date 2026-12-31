package id.mlcontroller.ui

import android.graphics.Bitmap
import android.net.Uri
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.Toast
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
import java.io.IOException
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
            for (button in listOf(ui.add, ui.detect, ui.background, ui.reset)) {
                button.setCompoundDrawablesRelative(null, null, null, null)
            }
        }
        ui.add.setOnClickListener(::askNewKind)
        ui.detect.setOnClickListener { openDetect() }
        ui.background.setOnClickListener { toggleBackgroundPanel() }
        ui.reset.setOnClickListener {
            edit { reset(DefaultLayout.create(ui.pad.width, ui.pad.height)) }
            showSelection()
        }
        ui.cancel.setOnClickListener { askLeave() }
        ui.save.setOnClickListener { save() }
        bindControlPanel()
        bindBackgroundPanel()
        bindTargetScreen()
    }

    /** [working] berbeda dari [saved] kalau mode edit dipulihkan setelah prosesnya dimatikan sistem. */
    fun start(saved: PadLayout, working: PadLayout = saved) {
        editor = LayoutEditor(saved, working)
        picturesChanged = false
        ui.pad.editor = editor
        showSelection()
        app.inBackground({
            if (working === saved) app.images.dropDrafts()
            // Setelah dipulihkan, gambar yang belum disimpan masih ada dan membuangnya harus ditanyakan dulu.
            app.images.hasDrafts to app.images.screenshot()
        }) { result ->
            val (unsaved, bitmap) = result.getOrNull() ?: return@inBackground
            if (editor == null || screenshot != null) return@inBackground
            if (unsaved) picturesChanged = true
            useScreenshot(bitmap)
            if (detect.waitsForImage) openDetect()
            app.inSearch({ app.icons.warmUp(bitmap) }) {}
        }
    }

    private fun stop(result: PadLayout?) {
        hideKeyboard()
        if (detect.visible) detect.close()
        app.inBackground({ if (result != null) app.images.keepDrafts() else app.images.dropDrafts() }) {}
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
        try {
            app.layouts.save(layout)
        } catch (_: IOException) {
            notify(R.string.save_failed)
            return
        }
        stop(layout)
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

    private fun askLeave() {
        if (editor?.changed != true && !picturesChanged) {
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
        markCancel.setOnClickListener { openCancelArea() }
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
            val side = if (control.x < 0.5f) Gravity.END else Gravity.START
            ui.controlPanel.root.updateLayoutParams<FrameLayout.LayoutParams> { gravity = side }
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
        markCancel.isVisible = drags
        val reachable = ui.pad.canReachCancel(control, layout)
        cancelNote.setText(if (reachable) R.string.cancel_reachable else R.string.cancel_unreachable)
        cancelNote.setTextColor(activity.getColor(if (reachable) R.color.text_secondary else R.color.danger))
    }

    private fun askNewKind(anchor: View) {
        PopupMenu(activity, anchor).apply {
            menu.add(0, ControlKind.DRAG.ordinal, 0, R.string.kind_drag)
            menu.add(0, ControlKind.TAP.ordinal, 1, R.string.kind_tap)
            menu.add(0, ControlKind.JOYSTICK.ordinal, 2, R.string.kind_joystick)
            setOnMenuItemClickListener {
                openTargetOfNew(ControlKind.entries[it.itemId])
                true
            }
        }.show()
    }

    // ---- latar ----

    private fun bindBackgroundPanel() = with(ui.backgroundPanel) {
        kind.setOnCheckedChangeListener { _, checked ->
            // Tanpa editor, perubahan ini datang dari Android yang memulihkan isi layar.
            if (binding || editor == null) return@setOnCheckedChangeListener
            val chosen = when (checked) {
                R.id.kind_live -> BackgroundKind.LIVE
                R.id.kind_screenshot -> BackgroundKind.SCREENSHOT
                R.id.kind_custom -> BackgroundKind.CUSTOM
                else -> BackgroundKind.BLACK
            }
            changeBackground { it.copy(kind = chosen) }
            showImageOptions(chosen)
            if (chosen == BackgroundKind.CUSTOM && !app.images.hasCustom) pickCustom()
        }
        capture.setOnClickListener { captureScreenshot() }
        pick.setOnClickListener {
            if (kind.checkedRadioButtonId == R.id.kind_custom) pickCustom() else pickScreenshot()
        }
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

        binding = true
        ui.backgroundPanel.kind.check(
            when (background.kind) {
                BackgroundKind.BLACK -> R.id.kind_black
                BackgroundKind.LIVE -> R.id.kind_live
                BackgroundKind.SCREENSHOT -> R.id.kind_screenshot
                BackgroundKind.CUSTOM -> R.id.kind_custom
            },
        )
        dimRow.set(background.dim)
        binding = false
        showImageOptions(background.kind)
    }

    private fun showImageOptions(kind: BackgroundKind) {
        ui.backgroundPanel.imageOptions.isVisible = kind != BackgroundKind.BLACK
        ui.backgroundPanel.liveNote.isVisible = kind == BackgroundKind.LIVE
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
        ui.toolbar.isVisible = true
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
        capture.setOnClickListener { captureScreenshot(activity.knownAspect) }
        pick.setOnClickListener { pickScreenshot(activity.knownAspect) }
        cancel.setOnClickListener { closeTarget() }
        use.setOnClickListener {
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
        for (button in listOf(ui.targetScreen.capture, ui.backgroundPanel.capture)) {
            button.isEnabled = !busy
            button.setText(if (busy) R.string.capturing else R.string.capture)
        }
    }

    private fun pickScreenshot(aspect: Float? = null) = activity.pickImage { uri ->
        store({ app.images.replaceScreenshot(uri, aspect) }, ::useScreenshot)
    }

    private fun pickCustom() = activity.pickImage { uri ->
        store({ app.images.replaceCustom(uri) }) { reloadBackground() }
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
        label.windowInsetsController?.hide(WindowInsets.Type.ime())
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
