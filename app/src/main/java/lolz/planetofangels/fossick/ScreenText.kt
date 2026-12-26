package lolz.planetofangels.fossick

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.googlecode.tesseract.android.ResultIterator
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.math.abs

class Block(val box: Rect, var text: String, var lineHeight: Int) {
    var lines = 1
    val words = ArrayList<Word>()
    var last = Rect(box)
    var ink = 0
    var translated: String? = null
}

class Line(val box: Rect, val text: String, val ink: Int) { val words = ArrayList<Word>() }

// Reads the text on a picture. The picture is cut into strips that are read side by side, and the
// strips someone is waiting for go first.
object ScreenText {
    private const val STRIPS = 8
    private val WORKERS = Runtime.getRuntime().availableProcessors().div(2).coerceIn(1, 4)
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(WORKERS)
    private val slots = List(WORKERS) { Slot() }
    private var current: Reading? = null

    // letters that none of the usual languages can read, in groups that look alike
    private val SCRIPTS = listOf(listOf("rus", "ukr"), listOf("jpn", "chi_sim"), listOf("kor"), listOf("ara"))
    private val DENSE = setOf("jpn", "chi_sim", "kor", "ara")
    // the text reader's name for a language
    private val NAMES = mapOf("en" to "eng", "de" to "deu", "fr" to "fra", "es" to "spa", "it" to "ita", "pt" to "por", "nl" to "nld", "pl" to "pol",
        "tr" to "tur", "ru" to "rus", "uk" to "ukr", "ja" to "jpn", "ko" to "kor", "zh" to "chi_sim", "zh-Hans" to "chi_sim", "ar" to "ara")

    // English, the phone's languages and the ones downloaded for translating
    fun languages(): List<String> {
        val phone = Resources.getSystem().configuration.locales
        return (listOf("en") + List(phone.size()) { phone[it].language } + Languages.sources()).mapNotNull(NAMES::get).distinct()
    }

    // Starts reading, or returns the reading that is already under way for this picture.
    fun begin(context: Context, image: Bitmap): Reading {
        current?.let { if (it.image === image) return it; it.stop() }
        return Reading(context.applicationContext, image, languages()).also { current = it; it.start() }
    }

    // stops and gives the memory back
    fun end() {
        current?.stop()
        current = null
        slots.forEach { s -> pool.execute { s.close() } }
    }

    // Waits until everything is read. Not for the main thread.
    fun read(context: Context, image: Bitmap): List<Block> {
        val done = CountDownLatch(1)
        var out = emptyList<Block>()
        main.post { val r = begin(context, image); r.whenRead(null) { out = r.blocks(); done.countDown() } }
        done.await()
        return out
    }

    // One copy of the text reader. It stays loaded while Fossick is open.
    private class Slot {
        private var api: TessBaseAPI? = null
        private var loaded = ""

        @Synchronized
        fun <T> use(context: Context, languages: List<String>, mode: Int, work: (TessBaseAPI) -> T): T? {
            val wanted = languages.joinToString("+")
            if (loaded != wanted) {
                close()
                unpack(context, languages)
                val next = TessBaseAPI()
                if (!next.init(context.filesDir.path, wanted)) { next.recycle(); return null }
                api = next
                loaded = wanted
            }
            val a = api ?: return null
            a.pageSegMode = mode
            return try { work(a) } finally { a.clear() }
        }

        @Synchronized
        fun close() { api?.recycle(); api = null; loaded = "" }
    }

    @Synchronized
    private fun unpack(context: Context, languages: List<String>) {
        val dir = File(context.filesDir, "tessdata").apply { mkdirs() }
        for (name in languages) {
            val out = File(dir, "$name.traineddata")
            if (out.exists()) continue
            val part = File(dir, "$name.part")
            context.assets.open("tessdata/$name.traineddata").use { i -> part.outputStream().use { i.copyTo(it) } }
            part.renameTo(out)
        }
    }

    class Reading(private val context: Context, val image: Bitmap, private var languages: List<String>) {
        private class Waiting(val area: Rect?, val run: () -> Unit)
        private class Rough(val box: Rect, val sure: Float)

        private var strips = emptyList<Rect>()
        private val open = ArrayList<Int>()
        private var results = arrayOfNulls<List<Line>>(0)
        private val rough = ArrayList<Rough>()
        private val waiting = ArrayList<Waiting>()
        private var focus: Rect? = null
        private var again = false
        @Volatile private var stopped = false
        var finished = false
            private set

