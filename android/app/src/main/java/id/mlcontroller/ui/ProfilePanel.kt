package id.mlcontroller.ui

import android.content.ActivityNotFoundException
import android.graphics.Rect
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.core.view.isVisible
import id.mlcontroller.MlcApp
import id.mlcontroller.R
import id.mlcontroller.databinding.ActivityControllerBinding
import id.mlcontroller.databinding.ItemProfileBinding
import id.mlcontroller.pad.BackgroundKind
import id.mlcontroller.pad.NamedLayout
import id.mlcontroller.pad.NewerFileException
import id.mlcontroller.pad.Profile
import id.mlcontroller.pad.ProfileFile
import id.mlcontroller.pad.Profiles
import org.json.JSONException
import java.io.File
import java.io.IOException

/**
 * Panel daftar profil di sisi kanan. Mengetuk nama memakainya; menambah, menduplikat, dan mengimpor hanya menambah
 * ke daftar, jadi tombol tidak pernah berganti sendiri di tengah permainan.
 *
 * Panelnya bagian dari layar bermain, bukan jendela sendiri, supaya joystick yang sedang ditahan tetap jalan.
 */
internal class ProfilePanel(
    private val activity: ControllerActivity,
    ui: ActivityControllerBinding,
    private val app: MlcApp,
    private val onToggled: () -> Unit,
) {
    private val panel = ui.profilePanel
    private val profiles get() = app.layouts.profiles
    val open get() = panel.root.isVisible

    /**
     * Isi ekspor ditulis ke sini sebelum tempatnya ditanyakan: sistem bisa mematikan aplikasi ini selama pemilih
     * file terbuka, dan sesudahnya tinggal disalin.
     */
    private val prepared = File(activity.cacheDir, "ekspor.json")
    private val saver = activity.registerForActivityResult(CreateDocument("application/json")) { it?.let(::writeTo) }
    private val opener = activity.registerForActivityResult(OpenDocument()) { it?.let(::readFrom) }

    init {
        panel.close.setOnClickListener { close() }
        panel.addProfile.setOnClickListener { askNew() }
        // Sebagian HP dan aplikasi pengirim tidak mengenali JSON, jadi semua file ditampilkan dan isinya yang diperiksa.
        panel.importFile.setOnClickListener { pickFile { opener.launch(arrayOf("*/*")) } }
        panel.exportAll.setOnClickListener {
            export(profiles.all, ProfileFile.nameFor(activity.getString(R.string.export_all_name)))
        }
    }

    fun open() {
        render()
        panel.root.isVisible = true
        reveal(profiles.activeId)
        onToggled()
    }

    fun close() {
        if (!open) return
        panel.root.isVisible = false
        onToggled()
    }

    /** Dipanggil untuk setiap sentuhan, sesudah dibagikan; sentuhannya sendiri tetap sampai ke game. */
    fun closeIfOutside(event: MotionEvent) {
        if (!open) return
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_POINTER_DOWN) return
        val index = event.actionIndex
        val area = Rect()
        panel.root.getGlobalVisibleRect(area)
        if (!area.contains(event.getX(index).toInt(), event.getY(index).toInt())) close()
    }

    private fun render() {
        panel.list.removeAllViews()
        for (profile in profiles.all) {
            val row = ItemProfileBinding.inflate(activity.layoutInflater, panel.list, true)
            val active = profile.id == profiles.activeId
            row.check.visibility = if (active) View.VISIBLE else View.INVISIBLE
            row.root.isSelected = active // dibacakan oleh pembaca layar
            row.name.text = profile.name
            row.root.setOnClickListener { if (keep(profiles.use(profile.id))) close() }
            row.options.contentDescription = activity.getString(R.string.profile_options, profile.name)
            row.options.setOnClickListener { showOptions(it, profile) }
        }
    }

    /** Gulir sampai profil ini terlihat. */
    private fun reveal(id: Int) {
        val row = panel.list.getChildAt(profiles.all.indexOfFirst { it.id == id }) ?: return
        row.post { row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height)) }
    }

    private fun keep(next: Profiles): Boolean = activity.keepProfiles(next).also { if (it) render() }

    // ---- mengubah daftar ----

    private fun showOptions(anchor: View, profile: Profile) = showMenu(
        anchor, widthDp = 208,
        listOfNotNull(
            MenuItem(R.string.profile_rename, R.drawable.ic_edit) { askRename(profile) },
            MenuItem(R.string.profile_duplicate, R.drawable.ic_copy) { duplicate(profile) },
            MenuItem(R.string.profile_export, R.drawable.ic_export) {
                export(listOf(profile), ProfileFile.nameFor(profile.name))
            },
            // Harus selalu ada satu profil.
            MenuItem(R.string.delete, R.drawable.ic_trash) { askDelete(profile) }.takeIf { profiles.all.size > 1 },
        ),
        side = Gravity.END,
    )

    private fun hasRoom(count: Int = 1): Boolean {
        if (profiles.hasRoom(count)) return true
        notify(activity.getString(R.string.profiles_full, Profiles.MAX))
        return false
    }

    private fun askNew() {
        if (!hasRoom()) return
        val suggested = activity.getString(R.string.profile_new_name, profiles.all.size + 1)
        activity.askName(R.string.profile_new, suggested) { name ->
            val added = profiles.nextId
            if (keep(profiles.add(name, layout = null))) reveal(added)
        }
    }

    private fun askRename(profile: Profile) =
        activity.askName(R.string.profile_rename, profile.name) { keep(profiles.rename(profile.id, it)) }

    private fun duplicate(profile: Profile) {
        val added = profiles.nextId
        if (!hasRoom() || !keep(profiles.duplicate(profile.id))) return
        app.inBackground({ app.images.copyCustom(from = profile.id, to = added) }) {}
        reveal(added)
    }

    private fun askDelete(profile: Profile) = activity.confirm(
        activity.getString(R.string.profile_delete_question, profile.name), R.string.delete, R.string.no,
        explained = R.string.profile_delete_explained,
    ) {
        val rest = profiles.remove(profile.id)
        if (rest != profiles && keep(rest)) app.inBackground({ app.images.deleteCustom(profile.id) }) {}
    }

    // ---- ekspor dan impor ----

    private fun export(chosen: List<Profile>, fileName: String) {
        try {
            prepared.writeText(ProfileFile.write(chosen.map { NamedLayout(it.name, activity.layoutOf(it)) }))
        } catch (_: IOException) {
            notify(R.string.save_failed)
            return
        }
        pickFile { saver.launch(fileName) }
    }

    private fun pickFile(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        notify(R.string.file_picker_missing)
    }

    private fun writeTo(uri: Uri) {
        val resolver = activity.contentResolver
        // Dibaca sekarang juga: ekspor berikutnya menulis ke berkas yang sama, dan penulisan ini bisa harus mengantre.
        val content = runCatching { prepared.readBytes() }
        app.inBackground({
            val bytes = content.getOrThrow()
            // Tanpa "t", sisa isi lama tertinggal di belakang kalau berkas yang ditimpa lebih panjang.
            val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("berkas tidak bisa dibuka")
            out.use { it.write(bytes) }
        }) { notify(if (it.isSuccess) R.string.export_done else R.string.export_failed) }
    }

    private fun readFrom(uri: Uri) {
        val resolver = activity.contentResolver
        app.inBackground({
            val input = resolver.openInputStream(uri) ?: throw IOException("berkas tidak bisa dibuka")
            input.use { ProfileFile.read(it) }
        }) { result -> result.onSuccess(::addImported).onFailure { notify(explain(it)) } }
    }

    private fun addImported(imported: List<NamedLayout>) {
        val first = profiles.nextId
        if (!hasRoom(imported.size) || !keep(profiles.addAll(imported))) return
        // Panel yang sudah ditutup tidak dibuka lagi: pemakai bisa sedang bermain, atau sedang menata tombol.
        if (open) reveal(first)
        val pictures = imported.any { it.layout.background.kind == BackgroundKind.CUSTOM }
        notify(activity.getString(if (pictures) R.string.import_done_pictures else R.string.import_done, imported.size))
    }

    private fun explain(error: Throwable): Int = when (error) {
        is NewerFileException -> R.string.import_newer
        // JSON yang bersarang ribuan tingkat menghabiskan tumpukan sebelum sempat ditolak.
        is JSONException, is StackOverflowError -> R.string.import_broken
        else -> R.string.import_unreadable
    }

    private fun notify(message: Int) = notify(activity.getString(message))

    private fun notify(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
