package lolz.planetofangels.fossick

import android.Manifest
import androidx.webkit.WebViewStartUpConfig
import com.google.android.material.R as M
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs

class CircleActivity : Activity(), CircleView.Events {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var circle: CircleView
    private lateinit var top: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var search: EditText
    private lateinit var languages: TextView
    private lateinit var panel: Sheet
    private lateinit var handle: View
    private lateinit var thumb: ImageView
    private lateinit var tabRow: LinearLayout
    private lateinit var found: TextView
    private lateinit var textRow: View
    private lateinit var tabs: LinearLayout
    private lateinit var shot: Bitmap

    private lateinit var reading: ScreenText.Reading
    private lateinit var actions: View
    private lateinit var sources: View
    private var music: Music? = null
    private var web: WebView? = null
    private var area: Rect? = null
    private var blocks: List<Block>? = null
    private var turn = 0
    private var pick = 0
    private var tab = -1
    private lateinit var pictures: PictureFinder
    private var round = 0
    private var from: String? = null
    private var dark = true
    private var leaving = false
    private var onlySearch = false
    // how far the sheet is pulled up while a page is open
    private enum class Level { LOW, HALF, FULL }
    private var level = Level.HALF
    private var pulling = false
    private var pullFrom = 0f
    private var insetTop = 0
    private var insetBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shot.open = true
        Shot.used = true
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        prefs = Prefs(this)
        window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(false)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        show()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only used before Android 13")
    override fun onBackPressed() = back()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        closeWeb()
        Tor.stopLater()
        music?.stop()
        if (isFinishing) { ScreenText.end(); Shot.bitmap = null; Shot.jpeg = null; Shot.open = false }
        super.onDestroy()
    }

    // fades back to the app underneath
    private fun leave() {
        if (leaving) return
        leaving = true
        root.animate().alpha(0f).setDuration(200).withEndAction { finish() }.start()
    }

    private fun show() {
        // the notification of a song was tapped: only the sheet, on top of whatever is open
        val wanted = intent.getStringExtra(SEARCH)
        onlySearch = wanted != null
        shot = if (wanted != null) Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) else Shot.bitmap ?: return finish()
        dark = when (prefs.theme) {
            1 -> false
            2 -> true
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        ui = Ui(material())
        closeWeb()
        turn++
        pick++
        area = null
        blocks = null
        from = null
        root = FrameLayout(this).apply { setBackgroundColor(if (onlySearch) 0x99000000.toInt() else Color.BLACK) }
        circle = CircleView(this, shot, this)
        pictures = PictureFinder(shot, resources.displayMetrics.density)
        if (!onlySearch) pictures.also { p -> PictureFinder.worker.execute { runCatching { p.ready } } }
        root.addView(if (onlySearch) View(this).apply { setOnClickListener { leave() } } else circle, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        buildTop()
        buildBar()
        buildPanel()
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = bars.top
            insetBottom = maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
            top.setPadding(px(12), insetTop + px(6), px(12), 0)
            (bar.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBottom + px(16)
            bar.requestLayout()
            panel.setPadding(px(12), 0, px(12), insetBottom + px(6))
            fit()
            insets
        }
        setContentView(root)
        Glow.end()
        // the glow that was up during the hold can go once this one is on screen
        root.viewTreeObserver.registerFrameCommitCallback { runOnUiThread { Hold.shown?.invoke() } }
        for (v in listOf(top, bar)) { v.alpha = 0f; v.animate().alpha(1f).setDuration(250).start() }
        if (wanted != null) {
            blocks = emptyList()
            bar.visibility = View.GONE
            root.post { if (!isDestroyed) searchText(wanted) }
            return
        }
        val mine = turn
        reading = ScreenText.begin(this, shot)
        reading.whenRead(null) {
            if (mine != turn || isDestroyed) return@whenRead
            blocks = seen()
            circle.blocks = blocks.orEmpty()
            Translate.prepare(circle.blocks.joinToString("\n") { it.text }.take(4000), prefs.target)
        }
        // Gets the browser going without opening any page, once the opening animation is over
        root.postDelayed({ if (!isDestroyed) wakeBrowser() }, 500)
    }

    // the clock and icons at the top aren't worth translating
    private fun seen() = blocks ?: reading.blocks().filter { it.box.bottom > insetTop }

    private fun wakeBrowser() {
        Web.started = true
        runCatching { WebViewCompat.startUpWebView(applicationContext, WebViewStartUpConfig.Builder(Dispatch).build(), WebViewCompat.WebViewStartUpCallback { }) }
    }

    // Material colours for the chosen theme, from the wallpaper where Android offers that
    private fun material(): Context {
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val themed = ContextThemeWrapper(this, if (dark) M.style.Theme_Material3Expressive_Dark_NoActionBar else M.style.Theme_Material3Expressive_Light_NoActionBar)
        themed.applyOverrideConfiguration(Configuration().apply { uiMode = night })
        return DynamicColors.wrapContextIfAvailable(themed)
    }

    private fun LinearLayout.gap(view: View, width: Int = WRAP_CONTENT, weight: Float = 0f) =
        addView(view, LinearLayout.LayoutParams(width, WRAP_CONTENT, weight).apply { marginEnd = px(8) })

    private fun buildTop() {
        top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ui.iconButton(R.drawable.ic_close, "Close", tonal = true) { leave() })
        languages = ui.button("") { pickLanguages() }.apply { visibility = View.INVISIBLE }
        top.addView(FrameLayout(this).apply {
            addView(languages, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(ui.iconButton(R.drawable.ic_settings, "Settings", tonal = true) { startActivity(Intent(this, MainActivity::class.java).putExtra("page", 4)) })
        root.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
    }

    private fun buildBar() {
        search = EditText(this).apply {
            hint = "Search or circle"
            setHintTextColor(ui.soft)
            setTextColor(ui.ink)
            textSize = 16f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setOnEditorActionListener { _, _, _ -> searchText(text.toString()); true }
        }
        bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(ui.high); cornerRadius = px(32).toFloat() }
            setPadding(px(20), px(8), px(8), px(8))
            elevation = px(6).toFloat()
            val icons = listOfNotNull(if (prefs.startpage) R.drawable.ic_startpage else R.drawable.ic_duckduckgo, R.drawable.ic_tor.takeIf { prefs.torEngine || prefs.torRest })
            icons.forEachIndexed { i, id ->
                addView(ui.icon(id).apply { alpha = 0.6f }, LinearLayout.LayoutParams(px(22), px(22)).apply { marginEnd = px(if (i == icons.lastIndex) 12 else 6) })
            }
            addView(search, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ui.iconButton(R.drawable.ic_music_note, "Which song is this?", tonal = true) { askWhere() })
            addView(ui.iconButton(R.drawable.ic_translate, "Translate the screen", tonal = true) { toggleTranslation() })
        }
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { leftMargin = px(20); rightMargin = px(20) })
    }

    private fun buildPanel() {
        found = ui.text("").apply {
            maxLines = 6; setTextIsSelectable(true)
            setPadding(px(4), 0, px(4), px(8))
        }
        val buttons = LinearLayout(this).apply {
            gap(ui.button("Copy", R.drawable.ic_content_copy) { copy(found.text.toString()) })
            gap(ui.button("Search", R.drawable.ic_search) { searchText(found.text.toString()) })
            gap(ui.button("Translate", R.drawable.ic_translate) { translateFound() })
            gap(ui.button("Ask AI", R.drawable.ic_auto_awesome) { askAi(null, found.text.toString()) })
        }
        textRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, px(8))
            addView(found)
            actions = HorizontalScrollView(this@CircleActivity).apply { isHorizontalScrollBarEnabled = false; addView(buttons) }
            addView(actions)
            sources = LinearLayout(this@CircleActivity).apply {
                gap(ui.button("This phone", R.drawable.ic_smartphone) { listenInside() }, 0, 1f)
                gap(ui.button("Microphone", R.drawable.ic_mic) { listenHere() }, 0, 1f)
            }
            addView(sources)
        }
        tabs = LinearLayout(this)
        val names = TABS.filter { it != "Bing" || prefs.bing }.filter { it != "Yandex" || prefs.yandex }.filter { it != "Brave" || prefs.brave }
        val side = px(if (names.size > 3) 2 else 8)
        for (name in names) {
            val id = TABS.indexOf(name)
            tabs.addView(ui.button(name) { openTab(id) }.apply { tag = id; maxLines = 1; setPadding(side, 0, side, 0); if (names.size > 4) textSize = if (names.size > 5) 11f else 12f },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(if (names.size > 3) 4 else 8) })
        }
        thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, px(12).toFloat())
            }
        }
        tabRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(thumb, LinearLayout.LayoutParams(px(44), px(44)).apply { marginEnd = px(8) })
            addView(tabs, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        handle = FrameLayout(this).apply {
            contentDescription = "Pull up or down"
            addView(View(context).apply { background = GradientDrawable().apply { setColor(ui.soft); cornerRadius = px(2).toFloat() } },
                FrameLayout.LayoutParams(px(36), px(4), Gravity.CENTER))
            setOnClickListener { if (web != null) settle(if (level == Level.LOW) Level.HALF else Level.LOW) }
        }
        panel = Sheet(this, pull).apply {
            background = GradientDrawable().apply {
                setColor(ui.low)
                val r = px(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            grips = listOf(handle, tabRow)
            visibility = View.GONE
            addView(handle, LinearLayout.LayoutParams(MATCH_PARENT, px(24)))
            addView(textRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(tabRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (!pulling && (t != ot || b != ob)) reveal(true) }
        }
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
    }

    // Touches

    override fun onStroke() {
        // the picture has to stay where it is while the finger draws on it
        hidePanel(false)
    }

    override fun onHold(x: Int, y: Int) {
        pick++
        val wide = px(120)
        whenReady(Rect(0, y - wide, shot.width, y + wide)) {
            val b = blockAt(x, y)
            if (b == null) toast("No text here") else { hidePanel(); circle.select(b.box); copy(shown(b)) }
        }
    }

    override fun onNothing() = shift(0f, true)

    // the sheet makes room while the frame is pulled
    override fun onAdjust() {
        pick++
        panel.animate().translationY(panel.height.toFloat()).setDuration(160).withEndAction(null).start()
    }

    // A tap takes the picture under the finger, otherwise the whole screen, and a second one lets go
    // of it. Nothing opens by itself, because a tap can be an accident.
    override fun onTap(x: Int, y: Int) = look({ it.at(x, y) }) { picture ->
        val wanted = trimmed(picture ?: Rect(0, 0, shot.width, shot.height))
        val again = area == wanted
        if (again || music != null) hidePanel()
        if (!again) {
            use(wanted, NOTHING, false)
            if (picture != null) readLater(wanted, false)
        }
    }

    private fun look(where: (PictureFinder) -> Rect?, then: (Rect?) -> Unit) {
        val mine = ++pick
        val finder = pictures
        PictureFinder.worker.execute {
            val r = runCatching { where(finder) }.getOrNull()
            root.post { if (mine == pick && !isDestroyed) then(r) }
        }
    }

    // The frame is already there, the text in it follows once it has been read. Mostly text: wait for
    // a choice, so the picture isn't sent anywhere for nothing.
    private fun readLater(part: Rect, open: Boolean) = whenReady(part) {
        if (tab >= 0 || area != part) return@whenReady
        val words = wordsIn(part)
        // a pattern in a photo is sometimes read as a stray word
        val real = words.match >= 0.05f || Regex("\\p{L}{3,}|[\\p{IsHan}\\p{IsHangul}\\p{IsHiragana}\\p{IsKatakana}]{2,}").findAll(words.text).count() >= 2
        found.text = words.text
        textRow.visibility = if (real) View.VISIBLE else View.GONE
        if (open && !words.mostlyText) openTab(0) else panel.post { if (!isDestroyed) reveal(true) }
    }

    // without the bar that shows the clock
    private fun trimmed(r: Rect): Rect {
        if (!prefs.hideClock || !Shot.screen || root.height == 0) return r
        val clock = insetTop * shot.height / root.height
        return if (r.top < clock && r.bottom > clock + px(12)) Rect(r.left, clock, r.right, r.bottom) else r
    }

    // exact: the frame was resized by hand and stays as it is
    override fun onCircled(area: Rect, exact: Boolean) {
        if (!area.intersect(0, 0, shot.width, shot.height)) return circle.select(null)
        val part = trimmed(area)
        if (exact) {
            // the page that was open gets the new part
            val was = tab
            pick++
            use(part, NOTHING, false, part != area)
            if (was >= 0) openTab(was) else readLater(part, false)
            return
        }
        circle.select(part)
        look({ it.near(part) }) { picture ->
            if (picture != null) {
                circle.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                val p = trimmed(picture)
                use(p, NOTHING, false)
                readLater(p, true)
            } else whenReady(part) {
                val found = wordsIn(part)
                if (found.mostlyText) use(found.box ?: part, found, false) else use(part, found, true)
            }
        }
    }

    private fun wordsIn(area: Rect): Pick.Found {
        if (!circle.showTranslation) return Pick.inside(seen(), area)
        val inside = seen().filter { area.contains(it.box.centerX(), it.box.centerY()) }
        val box = inside.map { Rect(it.box) }.reduceOrNull { a, b -> a.apply { union(b) } }
        return Pick.Found(inside.joinToString("\n") { shown(it) }, box, inside.sumOf { it.box.width() * it.box.height() } / (area.width() * area.height()).toFloat())
    }

    private fun use(area: Rect, found: Pick.Found, open: Boolean, frame: Boolean = true) {
        this.area = Rect(area)
        if (frame) circle.select(area)
        showPanel(found.text, true)
        if (prefs.torGoogle || prefs.torRest) Tor.start(this)
        if (open) openTab(0)
    }

    private fun shown(b: Block) = if (circle.showTranslation) b.translated ?: b.text else b.text

    private fun blockAt(x: Int, y: Int): Block? {
        val near = px(8)
        return seen().filter { Rect(it.box).apply { inset(-near, -near) }.contains(x, y) }.minByOrNull { it.box.width() * it.box.height() }
    }

    // Waits for the text in one area. Dropped when something else is touched meanwhile.
    private fun whenReady(area: Rect, action: () -> Unit) {
        val mine = pick
        reading.whenRead(area) { if (mine == pick && !isDestroyed) action() }
    }

    private fun afterReading(action: () -> Unit) {
        if (blocks != null) return action()
        toast("Reading the screen…")
        val mine = turn
        reading.whenRead(null) { if (mine == turn && !isDestroyed) action() }
    }

    companion object {
        private val TABS = listOf("Duck.ai", "TinEye", "Google", "Bing", "Yandex", "Brave")
        private val NOTHING = Pick.Found("", null, 0f)
        fun searching(context: Context, text: String): Intent = Intent(context, CircleActivity::class.java).putExtra(SEARCH, text)
    }

    // Music

    private fun askWhere() {
        hidePanel()
        showPanel("Which song is this?", false)
        actions.visibility = View.GONE
        sources.visibility = View.VISIBLE
    }

    private fun missing(vararg names: String) = names.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

    private fun listenHere() {
        val missing = missing(Manifest.permission.RECORD_AUDIO)
        if (missing.isNotEmpty()) return requestPermissions(missing, MICROPHONE)
        hidePanel()
        if (prefs.torMusic) Tor.start(this)
        showPanel("Listening…", false)
        actions.visibility = View.GONE
        music = Music(applicationContext, prefs.torMusic, null, { found.text = it }) { r ->
            music = null
            found.text = r.problem ?: listOf(r.title.orEmpty(), r.artist, r.album).filter { it.isNotBlank() }.joinToString("\n")
            if (r.title != null) { Songs.add(this, r.title, r.artist); actions.visibility = View.VISIBLE }
        }.also { it.start() }
    }

    // Android treats the phone's own sound as a screen recording and asks every time
    private fun listenInside() {
        val missing = if (Build.VERSION.SDK_INT >= 33) missing(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else missing(Manifest.permission.RECORD_AUDIO)
        if (missing.isNotEmpty()) return requestPermissions(missing, PHONE)
        val manager = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent(), PHONE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        if (code != PHONE || result != RESULT_OK || data == null) return
        ListenService.start(this, data)
        leave()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (results.isEmpty()) return
        val refused = names.filterIndexed { i, _ -> results[i] != PackageManager.PERMISSION_GRANTED }
        if (refused.isEmpty()) { if (code == PHONE) listenInside() else listenHere() }
        else toast(if (Manifest.permission.RECORD_AUDIO in refused) "Android needs the microphone permission for this" else "The song comes as a notification, so please allow those")
    }

    // Panel

    private fun showPanel(text: String, picture: Boolean) {
        closeWeb()
        found.text = text
        actions.visibility = View.VISIBLE
        sources.visibility = View.GONE
        textRow.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        tabRow.visibility = if (picture) View.VISIBLE else View.GONE
        if (picture) area?.let { r -> thumb.setImageBitmap(runCatching { Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height()) }.getOrNull()) }
        level = Level.HALF
        mark(-1)
        bar.visibility = View.GONE
        if (panel.visibility == View.VISIBLE) { panel.animate().cancel(); panel.alpha = 1f; panel.animate().translationY(0f).setDuration(200).withEndAction(null).start(); reveal(true) } else {
            panel.visibility = View.VISIBLE
            panel.alpha = 0f
            panel.translationY = px(60).toFloat()
            panel.animate().alpha(1f).translationY(0f).setDuration(220).withEndAction(null).start()
        }
    }

    private fun hidePanel(back: Boolean = true) {
        pick++
        music?.stop()
        music = null
        closeWeb()
        area = null
        circle.select(null)
        panel.animate().cancel()
        panel.translationY = 0f
        panel.visibility = View.GONE
        bar.visibility = View.VISIBLE
        if (back) shift(0f, true)
    }

    // The page keeps one size while the sheet is pulled, and is resized once it rests.
    private val pull = object : Sheet.Pull {
        override fun begin() {
            pulling = true
            panel.animate().cancel()
            panel.alpha = 1f
            val w = web
            if (w != null) {
                val seen = w.layoutParams.height - panel.translationY
                w.visibility = View.VISIBLE
                size(w, room())
                panel.translationY = room() - seen
            }
            pullFrom = panel.translationY
        }

        override fun move(by: Float) {
            panel.translationY = (pullFrom + by).coerceIn(0f, if (web != null) room().toFloat() else panel.height.toFloat())
            reveal(false)
        }

        override fun end(by: Float, speed: Float) {
            pulling = false
            val fast = px(700)
            if (web == null) {
                if (panel.translationY > px(70) || speed > fast) hidePanel() else panel.animate().translationY(0f).setDuration(180).withEndAction(null).start()
                return
            }
            val seen = room() - panel.translationY
            settle(when {
                speed < -fast -> if (seen < tall(Level.HALF)) Level.HALF else Level.FULL
                speed > fast -> if (seen > tall(Level.HALF)) Level.HALF else Level.LOW
                else -> Level.entries.minByOrNull { abs(tall(it) - seen) }!!
            })
        }
    }

    // the most a page can take up below the handle and the tabs
    private fun room(): Int {
        val head = px(24) + (if (tabRow.visibility == View.VISIBLE) maxOf(px(48), tabRow.height) else 0) + px(8)
        return maxOf(px(120), root.height - insetTop - px(8) - head - panel.paddingBottom)
    }

    private fun tall(l: Level) = when (l) { Level.LOW -> 0; Level.HALF -> minOf((root.height * 0.55f).toInt(), room()); Level.FULL -> room() }

    private fun size(w: WebView, height: Int) { w.layoutParams = w.layoutParams.apply { this.height = height } }

    private fun settle(to: Level) {
        val w = web ?: return
        level = to
        w.visibility = View.VISIBLE
        val seen = w.layoutParams.height - panel.translationY
        val most = maxOf(tall(to), seen.toInt(), tall(Level.HALF))
        size(w, most)
        panel.translationY = most - seen
        panel.animate().translationY((most - tall(to)).toFloat()).setDuration(240).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
            .withEndAction { fit() }.start()
        reveal(true)
    }

    // the resting size for the current level
    private fun fit() {
        val w = web ?: return
        if (pulling) return
        panel.animate().cancel()
        panel.alpha = 1f
        // otherwise a strip of the page shows behind the navigation bar
        w.visibility = if (level == Level.LOW) View.INVISIBLE else View.VISIBLE
        val height = tall(if (level == Level.LOW) Level.HALF else level)
        if (w.layoutParams.height != height) size(w, height)
        panel.translationY = if (level == Level.LOW) height.toFloat() else 0f
    }

    // Moves the picture up when the sheet would cover what was selected.
    private fun reveal(smooth: Boolean) {
        val r = circle.frame
        if (r == null || panel.visibility != View.VISIBLE) return
        val w = web
        val seen = if (w == null) panel.height - (if (pulling) panel.translationY else 0f)
            else panel.height - w.height + (if (pulling) w.layoutParams.height - panel.translationY else tall(level).toFloat())
        val top = root.height - seen
        val most = maxOf(0f, r.top - insetTop - px(56))
        shift((r.bottom + px(28) - top).coerceIn(0f, minOf(most, maxOf(0f, seen))), smooth)
    }

    private fun shift(up: Float, smooth: Boolean) {
        circle.animate().cancel()
        if (smooth) circle.animate().translationY(-up).setDuration(260).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        else circle.translationY = -up
    }

    private fun mark(tab: Int) {
        this.tab = tab
        for (i in 0 until tabs.childCount) (tabs.getChildAt(i) as MaterialButton).run {
            val on = tag == tab
            backgroundTintList = ColorStateList.valueOf(if (on) ui.primary else ui.highest)
            setTextColor(if (on) ui.onPrimary else ui.ink)
        }
    }

    private fun openTab(tab: Int) {
        val image = jpeg() ?: return
        val base = Base64.encodeToString(image, Base64.NO_WRAP)
        when (tab) {
            0 -> askAi(image, null)
            // TinEye runs a bot check, so don't claim to be Chrome there
            1 -> openWeb(asChrome = false, start = { it.loadUrl("https://tineye.com/") }) { view, url ->
                if (Uri.parse(url).host.orEmpty().endsWith("tineye.com")) {
                    view.evaluateJavascript(asset("tineye-look.js"), null)
                    view.evaluateJavascript(asset("tineye.js").replace("__IMAGE__", base), null)
                }
            }
            2 -> openWeb(tor = prefs.torGoogle, start = { it.loadDataWithBaseURL("https://lens.google.com/", asset("lens.html").replace("__IMAGE__", base), "text/html", "utf-8", null) }) { view, url ->
                if (Uri.parse(url).host.orEmpty().startsWith("www.google.")) view.evaluateJavascript(asset("google.js").replace("__IMAGE__", base), null)
            }
            3 -> send("Bing", "https://www.bing.com/images/search?view=detailv2&iss=sbiupload&FORM=SBIHMP", "imageBin", false, base)
            4 -> send("Yandex", "https://yandex.com/images/search?rpt=imageview&prg=1", "upfile", true, base)
            5 -> openWeb(start = { it.loadUrl("https://search.brave.com/ask") }) { view, url ->
                if (Uri.parse(url).host == "search.brave.com") {
                    view.evaluateJavascript(asset("brave-look.js"), null)
                    view.evaluateJavascript(asset("brave.js").replace("__IMAGE__", base).replace("__PROMPT__", JSONObject.quote(prefs.prompt)), null)
                }
            }
        }
        mark(tab)
        textRow.visibility = View.GONE
    }

    private fun send(name: String, url: String, field: String, file: Boolean, image: String) {
        val page = asset("send.html").replace("__NAME__", name).replace("__URL__", url).replace("__FIELD__", field).replace("__FILE__", "$file").replace("__IMAGE__", image)
        openWeb(start = { it.loadDataWithBaseURL("https://${Uri.parse(url).host}/", page, "text/html", "utf-8", null) }) { view, _ -> view.evaluateJavascript(asset("cookies.js"), null) }
    }

    private fun askAi(image: ByteArray?, text: String?) {
        val model = if (image != null) Models.forPictures(prefs.model) else prefs.model
        val prompt = if (text == null) prefs.prompt else prefs.prompt + "\n\n" + text
        val script = asset("attach.js")
            .replace("__IMAGE__", image?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty())
            .replace("__MODEL__", JSONObject.quote(model))
            .replace("__WORDS__", JSONArray(Models.words()).toString())
            .replace("__PROMPT__", JSONObject.quote(prompt))
        openWeb(start = { it.loadUrl("https://duck.ai/") }) { view, url ->
            val host = Uri.parse(url).host.orEmpty()
            if (host == "duck.ai" || host == "duckduckgo.com") {
                view.evaluateJavascript(asset("duck-look.js"), null)
                view.evaluateJavascript(script, null)
            }
        }
        textRow.visibility = View.GONE
    }

    private fun searchText(text: String) {
        if (text.isBlank()) return
        if (panel.visibility != View.VISIBLE) showPanel("", false)
        val onion = prefs.torEngine
        openWeb(tor = onion || prefs.torRest, start = { it.loadUrl(prefs.searchPage(text, onion)) }) { _, _ -> }
        textRow.visibility = View.GONE
    }

    private fun copy(text: String) {
        if (text.isBlank()) return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
        toast("Copied")
    }

    private fun jpeg(): ByteArray? {
        val r = area ?: return null
        val c = Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())
        val scale = minOf(1f, 1280f / maxOf(c.width, c.height))
        val small = Bitmap.createScaledBitmap(c, maxOf(1, (c.width * scale).toInt()), maxOf(1, (c.height * scale).toInt()), true)
        return plainJpeg(ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()).also { Shot.jpeg = it }
    }

    // drops everything that isn't needed to show the picture (EXIF, colour profile, comments)
    private fun plainJpeg(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(data, 0, 2)
        var at = 2
        while (at + 4 <= data.size && data[at] == 0xFF.toByte()) {
            val kind = data[at + 1].toInt() and 255
            if (kind == 0xDA) break
            val size = 2 + ((data[at + 2].toInt() and 255) shl 8) + (data[at + 3].toInt() and 255)
            if (kind !in 0xE1..0xEF && kind != 0xFE) out.write(data, at, size)
            at += size
        }
        out.write(data, at, data.size - at)
        return out.toByteArray()
    }

    private fun asset(name: String) = assets.open(name).bufferedReader().use { it.readText() }

    // Translation

    private fun toggleTranslation() {
        if (circle.showTranslation) {
            circle.showTranslation = false
            languages.visibility = View.INVISIBLE
        } else afterReading {
            from = null
            translateScreen()
        }
    }

    // from is only set when the user picked it, otherwise every text is checked
    private fun translateScreen() {
        val all = blocks.orEmpty()
        val guess = Translate.detect(all.joinToString("\n") { it.text })
        languages.text = (from ?: guess)?.let(Languages::name).orEmpty().ifEmpty { "Detected language" } + " → " + Languages.name(prefs.target)
        languages.visibility = View.VISIBLE
        pick++
        circle.select(null)
        all.forEach { it.translated = null }
        circle.showTranslation = true
        if (all.isEmpty()) return toast("No text found")
        val mine = ++round
        val show = { i: Int, text: String -> if (mine == round && !isDestroyed) { all[i].translated = text; circle.invalidate() } }
        Translate.run(all.map { it.text }, from, prefs.target, guess, show) { r ->
            if (mine != round || isDestroyed) return@run
            all.forEachIndexed { i, b -> b.translated = r.texts[i] }
            circle.blocks = all
            val missing = r.missing
            if (r.texts.any { it != null }) return@run
            if (missing != null) LanguagePicker.offer(this, ui, missing) { if (mine == round && circle.showTranslation) translateScreen() }
            else toast(r.problem ?: "Already ${Languages.name(prefs.target)}. Tap the languages to change them.")
        }
    }

    private fun pickLanguages() = LanguagePicker.pick(this, ui, "Translate from", Languages.sources(), true) { source ->
        LanguagePicker.pick(this, ui, "Translate to", Languages.targets(), false) { target ->
            from = source
            prefs.target = target!!
            translateScreen()
        }
    }

    private fun translateFound() {
        val mine = turn
        val text = found.text.toString()
        val guess = Translate.detect(blocks.orEmpty().joinToString("\n") { it.text })
        Translate.run(listOf(text), null, prefs.target, guess) { r ->
            if (mine != turn || isDestroyed) return@run
            val missing = r.missing
            if (r.texts[0] != null) found.text = r.texts[0]
            else if (missing != null) LanguagePicker.offer(this, ui, missing) { translateFound() }
            else toast(r.problem ?: "Already ${Languages.name(prefs.target)}")
        }
    }

    // Web

    @SuppressLint("SetJavaScriptEnabled")
    private fun openWeb(asChrome: Boolean = true, tor: Boolean = prefs.torRest, start: (WebView) -> Unit, loaded: (WebView, String) -> Unit) {
        val seen = web?.let { it.layoutParams.height - panel.translationY } ?: 0f
        closeWeb()
        if (level == Level.LOW) level = Level.HALF
        // websites follow the theme of the context they are created with
        val themed = ContextThemeWrapper(this, if (dark) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light)
        themed.applyOverrideConfiguration(Configuration().apply { uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
        val view = WebView(themed)
        view.setBackgroundColor(ui.low)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            setGeolocationEnabled(false)
        }
        if (dark && WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, true)
        }
        prefs.applyRegion(tor)
        plainIdentity(view.settings, asChrome)
        if (asChrome && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, asset("disguise.js"), setOf("*"))
        }
        val scripts = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (tor && !scripts) return toast("This WebView is too old for Tor")
        if (scripts) WebViewCompat.addDocumentStartJavaScript(view, asset("no-webrtc.js"), setOf("*"))
        view.webViewClient = object : WebViewClient() {
            // the earlier call hides Google's banner before it is seen
            override fun onPageCommitVisible(v: WebView, url: String) = loaded(v, url)
            override fun onPageFinished(v: WebView, url: String) = loaded(v, url)
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = request.url.scheme != "https" &&
                // needs no https: the connection to an onion address is always encrypted
                !(tor && request.url.scheme == "http" && request.url.host.orEmpty().endsWith(".onion"))
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                callback.onReceiveValue(if (Shot.jpeg != null) arrayOf(Uri.parse("content://$packageName.crop/image.jpg")) else null)
                return true
            }
        }
        panel.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, tall(level)).apply { topMargin = px(8) })
        web = view
        panel.animate().cancel()
        panel.alpha = 1f
        panel.translationY = tall(level) - seen
        settle(level)
        // nothing from an earlier search may still be there when the page starts
        Web.forget {
            if (web !== view) return@forget
            fun note(title: String, text: String) = view.loadData(
                "<meta name=viewport content='width=device-width'><meta name=color-scheme content='dark light'><body style='font:17px sans-serif;padding:24px'><b>$title</b><p>$text", "text/html", "utf-8",
            )
            if (tor) note("Connecting to Tor…", "The first time can take up to a minute.")
            Tor.route(this, tor) { ready ->
                if (web !== view) return@route
                if (ready) start(view)
                else note("Tor couldn't connect", "Check your internet and try again. Nothing was sent.")
            }
        }
    }

    // Look like ordinary Chrome on an unnamed Android phone instead of naming this app and device.
    private fun plainIdentity(settings: WebSettings, asChrome: Boolean) {
        val version = Regex("Chrome/(\\d+)").find(settings.userAgentString)?.groupValues?.get(1) ?: "150"
        settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Mobile Safari/537.36"
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
            fun brand(name: String, v: String) = UserAgentMetadata.BrandVersion.Builder().setBrand(name).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
            WebSettingsCompat.setUserAgentMetadata(settings, UserAgentMetadata.Builder()
                .setBrandVersionList(listOf(brand("Chromium", version), brand(if (asChrome) "Google Chrome" else "Android WebView", version), brand("Not_A Brand", "24")))
                .setFullVersion("$version.0.0.0").setPlatform("Android").setPlatformVersion("10.0.0").setModel("").setMobile(true).build())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) runCatching {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
    }

    private fun closeWeb() {
        val w = web ?: return
        web = null
        w.stopLoading()
        w.clearCache(true)
        w.clearHistory()
        panel.removeView(w)
        w.destroy()
        Web.forget()
    }

    // going back to the upload step would send the picture again
    private fun hasEarlierPage(w: WebView): Boolean {
        val pages = w.copyBackForwardList()
        val url = if (pages.currentIndex > 0) pages.getItemAtIndex(pages.currentIndex - 1).url else return false
        return url.startsWith("https://") && Uri.parse(url).host != "lens.google.com"
    }

    private fun back() {
        val w = web
        when {
            w != null && hasEarlierPage(w) -> w.goBack()
            onlySearch -> leave()
            panel.visibility == View.VISIBLE -> hidePanel()
            circle.showTranslation -> toggleTranslation()
            else -> leave()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()
}

private val Dispatch: Executor = Executors.newSingleThreadExecutor()
private const val SEARCH = "search"
private const val MICROPHONE = 1
private const val PHONE = 2
