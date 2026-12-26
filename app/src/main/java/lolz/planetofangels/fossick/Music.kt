package lolz.planetofangels.fossick

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread
import kotlin.math.abs

// Finds out which song is playing. Only the fingerprint is sent, never the recording.
open class Music(
    private val context: Context, private val tor: Boolean, private val phone: MediaProjection?,
    private val note: (String) -> Unit, private val done: (Result) -> Unit,
) {
    class Result(val title: String?, val artist: String, val album: String, val problem: String?)

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopped = false
    // the Tor connection that Shazam lets through
    private val open = AtomicReference<String?>(null)
    private val tries = AtomicInteger()
    // tries in a row that got no answer at all
    private val lost = AtomicInteger()
    @Volatile private var showTries = false
    @Volatile private var port = 0
    @Volatile private var over = false

    // the recording grows while Shazam is already being asked
    private val sound = ShortArray(Song.RATE * STEPS.last())
    @Volatile private var heard = 0
    @Volatile private var trouble: Problem? = null

    fun start() = thread {
        val searching = if (tor) thread { search() } else null
        thread {
            try { record() } catch (e: Exception) { trouble = e as? Problem ?: Problem("Recording didn't work") }
        }
        val result = try {
            find(searching)
        } catch (e: Problem) {
            Result(null, "", "", e.message)
        } catch (e: Exception) {
            Result(null, "", "", "Couldn't reach Shazam. Check your internet.")
        }
        over = true
        main.post { if (!stopped) done(result) }
    }

    // Asks after a few seconds already, and again with more of the song as long as Shazam doesn't know it.
    private fun find(searching: Thread?): Result {
        var last = Result(null, "", "", null)
        for ((i, seconds) in STEPS.withIndex()) {
            while (heard < seconds * Song.RATE) {
                if (stopped) return last
                trouble?.let { throw it }
                Thread.sleep(40)
            }
            if (i == 0 && tor) {
                if (open.get() == null) { say("Connecting to Tor…"); showTries = true }
                searching?.join()
                showTries = false
                if (stopped) return last
                if (port <= 0) throw Problem("Tor couldn't connect. Nothing was sent.")
                say("Listening…")
            }
            // finding an exit can take so long that there is already more to send
            if (i + 1 < STEPS.size && heard >= STEPS[i + 1] * Song.RATE) continue
            last = lookUp(sound.copyOf(seconds * Song.RATE))
            if (last.title != null) return last
        }
        return last
    }

    private fun lookUp(part: ShortArray): Result {
        val print = Song.fingerprint(part)
        while (true) {
            if (stopped) return Result(null, "", "", null)
            if (tor && open.get() == null) throw Problem("Tor lost its connection. Check your internet and try again.")
            try {
                return ask(print, part.size)
            } catch (e: Exception) {
                // an exit can pass the check and still be blocked, or drop out: on to the next one
                if (!tor || stopped || e is Problem && e !is Blocked) throw e
                open.set(null)
                showTries = true
                search()
                showTries = false
            }
        }
    }

    fun stop() { stopped = true }

    private open class Problem(text: String) : Exception(text)
    private class Blocked(text: String) : Problem(text)
    private fun say(text: String) = main.post { if (!stopped) note(text) }

    interface Source {
        fun read(into: ShortArray, at: Int, count: Int): Int
        fun close()
    }

    protected open fun source(): Source {
        val r = if (phone != null) inside(phone) else microphone()
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); throw Problem(if (phone != null) "Android didn't allow recording the sound" else "The microphone isn't available") }
        r.startRecording()
        return object : Source {
            override fun read(into: ShortArray, at: Int, count: Int) = r.read(into, at, count)
            override fun close() { runCatching { r.stop() }; r.release() }
        }
    }

    // the permission is asked for before this starts
    @SuppressLint("MissingPermission")
    private fun microphone(): AudioRecord {
        val raw = context.getSystemService(AudioManager::class.java).getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        // the other sources filter out music as if it were noise
        return AudioRecord(if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            Song.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer())
    }

    @SuppressLint("MissingPermission")
    private fun inside(phone: MediaProjection) = AudioRecord.Builder()
        .setAudioFormat(AudioFormat.Builder().setSampleRate(Song.RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(buffer())
        .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(phone)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build())
        .build()

    private fun buffer() = maxOf(AudioRecord.getMinBufferSize(Song.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), Song.RATE)

    // Silence at the start doesn't count, so there is time to press play.
    private fun record() {
        val from = source()
        try {
            val quiet = if (phone != null) 20 else 60
            var waited = 0
            var at = 0
            say(if (phone != null) "Waiting for sound…" else "Listening…")
            while (at < sound.size && !stopped && !over) {
                val n = from.read(sound, at, minOf(1600, sound.size - at))
                if (n <= 0) throw Problem(if (phone != null) "The recording was stopped" else "The microphone stopped working")
                if (at == 0) {
                    if ((0 until n).none { abs(sound[it].toInt()) >= quiet }) {
                        waited += n
                        if (waited >= Song.RATE * (if (phone != null) 45 else 12)) throw Problem(
                            if (phone != null) "No sound came through. This app may block it, so try the microphone." else "Didn't hear anything. Is the music playing out loud?")
                        continue
                    }
                    if (phone != null) say("Listening…")
                }
                at += n
                heard = at
            }
        } finally {
            from.close()
        }
    }

    // Shazam blocks about three of four Tor exits, always with a 403. An empty request is enough to
    // tell, so several are tried at once, already while listening, until one works or it's stopped.
    private fun search() {
        if (port <= 0) port = Tor.port(context)
        if (port <= 0 || stopped) return
        lost.set(0)
        List(4) {
            thread {
                while (!stopped && !over && open.get() == null && lost.get() < LOST) {
                    val n = tries.incrementAndGet()
                    if (showTries) say("Looking for a Tor server that works… $n")
                    val name = UUID.randomUUID().toString()
                    val code = runCatching { request("HEAD", "/", null, name).first }.getOrDefault(0)
                    if (code == 0) lost.incrementAndGet() else lost.set(0)
                    if (code != 0 && code != 403 && code != 429) open.compareAndSet(null, name)
                }
            }
        }.forEach { it.join() }
    }

    private fun ask(print: String, samples: Int): Result {
        val now = System.currentTimeMillis()
        val zone = if (tor) "UTC" else Prefs(context).webZone.ifEmpty { TimeZone.getDefault().id }
        val body = JSONObject()
            // the same made-up place for everyone, as in SongRec
            .put("geolocation", JSONObject().put("altitude", 300).put("latitude", 45).put("longitude", 2))
            .put("signature", JSONObject().put("samplems", samples * 1000L / Song.RATE).put("timestamp", now).put("uri", print))
            .put("timestamp", now).put("timezone", zone)
        val path = "/discovery/v5/en/US/android/-/tag/${UUID.randomUUID().toString().uppercase()}/${UUID.randomUUID()}" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"
        val (code, text) = request("POST", path, body.toString(), open.get())
        if (code == 429) throw Blocked("Shazam gets too many requests from this connection. Try again in a minute.")
        if (code == 403) throw Blocked("Shazam blocks this connection. Try another VPN server.")
        if (code != 200) throw Problem("Shazam answered with an error ($code)")
        return parse(text)
    }

    // HTTP by hand: Android's own client adds the phone's name and can't use a fresh Tor connection per try.
    private fun request(method: String, path: String, body: String?, name: String?): Pair<Int, String> {
        val plain = Socket()
        try {
            plain.soTimeout = 15_000
            if (tor) {
                plain.connect(InetSocketAddress("127.0.0.1", port), 5_000)
                socks(plain, name ?: throw IOException("no exit"))
            } else plain.connect(InetSocketAddress(HOST, 443), 10_000)
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, HOST, 443, true) as SSLSocket
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            val data = body?.toByteArray()
            val head = "$method $path HTTP/1.1\r\nHost: $HOST\r\nUser-Agent: Dalvik/2.1.0 (Linux; U; Android 10; K)\r\nContent-Language: en_US\r\nConnection: close\r\n" +
                (if (data != null) "Content-Type: application/json\r\nContent-Length: ${data.size}\r\n" else "") + "\r\n"
            s.outputStream.run { write(head.toByteArray()); data?.let(::write); flush() }
            return read(DataInputStream(s.inputStream.buffered()), method == "HEAD")
        } finally {
            runCatching { plain.close() }
        }
    }

    // A different name gives a different Tor circuit. The address is looked up at the exit, not here.
    private fun socks(s: Socket, name: String) {
        val input = DataInputStream(s.inputStream)
        val out = s.outputStream
        out.write(byteArrayOf(5, 1, 2)); out.flush()
        if (input.readByte().toInt() != 5 || input.readByte().toInt() != 2) throw IOException("proxy")
        out.write(byteArrayOf(1, name.length.toByte()) + name.toByteArray() + byteArrayOf(1, 'x'.code.toByte())); out.flush()
        input.readByte()
        if (input.readByte().toInt() != 0) throw IOException("proxy")
        out.write(byteArrayOf(5, 1, 0, 3, HOST.length.toByte()) + HOST.toByteArray() + byteArrayOf((443 shr 8).toByte(), 443.toByte())); out.flush()
        input.readByte()
        if (input.readByte().toInt() != 0) throw IOException("proxy")
        input.readByte()
        input.skipBytes(when (input.readByte().toInt()) { 1 -> 4; 4 -> 16; else -> input.readUnsignedByte() } + 2)
    }

    private fun read(input: DataInputStream, headOnly: Boolean): Pair<Int, String> {
        fun line(): String {
            val b = StringBuilder()
            while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }
            return b.toString()
        }
        val code = line().split(" ").getOrNull(1)?.toIntOrNull() ?: throw IOException("no answer")
        val heads = HashMap<String, String>()
        while (true) { val l = line(); if (l.isEmpty()) break; heads[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
        if (headOnly) return code to ""
        val out = ByteArrayOutputStream()
        val length = heads["content-length"]?.toIntOrNull()
        if (heads["transfer-encoding"].equals("chunked", true)) while (true) {
            val size = line().substringBefore(';').trim().toInt(16)
            if (size == 0) break
            out.write(ByteArray(size).also(input::readFully))
            line()
        } else if (length != null) out.write(ByteArray(length).also(input::readFully)) else input.copyTo(out)
        return code to out.toString("UTF-8")
    }

    companion object {
        private const val HOST = "amp.shazam.com"
        // seconds of the song before each question; the official app stops at 12 as well
        private val STEPS = intArrayOf(3, 6, 12)
        private const val LOST = 40

        fun parse(text: String): Result {
            val track = JSONObject(text).optJSONObject("track") ?: return Result(null, "", "", "Shazam doesn't know this song. Try a louder or clearer part.")
            fun JSONArray?.each() = List(this?.length() ?: 0) { this!!.optJSONObject(it) }.filterNotNull()
            val album = track.optJSONArray("sections").each().flatMap { it.optJSONArray("metadata").each() }.firstOrNull { it.optString("title") == "Album" }?.optString("text")
            return Result(track.optString("title"), track.optString("subtitle"), album.orEmpty(), null)
        }
    }
}
