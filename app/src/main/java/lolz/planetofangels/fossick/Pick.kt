package lolz.planetofangels.fossick

import android.graphics.Rect

class Word(val box: Rect, val text: String)

// Decides which words a circled area means. The overlap rules come from Chromium's Lens overlay
// (find_words_in_region.ts), Copyright 2024 The Chromium Authors, BSD licence.
object Pick {
    class Found(val text: String, val box: Rect?, val match: Float) {
        // a circled picture with a caption stays a picture
        val mostlyText get() = match >= 0.15f
    }

    fun inside(blocks: List<Block>, area: Rect): Found {
        val texts = ArrayList<String>()
        var bounds: Rect? = null
        var shared = 0L
        var all = size(area)
        for (b in blocks) {
            // words the line only grazed don't count
            fun hit(w: Word) = overlap(w.box, area) * 10 >= size(w.box) * 3
            val first = b.words.indexOfFirst(::hit)
            if (first < 0) continue
            val chosen = b.words.subList(first, b.words.indexOfLast(::hit) + 1)
            for (w in chosen) {
                val o = overlap(w.box, area)
                shared += o
                all += size(w.box) - o
                bounds = bounds?.apply { union(w.box) } ?: Rect(w.box)
            }
            texts += if (chosen.size == b.words.size) b.text else join(chosen)
        }
        return Found(texts.joinToString("\n"), bounds, if (all > 0) shared / all.toFloat() else 0f)
    }

    // how alike two areas are, from 0 to 1
    fun match(a: Rect, b: Rect): Float {
        val o = overlap(a, b)
        val all = size(a) + size(b) - o
        return if (all > 0) o / all.toFloat() else 0f
    }

    private fun join(words: List<Word>): String {
        val s = StringBuilder()
        for (w in words) {
            val tight = s.isEmpty() || Character.isIdeographic(s.last().code) && Character.isIdeographic(w.text.first().code)
            if (!tight) s.append(' ')
            s.append(w.text)
        }
        return s.toString()
    }

    private fun size(r: Rect) = r.width().toLong() * r.height()
    private fun overlap(a: Rect, b: Rect) =
        maxOf(0, minOf(a.right, b.right) - maxOf(a.left, b.left)).toLong() * maxOf(0, minOf(a.bottom, b.bottom) - maxOf(a.top, b.top))
}
