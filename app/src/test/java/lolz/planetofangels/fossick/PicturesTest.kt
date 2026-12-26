package lolz.planetofangels.fossick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

class PicturesTest {
    @Test fun findsPictures() {
        val w = 540; val h = 1200
        val px = IntArray(w * h) { 0xFFFFFF }
        val r = Random(1)
        fun photo(l: Int, t: Int, rr: Int, b: Int) { for (y in t until b) for (x in l until rr) px[y * w + x] = r.nextInt(0x1000000) }
        photo(0, 100, 540, 400)
        photo(20, 420, 260, 600); photo(262, 420, 520, 560)
        for (x in 40 until 300 step 3) for (y in 700 until 715) px[y * w + x] = 0
        val p = Pictures(px, w, h, 1.3f)
        fun box(b: Pictures.Box?) = b?.run { listOf(left, top, right, bottom) }
        assertEquals(listOf(0, 100, 540, 400), box(p.at(200, 300)))
        assertEquals(listOf(20, 420, 260, 600), box(p.at(30, 590)))
        assertEquals(listOf(262, 420, 520, 560), box(p.at(400, 500)))
        assertNull(p.at(100, 705)); assertNull(p.at(300, 900))
        assertEquals(listOf(20, 420, 260, 600), box(p.near(Pictures.Box(10, 440, 240, 620))))
        // something small inside a photo stays what was drawn
        assertNull(p.near(Pictures.Box(200, 200, 280, 280)))
    }

    // PAGES holds name.raw (w, h, then every second pixel) and name.txt (where the pictures really are)
    @Test fun realPages() {
        val dir = System.getenv("PAGES")?.let(::File)
        assumeTrue(dir != null)
        for (f in dir!!.listFiles { x -> x.name.endsWith(".raw") }!!.sorted()) {
            val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val w = b.int; val h = b.int
            val p = Pictures(IntArray(w * h) { b.int and 0xFFFFFF }, w, h, 1.3125f)
            var good = 0; var ok = 0; var none = 0; val bad = ArrayList<String>()
            val t = System.nanoTime()
            val all = File(dir, f.name.replace(".raw", ".txt")).readLines().filter { it.isNotBlank() }.map { l -> l.split(" ").map(String::toInt) }
            for ((l, t0, r, bb) in all) {
                val real = Pictures.Box(l, t0, r, bb)
                val got = p.at((l + r) / 2, (t0 + bb) / 2)
                val s = got?.let(real::alike) ?: 0f
                if (got == null) { none++; bad += "$l,$t0,$r,$bb none" } else if (s > 0.9f) good++ else if (s > 0.6f) ok++ else bad += "$l,$t0,$r,$bb got ${got.left},${got.top},${got.right},${got.bottom}"
            }
            // places without a picture
            var free = 0; var wrong = 0; val where = ArrayList<String>()
            for (y in 20 until h step 40) for (x in 20 until w step 40) {
                if (all.any { (l, a, r, bb) -> x in l - 4..r + 4 && y in a - 4..bb + 4 }) continue
                free++
                p.at(x, y)?.let { wrong++; val s = "${it.left},${it.top},${it.right},${it.bottom}"; if (s !in where) where += s }
            }
            println("page free ${f.name}: $wrong of $free ${where.take(5)}")
            println("page ${f.name}: ${all.size} pictures, exact $good, close $ok, none $none, ${(System.nanoTime() - t) / 1000000 / maxOf(1, all.size)} ms each ${bad.take(4)}")
        }
    }
}
