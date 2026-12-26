package lolz.planetofangels.fossick

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.Resources
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.LocaleList
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.color.DynamicColors
import java.io.File
import java.util.TimeZone

class App : Application() {
    // The web engine asks for this once and then names the app in every request (X-Requested-With).
    // The name must exist, so it gets Android's own.
    override fun getPackageName(): String =
        if (Throwable().stackTrace.any { it.className == "org.chromium.base.ApkInfo" }) "android" else super.getPackageName()

    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        prefs.applyRegion()
        Languages.init(this)
        Models.init(this)
        SettingsPage.applyTheme(prefs)
        // from Android 12 the colours follow the wallpaper, before that they are Material's own
        DynamicColors.applyToActivitiesIfAvailable(this) { activity, _ -> activity is MainActivity }
        // nothing a website stored may survive into the next run
        for (name in listOf("app_webview", "app_textures", "app_hws_webview")) File(dataDir, name).deleteRecursively()
        // Tor keeps its list of servers here, which makes the next start faster
        cacheDir.listFiles()?.filterNot { it.name.contains("tor", true) }?.forEach { it.deleteRecursively() }
    }
}

object Web {
    // it keeps the language and time zone it started with
    var started = false
    var restart = false

    // Deletes cookies, cache and everything pages stored, then runs done.
    fun forget(done: () -> Unit = {}) {
        started = true
        val main = Handler(Looper.getMainLooper())
        var called = false
        val once = Runnable { if (!called) { called = true; done() } }
        CookieManager.getInstance().removeAllCookies {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) { main.post(once) }
            } else {
                WebStorage.getInstance().deleteAllData()
                main.post(once)
            }
        }
    }
}

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    // Downloaded languages and the list of models are kept somewhere else and stay.
    fun reset(context: Context) {
        p.edit().clear().commit()
        Songs.clear(context)
    }

    var model: String
        get() = p.getString("model", null) ?: "haiku 5.5"
        set(v) = p.edit().putString("model", v).apply()
    var prompt: String
        get() = p.getString("prompt", null)?.ifBlank { null } ?: "Tell me what this is. If it's something specific like a product, place, artwork or character, name it. If it's mostly text, explain what it means. Answer briefly."
        set(v) = p.edit().putString("prompt", v).apply()
    var engine: String
        get() = p.getString("engine", null) ?: "ddg"
        set(v) = p.edit().putString("engine", v).apply()
    val startpage get() = engine.startsWith("startpage")
    // the engine's own address inside Tor
    val torEngine get() = engine.endsWith("-tor")
    fun searchPage(text: String, onion: Boolean) = when {
        startpage && onion -> "http://startpagel6srwcjlue4zgq3zevrujfaow726kjytqbbjyrswwmjzcqd.onion/sp/search?query="
        startpage -> "https://www.startpage.com/sp/search?query="
        onion -> "https://duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion/?q="
        else -> "https://duckduckgo.com/?q="
    } + Uri.encode(text.trim().take(1000))
    // tabs that aren't there by default
    var bing: Boolean
        get() = p.getBoolean("bing", false)
        set(v) = p.edit().putBoolean("bing", v).apply()
    var brave: Boolean
        get() = p.getBoolean("brave", false)
        set(v) = p.edit().putBoolean("brave", v).apply()
    var yandex: Boolean
        get() = p.getBoolean("yandex", false)
        set(v) = p.edit().putBoolean("yandex", v).apply()
    // 0 follows the phone, 1 light, 2 dark
    var theme: Int
        get() = p.getInt("theme", 0)
        set(v) = p.edit().putInt("theme", v).apply()
    // what websites see; empty means the phone's own
    var webLanguage: String
        get() = p.getString("webLanguage", null) ?: "en-US"
        set(v) = p.edit().putString("webLanguage", v).commit().let {}
    var webZone: String
        get() = p.getString("webZone", null) ?: "UTC"
        set(v) = p.edit().putString("webZone", v).commit().let {}

    // the step of the first start, see Setup
    var setup: Int
        get() = p.getInt("setup", 0)
        set(v) = p.edit().putInt("setup", v).commit().let {}

    // how long the bar has to be held
    var holdMs: Long
        get() = p.getLong("holdMs", 600)
        set(v) = p.edit().putLong("holdMs", v).apply()

    var torGoogle: Boolean
        get() = p.getBoolean("torGoogle", false)
        set(v) = p.edit().putBoolean("torGoogle", v).apply()
    var torRest: Boolean
        get() = p.getBoolean("torRest", false)
        set(v) = p.edit().putBoolean("torRest", v).apply()
    // was part of the one above before
    var torMusic: Boolean
        get() = p.getBoolean("torMusic", torRest)
        set(v) = p.edit().putBoolean("torMusic", v).apply()

    // The web engine takes both from this process, so headers, pages and workers all agree.
    // Over Tor they are what Tor Browser shows, whatever the exit country.
    fun applyRegion(tor: Boolean = false) {
        val language = if (tor) "en-US" else webLanguage
        val zone = if (tor) "UTC" else webZone
        LocaleList.setDefault(if (language.isEmpty()) Resources.getSystem().configuration.locales else LocaleList.forLanguageTags(language))
        TimeZone.setDefault(if (zone.isEmpty()) null else TimeZone.getTimeZone(zone))
    }

    var target: String
        get() = p.getString("target", null) ?: "en"
        set(v) = p.edit().putString("target", v).apply()
    // leaves the bar with the clock out of pictures
    var hideClock: Boolean
        get() = p.getBoolean("hideClock", true)
        set(v) = p.edit().putBoolean("hideClock", v).apply()
}

// Hands the circled picture to a page's own file button straight from memory.
class CropProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun openFile(uri: Uri, mode: String) = Shot.jpeg?.let { bytes ->
        openPipeHelper(uri, "image/jpeg", null, bytes) { out, _, _, _, data ->
            runCatching { java.io.FileOutputStream(out.fileDescriptor).use { it.write(data) } }
        }
    }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>("image.jpg", Shot.jpeg?.size ?: 0)) }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
