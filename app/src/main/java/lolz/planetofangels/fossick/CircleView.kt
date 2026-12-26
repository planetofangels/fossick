package lolz.planetofangels.fossick

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import kotlin.math.hypot

@SuppressLint("ViewConstructor")
class CircleView(context: Context, private val shot: Bitmap, private val events: Events) : View(context) {
    interface Events {
        fun onTap(x: Int, y: Int)
        fun onHold(x: Int, y: Int)
        fun onCircled(area: Rect, exact: Boolean)
        fun onStroke()
        fun onAdjust()
        fun onNothing()
    }

    var blocks: List<Block> = emptyList()
        set(v) { field = v; labels.clear(); invalidate() }
    var showTranslation = false
        set(v) { field = v; labels.clear(); invalidate() }

    private class Label(val area: RectF, val layout: StaticLayout, val fill: Int)

    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 1.5f
    private val labels = HashMap<Block, Label>()
    private val path = Path()
    // what was picked. The frame is drawn a little outside of it.
    private var selected: RectF? = null
    private var grip = 0
    private val grab = RectF()
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var held = false
    private val since = Glow.start(join = true)
    private var light = 1f
    // the colours go away once you start circling, and stay away
    private val dimmer = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = 400
        addUpdateListener { light = it.animatedValue as Float; invalidate() }
    }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4 * dp; color = Color.WHITE
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        setShadowLayer(6 * dp, 0f, 0f, 0x73000000)
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6 * dp; color = Color.WHITE
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    // the colours that follow the finger along the line
    private class Spot(val x: Float, val y: Float, val at: Float)
    private val trail = ArrayDeque<Spot>()
    private var drawn = 0f
    private val spotPaint = Paint()
    private val spot = RadialGradient(0f, 0f, 1f, intArrayOf(Color.WHITE, 0x73FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    private val place = Matrix()
    private val mixer = ArgbEvaluator()
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 16 * dp; maskFilter = BlurMaskFilter(16 * dp, BlurMaskFilter.Blur.NORMAL)
    }
    private val reach = RectF()
    private var lastX = 0f
    private var lastY = 0f
    // the frame grows out of the drawn line. Timing and sizes as in Chromium's Lens overlay.
    private var from = RectF()
    private var dimFrom = 0f
    private var grown = 1f
    private val grow = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 450
        interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        addUpdateListener { grown = it.animatedValue as Float; if (grown == 1f) path.reset(); invalidate() }
    }
    // the glow stops after a few seconds so an open screen doesn't keep redrawing
    private val shimmer = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = Glow.LENGTH
        addUpdateListener { invalidate() }
    }
    private val clock = android.os.Handler(android.os.Looper.getMainLooper())
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); shimmer.start() }
    override fun onDetachedFromWindow() { shimmer.cancel(); dimmer.cancel(); grow.cancel(); clock.removeCallbacks(hold); super.onDetachedFromWindow() }

    private fun toShotX(x: Float) = (x * shot.width / width).toInt().coerceIn(0, shot.width - 1)
    private fun toShotY(y: Float) = (y * shot.height / height).toInt().coerceIn(0, shot.height - 1)
    private fun toView(r: Rect) = RectF(
        r.left * width / shot.width.toFloat(), r.top * height / shot.height.toFloat(),
        r.right * width / shot.width.toFloat(), r.bottom * height / shot.height.toFloat(),
    )

    val frame get() = selected?.let(::around)

    private fun around(r: RectF) = RectF(r).apply { inset(-4 * dp, -4 * dp); intersect(0f, 0f, this@CircleView.width.toFloat(), this@CircleView.height.toFloat()) }

    private fun growing(to: RectF): RectF {
        fun mix(a: Float, b: Float) = a + (b - a) * grown
        return RectF(mix(from.left, to.left), mix(from.top, to.top), mix(from.right, to.right), mix(from.bottom, to.bottom))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); keepBackAway() }

    // Android's back gesture starts at the sides and would swallow a line or a frame that starts there.
    // Only 200 dp of each side can be kept free, so it goes where the finger is likely to start.
    private fun keepBackAway() {
        if (width == 0 || height == 0) return
        val f = frame
        val side = (32 * dp).toInt()
        val tall = (200 * dp).toInt()
        val middle = (f?.centerY() ?: (height * 0.45f)).toInt()
        val top = (middle - tall / 2).coerceIn(0, maxOf(0, height - tall))
        systemGestureExclusionRects = listOf(Rect(0, top, side, top + tall), Rect(width - side, top, width, top + tall))
    }

    fun select(area: Rect?) {
        val next = area?.let(::toView)
        val before = selected
        if (next != null && next == before) return
        val now = before?.let { growing(around(it)) }
        grow.cancel()
        selected = next
        keepBackAway()
        if (next == null) { path.reset(); grown = 1f; invalidate(); return }
        from = when {
            now != null -> now.also { path.reset() }
            !path.isEmpty -> RectF(reach)
            else -> RectF(next).apply { inset(width() * 0.12f, height() * 0.12f) }
        }
        // the glow already darkens the screen a little
        dimFrom = if (before != null) 1f else if (showTranslation) 0f else Glow.DIM / 153f
        grown = 0f
        grow.start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val all = RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(shot, null, all, image)
        if (showTranslation) drawTranslation(canvas)
        val target = frame
        if (target == null) {
            if (!showTranslation) Glow.draw(canvas, width.toFloat(), height.toFloat(), since, light)
            drawStroke(canvas, 1f)
            return
        }
        fun mix(a: Float, b: Float) = a + (b - a) * grown
        val s = growing(target)
        val short = minOf(s.width(), s.height())
        val round = minOf(short / 3, 22 * dp)
        val clip = Path().apply { addRoundRect(s, round, round, Path.Direction.CW) }
        canvas.save()
        canvas.clipOutPath(clip)
        canvas.drawColor(Color.argb((0x99 * mix(dimFrom, 1f)).toInt(), 0, 0, 0))
        drawHalo(canvas, s, clip)
        canvas.restore()
        if (grown < 1f) drawStroke(canvas, 1f - grown)
        // the sides start closed and shrink into the corners, which can be dragged
        val c = minOf(short / 2, 32 * dp)
        val cx = mix(s.width() / 2, c)
        val cy = mix(s.height() / 2, c)
        val o = 20 * dp
        canvas.save()
        if (s.width() > cx * 2) canvas.clipOutRect(s.left + cx, s.top - o, s.right - cx, s.bottom + o)
        if (s.height() > cy * 2) canvas.clipOutRect(s.left - o, s.top + cy, s.right + o, s.bottom - cy)
        canvas.drawPath(clip, line)
        canvas.restore()
        // the sides can be dragged too
        val bar = 14 * dp * grown
        if (s.width() > 130 * dp) for (y in floatArrayOf(s.top, s.bottom)) canvas.drawLine(s.centerX() - bar, y, s.centerX() + bar, y, line)
        if (s.height() > 130 * dp) for (x in floatArrayOf(s.left, s.right)) canvas.drawLine(x, s.centerY() - bar, x, s.centerY() + bar, line)
    }

    // colours around the frame: blue on the left, then red, yellow and green. They turn into place while it grows.
    private fun drawHalo(canvas: Canvas, s: RectF, edge: Path) {
        halo.shader = SweepGradient(s.centerX(), s.centerY(), HALO, null).apply {
            place.setRotate(-140f * (1 - grown), s.centerX(), s.centerY())
            setLocalMatrix(place)
        }
        halo.alpha = (230 * grown).toInt()
        canvas.drawPath(edge, halo)
    }

    private fun drawStroke(canvas: Canvas, strength: Float) {
        if (path.isEmpty) return
        val size = 46 * dp
        val length = TRAIL * dp
        for (t in trail) {
            val back = (drawn - t.at) / length
            if (back >= 1f) continue
            place.setScale(size, size)
            place.postTranslate(t.x, t.y)
            spot.setLocalMatrix(place)
            spotPaint.shader = spot
            spotPaint.colorFilter = PorterDuffColorFilter(trailColor(t.at), PorterDuff.Mode.SRC_IN)
            spotPaint.alpha = (85 * (1 - back) * strength).toInt()
            canvas.drawRect(t.x - size, t.y - size, t.x + size, t.y + size, spotPaint)
        }
        stroke.alpha = (255 * strength).toInt()
        canvas.drawPath(path, stroke)
    }

    // the colour changes with the distance the finger has moved
    private fun trailColor(at: Float): Int {
        val turn = at / (110 * dp)
        val i = turn.toInt()
        return mixer.evaluate(turn - i, COLORS[i % COLORS.size], COLORS[(i + 1) % COLORS.size]) as Int
    }

    private fun startStroke() {
        path.reset()
        path.moveTo(downX, downY)
        reach.set(downX, downY, downX, downY)
        lastX = downX; lastY = downY
        trail.clear()
        drawn = 0f
        trail += Spot(downX, downY, 0f)
    }

    // tiny movements are skipped and the corners between points rounded
    private fun extend(x: Float, y: Float) {
        val step = hypot(x - lastX, y - lastY)
        if (step < 2 * dp) return
        // evenly spaced, however fast the finger is
        val gap = 9 * dp
        while (trail.last().at + gap <= drawn + step) {
            val at = trail.last().at + gap
            val part = (at - drawn) / step
            trail += Spot(lastX + (x - lastX) * part, lastY + (y - lastY) * part, at)
        }
        drawn += step
        while (trail.size > 1 && drawn - trail.first().at > TRAIL * dp) trail.removeFirst()
        path.quadTo(lastX, lastY, (lastX + x) / 2, (lastY + y) / 2)
        reach.union(x, y)
        lastX = x; lastY = y
    }

    private fun drawTranslation(canvas: Canvas) {
        for (b in blocks) {
            val text = b.translated ?: continue
            val l = labels.getOrPut(b) { label(b, text) }
            fill.color = l.fill
            canvas.drawRoundRect(l.area, 4 * dp, 4 * dp, fill)
            canvas.save()
            canvas.translate(l.area.left + 2 * dp, l.area.top + (l.area.height() - l.layout.height) / 2)
            l.layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun label(b: Block, text: String): Label {
        val area = toView(b.box).apply { inset(-3 * dp, -2 * dp) }
        val back = background(b.box)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (Color.luminance(back) > 0.4f) 0xFF111111.toInt() else Color.WHITE
            textSize = b.lineHeight * height / shot.height.toFloat() * 0.95f
        }
        if (b.lines == 1) area.right = minOf(width.toFloat(), maxOf(area.right, area.left + paint.measureText(text) + 6 * dp))
        val w = maxOf(20, (area.width() - 4 * dp).toInt())
        fun build() = StaticLayout.Builder.obtain(text, 0, text.length, paint, w).setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build()
        var layout = build()
        while (layout.height > area.height() && paint.textSize > 9 * dp) { paint.textSize *= 0.93f; layout = build() }
        if (layout.height > area.height()) area.bottom = area.top + layout.height
        return Label(area, layout, back)
    }

    // the most common colour around the text
    private fun background(box: Rect): Int {
        val r = Rect(box).apply { inset(-4, -4); if (!intersect(0, 0, shot.width, shot.height)) return Color.BLACK }
        val seen = HashMap<Int, Int>()
        for (i in 0 until 60) {
            val x = (r.left + i * (r.width() - 1) / 60)
            for (y in intArrayOf(r.top, r.bottom - 1)) seen.merge(shot.getPixel(x, y) and 0xF8F8F8, 1, Int::plus)
        }
        return (seen.maxByOrNull { it.value }?.key ?: 0) or 0xFF000000.toInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val action = e.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            pointer = e.getPointerId(0)
            downX = e.x; downY = e.y; moved = false; held = false
            grip = gripAt(e.x, e.y)
            if (grip != 0) grow.end() else clock.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            // every position as soon as it's known, not once per frame
            requestUnbufferedDispatch(e)
        }
        // only the first finger counts, a palm or a second one doesn't make the line jump
        val i = e.findPointerIndex(pointer)
        if (i < 0) return true
        val x = e.getX(i)
        val y = e.getY(i)
        when (action) {
            MotionEvent.ACTION_MOVE -> {
                if (!moved && hypot(x - downX, y - downY) > slop) {
                    moved = true
                    clock.removeCallbacks(hold)
                    val s = selected
                    if (grip != 0 && s != null) {
                        grab.set(s.left - x, s.top - y, s.right - x, s.bottom - y)
                        events.onAdjust()
                    } else {
                        grip = 0
                        if (light == 1f) dimmer.start()
                        selected = null
                        events.onStroke()
                        startStroke()
                    }
                }
                if (moved && grip != 0) selected?.let { resize(it, x, y) }
                else if (moved) {
                    for (k in 0 until e.historySize) extend(e.getHistoricalX(i, k), e.getHistoricalY(i, k))
                    extend(x, y)
                }
            }
            MotionEvent.ACTION_UP -> lift(x, y)
            MotionEvent.ACTION_POINTER_UP -> if (e.actionIndex == i) lift(x, y)
            MotionEvent.ACTION_CANCEL -> {
                clock.removeCallbacks(hold)
                pointer = -1
                val s = selected
                if (moved && grip != 0 && s != null) finish(RectF(s), true)
                else if (s == null) { path.reset(); if (moved) events.onNothing() }
            }
        }
        invalidate()
        return true
    }

    private fun lift(x: Float, y: Float) {
        clock.removeCallbacks(hold)
        pointer = -1
        val s = selected
        when {
            moved && grip != 0 && s != null -> finish(RectF(s), true)
            moved -> { path.lineTo(lastX, lastY); finish(RectF(reach), false) }
            held -> events.onHold(toShotX(downX), toShotY(downY))
            else -> events.onTap(toShotX(x), toShotY(y))
        }
    }

    private fun resize(s: RectF, x: Float, y: Float) {
        val least = 24 * dp
        if (grip and LEFT != 0) s.left = (x + grab.left).coerceIn(0f, maxOf(0f, s.right - least))
        if (grip and RIGHT != 0) s.right = (x + grab.right).coerceIn(minOf(width.toFloat(), s.left + least), width.toFloat())
        if (grip and TOP != 0) s.top = (y + grab.top).coerceIn(0f, maxOf(0f, s.bottom - least))
        if (grip and BOTTOM != 0) s.bottom = (y + grab.bottom).coerceIn(minOf(height.toFloat(), s.top + least), height.toFloat())
    }

    // Which sides of the frame the finger is on: one, or two at a corner. There's more room outside
    // than inside, so something smaller can still be circled within the frame.
    private fun gripAt(x: Float, y: Float): Int {
        val s = frame ?: return 0
        fun side(at: Float, low: Float, high: Float, inside: Float): Int {
            val inner = minOf(inside, (high - low) / 3)
            return if (at > low - 32 * dp && at < low + inner) 1 else if (at < high + 32 * dp && at > high - inner) 2 else 0
        }
        val h = side(x, s.left, s.right, 32 * dp)
        val v = side(y, s.top, s.bottom, 32 * dp)
        if (h != 0 && v != 0) return h or (v shl 2)
        if (y > s.top && y < s.bottom) return side(x, s.left, s.right, 16 * dp)
        if (x > s.left && x < s.right) return side(y, s.top, s.bottom, 16 * dp) shl 2
        return 0
    }

    private fun finish(r: RectF, exact: Boolean) {
        if (!exact) r.inset(-4 * dp, -4 * dp)
        if (!r.intersect(0f, 0f, width.toFloat(), height.toFloat()) || r.width() < 16 * dp || r.height() < 12 * dp) { path.reset(); events.onNothing(); return }
        if (exact) keepBackAway()
        events.onCircled(Rect(toShotX(r.left), toShotY(r.top), toShotX(r.right) + 1, toShotY(r.bottom) + 1), exact)
    }

    private companion object {
        const val LEFT = 1
        const val RIGHT = 2
        const val TOP = 4
        const val BOTTOM = 8
        // how far the colours reach back from the finger, in dp
        const val TRAIL = 230f
        val COLORS = intArrayOf(0xFF4285F4.toInt(), 0xFFEA4335.toInt(), 0xFFFBBC04.toInt(), 0xFF34A853.toInt())
        // clockwise from the right side
        val HALO = intArrayOf(0xFFFF8A1E.toInt(), 0xFFFBBC04.toInt(), 0xFF4CC95A.toInt(), 0xFF2FA8C8.toInt(), 0xFF2F6BFF.toInt(), 0xFF2F6BFF.toInt(), 0xFF6A6CF0.toInt(), 0xFFEA4335.toInt(), 0xFFFF8A1E.toInt())
    }
}
