package lolz.planetofangels.fossick

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

class Model(val key: String, val name: String, val open: Boolean, val pictures: Boolean)

object Models {
    // used until Duck.ai was asked for the first time
    private val known = listOf(
        Model("gemma 4 31b", "Gemma 4 31B", open = true, pictures = true),
        Model("mistral small 4", "Mistral Small 4", open = true, pictures = false),
        Model("gpt-oss 120b", "gpt-oss 120B", open = true, pictures = false),
        Model("haiku 5.5", "Claude Haiku 5.5", open = false, pictures = true),
        Model("6 luna", "GPT-6 Luna", open = false, pictures = true),
        Model("5.4 mini", "GPT-5.4 mini", open = false, pictures = true),
    )
    @Volatile var all = known
        private set

    fun init(context: Context) {
        val saved = store(context).getString("list", null) ?: return
        runCatching {
            val a = JSONArray(saved)
            all = List(a.length()) { a.getJSONObject(it).run { Model(getString("key"), getString("name"), getBoolean("open"), getBoolean("pictures")) } }
        }
    }

    // the private one if there is any
    fun forPictures(key: String): String = if (all.find { it.key == key }?.pictures != false) key else (all.find { it.open && it.pictures } ?: all.first { it.pictures }).key

    // what to use when a model is gone
    fun instead(key: String): Model {
        val open = known.find { it.key == key }?.open ?: true
        return all.find { it.open == open && it.pictures } ?: all.first { it.pictures }
    }

    // words that tell which button on the page is the one for the model
    fun words() = all.flatMap { it.name.lowercase(Locale.ROOT).split(' ', '-') }.filter { w -> w.length > 2 && w.all(Char::isLetter) }.distinct()

    private fun store(context: Context) = context.getSharedPreferences("models", Context.MODE_PRIVATE)

    // Reads the list out of Duck.ai's own page, over Tor if that's set for Duck.ai.
    fun refresh(context: Context, done: (Boolean) -> Unit) = thread {
        val good = runCatching {
            val port = if (Prefs(context).torRest) Tor.port(context).also { check(it > 0) } else 0
            val proxy = if (port > 0) Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)) else Proxy.NO_PROXY
            val page = get("https://duck.ai/", proxy)
            val scripts = Regex("src=\"(/[^\"]+\\.js)\"").findAll(page).map { it.groupValues[1] }.sortedByDescending { "entry.duckai" in it }
            val found = scripts.map { parse(get("https://duck.ai$it", proxy)) }.first { it.size > 1 && it.any(Model::pictures) }
            val a = JSONArray()
            for (m in found) a.put(JSONObject().put("key", m.key).put("name", m.name).put("open", m.open).put("pictures", m.pictures))
            store(context).edit().putString("list", a.toString()).apply()
            all = found
        }.isSuccess
        Tor.stopLater()
        Handler(Looper.getMainLooper()).post { done(good) }
    }

    private fun get(url: String, proxy: Proxy): String {
        val c = URL(url).openConnection(proxy) as HttpsURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        // Android would send the phone's name otherwise
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36")
        try {
            check(c.responseCode == 200)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    // The free models out of the settings in Duck.ai's script, the private ones first.
    fun parse(script: String): List<Model> {
        fun word(o: String, name: String) = Regex("\\b$name:\"([^\"]{1,40})\"").find(o)?.groupValues?.get(1)
        return Regex("\\{model:\"").findAll(script).mapNotNull { m ->
            val o = block(script, m.range.first) ?: return@mapNotNull null
            val name = word(o, "modelName") ?: return@mapNotNull null
            if (Regex("availableTo:\\[[^\\]]*\\.Free\\b").find(o) == null) return@mapNotNull null
            val full = listOfNotNull(name, word(o, "modelVariant")).joinToString(" ")
            // the menu leaves these words out in places
            val key = full.lowercase(Locale.ROOT).removePrefix("claude ").replace(Regex("^gpt-(?=\\d)"), "")
            Model(key, full, "isOpenSource:!0" in o, "inputImageSupport:{isAvailable:!0" in o)
        }.distinctBy { it.key }.take(30).sortedWith(compareBy({ !it.open }, { !it.pictures })).toList()
    }

    private fun block(s: String, start: Int): String? {
        var depth = 0
        var i = start
        while (i < minOf(s.length, start + 20_000)) {
            when (s[i]) {
                '"' -> { i = s.indexOf('"', i + 1); if (i < 0) return null }
                '{', '[' -> depth++
                '}', ']' -> if (--depth == 0) return s.substring(start, i + 1)
            }
            i++
        }
        return null
    }
}
