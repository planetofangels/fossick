package lolz.planetofangels.fossick

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class FilesPage(private val activity: MainActivity, private val ui: Ui) {
    private val prefs = Prefs(activity)
    private var translated = ""
    private var name = "translation.txt"
    private var turn = 0

    private val picture = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::openPicture) }
    private val document = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::openText) }
    private val save = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val good = runCatching { activity.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(translated.toByteArray()) } }.isSuccess
            toast(if (good) "Saved" else "Couldn't save the file")
        }
    }

    private val preview = ui.text("")
    private val saver = ui.button("Save", R.drawable.ic_save) { save.launch(name) }
    private val result = ui.card(ui.column(preview, LinearLayout(activity).apply { gravity = Gravity.END; addView(saver) })
        .apply { setPadding(ui.px(20), ui.px(20), ui.px(20), ui.px(12)) }).apply { visibility = View.GONE }

    private val songs = ui.column()

    val view: View = ui.column(
        ui.title("Files"),
        ui.group(listOf(
            ui.row(R.drawable.ic_image, "Open a picture") {
                picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            ui.row(R.drawable.ic_description, "Translate a text file") { document.launch(arrayOf("text/*", "application/x-subrip")) },
        )),
        android.widget.Space(activity).apply { minimumHeight = ui.px(16) },
        result,
        songs,
    )

    init {
        activity.lifecycle.addObserver(LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) showSongs() })
    }

    private fun showSongs() {
        val all = Songs.all(activity)
        songs.removeAllViews()
        songs.addView(ui.header("Songs"))
        if (all.isEmpty()) return songs.addView(ui.group(listOf(ui.row(R.drawable.ic_music_note, "No songs yet"))))
        songs.addView(ui.group(all.map { s ->
            ui.row(R.drawable.ic_music_note, s.title, listOf(s.artist, Songs.ago(s.time)).filter { it.isNotBlank() }.joinToString(" · "),
                LinearLayout(activity).apply {
                    addView(ui.iconButton(R.drawable.ic_content_copy, "Copy ${s.title}") { copy(s.text) })
                    addView(ui.iconButton(R.drawable.ic_delete, "Delete ${s.title}") { ui.sure("this deletes ${s.title} from your song history", "Delete") { Songs.remove(activity, s); showSongs() } })
                }) { search(s) }
        }))
        songs.addView(LinearLayout(activity).apply {
            gravity = Gravity.END
            setPadding(0, ui.px(8), 0, 0)
            addView(ui.button("Delete all", R.drawable.ic_delete) {
                ui.sure("this deletes your whole song history, you can't get it back", "Delete") { Songs.clear(activity); showSongs() }
            })
        })
    }

    private fun search(s: Songs.Entry) {
        MaterialAlertDialogBuilder(activity).setTitle(s.title).setItems(arrayOf("Sheet", "Browser")) { _, i ->
            runCatching { activity.startActivity(if (i == 0) CircleActivity.searching(activity, s.text) else Songs.search(activity, s.text)) }.onFailure { toast("No browser found") }
        }.show()
    }

    private fun copy(text: String) {
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
        // newer versions show what was copied by themselves
        if (Build.VERSION.SDK_INT < 33) toast("Copied")
    }

    // puts the picture on a screen-sized background, so it works like a screenshot
    private fun openPicture(uri: Uri) {
        if (Shot.open) return
        val screen = activity.windowManager.currentWindowMetrics.bounds
        val back = ui.color(com.google.android.material.R.attr.colorSurface)
        thread {
            val image = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(activity.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale = minOf(screen.width() / info.size.width.toFloat(), screen.height() / info.size.height.toFloat())
                    d.setTargetSize(maxOf(1, (info.size.width * scale).toInt()), maxOf(1, (info.size.height * scale).toInt()))
                }
            }.getOrNull()
            activity.runOnUiThread {
                if (image == null) return@runOnUiThread toast("Couldn't open the picture")
                val full = Bitmap.createBitmap(screen.width(), screen.height(), Bitmap.Config.ARGB_8888)
                val x = (full.width - image.width) / 2f
                val y = (full.height - image.height) / 2f
                Canvas(full).apply { drawColor(back); drawBitmap(image, null, RectF(x, y, x + image.width, y + image.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
                Shot.bitmap = full
                Shot.screen = false
                activity.startActivity(Intent(activity, CircleActivity::class.java))
            }
        }
    }

    private fun openText(uri: Uri) {
        val text = runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) }
            activity.contentResolver.openInputStream(uri)!!.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(1 shl 16)
                while (out.size() <= LIMIT) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
                out.toByteArray()
            }
        }.getOrNull() ?: return toast("Couldn't open the file")
        if (text.size > LIMIT) return toast("This file is too big (1 MB at most)")
        translate(String(text).removePrefix("\uFEFF"))
    }

    private fun translate(text: String) {
        val mine = ++turn
        result.visibility = View.VISIBLE
        saver.visibility = View.GONE
        preview.text = "Translating…"
        val lines = text.lines()
        val filled = lines.indices.filter { i -> lines[i].any(Char::isLetter) }
        if (filled.isEmpty()) { preview.text = "No text in this file"; return }
        thread {
            val source = Translate.detect(text.take(20_000))
            Translate.run(filled.map { lines[it] }, source, prefs.target) { r ->
                if (mine != turn || activity.isDestroyed) return@run
                val missing = r.missing
                if (missing != null) {
                    preview.text = "${Languages.name(missing)} isn't downloaded"
                    LanguagePicker.offer(activity, ui, missing) { translate(text) }
                } else if (r.texts.all { it == null }) {
                    preview.text = r.problem ?: "This file is already ${Languages.name(prefs.target)}"
                } else {
                    val out = lines.toMutableList()
                    filled.forEachIndexed { i, line -> r.texts[i]?.let { out[line] = it } }
                    translated = out.joinToString("\n")
                    name = name.substringBeforeLast('.') + "-" + prefs.target + "." + name.substringAfterLast('.', "txt")
                    preview.text = if (translated.length > 1500) translated.take(1500) + "…" else translated
                    saver.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private companion object { const val LIMIT = 1_000_000 }
}
