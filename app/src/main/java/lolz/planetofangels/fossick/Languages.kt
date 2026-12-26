package lolz.planetofangels.fossick

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

// Mozilla's language files. Every language is a pair of models, to and from English.
object Languages {
    private const val LIST = "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/translations-models-v2/records"
    private const val FILES = "https://firefox-settings-attachments.cdn.mozilla.net/"

    private class Part(val type: String, val location: String, val hash: String, val size: Long, val plainHash: String)

    private lateinit var dir: File
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    private val progress = ConcurrentHashMap<String, Int>()
    private val listeners = LinkedHashSet<() -> Unit>()
    @Volatile private var pairs: Map<String, List<Part>> = emptyMap()

    val busy get() = progress.isNotEmpty()

    fun init(context: Context) {
        dir = File(context.filesDir, "languages").apply { mkdirs() }
        dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.deleteRecursively() }
        runCatching { pairs = parse(File(dir, "list.json").readText()) }
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun changed() = main.post { listeners.toList().forEach { it() } }

    fun folder(from: String, to: String) = File(dir, "$from-$to")
    fun has(from: String, to: String) = folder(from, to).isDirectory
    fun installed(code: String) = code == "en" || has(code, "en") || has("en", code)
    fun sources() = ready { has(it, "en") }
    fun targets() = ready { has("en", it) }
    private fun ready(test: (String) -> Boolean) = (listOf("en") + dir.list().orEmpty().flatMap { it.removeSuffix("-en").removePrefix("en-").let(::listOf) })
        .distinct().filter { it == "en" || test(it) }.sortedBy(::name)

    fun available() = (pairs.keys.map { it.removeSuffix("-en").removePrefix("en-") } + sources() + targets()).distinct().filter { it != "en" }.sortedBy(::name)
    fun size(code: String) = listOf("$code-en", "en-$code").sumOf { p -> pairs[p].orEmpty().sumOf { it.size } }
    fun progress(code: String): Int? = progress[code]

    fun name(code: String): String = when (code) {
        "zh-Hans" -> "Chinese (simplified)"
        "zh-Hant" -> "Chinese (traditional)"
        "nb" -> "Norwegian"
        else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH)
    }

    // Asks Mozilla which languages exist.
    fun refresh(done: (Boolean) -> Unit) = work.execute {
        val good = runCatching {
            val text = open(LIST).inputStream.bufferedReader().use { it.readText() }
            pairs = parse(text).also { check(it.isNotEmpty()) }
            File(dir, "list.json").writeText(text)
        }.isSuccess
        changed()
        main.post { done(good) }
    }

    fun download(code: String, done: (String?) -> Unit = {}) {
        if (progress.putIfAbsent(code, 0) != null) return
        changed()
        work.execute {
            val problem = try {
                val wanted = listOf(code to "en", "en" to code).filter { (a, b) -> !has(a, b) && "$a-$b" in pairs }
                val total = wanted.sumOf { (a, b) -> pairs.getValue("$a-$b").sumOf { it.size } }.coerceAtLeast(1)
                var got = 0L
                for ((a, b) in wanted) got = fetch(a, b, code, got, total)
                if (installed(code)) null else "${name(code)} isn't available"
            } catch (e: Stopped) {
                ""
            } catch (e: Exception) {
                if (e is IOException) "Download failed. Check your internet and try again." else "Download failed: ${e.message}"
            }
            progress.remove(code)
            changed()
            main.post { done(problem) }
        }
    }

    fun cancel(code: String) { if (progress.containsKey(code)) progress[code] = STOP }

    fun delete(code: String) {
        Translate.forget()
        for (f in listOf(folder(code, "en"), folder("en", code))) f.deleteRecursively()
        changed()
    }

    private class Stopped : Exception()
    private const val STOP = -1

    private fun fetch(from: String, to: String, code: String, before: Long, total: Long): Long {
        val temp = File(dir, "$from-$to.part").apply { deleteRecursively(); mkdirs() }
        var got = before
        try {
            for (part in pairs.getValue("$from-$to")) {
                val packed = File(temp, "packed")
                val sum = MessageDigest.getInstance("SHA-256")
                open(FILES + part.location).inputStream.use { input ->
                    packed.outputStream().use { out ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            sum.update(buffer, 0, n)
                            got += n
                            val now = (got * 100 / total).toInt().coerceIn(0, 99)
                            val seen = progress[code]
                            if (seen == STOP) throw Stopped()
                            if (seen != now && progress.replace(code, seen ?: 0, now)) changed()
                        }
                    }
                }
                check(hex(sum) == part.hash) { "the file is damaged" }
                val plain = File(temp, file(part.type))
                check(Engine.unpack(packed.path.toByteArray(), plain.path.toByteArray())) { "the file can't be unpacked" }
                packed.delete()
                val check = MessageDigest.getInstance("SHA-256")
                plain.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; check.update(b, 0, n) } }
                check(hex(check) == part.plainHash) { "the file is damaged" }
            }
            check(temp.renameTo(folder(from, to))) { "no space left" }
        } finally {
            temp.deleteRecursively()
        }
        return got
    }

    private fun file(type: String) = if (type.endsWith("vocab")) "$type.spm" else "$type.bin"
    private fun hex(d: MessageDigest) = d.digest().joinToString("") { "%02x".format(it) }

    // without this, Android would add the phone's model to the request
    private fun open(url: String) = (URL(url).openConnection() as HttpsURLConnection).apply {
        setRequestProperty("User-Agent", "Mozilla/5.0")
        connectTimeout = 15000
        readTimeout = 20000
        if (responseCode != 200) throw IOException("HTTP $responseCode")
    }

    private fun parse(text: String): Map<String, List<Part>> {
        val all = JSONObject(text).getJSONArray("data")
        val rows = (0 until all.length()).map(all::getJSONObject)
            .filter { "OS != 'Android'" !in it.optString("filter_expression") && it.getString("fileType") in setOf("model", "lex", "vocab", "srcvocab", "trgvocab") }
        return rows.groupBy { it.getString("sourceLanguage") + "-" + it.getString("targetLanguage") }.mapValues { (_, r) ->
            val newest = r.maxOf { it.getString("version") }
            r.filter { it.getString("version") == newest }.map {
                val a = it.getJSONObject("attachment")
                Part(it.getString("fileType"), a.getString("location"), a.getString("hash"), a.getLong("size"), it.getString("decompressedHash"))
            }
        }.filterValues { parts ->
            val types = parts.map { it.type }.toSet()
            "model" in types && "lex" in types && ("vocab" in types || ("srcvocab" in types && "trgvocab" in types))
        }
    }
}