        fun start() = pool.execute {
            strips = cut(image, STRIPS)
            begin()
        }

        fun stop() { stopped = true }

        private fun begin() {
            synchronized(open) {
                results = arrayOfNulls(strips.size)
                rough.clear()
                open.clear()
                open += strips.indices
            }
            for (s in slots) pool.execute { work(s) }
        }

        private fun next(): Int? = synchronized(open) {
            val f = focus
            val at = open.firstOrNull { f != null && Rect.intersects(strips[it], f) } ?: open.firstOrNull()
            open.remove(at)
            at
        }

        private fun work(slot: Slot) {
            while (!stopped) {
                val at = next() ?: return
                val lines = runCatching { slot.use(context, languages, mode()) { lines(it, strips[at]) } }.getOrNull().orEmpty()
                // only one worker finds itself last, and only the first time round
                val last = synchronized(open) { results[at] = lines; (!again && results.all { it != null }).also { if (it) again = true } }
                if (last && !stopped) {
                    val other = script(slot)
                    if (other != null) { languages = listOf(other, "eng"); begin(); continue }
                }
                main.post { tell() }
            }
        }

        // these lose characters or lines in the mode for scattered text
        private fun mode() = if (languages.any { it in DENSE }) TessBaseAPI.PageSegMode.PSM_SINGLE_COLUMN else TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT

        private fun lines(api: TessBaseAPI, strip: Rect): List<Line> {
            val part = Bitmap.createBitmap(image, strip.left, strip.top, strip.width(), strip.height())
            api.setImage(part)
            api.getHOCRText(0)
            val out = ArrayList<Line>()
            val it = api.resultIterator ?: return out
            val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
            val single = TessBaseAPI.PageIteratorLevel.RIL_WORD
            var line: Line? = null
            it.begin()
            do {
                if (it.isAtBeginningOf(level)) line = readLine(it, level, strip.top)?.also(out::add)
                val into = line ?: continue
                var word = it.getUTF8Text(single)?.trim().orEmpty()
                if (into.words.isEmpty()) word = clean(word)
                if (word.isNotEmpty()) into.words += Word(it.getBoundingRect(single).apply { offset(0, strip.top) }, word)
            } while (it.next(single))
            it.delete()
            return out
        }

        private fun readLine(it: ResultIterator, level: Int, top: Int): Line? {
            val text = clean(it.getUTF8Text(level)?.trim().orEmpty())
            val sure = it.confidence(level)
            val box = it.getBoundingRect(level).apply { offset(0, top) }
            if (box.width() > box.height() * 3 && box.height() > 16) synchronized(open) { rough += Rough(box, sure) }
            // very short finds are often icons
            if (text.count(Char::isLetterOrDigit) < 2 || sure < (if (text.length <= 3) 80f else 45f)) return null
            return Line(box, text, ink(image, box))
        }

        // When the usual languages are unsure about nearly everything, the longest line is tried with
        // the other alphabets. The first one that fits reads the whole picture.
        private fun script(slot: Slot): String? {
            val found = synchronized(open) { rough.toList() }
            val width = found.sumOf { it.box.width() }
            if (width == 0 || found.sumOf { (it.sure * it.box.width()).toDouble() } / width > 65) return null
            val b = found.maxBy { it.box.width() }.box
            val r = Rect(b).apply { inset(-b.height() / 2, -b.height() / 3); if (!intersect(0, 0, image.width, image.height)) return null }
            val part = Bitmap.createBitmap(image, r.left, r.top, r.width(), r.height())
            for (group in SCRIPTS) {
                if (stopped) return null
                val best = group.filter { it !in languages }.map { name ->
                    name to (runCatching { slot.use(context, listOf(name), TessBaseAPI.PageSegMode.PSM_SINGLE_LINE) { a -> a.setImage(part); a.getHOCRText(0); a.meanConfidence() } }.getOrNull() ?: 0)
                }.maxByOrNull { it.second } ?: continue
                if (best.second >= 75) return best.first
            }
            return null
        }

        // main thread only from here on

