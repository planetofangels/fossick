package lolz.planetofangels.fossick

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.hypot

// Opens Fossick when the bar at the bottom is held. It's an accessibility service only because
// Android lets nothing else lie above that bar. It asks for no events and can't read the screen.
class HoldService : AccessibilityService() {
    private var strip: Strip? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (strip == null) strip = Strip(this).also { it.show() }
        running = true
    }

    override fun onDestroy() {
        running = false
        strip?.remove()
        strip = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        var running = false
        private const val NAVIGATION = "navigation_mode"

        // 2 is gestures. Android itself opens the assistant when the home button is held.
        fun buttons(context: Context) = runCatching { Settings.Secure.getInt(context.contentResolver, NAVIGATION, 2) }.getOrDefault(2) != 2
    }

    @SuppressLint("ViewConstructor")
    private class Strip(context: Context) : View(context) {
        private val windows = context.getSystemService(WindowManager::class.java)
        private val vibrator = context.getSystemService(Vibrator::class.java)
        private val main = Handler(Looper.getMainLooper())
        private val prefs = Prefs(context)
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val dp = resources.displayMetrics.density
        private var x0 = 0f
        private var y0 = 0f
        private var ready = false
        private var blind = false
        private var began = 0L
        private fun held() = SystemClock.uptimeMillis() - began

        private val params = WindowManager.LayoutParams(
            (140 * dp).toInt(), (24 * dp).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            fitInsetsTypes = 0
            title = "Fossick"
        }

        fun show() = windows.addView(this, params)
        fun remove() { stop(); dark(); runCatching { windows.removeView(this) } }

        private var glow: GlowView? = null
        private val dark = Runnable { dark() }

        private fun light() {
            dark()
            val full = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                title = "Fossick glow"
            }
            glow = GlowView(context).also { runCatching { windows.addView(it, full) } }
        }

        private fun dark() {
            main.removeCallbacks(dark)
            glow?.let { runCatching { windows.removeViewImmediate(it) } }
            glow = null
        }

        private val changed = object : ContentObserver(main) {
            override fun onChange(self: Boolean) = turned()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(NAVIGATION), false, changed)
            turned()
        }
        override fun onDetachedFromWindow() { context.contentResolver.unregisterContentObserver(changed); super.onDetachedFromWindow() }
        override fun onConfigurationChanged(new: Configuration) { super.onConfigurationChanged(new); turned() }

        // Sideways is mostly games and videos, so touches go through there. Android doesn't tell
        // windows above the bar whether it is hidden.
        private fun turned() {
            val off = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            val upright = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            // with buttons the strip would lie on top of the home button
            val flags = if (upright && !buttons(context)) params.flags and off.inv() else params.flags or off
            if (flags == params.flags) return
            params.flags = flags
            main.post { runCatching { windows.updateViewLayout(this, params) } }
        }

        private val ramp = Runnable { vibrate(rising(prefs.holdMs - QUIET_MS)) }
        private val open = Runnable {
            ready = true
            vibrator.cancel()
            vibrate(if (has(VibrationEffect.Composition.PRIMITIVE_CLICK)) VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f).compose()
                else VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
            Hold.begin()
            Hold.picture = ::light
            Hold.shown = ::dark
            AssistService.open(context)
            if (blind) { blind = false; ready = false; finish(BLIND_MS) }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stop()
                    x0 = e.rawX; y0 = e.rawY; ready = false; began = SystemClock.uptimeMillis()
                    if (Shot.open || context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return true
                    // a normal swipe is over before the vibration starts
                    main.postDelayed(ramp, QUIET_MS)
                    main.postDelayed(open, prefs.holdMs)
                }
                MotionEvent.ACTION_MOVE -> if (hypot(e.rawX - x0, e.rawY - y0) > allowed()) stop()
                MotionEvent.ACTION_UP -> if (ready || nearly()) {
                    if (!ready) { main.removeCallbacks(ramp); main.removeCallbacks(open); open.run() }
                    ready = false
                    finish(SETTLE_MS)
                } else stop()
                // The launcher takes the touch once the thumb rolls a little. After a rest that's still
                // a hold, only the moment the finger lifts can't be seen any more.
                MotionEvent.ACTION_CANCEL -> when {
                    ready -> { ready = false; finish(BLIND_MS) }
                    main.hasCallbacks(open) && held() >= prefs.holdMs * 4 / 10 -> blind = true
                    else -> stop()
                }
                MotionEvent.ACTION_POINTER_DOWN -> stop()
            }
            return true
        }

        private fun finish(after: Long) {
            main.postDelayed({ Hold.lift() }, after)
            // in case the screen never comes up
            main.postDelayed(dark, 1500)
        }

        // A swipe moves off right away. A thumb that has rested for a while only rolls a bit.
        private fun allowed() = if (ready) 48 * dp else if (held() < QUIET_MS) slop.toFloat() else 24 * dp

        // letting go just before the end still counts
        private fun nearly() = main.hasCallbacks(open) && held() >= prefs.holdMs * 7 / 10

        private fun stop() {
            if (ready) { ready = false; Hold.drop(); dark(); Glow.end() }
            blind = false
            if (!main.hasCallbacks(open)) return
            main.removeCallbacks(ramp)
            main.removeCallbacks(open)
            vibrator.cancel()
        }

        private fun has(primitive: Int) = vibrator.areAllPrimitivesSupported(primitive)

        // from barely there to strong
        private fun rising(ms: Long): VibrationEffect {
            val tick = VibrationEffect.Composition.PRIMITIVE_LOW_TICK
            if (Build.VERSION.SDK_INT >= 31 && has(tick)) {
                val each = maxOf(6, vibrator.getPrimitiveDurations(tick)[0])
                val count = (ms / each).toInt().coerceIn(1, 100)
                val all = VibrationEffect.startComposition()
                for (i in 1..count) { val f = i / count.toFloat(); all.addPrimitive(tick, 0.03f + 0.77f * f * f) }
                return all.compose()
            }
            val steps = 10
            return VibrationEffect.createWaveform(LongArray(steps) { ms / steps }, IntArray(steps) { 5 + 140 * (it + 1) * (it + 1) / (steps * steps) }, -1)
        }

        private fun vibrate(effect: VibrationEffect) {
            if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            else vibrator.vibrate(effect)
        }
    }
}

private const val QUIET_MS = 120L
private const val SETTLE_MS = 60L
private const val BLIND_MS = 450L
