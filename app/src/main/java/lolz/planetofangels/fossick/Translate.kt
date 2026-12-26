package lolz.planetofangels.fossick

import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

// Translates on the phone. Nothing is sent or logged.
object Translate {
    // missing is a language that has to be downloaded first
    class Result(val texts: List<String?>, val missing: String?, val problem: String?)

    private const val KEEP_MS = 30_000L
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    private val models = LinkedHashMap<String, Long>()
    private val unload = Runnable { forget() }

    // A null language is worked out per text, with guess for the ones too short to tell.
    // Texts that are already in the target language come back as null.
    // part gets every text as soon as it's ready, before done gets them all.
    fun run(texts: List<String>, from: String?, to: String, guess: String? = null, part: ((Int, String) -> Unit)? = null, done: (Result) -> Unit) = work.execute {
        main.removeCallbacks(unload)
        val out = arrayOfNulls<String>(texts.size)
        var missing: String? = null
        var problem: String? = null
        try {
            val known = Languages.sources().toSet() + to
            val fallback = guess ?: known.filter { it != to }.singleOrNull()
            val groups = texts.indices.groupBy { i -> from ?: detect(texts[i])?.takeIf { it == guess || it in known } ?: fallback }
            for ((source, items) in groups) {
                if (source == to) continue
                if (source == null) { problem = "Couldn't detect the language"; continue }
                val lack = listOf(source to "en", "en" to to).filter { (a, b) -> a != b && !Languages.has(a, b) }
                    .map { (a, b) -> if (a == "en") b else a }.firstOrNull()
                if (lack != null) { missing = missing ?: lack; continue }
                val first = model(if (source == "en") "en" to to else source to "en")
                val second = if (source == "en" || to == "en") 0L else model("en" to to)
                for (some in if (part == null) listOf(items) else items.chunked(AT_ONCE)) {
                    val ready = Engine.translate(first, second, Array(some.size) { texts[some[it]].toByteArray() }).map { String(it).trim() }
                    some.forEachIndexed { i, at -> out[at] = ready[i] }
                    if (part != null) main.post { some.forEachIndexed { i, at -> part(at, ready[i]) } }
                }
            }
        } catch (e: Throwable) {
            problem = "Translation failed"
        }
        main.postDelayed(unload, KEEP_MS)
        main.post { done(Result(out.toList(), missing, problem)) }
    }

    // Loads what will be needed for this text, so that translating starts right away.
    fun prepare(text: String, to: String) = work.execute {
        main.removeCallbacks(unload)
        runCatching {
            val source = detect(text)
            val steps = listOf(source.orEmpty() to "en", "en" to to).filter { (a, b) -> a != b }
            if (source != null && source != to && steps.all { (a, b) -> Languages.has(a, b) }) steps.forEach(::model)
        }
        main.postDelayed(unload, KEEP_MS)
    }

    private fun model(pair: Pair<String, String>): Long {
        val key = "${pair.first}-${pair.second}"
        models.remove(key)?.let { models[key] = it; return it }
        Engine.start(WORKERS)
        while (models.size > 1) models.remove(models.keys.first())?.let(Engine::free)
        val dir = Languages.folder(pair.first, pair.second)
        fun path(vararg names: String) = names.map { File(dir, it) }.first { it.exists() }.path.toByteArray()
        return Engine.load(path("model.bin"), path("lex.bin"), path("srcvocab.spm", "vocab.spm"), path("trgvocab.spm", "vocab.spm"))
            .also { models[key] = it }
    }

    // gives the memory back
    fun forget() = work.execute {
        models.values.forEach(Engine::free)
        if (models.isNotEmpty()) Engine.stop()
        models.clear()
    }

    fun detect(text: String): String? = when (val code = Engine.detect(text.toByteArray())) {
        "no" -> "nb"
        "iw" -> "he"
        "zh" -> "zh-Hans"
        else -> code
    }

    private val WORKERS = Runtime.getRuntime().availableProcessors().div(2).coerceIn(1, 4)
    private const val AT_ONCE = 8
}
