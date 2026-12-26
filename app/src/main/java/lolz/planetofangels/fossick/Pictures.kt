package lolz.planetofangels.fossick

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs

// Finds the edges of the picture at some point of a screenshot. Pages keep their pictures apart with
// lines of plain background, so it closes in on the point along those lines until none are left.
// Works on every second pixel. All coordinates are those of px.
class Pictures(private val px: IntArray, private val w: Int, private val h: Int, private val dp: Float) {
    class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        val size get() = width.toLong() * height
        fun same(b: Box) = left == b.left && top == b.top && right == b.right && bottom == b.bottom
        fun alike(b: Box): Float {
            val o = maxOf(0, minOf(right, b.right) - maxOf(left, b.left)).toLong() * maxOf(0, minOf(bottom, b.bottom) - maxOf(top, b.top))
            return o / (size + b.size - o).toFloat()
        }
    }

    // A plain part of a picture, like the sky, looks like background, so the places around it count too.
    fun at(x: Int, y: Int): Box? {
        find(x, y)?.let { return it }
        for (far in intArrayOf(24, 60, 110)) for ((dx, dy) in AROUND) {
            val b = find(x + (dx * far * dp).toInt(), y + (dy * far * dp).toInt()) ?: continue
            if (x in b.left until b.right && y in b.top until b.bottom) return b
        }
        return null
    }

    private fun find(x: Int, y: Int): Box? {
        if (x !in 0 until w || y !in 0 until h) return null
        var box = Box(0, 0, w, h)
        for (round in 0 until 8) {
            val back = background(box, round == 0) ?: break
            val next = close(box, x, y, back) ?: return null
            if (next.same(box)) break
            box = next
        }
        return box.takeIf(::isPicture)
    }

    // The picture that was circled, if the line went roughly around one.
    fun near(area: Box): Box? {
        val found = ArrayList<Box>()
        for (i in 1..3) for (k in 1..3) {
            val b = at(area.left + area.width * i / 4, area.top + area.height * k / 4) ?: continue
            if (found.none(b::same)) found += b
        }
        return found.maxByOrNull(area::alike)?.takeIf { area.alike(it) >= 0.5f }
    }

    private companion object {
        val AROUND = listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0)
    }

    // the stretch around the point without a line of background, both ways, until it stays the same
    private fun close(start: Box, x: Int, y: Int, back: Int): Box? {
        var b = start
        while (true) {
            if (plainRow(y, b.left, b.right, back) || plainColumn(x, b.top, b.bottom, back)) return null
            var top = y; while (top > b.top && !plainRow(top - 1, b.left, b.right, back)) top--
            var bottom = y + 1; while (bottom < b.bottom && !plainRow(bottom, b.left, b.right, back)) bottom++
            var left = x; while (left > b.left && !plainColumn(left - 1, top, bottom, back)) left--
            var right = x + 1; while (right < b.right && !plainColumn(right, top, bottom, back)) right++
            val next = Box(left, top, right, bottom)
            if (next.same(b)) return b
            b = next
        }
    }

    // The most common colour of the plain lines. Inside a part of the page it also has to go most of
    // the way around, otherwise it belongs to the picture itself.
    private fun background(b: Box, page: Boolean): Int? {
        val votes = HashMap<Int, Int>()
        for (y in b.top until b.bottom) { val c = px[y * w + b.left + b.width / 2]; if (plainRow(y, b.left, b.right, c)) votes.merge(c, b.width, Int::plus) }
        for (x in b.left until b.right) { val c = px[(b.top + b.height / 2) * w + x]; if (plainColumn(x, b.top, b.bottom, c)) votes.merge(c, b.height, Int::plus) }
        val best = votes.maxByOrNull { it.value }?.key ?: return null
        if (page) return best
        var hit = 0
        var all = 0
        for (x in b.left until b.right) for (y in intArrayOf(b.top, b.bottom - 1)) { all++; if (near(px[y * w + x], best)) hit++ }
        for (y in b.top until b.bottom) for (x in intArrayOf(b.left, b.right - 1)) { all++; if (near(px[y * w + x], best)) hit++ }
        return best.takeIf { hit >= all * 0.6f }
    }

    // a scroll bar or a stray pixel may be in the way
    private fun plainRow(y: Int, from: Int, to: Int, c: Int): Boolean {
        var off = (to - from) / 100
        val row = y * w
        for (x in from until to) if (!near(px[row + x], c) && --off < 0) return false
        return true
    }

    private fun plainColumn(x: Int, from: Int, to: Int, c: Int): Boolean {
        var off = (to - from) / 100
        for (y in from until to) if (!near(px[y * w + x], c) && --off < 0) return false
        return true
    }

    private fun near(a: Int, b: Int) = a == b ||
        abs((a shr 16 and 255) - (b shr 16 and 255)) <= 10 && abs((a shr 8 and 255) - (b shr 8 and 255)) <= 10 && abs((a and 255) - (b and 255)) <= 10

    // Text, buttons and icons are small or have only a few colours.
    private fun isPicture(b: Box): Boolean {
        if (minOf(b.width, b.height) < 48 * dp || b.size > w.toLong() * h * 85 / 100) return false
        if (minOf(b.width, b.height) >= 90 * dp) return true
        val seen = HashMap<Int, Int>()
        var all = 0
        for (y in b.top until b.bottom step 2) for (x in b.left until b.right step 2) { seen.merge(px[y * w + x] and 0xE0E0E0, 1, Int::plus); all++ }
        return seen.values.sortedDescending().take(2).sum() < all * 0.75f
    }
}

// The same for a real screenshot, in its own coordinates
class PictureFinder(private val shot: Bitmap, private val density: Float) {
    val ready by lazy {
        val w = shot.width / 2
        val h = shot.height / 2
        val row = IntArray(shot.width)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            shot.getPixels(row, 0, shot.width, 0, y * 2, shot.width, 1)
            for (x in 0 until w) px[y * w + x] = row[x * 2] and 0xFFFFFF
        }
        Pictures(px, w, h, density / 2)
    }

    companion object { val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor() }

    fun at(x: Int, y: Int) = ready.at(x / 2, y / 2)?.let(::whole)
    fun near(r: Rect) = ready.near(Pictures.Box(r.left / 2, r.top / 2, r.right / 2, r.bottom / 2))?.let(::whole)
    private fun whole(b: Pictures.Box) = Rect(b.left * 2, b.top * 2, b.right * 2, b.bottom * 2)
}
