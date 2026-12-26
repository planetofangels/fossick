package lolz.planetofangels.fossick

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Outline
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.R as M

// The steps on the first start. The last one is for trying it out on a duck.
class Setup(private val activity: MainActivity, private val ui: Ui, private val settings: SettingsPage, private val done: () -> Unit) {
    private val prefs = Prefs(activity)
    private val page = ui.column()
    private val buttons = LinearLayout(activity).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(ui.color(android.R.attr.colorBackground))
        isClickable = true
        addView(NestedScrollView(activity).apply { isFillViewport = true; addView(page, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left + ui.px(16), bars.top + ui.px(24), bars.right + ui.px(16), bars.bottom + ui.px(16))
            insets
        }
    }

    private val ready get() = activity.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT) &&
        VoiceInteractionService.isActiveService(activity, ComponentName(activity, AssistService::class.java))
    private val home get() = HoldService.buttons(activity)

    // when coming back from the settings, or from Fossick itself
    fun resume() {
        if (prefs.setup == ASSISTANT && ready || prefs.setup == HOLD && (home || HoldService.running)) next() else show()
    }

    private fun next() {
        prefs.setup++
        if (prefs.setup == ASSISTANT && ready) prefs.setup++
        if (prefs.setup == HOLD && (home || HoldService.running)) prefs.setup++
        // nothing to try without the assistant
        if (prefs.setup == TRY && !ready) prefs.setup++
        Shot.used = false
        if (prefs.setup >= DONE) done() else show()
    }

    private fun show() {
        page.removeAllViews()
        buttons.removeAllViews()
        when (prefs.setup) {
            WEBSITES -> {
                say("What should websites see?", "Websites can see your language and time zone. If you use a VPN, pick the ones of the country your server is in, so you don't stand out.")
                button("Same as phone") { settings.sameAsPhone(); region() }
                button("Pick", true) { settings.pickRegion { region() } }
            }
            ASSISTANT -> {
                say("Choose Fossick as your assistant", "Tap \"Digital assistant app\" or the one that's there now, pick Fossick and leave the screenshot switch on. It needs the screenshot to know what you circle.")
                button("Skip") { next() }
                button("Open settings", true) { open(Settings.ACTION_VOICE_INPUT_SETTINGS) }
            }
            HOLD -> {
                say("Hold the bar to open?", "Fossick opens when you swipe up from a bottom corner. If you'd rather hold the bar at the bottom, turn it on in the accessibility settings. It can't read your screen.\n\nIf it's greyed out, open Fossick's app info, tap the three dots and allow restricted settings.")
                button("Skip") { next() }
                button("Open settings", true) { open(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
            }
            else -> {
                val how = if (home) "Hold the home button" else if (HoldService.running) "Hold the bar at the bottom" else "Swipe up from a bottom corner"
                if (Shot.used) say("That's it", "It works like this in every app.\n\nDuck.ai explains what's in a picture, but usually won't tell you who a real person is. TinEye and Google find where a picture is from.") else say("Try it on the duck", "$how, then circle or tap the duck.")
                page.addView(ImageView(activity).apply {
                    setImageResource(R.drawable.duck)
                    contentDescription = "A duck"
                    adjustViewBounds = true
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.px(16).toFloat())
                    }
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(ui.px(8), ui.px(24), ui.px(8), ui.px(16)) })
                page.addView(ui.text("Hold this sentence to copy it.").apply { setPadding(ui.px(8), ui.px(8), ui.px(8), 0) })
                button("Done", true) { next() }
            }
        }
    }

    // the web engine still picks this up if it hasn't started yet
    private fun region() {
        prefs.applyRegion()
        activity.restart = activity.restart && Web.started
        next()
    }

    private fun say(title: String, text: String) {
        page.addView(ui.text(title, M.attr.textAppearanceHeadlineMediumEmphasized).apply { setPadding(ui.px(8), ui.px(24), ui.px(8), ui.px(12)) })
        page.addView(ui.text(text, M.attr.textAppearanceBodyLarge, ui.soft).apply { setPadding(ui.px(8), 0, ui.px(8), 0) })
    }

    private fun button(label: String, filled: Boolean = false, action: () -> Unit) =
        buttons.addView(ui.button(label, filled = filled) { action() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = ui.px(8) })

    private fun open(what: String) { runCatching { activity.startActivity(Intent(what)) } }

    companion object {
        private const val WEBSITES = 0
        private const val ASSISTANT = 1
        private const val HOLD = 2
        private const val TRY = 3
        const val DONE = 4
    }
}
