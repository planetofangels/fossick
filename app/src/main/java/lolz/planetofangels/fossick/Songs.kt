package lolz.planetofangels.fossick

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// The songs that were found, newest first. Only kept on this phone.
object Songs {
    class Entry(val title: String, val artist: String, val time: Long) {
        val text get() = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" - ")
    }

    private const val MOST = 200
    private fun file(context: Context) = File(context.filesDir, "songs.json")

    @Synchronized
    fun all(context: Context): List<Entry> = runCatching {
        val a = JSONArray(file(context).readText())
        List(a.length()) { a.getJSONObject(it).run { Entry(getString("title"), getString("artist"), getLong("time")) } }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, title: String, artist: String) {
        // the same song again just moves to the top
        val rest = all(context).filterNot { it.title == title && it.artist == artist }
        write(context, (listOf(Entry(title, artist, System.currentTimeMillis())) + rest).take(MOST))
    }

    @Synchronized
    fun remove(context: Context, e: Entry) = write(context, all(context).filterNot { it.title == e.title && it.artist == e.artist })

    @Synchronized
    fun clear(context: Context) { file(context).delete() }

    private fun write(context: Context, songs: List<Entry>) {
        val a = JSONArray()
        for (s in songs) a.put(JSONObject().put("title", s.title).put("artist", s.artist).put("time", s.time))
        file(context).writeText(a.toString())
    }

    // the chosen search engine, without Tor, in the phone's own browser
    fun search(context: Context, text: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(Prefs(context).searchPage(text, false))).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun ago(time: Long): String {
        val minutes = (System.currentTimeMillis() - time) / 60_000
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            minutes < 48 * 60 -> "1 day ago"
            else -> "${minutes / 60 / 24} days ago"
        }
    }
}