        private fun ready(area: Rect?) = synchronized(open) {
            results.isNotEmpty() && strips.indices.all { results[it] != null || area != null && !Rect.intersects(strips[it], area) } &&
                // until everything is read it isn't sure that these are the right languages
                (area != null && results.any { !it.isNullOrEmpty() } || results.all { it != null })
        }

        private fun tell() {
            if (stopped) return
            finished = ready(null)
            for (w in waiting.toList()) if (ready(w.area)) { waiting -= w; w.run() }
        }

        // runs once the area, or everything, is read
        fun whenRead(area: Rect?, run: () -> Unit) {
            if (ready(area)) return run()
            if (area != null) focus = area
            waiting += Waiting(area, run)
        }

        fun blocks(): List<Block> = group(synchronized(open) { results.toList() }.flatMap { it.orEmpty() })
    }

    // Cuts between two lines of text, with about the same amount of text in every strip.
    fun cut(image: Bitmap, count: Int): List<Rect> {
        val w = image.width
        val h = image.height
        val row = IntArray(w)
        val busy = IntArray(h)
        for (y in 0 until h) {
            image.getPixels(row, 0, w, 0, y, w, 1)
            var n = 0
            for (x in 4 until w step 4) if (apart(row[x], row[x - 4]) > 60) n++
            busy[y] = n
        }
        val sum = LongArray(h + 1)
        for (y in 0 until h) sum[y + 1] = sum[y] + busy[y]
        val out = ArrayList<Rect>()
        var top = 0
        for (k in 1 until count) {
            var aim = sum.indexOfFirst { it >= sum[h] * k / count }
            if (sum[h] == 0L) aim = h * k / count
            val from = maxOf(top + 120, aim - h / 14)
            val to = minOf(h - 120, aim + h / 14)
            if (from >= to) continue
            // letters right at the edge of a strip are easily missed, so the widest gap nearby wins
            fun room(y: Int) = (0..24).firstOrNull { d -> busy[maxOf(0, y - d)] > 0 || busy[minOf(h - 1, y + d)] > 0 } ?: 25
            val y = (from..to).minBy { y -> busy[y] * 100_000L - room(y) * 1000L + abs(y - aim) }
            out += Rect(0, top, w, y)
            top = y
        }
        return out + Rect(0, top, w, h)
    }

    // icons next to text are often read as a stray symbol
    private fun clean(text: String) = text.trimStart { c -> !c.isLetterOrDigit() && c !in "\"'„“«([¿¡#@$€£+-" }

    // the colour of the letters: whatever differs most from the edge of the line
    private fun ink(image: Bitmap, box: Rect): Int {
        val back = image.getPixel(box.left.coerceIn(0, image.width - 1), box.top.coerceIn(0, image.height - 1))
        var best = back
        val step = maxOf(1, box.height() / 24)
        for (y in box.top until box.bottom step step) for (x in box.left until minOf(box.right, box.left + box.height() * 6) step step) {
            if (x !in 0 until image.width || y !in 0 until image.height) continue
            val p = image.getPixel(x, y)
            if (apart(p, back) > apart(best, back)) best = p
        }
        return best
    }

    private fun apart(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    fun group(lines: List<Line>): List<Block> {
        val blocks = ArrayList<Block>()
        for (line in lines.sortedBy { it.box.top }) {
            val box = line.box
            val text = line.text
            val h = box.height()
            val word = box.width() * (text.indexOf(' ').takeIf { it > 0 } ?: text.length) / text.length
            val above = blocks.lastOrNull { b ->
                val l = b.last
                h < b.lineHeight * 1.45f && h > b.lineHeight * 0.65f &&
                    box.top - l.bottom < h * 0.9f && box.top > l.centerY() &&
                    apart(b.ink, line.ink) < 100 &&
                    // if this line's first word had fitted above, the text there had ended
                    maxOf(b.box.right, box.right) - l.right < word + h * 1.5f &&
                    (abs(box.left - l.left) < h * 1.2f || abs(box.centerX() - l.centerX()) < h)
            }
            if (above == null) {
                blocks += Block(Rect(box), text, h).apply { ink = line.ink; words += line.words }
            } else {
                above.box.union(box)
                above.last = Rect(box)
                above.lines++
                above.words += line.words
                above.text = if (above.text.endsWith("-")) above.text.dropLast(1) + text else above.text + " " + text
            }
        }
        return blocks
    }
}
