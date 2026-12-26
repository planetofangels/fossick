package lolz.planetofangels.fossick

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

// Soft colours along the edges of the screen, which rise from the bottom when Fossick opens. It only depends on the time since
// it started, so one window can take over from another without a visible jump.
object Glow {
    const val LENGTH = 6000L
    // how dark the screen gets, of 255
    const val DIM = 50
    // where each colour sits on the edge, its colour and its size compared with the width
    private val spots = arrayOf(
        floatArrayOf(0f, 0.72f) to 0x3B7BFF, floatArrayOf(0.12f, 1.02f) to 0x22B8E8, floatArrayOf(0.85f, 1.02f) to 0x2FD9A4,
        floatArrayOf(1.02f, 0.6f) to 0x57C7F2, floatArrayOf(0.95f, 0f) to 0xB79CFF, floatArrayOf(0.05f, 0f) to 0x7C83FF,
    )
    private val paint = Paint()

    private var started = 0L

    // joins a glow that is already on screen
    fun start(join: Boolean): Long {
        val now = SystemClock.uptimeMillis()
        if (!join || started == 0L) started = now
        return started
    }

    fun end() { started = 0L }

    private fun out(x: Float) = 1 - (1 - x.coerceIn(0f, 1f)).let { it * it * it }

    // light is 1 for the full colours and 0 for only the slightly darker screen
    fun draw(canvas: Canvas, w: Float, h: Float, since: Long, light: Float = 1f) {
        val t = SystemClock.uptimeMillis() - since
        val fade = (t / 250f).coerceIn(0f, 1f)
        val rise = out(t / 900f)
        val turn = 5f * out(t / LENGTH.toFloat())
        canvas.drawColor(Color.argb((DIM * fade).toInt(), 0, 0, 0))
        if (light <= 0f) return
        for ((i, spot) in spots.withIndex()) {
            val (at, color) = spot
            // each one drifts a little on its own
            val x = w * (at[0] + 0.07f * sin(turn + i * 2f))
            val y = h * (at[1] + 0.05f * cos(turn * 0.8f + i * 1.7f)) + (1 - rise) * h
            val strength = 150 * fade * light
            paint.shader = RadialGradient(x, y, w * 0.62f, intArrayOf(alpha(color, strength), alpha(color, strength * 0.45f), alpha(color, 0f)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        if (rise < 1f) {
            // the bright edge of the wave
            val y = h * (1.1f - 1.3f * rise)
            val size = h * 0.16f
            paint.shader = LinearGradient(0f, y - size, 0f, y + size, intArrayOf(0, alpha(0xFFFFFF, 60 * (1 - rise) * fade * light), 0), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, y - size, w, y + size, paint)
        }
    }

    private fun alpha(color: Int, a: Float) = Color.argb(a.toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}

// The glow alone, shown over the live screen while the finger is still down.
class GlowView(context: Context) : View(context) {
    private val since = Glow.start(join = false)
    override fun onDraw(canvas: Canvas) {
        Glow.draw(canvas, width.toFloat(), height.toFloat(), since)
        if (SystemClock.uptimeMillis() - since < Glow.LENGTH) postInvalidateOnAnimation()
    }
}

// Connects the held bar with the assistant session. Everything here runs on the main thread.
object Hold {
    enum class State { NONE, DOWN, DROPPED }
    var state = State.NONE
    var picture: (() -> Unit)? = null
    var shown: (() -> Unit)? = null
    private var launch: (() -> Unit)? = null
    private var hide: (() -> Unit)? = null

    fun begin() { state = State.DOWN; launch = null; hide = null }

    // The screenshot is there. Opening has to wait for the finger, because the launcher is still in
    // the middle of its own gesture and closing would later end on the home screen.
    fun ready(launch: () -> Unit, hide: () -> Unit) {
        when (state) {
            State.NONE -> { launch(); hide() }
            State.DROPPED -> { ScreenText.end(); hide(); state = State.NONE }
            State.DOWN -> { this.launch = launch; this.hide = hide; picture?.invoke() }
        }
    }

    fun lift() {
        state = State.NONE
        launch?.invoke()
        hide?.invoke()
        launch = null
        hide = null
    }

    fun drop() {
        state = if (hide == null) State.DROPPED else State.NONE
        ScreenText.end()
        hide?.invoke()
        launch = null
        hide = null
    }
}
