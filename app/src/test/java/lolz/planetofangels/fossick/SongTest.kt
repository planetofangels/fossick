package lolz.planetofangels.fossick

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

// Compares with a fingerprint made by SongRec's own code. SONG_DIR holds clip.wav (16 kHz, one channel) and uri.txt.
class SongTest {
    private fun peaks(uri: String): Set<Triple<Int, Int, Int>> {
        val b = ByteBuffer.wrap(Base64.getDecoder().decode(uri.substringAfter("base64,"))).order(ByteOrder.LITTLE_ENDIAN)
        b.position(56)
        val out = HashSet<Triple<Int, Int, Int>>()
        while (b.remaining() >= 8) {
            val band = b.int - 0x60030040
            val size = b.int
            val end = b.position() + size
            var pass = 0
            while (b.position() < end) {
                val d = b.get().toInt() and 255
                if (d == 255) { pass = b.int; continue }
                pass += d
                b.short
                out += Triple(band, pass, (b.short.toInt() and 0xFFFF) / 64)
            }
            b.position(end + (4 - size % 4) % 4)
        }
        return out
    }

    @Test fun sameAsSongRec() {
        val dir = System.getenv("SONG_DIR")?.let(::File)
        assumeTrue(dir != null)
        val wav = File(dir, "clip.wav").readBytes()
        val at = String(wav, Charsets.ISO_8859_1).indexOf("data") + 8
        val sound = ShortArray((wav.size - at) / 2).also { ByteBuffer.wrap(wav, at, wav.size - at).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
        val t = System.nanoTime()
        val mine = Song.fingerprint(sound)
        println("made in ${(System.nanoTime() - t) / 1000000} ms")
        File(dir, "mine.txt").writeText(mine)
        val a = peaks(mine)
        val b = peaks(File(dir, "uri.txt").readText())
        println("peaks ${a.size} and ${b.size}, same ${(a intersect b).size}")
        assertTrue((a intersect b).size > 0.95 * maxOf(a.size, b.size))
    }
}
