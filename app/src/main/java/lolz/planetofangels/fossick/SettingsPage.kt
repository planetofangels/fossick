package lolz.planetofangels.fossick

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.ViewGroup
import com.google.android.material.R as M
import android.icu.util.TimeZone as IcuZone
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ArrayAdapter
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale
import kotlin.math.abs

class SettingsPage(private val activity: MainActivity, private val ui: Ui) {
    private val prefs = Prefs(activity)

    private val model: Ui.Row = ui.row(R.drawable.ic_auto_awesome, "Model", modelName()) { pickModel() }
    private val language: Ui.Row = ui.row(null, "Language", languageName()) { pickLanguage() }
    private val zone: Ui.Row = ui.row(null, "Time zone", zoneName(prefs.webZone)) { pickZone() }

    private val yandex: Ui.Row = ui.switchRow(null, "Yandex", null, prefs.yandex) { if (it) warnYandex() else prefs.yandex = false }

    val view: View = ui.column(
        ui.title("Settings"),
        ui.header("Duck.ai"),
        ui.group(listOf(
            model,
            question(),
        )),
        ui.header("Search"),
        ui.group(listOf(choice(R.drawable.ic_search, "Search engine", ENGINES, { prefs.engine }, ::warnTor) { prefs.engine = it })),
        ui.header("Additional tabs"),
        ui.group(listOf(ui.switchRow(null, "Bing", null, prefs.bing) { prefs.bing = it }, ui.switchRow(null, "Brave Leo", null, prefs.brave) { prefs.brave = it }, yandex)),
        ui.header("Look"),
        ui.group(listOf(choice(null, "Theme", THEMES, { prefs.theme.toString() }) { prefs.theme = it.toInt(); applyTheme(prefs) })),
        ui.header("Holding the bar"),
        ui.group(listOf(choice(null, "Hold time", HOLD, { prefs.holdMs.toString() }) { prefs.holdMs = it.toLong() })),
        ui.header("What websites see"),
        ui.group(listOf(
            language,
            zone,
            ui.switchRow(null, "Hide the clock", "Pictures would show your real time", prefs.hideClock) { prefs.hideClock = it },
        )),
        ui.header("Always use Tor for"),
        ui.group(listOf(
            ui.switchRow(null, "Duck.ai, TinEye, search and additional tabs", null, prefs.torRest) { prefs.torMusic = prefs.torMusic; prefs.torRest = it },
            ui.switchRow(null, "Music detection", "Takes longer", prefs.torMusic) { prefs.torMusic = it },
            ui.switchRow(null, "Google (not recommended)", "Often asks for captchas", prefs.torGoogle) { prefs.torGoogle = it },
        )),
        ui.header("About"),
        ui.group(listOf(ui.row(null, "Licences", "Version ${activity.packageManager.getPackageInfo(activity.packageName, 0).versionName}") { licences() }, ui.row(null, "Show the introduction") { prefs.setup = 0; activity.recreate() }, ui.row(null, "Reset") { reset() })),
    )

    private fun warnTor(engine: String, go: () -> Unit) {
        if (!engine.endsWith("-tor")) return go()
        warn("you sure?", "tor hides your ip but it makes you stand out more, barely anyone searches like this so you're easier to fingerprint. just use a secure vpn instead\n\nthis is only for searching, it doesn't affect shazam or duck.ai", go)
    }

    private fun warnBlind(key: String, go: () -> Unit) {
        val model = Models.all.first { it.key == key }
        if (model.pictures) return go()
        val other = Models.all.first { it.key == Models.forPictures(key) }
        warn("this model is blind", "${model.name} can't see pictures, it only does text. when you circle a picture it goes to ${other.name} instead", go)
    }

    private fun warnYandex() {
        if (prefs.yandex) return
        warn("you sure?", "yandex is good at finding people and places, but it's a russian company, so your pictures go there and russian data laws apply. don't use it for anything private") { prefs.yandex = true }
            .setOnDismissListener { (yandex.end.getChildAt(0) as MaterialSwitch).isChecked = prefs.yandex }
    }

    private fun warn(title: String, text: String, go: () -> Unit) =
        MaterialAlertDialogBuilder(activity).setTitle(title).setMessage(text)
            .setNegativeButton("Cancel", null).setPositiveButton("Pick anyway") { _, _ -> go() }.show()

    private fun reset() = ui.sure("this deletes your settings and your song history, you can't get them back\n\nit won't delete the models, so your downloaded languages and the duck.ai list stay", "Reset") {
        prefs.reset(activity)
        Web.forget()
        applyTheme(prefs)
        activity.restart = true
        activity.recreate()
    }

    private fun modelName(): String = Models.all.find { it.key == prefs.model }?.let(::describe) ?: prefs.model
    private fun describe(m: Model) = m.name + if (m.open) " · more private" else " · more precise"

