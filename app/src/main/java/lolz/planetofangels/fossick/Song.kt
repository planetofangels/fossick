package lolz.planetofangels.fossick

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

// Turns sound into the fingerprint Shazam understands: the loudest tones and when they were heard.
// Rewritten from SongRec (algorithm.rs and signature_format.rs), GPL-3.0, github.com/marin-m/SongRec
object Song {
    const val RATE = 16000
    private const val N = 2048
    private const val BINS = 1025
    private class Peak(val pass: Int, val size: Int, val bin: Int)

    // 16 kHz, one channel
    fun fingerprint(sound: ShortArray): String {
        val window = FloatArray(N) { (0.5 * (1 - cos(2 * PI * (it + 1) / (N + 1)))).toFloat() }
        val ring = ShortArray(N)
        val plain = Array(256) { FloatArray(BINS) }
        val spread = Array(256) { FloatArray(BINS) }
        val bands = Array(4) { ArrayList<Peak>() }
        val re = FloatArray(N)
        val im = FloatArray(N)
        var at = 0
        for (pass in 0 until sound.size / 128) {
            System.arraycopy(sound, pass * 128, ring, at, 128)
            at = (at + 128) and (N - 1)
            for (i in 0 until N) { re[i] = ring[(i + at) and (N - 1)] * window[i]; im[i] = 0f }
            fft(re, im)
            val now = plain[pass and 255]
            for (i in 0 until BINS) now[i] = max((re[i] * re[i] + im[i] * im[i]) / (1 shl 17), 1e-10f)

            val wide = spread[pass and 255]
            now.copyInto(wide)
            for (i in 0..1022) wide[i] = max(wide[i], max(wide[i + 1], wide[i + 2]))
            for (back in intArrayOf(1, 3, 6)) {
                val old = spread[(pass - back) and 255]
                for (i in 0 until BINS) old[i] = max(old[i], wide[i])
            }
            if (pass + 1 >= 46) peaks(pass + 1, plain, spread, bands)
        }
        return encode(sound.size, bands)
    }

    private val NEAR = intArrayOf(-10, -7, -4, -3, 1, 2, 5, 8)
    private val LATER = intArrayOf(-53, -45, 165, 172, 179, 186, 193, 200, 214, 221, 228, 235, 242, 249)

    private fun peaks(done: Int, plain: Array<FloatArray>, spread: Array<FloatArray>, bands: Array<ArrayList<Peak>>) {
        val a = plain[(done - 46) and 255]
        val b = spread[(done - 49) and 255]
        for (i in 10..1014) {
            if (a[i] < 1f / 64 || a[i] < b[i - 1]) continue
            var most = 0f
            for (o in NEAR) most = max(most, b[i + o])
            if (a[i] <= most) continue
            for (o in LATER) most = max(most, spread[(done + o) and 255][i - 1])
            if (a[i] <= most) continue
            fun size(x: Float) = max(ln(x), 1f / 64) * 1477.3f + 6144f
            val here = size(a[i])
            val before = size(a[i - 1])
            val after = size(a[i + 1])
            val bin = (i * 64 + ((after - before) * 32 / (here * 2 - before - after)).toInt()) and 0xFFFF
            val band = when ((bin * (16000f / 2 / 1024 / 64)).toInt()) {
                in 250..519 -> 0
                in 520..1449 -> 1
                in 1450..3499 -> 2
                in 3500..5500 -> 3
                else -> continue
            }
            bands[band] += Peak(done - 46, here.toInt() and 0xFFFF, bin)
        }
    }

    private fun encode(samples: Int, bands: Array<ArrayList<Peak>>): String {
        val body = ByteArrayOutputStream()
        fun ByteArrayOutputStream.int(v: Int) { for (s in 0..24 step 8) write(v ushr s) }
        fun ByteArrayOutputStream.short(v: Int) { write(v); write(v ushr 8) }
        for ((i, peaks) in bands.withIndex()) {
            if (peaks.isEmpty()) continue
            val p = ByteArrayOutputStream()
            var last = 0
            for (k in peaks) {
                if (k.pass - last >= 255) { p.write(255); p.int(k.pass); last = k.pass }
                p.write(k.pass - last)
                p.short(k.size)
                p.short(k.bin)
                last = k.pass
            }
            body.int(0x60030040 + i)
            body.int(p.size())
            p.writeTo(body)
            repeat((4 - p.size() % 4) % 4) { body.write(0) }
        }
        val all = ByteBuffer.allocate(56 + body.size()).order(ByteOrder.LITTLE_ENDIAN)
        val rest = 8 + body.size()
        all.putInt(0xcafe2580.toInt()).putInt(0).putInt(rest).putInt(0x94119c00.toInt()).putInt(0).putInt(0).putInt(0)
        all.putInt(3 shl 27).putInt(0).putInt(0).putInt(samples + (RATE * 0.24f).toInt()).putInt((15 shl 19) + 0x40000)
        all.putInt(0x40000000).putInt(rest).put(body.toByteArray())
        all.putInt(4, CRC32().apply { update(all.array(), 8, all.capacity() - 8) }.value.toInt())
        return "data:audio/vnd.shazam.sig;base64," + Base64.getEncoder().encodeToString(all.array())
    }

    private val COS = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val SIN = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }

    private fun fft(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val r = re[i]; re[i] = re[j]; re[j] = r; val m = im[i]; im[i] = im[j]; im[j] = m }
        }
        var size = 2
        while (size <= N) {
            val half = size / 2
            val step = N / size
            for (start in 0 until N step size) for (k in 0 until half) {
                val c = COS[k * step]
                val s = SIN[k * step]
                val p = start + k
                val q = p + half
                val r = re[q] * c - im[q] * s
                val m = re[q] * s + im[q] * c
                re[q] = re[p] - r; im[q] = im[p] - m
                re[p] += r; im[p] += m
            }
            size *= 2
        }
    }
}
