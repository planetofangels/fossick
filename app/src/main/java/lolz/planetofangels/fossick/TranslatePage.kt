package lolz.planetofangels.fossick

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import com.google.android.material.R as M
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class TranslatePage(private val activity: Activity, private val ui: Ui) {
    private val prefs = Prefs(activity)
    private var from: String? = null
    private var turn = 0

    private val source = ui.button("Detect") { LanguagePicker.pick(activity, ui, "From", Languages.sources(), true) { from = it; label() } }
    private val target = ui.button("") { LanguagePicker.pick(activity, ui, "To", Languages.targets(), false) { prefs.target = it!!; label() } }
    private val box = TextInputLayout(activity).apply { hint = "Text"; endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT }
    private val input = TextInputEditText(box.context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        gravity = Gravity.TOP
        minLines = 4
        maxLines = 10
        isSaveEnabled = false
    }
    private val result = ui.text("").apply { setTextIsSelectable(true) }
    private val answer = ui.card(ui.column(result, LinearLayout(activity).apply {
        gravity = Gravity.END
        addView(ui.iconButton(R.drawable.ic_content_copy, "Copy") { copy() })
    }).apply { setPadding(ui.px(20), ui.px(20), ui.px(12), ui.px(8)) }).apply { visibility = View.GONE }
    private val count = ui.row(R.drawable.ic_download, "Download languages") { LanguagePicker.manage(activity, ui) }

    val view: View

    private val refresh: () -> Unit = { label() }

    init {
        box.addView(input)
        val pair = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(source, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ui.iconButton(R.drawable.ic_swap_horiz, "Swap languages") { swap() })
            addView(target, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val go = ui.button("Translate", R.drawable.ic_translate, filled = true) { translate() }
        view = ui.column(ui.title("Translate"), pair, space(12), box, space(12), go, space(12), answer, space(24), ui.group(listOf(count)))
        Languages.listen(refresh)
        label()
    }

    fun close() = Languages.unlisten(refresh)

    private fun space(dp: Int) = android.widget.Space(activity).apply { minimumHeight = ui.px(dp) }

    private fun label() {
        source.text = from?.let(Languages::name) ?: "Detect"
        target.text = Languages.name(prefs.target)
        val have = (Languages.sources() + Languages.targets()).distinct().filter { it != "en" }.map(Languages::name).sorted()
        count.detail(have.joinToString())
    }

    private fun swap() {
        val old = from ?: return Toast.makeText(activity, "Pick a language on the left first", Toast.LENGTH_SHORT).show()
        if (old !in Languages.targets() || prefs.target !in Languages.sources()) return
        from = prefs.target
        prefs.target = old
        if (answer.visibility == View.VISIBLE) { input.setText(result.text.toString()); answer.visibility = View.GONE }
        label()
    }

    private fun translate() {
        val text = input.text.toString()
        if (text.isBlank()) return
        activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
        val mine = ++turn
        answer.visibility = View.VISIBLE
        result.text = "…"
        Translate.run(listOf(text), from, prefs.target) { r ->
            if (mine != turn || activity.isDestroyed) return@run
            val missing = r.missing
            result.text = r.texts[0] ?: r.problem ?: if (missing == null) "Already ${Languages.name(prefs.target)}" else "${Languages.name(missing)} isn't downloaded"
            if (missing != null) LanguagePicker.offer(activity, ui, missing) { translate() }
        }
    }

    private fun copy() = activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", result.text))
}

object LanguagePicker {
    fun megabytes(bytes: Long) = "${maxOf(1, (bytes + 500_000) / 1_000_000)} MB"

    fun pick(activity: Activity, ui: Ui, title: String, codes: List<String>, detect: Boolean, done: (String?) -> Unit) {
        val names = (if (detect) listOf("Detect") else emptyList()) + codes.map(Languages::name)
        MaterialAlertDialogBuilder(ui.c).setTitle(title)
            .setItems(names.toTypedArray()) { _, i -> done(if (detect && i == 0) null else codes[if (detect) i - 1 else i]) }
            .setPositiveButton("Download languages") { _, _ -> manage(activity, ui) }
            .show()
    }

    // Asks before fetching a language that is needed right now. Without a list the size isn't known,
    // and the list is only fetched after a yes.
    fun offer(activity: Activity, ui: Ui, code: String, done: () -> Unit) {
        val size = Languages.size(code)
        fun fetch() {
            toast(activity, "Downloading ${Languages.name(code)}…")
            download(activity, code) { if (!activity.isDestroyed) done() }
        }
        MaterialAlertDialogBuilder(ui.c).setTitle("Download ${Languages.name(code)}?")
            .setMessage("${if (size > 0) megabytes(size) + " from" else "From"} Mozilla. After that it works offline.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Download") { _, _ ->
                if (size > 0) fetch() else Languages.refresh {
                    if (activity.isDestroyed) return@refresh
                    if (Languages.size(code) > 0) fetch() else toast(activity, "${Languages.name(code)} isn't available. Check your internet.")
                }
            }.show()
    }

    private fun download(context: Activity, code: String, done: () -> Unit = {}) = Languages.download(code) { problem ->
        if (problem == null) done() else if (problem.isNotEmpty()) toast(context, problem)
    }

    fun manage(activity: Activity, ui: Ui) {
        val sheet = BottomSheetDialog(ui.c)
        val list = ui.column().apply { setPadding(ui.px(16), 0, ui.px(16), ui.px(32)) }
        val ends = HashMap<String, MaterialButton>()
        val rows = HashMap<String, Ui.Row>()

        fun update(code: String) {
            val row = rows[code] ?: return
            val end = ends[code] ?: return
            val now = Languages.progress(code)
            val here = Languages.installed(code)
            row.detail(when { now != null -> if (now < 0) "Stopping…" else "$now %"; here -> null; else -> megabytes(Languages.size(code)) })
            end.setIconResource(when { now != null -> R.drawable.ic_close; here -> R.drawable.ic_delete; else -> R.drawable.ic_download })
            end.contentDescription = (if (now != null) "Stop " else if (here) "Delete " else "Download ") + Languages.name(code)
        }

        fun press(code: String) {
            if (Languages.progress(code) != null) Languages.cancel(code)
            else if (!Languages.installed(code)) download(activity, code)
            else MaterialAlertDialogBuilder(ui.c).setTitle("Delete ${Languages.name(code)}?").setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ -> Languages.delete(code) }.show()
        }

        // Mozilla is only asked when this is pressed
        fun refresh() {
            toast(activity, "Asking Mozilla…")
            Languages.refresh { good ->
                if (activity.isDestroyed) return@refresh
                toast(activity, if (good) "The list is up to date" else "Couldn't load the list. Check your internet.")
            }
        }

        fun build() {
            list.removeAllViews(); ends.clear(); rows.clear()
            list.addView(ui.text("Languages", M.attr.textAppearanceHeadlineSmallEmphasized).apply { setPadding(ui.px(8), ui.px(24), ui.px(8), ui.px(4)) })
            if (Languages.available().isEmpty()) list.addView(ui.text("Press Refresh to get the list from Mozilla.", M.attr.textAppearanceBodyMedium, ui.soft).apply { setPadding(ui.px(8), 0, ui.px(8), 0) })
            list.addView(ui.button("Refresh", R.drawable.ic_download) { refresh() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = ui.px(12); marginStart = ui.px(8) })
            val (here, rest) = Languages.available().partition(Languages::installed)
            for ((title, codes) in listOf("On this phone" to here, "Available" to rest)) {
                if (codes.isEmpty()) continue
                list.addView(ui.header(title))
                list.addView(ui.group(codes.map { code ->
                    val end = ui.iconButton(R.drawable.ic_download, "") { press(code) }
                    ends[code] = end
                    ui.row(null, Languages.name(code), "", end) { press(code) }.also { rows[code] = it }
                }))
            }
            rows.keys.forEach(::update)
        }

        var shown = emptyList<String>()
        val listener: () -> Unit = {
            val now = Languages.available().map { it + Languages.installed(it) }
            if (now != shown) { shown = now; build() } else rows.keys.forEach(::update)
        }
        listener()
        if (list.childCount == 0) build()
        Languages.listen(listener)
        sheet.setContentView(NestedScrollView(ui.c).apply { addView(list) })
        sheet.setOnDismissListener { Languages.unlisten(listener) }
        sheet.show()
    }

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
}
