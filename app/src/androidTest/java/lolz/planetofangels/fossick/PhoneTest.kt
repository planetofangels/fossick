package lolz.planetofangels.fossick

import android.graphics.*
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun log(s: String) = Log.i("CircleTest", s)

    private fun screen(): Bitmap {
        val b = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(24, 26, 32))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f }
        c.drawText("Das ist eine Nachricht, die ich", 60f, 300f, p)
        c.drawText("nicht verstehe und übersetzen will.", 60f, 360f, p)
        c.drawText("Einstellungen", 60f, 700f, p)
        p.color = Color.rgb(230, 60, 60)
        c.drawCircle(540f, 1500f, 220f, p)
        p.color = Color.rgb(60, 160, 60)
        c.drawRect(520f, 1200f, 560f, 1300f, p)
        return b
    }

    @Test fun readsText() {
        val s = screen()
        ScreenText.read(context, screen())
        val t = System.currentTimeMillis()
        val blocks = ScreenText.read(context, s)
        log("text in ${System.currentTimeMillis() - t} ms: " + blocks.map { "${it.box} ${it.text}" })
        assertTrue(blocks.any { "Nachricht" in it.text && "verstehe" in it.text })
        assertTrue(blocks.any { it.text == "Einstellungen" })
    }

    @Test fun detectsLanguage() = assertEquals("de", Translate.detect("Das ist eine Nachricht, die ich nicht verstehe und übersetzen will."))

    private fun page(vararg lines: String): Bitmap {
        val b = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(24, 26, 32))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f }
        lines.forEachIndexed { i, t -> c.drawText(t, 60f, 300f + i * 170, p) }
        return b
    }

    private fun foreign(name: String, want: String, vararg lines: String) {
        val t = System.currentTimeMillis()
        val got = ScreenText.read(context, page(*lines)).joinToString(" | ") { it.text }
        log("$name in ${System.currentTimeMillis() - t} ms: $got")
        assertTrue(want in got.replace(" ", ""))
    }

    @Test fun readsOtherAlphabets() {
        foreign("russian", "погода", "Сегодня хорошая погода и мы идём гулять", "Настройки", "Сообщения и уведомления")
        foreign("japanese", "天気", "今日は天気がいいので散歩に行きます", "設定", "通知とメッセージ")
        foreign("chinese", "天气", "今天天气很好我们去散步", "设置", "通知和消息")
        foreign("korean", "날씨가", "오늘은 날씨가 좋아서 산책하러 갑니다", "설정", "알림과 메시지")
        // the text reader often misses long Arabic lines
        foreign("arabic", "الإعدادات", "الطقس جميل اليوم وسنذهب في نزهة", "الإعدادات", "الإشعارات والرسائل")
        foreign("italian", "tempo", "Oggi il tempo è bello e andiamo a passeggiare", "Impostazioni", "Notifiche e messaggi")
    }

    private fun song(tor: Boolean) {
        val file = java.io.File("/data/local/tmp/clip.wav")
        org.junit.Assume.assumeTrue(file.canRead())
        val wav = file.readBytes()
        val data = String(wav, Charsets.ISO_8859_1).indexOf("data") + 8
        val sound = ShortArray(Song.RATE * 12)
        java.nio.ByteBuffer.wrap(wav, data, wav.size - data).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().run { get(sound, 0, minOf(remaining(), sound.size)) }
        val done = CountDownLatch(1)
        val t = System.currentTimeMillis()
        var result: Music.Result? = null
        // plays the clip at normal speed after two silent seconds
        object : Music(context, tor, null, { log("song: $it") }, { result = it; done.countDown() }) {
            override fun source() = object : Source {
                var pos = -2 * Song.RATE
                override fun read(into: ShortArray, at: Int, count: Int): Int {
                    Thread.sleep(count / 16L)
                    for (i in 0 until count) into[at + i] = sound.getOrElse(pos + i) { 0 }
                    pos += count
                    return count
                }
                override fun close() {}
            }
        }.start()
        assertTrue(done.await(170, TimeUnit.SECONDS))
        log("song, tor $tor, in ${System.currentTimeMillis() - t} ms: ${result?.title} / ${result?.artist} / ${result?.album} / ${result?.problem}")
        assertEquals("Monkeys Spinning Monkeys", result?.title)
    }

    @Test fun searchPagesOpen() = searchPages(false)
    @Test fun onionPagesOpen() = searchPages(true)

    private fun searchPages(onion: Boolean) {
        val main = InstrumentationRegistry.getInstrumentation()
        val prefs = Prefs(context)
        val before = prefs.engine
        val pages = try { listOf("ddg", "startpage").map { prefs.engine = it; prefs.searchPage("blue bird", onion) } } finally { prefs.engine = before }
        assertTrue(wait<Boolean>(80) { Tor.route(context, onion, it) })
        for (page in pages) {
            lateinit var web: android.webkit.WebView
            val t = System.currentTimeMillis()
            wait<Unit>(10) { done -> Web.forget { done(Unit) } }
            main.runOnMainSync {
                web = android.webkit.WebView(context)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                val version = Regex("Chrome/(\\d+)").find(web.settings.userAgentString)!!.groupValues[1]
                web.settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Mobile Safari/537.36"
                for (f in listOf("disguise.js", "no-webrtc.js")) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, context.assets.open(f).bufferedReader().readText(), setOf("*"))
                web.webViewClient = android.webkit.WebViewClient()
                web.layout(0, 0, 1080, 1800)
                web.loadUrl(page)
            }
            var text = ""
            while (System.currentTimeMillis() - t < 40_000 && !Regex("wikipedia", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                Thread.sleep(500)
                text = wait(10) { web.evaluateJavascript("document.title + ' | ' + (document.body ? document.body.innerText : '')", it) }
            }
            log("search ${System.currentTimeMillis() - t} ms: ${text.take(400)}")
            main.runOnMainSync { web.destroy() }
            assertTrue(page, "ikipedia" in text)
        }
    }

    @Test fun drawsIcons() {
        val b = Bitmap.createBitmap(600, 200, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.WHITE) }
        listOf(R.drawable.ic_duckduckgo, R.drawable.ic_startpage, R.drawable.ic_tor).forEachIndexed { i, id ->
            context.getDrawable(id)!!.run { setBounds(i * 200 + 10, 10, i * 200 + 190, 190); draw(c) }
        }
        java.io.File(context.getExternalFilesDir(null), "icons.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Which part makes Google ask for a captcha? Run by hand only.
    @Test fun googleCaptcha() {
        val main = InstrumentationRegistry.getInstrumentation()
        val rounds = InstrumentationRegistry.getArguments().getString("rounds")?.toInt() ?: 0
        org.junit.Assume.assumeTrue(rounds > 0)
        fun asset(n: String) = context.assets.open(n).bufferedReader().readText()
        val picture = java.io.ByteArrayOutputStream().also { screen().compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val page = asset("lens.html").replace("__IMAGE__", android.util.Base64.encodeToString(picture, android.util.Base64.NO_WRAP))
        val ways = listOf("app", "no script", "raw webview", "visited google first", "text search")
        val seen = HashMap<String, MutableList<String>>()
        wait<Boolean>(20) { Tor.route(context, false, it) }
        InstrumentationRegistry.getArguments().getString("proxy")?.let { proxy ->
            val config = androidx.webkit.ProxyConfig.Builder().addProxyRule(proxy).build()
            wait<Unit>(10) { done -> androidx.webkit.ProxyController.getInstance().setProxyOverride(config, { it.run() }) { done(Unit) } }
        }
        Prefs(context).applyRegion(false)
        for (round in 0 until rounds) for (way in ways.drop(round * 2 % ways.size) + ways.take(round * 2 % ways.size)) {
            wait<Unit>(10) { done -> Web.forget { done(Unit) } }
            lateinit var web: android.webkit.WebView
            main.runOnMainSync {
                web = android.webkit.WebView(context)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                if (way != "raw webview") {
                    val version = Regex("Chrome/(\\d+)").find(web.settings.userAgentString)!!.groupValues[1]
                    web.settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Mobile Safari/537.36"
                    fun brand(n: String, v: String) = androidx.webkit.UserAgentMetadata.BrandVersion.Builder().setBrand(n).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
                    androidx.webkit.WebSettingsCompat.setUserAgentMetadata(web.settings, androidx.webkit.UserAgentMetadata.Builder()
                        .setBrandVersionList(listOf(brand("Chromium", version), brand("Google Chrome", version), brand("Not_A Brand", "24")))
                        .setFullVersion("$version.0.0.0").setPlatform("Android").setPlatformVersion("10.0.0").setModel("").setMobile(true).build())
                    androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
                    if (way != "no script") for (f in listOf("disguise.js", "no-webrtc.js")) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web, asset(f), setOf("*"))
                }
                web.webViewClient = android.webkit.WebViewClient()
                web.layout(0, 0, 1080, 1800)
                when (way) {
                    "text search" -> web.loadUrl("https://www.google.com/search?q=blue+bird")
                    "visited google first" -> web.loadUrl("https://www.google.com/")
                    else -> web.loadDataWithBaseURL("https://lens.google.com/", page, "text/html", "utf-8", null)
                }
            }
            if (way == "visited google first") {
                Thread.sleep(3000)
                main.runOnMainSync { web.loadDataWithBaseURL("https://lens.google.com/", page, "text/html", "utf-8", null) }
            }
            var got = "nothing"
            for (i in 0 until 16) {
                Thread.sleep(500)
                val now: String = wait(10) { d -> web.evaluateJavascript("location.host + location.pathname + ' ' + (document.body ? document.body.innerText.length : 0)") { d(it) } }
                if ("/sorry" in now) { got = "CAPTCHA"; break }
                if (Regex("google\\.[a-z.]+/search [1-9]\\d\\d").containsMatchIn(now)) { got = "ok"; break }
                got = now
            }
            log("google $way: $got")
            seen.getOrPut(way) { ArrayList() } += got
            main.runOnMainSync { web.destroy() }
        }
        for (w in ways) log("$w: ${seen[w]}")
    }

    @Test fun resetKeepsLanguages() {
        // with settings and files of its own, away from the real ones
        val dir = java.io.File(context.cacheDir, "resettest").apply { mkdirs() }
        val c = object : android.content.ContextWrapper(context) {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test_$name", mode)
        }
        try {
            val language = java.io.File(dir, "languages/deen/model.bin").apply { parentFile!!.mkdirs(); writeText("x") }
            c.getSharedPreferences("models", 0).edit().putString("list", "[]").commit()
            Songs.add(c, "One", "A")
            Prefs(c).apply { prompt = "other"; engine = "startpage"; torRest = true; setup = 4 }
            Prefs(c).reset(c)
            assertTrue(Songs.all(c).isEmpty())
            assertEquals(listOf("ddg", false, 0), Prefs(c).run { listOf(engine, torRest, setup) })
            assertTrue(language.exists())
            assertEquals("[]", c.getSharedPreferences("models", 0).getString("list", null))
        } finally {
            dir.deleteRecursively()
            for (n in listOf("test_app", "test_models")) context.deleteSharedPreferences(n)
        }
    }

    // Puts a song into the list and shows its notification for -e seconds, to try both by hand.
    @Test fun showsSong() {
        val seconds = InstrumentationRegistry.getArguments().getString("seconds")
        org.junit.Assume.assumeTrue(seconds != null)
        Songs.add(context, "Clair de lune", "Debussy")
        val notes = context.getSystemService(android.app.NotificationManager::class.java)
        notes.createNotificationChannel(android.app.NotificationChannel("song", "Song found", android.app.NotificationManager.IMPORTANCE_HIGH))
        val open = android.app.PendingIntent.getActivity(context, 0, CircleActivity.searching(context, "Clair de lune - Debussy").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        notes.notify(77, android.app.Notification.Builder(context, "song").setSmallIcon(R.drawable.ic_music_note).setAutoCancel(true)
            .setContentTitle("Clair de lune").setContentText("Debussy").setContentIntent(open).build())
        Thread.sleep(seconds!!.toLong() * 1000)
        Songs.all(context).find { it.text == "Clair de lune - Debussy" }?.let { Songs.remove(context, it) }
    }

    @Test fun keepsSongs() {
        // in a folder of its own, away from the real list
        val dir = java.io.File(context.cacheDir, "songtest").apply { mkdirs() }
        val c = object : android.content.ContextWrapper(context) { override fun getFilesDir() = dir }
        try {
            Songs.add(c, "One", "A"); Songs.add(c, "Two \"x\"", ""); Songs.add(c, "One", "A")
            assertEquals(listOf("One - A", "Two \"x\""), Songs.all(c).map { it.text })
            Songs.remove(c, Songs.all(c)[0])
            assertEquals(1, Songs.all(c).size)
            repeat(210) { Songs.add(c, "n$it", "") }
            assertEquals(200, Songs.all(c).size)
            Songs.clear(c)
            assertTrue(Songs.all(c).isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun findsSong() = song(false)
    @Test fun findsSongOverTor() = song(true)

    @Test fun picksWords() {
        val blocks = ScreenText.read(context, screen())
        val words = blocks.flatMap { it.words }
        log("words: " + words.map { "${it.text} ${it.box}" })
        val one = words.first { "Nachricht" in it.text }
        val loop = Pick.inside(blocks, Rect(one.box).apply { inset(-25, -25) })
        log("one word: '${loop.text}' ${loop.match}")
        assertTrue(loop.mostlyText && loop.text.trim(',') == "Nachricht")
        val both = Pick.inside(blocks, Rect(40, 240, 1000, 400))
        log("sentence: '${both.text}' ${both.match}")
        assertTrue(both.mostlyText && both.text == blocks.first { "Nachricht" in it.text }.text)
        val empty = Pick.inside(blocks, Rect(100, 900, 900, 1100))
        assertTrue(empty.text.isEmpty() && empty.box == null && !empty.mostlyText)
    }

    @Test fun drawsCircling() {
        val s = screen()
        val main = InstrumentationRegistry.getInstrumentation()
        val got = ArrayList<String>()
        lateinit var v: CircleView
        fun touch(action: Int, x: Float, y: Float) = main.runOnMainSync {
            val now = android.os.SystemClock.uptimeMillis()
            val e = android.view.MotionEvent.obtain(now, now, action, x, y, 0)
            v.dispatchTouchEvent(e); e.recycle()
        }
        fun save(name: String) = main.runOnMainSync {
            val b = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            java.io.File(context.getExternalFilesDir(null), "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        main.runOnMainSync {
            v = CircleView(context, s, object : CircleView.Events {
                override fun onTap(x: Int, y: Int) { got += "tap" }
                override fun onHold(x: Int, y: Int) { got += "hold" }
                override fun onStroke() { got += "stroke" }
                override fun onAdjust() { got += "adjust" }
                override fun onNothing() { got += "nothing" }
                override fun onCircled(area: Rect, exact: Boolean) { got += "circled $area $exact" }
            })
            v.measure(1080 or (1 shl 30), 2400 or (1 shl 30)); v.layout(0, 0, 1080, 2400)
        }
        fun at(i: Int) = Math.toRadians(i * 10.0 - 90).let { 540f + 300f * Math.cos(it).toFloat() to 1490f + 310f * Math.sin(it).toFloat() }
        at(0).let { touch(0, it.first, it.second) }
        for (i in 1..28) at(i).let { touch(2, it.first, it.second); Thread.sleep(20) }
        save("a")
        for (i in 29..36) at(i).let { touch(2, it.first, it.second) }
        at(36).let { touch(1, it.first, it.second) }
        main.runOnMainSync { v.select(Rect(320, 1200, 758, 1717)) }
        Thread.sleep(70); save("b")
        Thread.sleep(600); save("c")
        // pull the lower right corner
        touch(0, 775f, 1735f); touch(2, 850f, 1800f); touch(2, 900f, 1900f); touch(1, 900f, 1900f)
        save("d")
        main.runOnMainSync { v.select(Rect(301, 267, 494, 306)) }
        Thread.sleep(600); save("e")
        touch(0, 540f, 2000f); touch(1, 540f, 2000f)
        log("events: $got")
        assertEquals(listOf("stroke", "circled", "adjust", "circled", "tap"), got.map { it.substringBefore(' ') })
        assertTrue(got[1].endsWith("false") && got[3].endsWith("true"))
        // one side only: the others stay exactly where they were
        got.clear()
        main.runOnMainSync { v.select(Rect(0, 0, s.width, s.height)); v.select(Rect(s.width / 4, s.height / 4, s.width / 2, s.height / 2)) }
        touch(0, 545f, 900f); touch(2, 600f, 900f); touch(2, 700f, 930f); touch(1, 700f, 930f)
        log("side: $got")
        assertTrue(got.last().startsWith("circled Rect(${s.width / 4}, ${s.height / 4} - ") && got.last().endsWith("true"))
        // resting before circling still circles, and resting alone is a hold
        got.clear()
        main.runOnMainSync { v.select(null) }
        touch(0, 300f, 300f); Thread.sleep(700); touch(2, 400f, 300f); touch(2, 500f, 600f); touch(1, 500f, 600f)
        touch(0, 300f, 1800f); Thread.sleep(700); touch(1, 300f, 1800f)
        log("rest: $got")
        assertEquals(listOf("stroke", "circled", "hold"), got.map { it.substringBefore(' ') })
    }

    // Opens Fossick on a picture of a page (-e file) and leaves it open for -e seconds.
    @Test fun opensPage() {
        val args = InstrumentationRegistry.getArguments()
        val file = args.getString("file")
        org.junit.Assume.assumeTrue(file != null)
        val b = android.graphics.BitmapFactory.decodeFile(file)!!
        val t = System.nanoTime()
        val f = PictureFinder(b, context.resources.displayMetrics.density).also { it.ready }
        val t2 = System.nanoTime()
        val r = f.at(b.width / 2, b.height / 3)
        log("prepared in ${(t2 - t) / 1000000} ms, found $r in ${(System.nanoTime() - t2) / 1000000} ms")
        Shot.bitmap = b
        context.startActivity(android.content.Intent(context, CircleActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(args.getString("seconds", "30").toLong() * 1000)
    }

    private fun <T> wait(seconds: Long, start: ((T) -> Unit) -> Unit): T {
        val done = CountDownLatch(1)
        var out: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { start { out = it; done.countDown() } }
        assertTrue(done.await(seconds, TimeUnit.SECONDS))
        @Suppress("UNCHECKED_CAST") return out as T
    }

    private fun run(texts: List<String>, from: String?, to: String): List<String?> {
        val t = System.currentTimeMillis()
        val r = wait<Translate.Result>(40) { Translate.run(texts, from, to, done = it) }
        val memory = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        log("${texts.size} texts $from>$to in ${System.currentTimeMillis() - t} ms, ${memory.totalPss / 1024} MB: ${r.texts.take(4)} missing ${r.missing} ${r.problem}")
        assertNull(r.problem); assertNull(r.missing)
        return r.texts
    }

    // The same early start as in CircleActivity, with all traffic going through a proxy that counts it.
    @Test fun browserStartsSilently() {
        val proxy = InstrumentationRegistry.getArguments().getString("proxy")
        org.junit.Assume.assumeTrue(proxy != null)
        val main = InstrumentationRegistry.getInstrumentation()
        val config = androidx.webkit.ProxyConfig.Builder().addProxyRule(proxy!!).build()
        wait<Unit>(10) { done -> androidx.webkit.ProxyController.getInstance().setProxyOverride(config, { it.run() }) { done(Unit) } }
        main.runOnMainSync {
            val start = androidx.webkit.WebViewStartUpConfig.Builder { Thread(it).start() }.build()
            androidx.webkit.WebViewCompat.startUpWebView(context, start, androidx.webkit.WebViewCompat.WebViewStartUpCallback { log("browser started") })
        }
        Thread.sleep(25_000)
        log("control page now")
        main.runOnMainSync { android.webkit.WebView(context).loadUrl("https://example.com/") }
        Thread.sleep(5_000)
    }

    @Test fun downloadsAndTranslates() {
        if (Languages.available().isEmpty()) assertTrue(wait(20) { Languages.refresh(it) })
        log("languages: ${Languages.available().size}")
        for (code in listOf("de", "fr")) {
            val t = System.currentTimeMillis()
            if (!Languages.installed(code)) assertNull(wait<String?>(60) { Languages.download(code, it) })
            log("$code after ${System.currentTimeMillis() - t} ms, ${Languages.size(code) / 1000000} MB")
            assertTrue(Languages.has(code, "en") && Languages.has("en", code))
        }
        val text = "Das ist eine Nachricht, die ich nicht verstehe."
        val screen = List(30) { "$text Nummer $it, bitte antworte mir so bald wie möglich." }
        assertTrue(run(listOf(text), "de", "en")[0]!!.contains("message"))
        run(screen, "de", "en")
        run(screen, "de", "en")
        assertTrue(run(listOf(text), null, "fr")[0]!!.contains("message"))
        run(screen, "de", "fr")
        Translate.forget()
        Thread.sleep(1500)
        log("after freeing: ${Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024} MB")
        run(listOf(text), "de", "en")
        assertNull(run(listOf("This is already written in English, so nothing should happen."), null, "en")[0])
        assertEquals("fr", Translate.detect("Je ne comprends pas ce message, pouvez-vous m'aider ?"))
    }
}
