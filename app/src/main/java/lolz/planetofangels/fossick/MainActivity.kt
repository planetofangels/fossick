package lolz.planetofangels.fossick

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView

class MainActivity : AppCompatActivity() {
    private lateinit var ui: Ui
    private lateinit var nav: BottomNavigationView
    private lateinit var status: Ui.Row
    private lateinit var hold: Ui.Row
    private lateinit var pages: List<View>
    private lateinit var translate: TranslatePage

    // the web engine only reads language and time zone when the process starts
    var restart by Web::restart
    private var setup: Setup? = null

    @SuppressLint("ResourceType")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        translate = TranslatePage(this, ui)
        val settings = SettingsPage(this, ui)
        pages = listOf(home(), translate.view, FilesPage(this, ui).view, settings.view).map(::page)

        val content = FrameLayout(this).apply { pages.forEach { addView(it) } }
        nav = BottomNavigationView(this).apply {
            labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
            listOf("Home" to R.drawable.ic_home, "Translate" to R.drawable.ic_translate, "Files" to R.drawable.ic_folder, "Settings" to R.drawable.ic_settings)
                .forEachIndexed { i, (name, icon) -> menu.add(0, i + 1, i, name).setIcon(icon) }
        }
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { nav.selectedItemId = 1 }
        }
        onBackPressedDispatcher.addCallback(this, back)
        nav.setOnItemSelectedListener { item ->
            pages.forEachIndexed { i, p -> p.visibility = if (i == item.itemId - 1) View.VISIBLE else View.GONE }
            back.isEnabled = item.itemId != 1
            true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            nav.visibility = if (keyboard > 0) View.GONE else View.VISIBLE
            v.setPadding(bars.left, bars.top, bars.right, keyboard)
            insets
        }
        val all = FrameLayout(this).apply { addView(root) }
        setContentView(all)
        nav.selectedItemId = savedInstanceState?.getInt("page") ?: intent.getIntExtra("page", 1)
        if (Prefs(this).setup < Setup.DONE) {
            root.visibility = View.INVISIBLE
            val first = Setup(this, ui, settings) { all.removeView(setup?.view); setup = null; root.visibility = View.VISIBLE; nav.selectedItemId = 1; onResume() }
            setup = first
            all.addView(first.view)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra("page")) nav.selectedItemId = intent.getIntExtra("page", 1)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("page", nav.selectedItemId)
    }

    private fun page(inside: View) = NestedScrollView(this).apply {
        visibility = View.GONE
        isFillViewport = true
        clipToPadding = false
        setPadding(ui.px(16), 0, ui.px(16), ui.px(24))
        addView(inside)
    }

    private fun name() = LinearLayout(this).apply {
        addView(ui.title("Fossick"))
        addView(ui.text("/ˈfɒsɪk/", com.google.android.material.R.attr.textAppearanceBodyMedium, ui.soft).apply { alpha = 0.7f; setPadding(ui.px(4), 0, 0, 0) })
    }

    private fun home(): View {
        val open: () -> Unit = { runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) } }
        status = ui.row(R.drawable.ic_check_circle, "", "", action = open)
        hold = ui.row(R.drawable.ic_touch_app, "Hold the bar to open", "") { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
        return ui.column(
            name(),
            ui.group(listOf(status, hold)),
            ui.header("How it works"),
            ui.group(listOf(
                ui.row(R.drawable.ic_swipe_up, "Swipe up from a bottom corner to open"),
                ui.row(R.drawable.ic_gesture, "Circle or tap a picture to look it up"),
                ui.row(R.drawable.ic_text_fields, "Circle text to search or translate it"),
                ui.row(R.drawable.ic_content_copy, "Hold text to copy it"),
                ui.row(R.drawable.ic_translate, "Translate the screen without internet"),
            )),
        )
    }

    override fun onResume() {
        super.onResume()
        val on = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        val active = VoiceInteractionService.isActiveService(this, ComponentName(this, AssistService::class.java))
        hold.detail(if (HoldService.buttons(this)) "Not needed, hold the home button instead" else if (HoldService.running) "On" else "Off")
        status.title.text = if (on && active) "Ready" else if (on) "Android stopped the assistant" else "Not set up yet"
        status.detail(
            if (on && active) null
            else if (on) "Tap here, set the digital assistant to None, then back to Fossick"
            else "Tap here, choose Fossick as the digital assistant and allow screenshots"
        )
        setup?.resume()
    }

    override fun onStop() {
        super.onStop()
        if (restart && !Shot.open && !Languages.busy && !isChangingConfigurations) Process.killProcess(Process.myPid())
    }

    override fun onDestroy() {
        translate.close()
        super.onDestroy()
    }
}