    private fun pickModel() {
        val all = Models.all
        MaterialAlertDialogBuilder(activity).setTitle("Model")
            .setSingleChoiceItems(names(all.map(::describe), all.indexOfFirst { !it.open }.takeIf { it > 0 } ?: -1), all.indexOfFirst { it.key == prefs.model }) { d, i ->
                if (all[i].key != prefs.model) warnBlind(all[i].key) { prefs.model = all[i].key; model.detail(modelName()) }
                d.dismiss()
            }.setNeutralButton("Refresh") { _, _ -> refreshModels() }.show()
    }

    // only ever runs when asked to
    private fun refreshModels() {
        val before = Models.all.map(::describe)
        toast("Asking Duck.ai…")
        Models.refresh(activity.applicationContext) { good ->
            if (activity.isDestroyed) return@refresh
            if (good && Models.all.none { it.key == prefs.model }) {
                val next = Models.instead(prefs.model)
                toast("Duck.ai doesn't have ${prefs.model} anymore, now using ${next.name}")
                prefs.model = next.key
            } else toast(if (!good) "Couldn't get the list from Duck.ai" else if (Models.all.map(::describe) == before) "The list is up to date" else "List updated")
            model.detail(modelName())
            pickModel()
        }
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    // a list for a dialog, with a thin line above one of the entries
    private fun names(all: List<String>, line: Int) = object : ArrayAdapter<String>(activity, M.layout.mtrl_alert_select_dialog_singlechoice, android.R.id.text1, all) {
        override fun getView(position: Int, old: View?, parent: ViewGroup) = super.getView(position, old, parent).apply {
            foreground = if (position != line) null else LayerDrawable(arrayOf(ColorDrawable(ui.color(M.attr.colorOutlineVariant)))).apply {
                setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
                setLayerHeight(0, ui.px(1))
                setLayerInset(0, ui.px(24), 0, ui.px(24), 0)
            }
        }
    }

    private fun choice(icon: Int?, title: String, options: List<Pair<String, String>>, get: () -> String, ask: (String, () -> Unit) -> Unit = { _, go -> go() }, set: (String) -> Unit): Ui.Row {
        fun label() = options.find { it.first == get() }?.second ?: get()
        lateinit var row: Ui.Row
        row = ui.row(icon, title, label()) {
            MaterialAlertDialogBuilder(activity).setTitle(title)
                .setSingleChoiceItems(names(options.map { it.second }, -1), options.indexOfFirst { it.first == get() }) { d, i ->
                    if (options[i].first != get()) ask(options[i].first) { set(options[i].first); row.detail(label()) }
                    d.dismiss()
                }.show()
        }
        return row
    }

    fun sameAsPhone() { setLanguage(""); setZone("") }
    fun pickRegion(then: () -> Unit) = pickLanguage { pickZone(then) }

    private fun languageName() = LANGUAGES.find { it.first == prefs.webLanguage }?.second ?: prefs.webLanguage

    private fun setLanguage(tag: String) {
        if (tag == prefs.webLanguage) return
        prefs.webLanguage = tag
        activity.restart = true
        language.detail(languageName())
    }

    private fun setZone(id: String) {
        if (id == prefs.webZone) return
        prefs.webZone = id
        activity.restart = true
        zone.detail(zoneName(id))
    }

    private fun pickLanguage(then: () -> Unit = {}) {
        MaterialAlertDialogBuilder(activity).setTitle("Language")
            .setSingleChoiceItems(names(LANGUAGES.map { it.second }, -1), LANGUAGES.indexOfFirst { it.first == prefs.webLanguage }) { d, i ->
                setLanguage(LANGUAGES[i].first)
                d.dismiss()
                then()
            }.show()
    }

    private fun pickZone(then: () -> Unit = {}) {
        val ids = listOf("", "UTC") + IcuZone.getAvailableIDs(IcuZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null).filter { '/' in it }.sortedBy(::zoneName)
        val names = ids.map(::zoneName)
        val box = TextInputLayout(activity).apply { hint = "Search"; endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT }
        val input = TextInputEditText(box.context).apply { isSingleLine = true }
        box.addView(input)
        val adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, ArrayList(names))
        val list = ListView(activity).apply { this.adapter = adapter; divider = null }
        val content = ui.column(box).apply {
            setPadding(ui.px(24), ui.px(8), ui.px(24), 0)
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, ui.px(360)))
        }
        val dialog = MaterialAlertDialogBuilder(activity).setTitle("Time zone")
            .setMessage("Pick the place of your VPN server. A mismatch stands out.")
            .setView(content).setNegativeButton("Cancel", null).show()
        input.doAfterTextChanged { typed ->
            val words = typed.toString().trim().lowercase().split(" ")
            adapter.clear()
            adapter.addAll(names.filter { n -> words.all { it in n.lowercase() } })
        }
        list.setOnItemClickListener { _, _, i, _ ->
            setZone(ids[names.indexOf(adapter.getItem(i))])
            dialog.dismiss()
            then()
        }
    }

    // "Berlin, Europe (UTC+1)"
    private fun zoneName(id: String): String {
        if (id.isEmpty()) return "Same as phone"
        if (id == "UTC") return "UTC"
        val minutes = IcuZone.getTimeZone(id).getOffset(System.currentTimeMillis()) / 60000
        val offset = "UTC" + (if (minutes < 0) "-" else "+") + abs(minutes) / 60 + if (minutes % 60 == 0) "" else ":%02d".format(Locale.ROOT, abs(minutes) % 60)
        val parts = id.split("/")
        val city = parts.last().replace('_', ' ')
        return "${NEW_NAMES[city] ?: city}, ${parts.first()} ($offset)"
    }

    private fun question(): Ui.Row {
        lateinit var row: Ui.Row
        row = ui.row(R.drawable.ic_description, "Question", prefs.prompt) {
            val box = TextInputLayout(activity)
            val input = TextInputEditText(box.context).apply {
                setText(prefs.prompt)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            box.addView(input)
            val frame = FrameLayout(activity).apply { setPadding(ui.px(24), ui.px(8), ui.px(24), 0); addView(box) }
            MaterialAlertDialogBuilder(activity).setTitle("Question for Duck.ai").setView(frame)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ -> prefs.prompt = input.text.toString(); row.detail(prefs.prompt) }.show()
        }
        return row
    }

    private fun licences() {
        MaterialAlertDialogBuilder(activity).setTitle("Licences").setItems(LICENCES.map { it.first }.toTypedArray()) { _, i ->
            val (name, files) = LICENCES[i]
            val text = files.joinToString("\n\n\n") { f -> activity.assets.open("licences/$f.txt").bufferedReader().use { it.readText() } }
            // split up, a single text of this length takes long to lay out
            val list = ListView(activity).apply {
                divider = null
                adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.map { it.replace(WRAPPED, " ") }) {
                    override fun getView(position: Int, old: View?, parent: ViewGroup) = super.getView(position, old, parent).apply {
                        (this as android.widget.TextView).textSize = 12f
                        minimumHeight = 0
                        setPadding(ui.px(24), ui.px(5), ui.px(24), ui.px(5))
                    }
                    override fun isEnabled(position: Int) = false
                }
            }
            MaterialAlertDialogBuilder(activity).setTitle(name).setView(list).setPositiveButton("Close", null).show()
        }.setPositiveButton("Close", null).show()
    }

    companion object {
        fun applyTheme(prefs: Prefs) = AppCompatDelegate.setDefaultNightMode(
            when (prefs.theme) { 1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES; else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM })

        val HOLD = listOf("400" to "Short (0.4 seconds)", "600" to "Normal (0.6 seconds)", "1000" to "Long (1 second)")
        private val ENGINES = listOf("ddg" to "DuckDuckGo", "startpage" to "Startpage", "ddg-tor" to "DuckDuckGo over Tor", "startpage-tor" to "Startpage over Tor")
        val THEMES = listOf("0" to "Same as phone", "1" to "Light", "2" to "Dark")
        val LANGUAGES = listOf("en-US" to "English (US)", "en-GB" to "English (UK)", "de-DE" to "German", "fr-FR" to "French", "es-ES" to "Spanish",
            "it-IT" to "Italian", "nl-NL" to "Dutch", "pl-PL" to "Polish", "pt-BR" to "Portuguese", "tr-TR" to "Turkish", "" to "Same as phone")
        // Android still lists these cities under their old spelling
        private val NEW_NAMES = mapOf("Calcutta" to "Kolkata", "Saigon" to "Ho Chi Minh City", "Katmandu" to "Kathmandu", "Rangoon" to "Yangon", "Kiev" to "Kyiv")
        // lines that only end because the file is 80 letters wide
        private val WRAPPED = Regex("(?<=[\\w,;:.\")]) *\\n {0,3}(?=[\\w\"(])")
        private val LICENCES = listOf(
            "Fossick, GPL-3.0" to listOf("gpl-3.0"),
            "SongRec (song fingerprint), GPL-3.0" to listOf("songrec", "gpl-3.0"),
            "Mozilla translations and language files, MPL-2.0" to listOf("mozilla", "mpl-2.0"),
            "Marian and the libraries in it" to listOf("marian"),
            "CLD2 (language detection), Apache-2.0" to listOf("cld2", "apache-2.0"),
            "Zstandard, BSD" to listOf("zstd"),
            "Tesseract, Tesseract4Android and language data, Apache-2.0" to listOf("tesseract", "apache-2.0"),
            "Leptonica, libpng and libjpeg" to listOf("leptonica", "libpng", "libjpeg"),
            "Tor and tor-android, BSD" to listOf("tor", "tor-android"),
            "OpenSSL, Libevent, XZ and zlib (parts of Tor)" to listOf("openssl", "libevent", "xz", "zlib"),
            "Chromium (selecting and finding words), BSD" to listOf("chromium"),
            "AndroidX, Kotlin, Material Components and Symbols, Apache-2.0" to listOf("android", "apache-2.0"),
        )
    }
}
