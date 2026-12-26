package lolz.planetofangels.fossick

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

// The panel at the bottom. It can be pulled by its handle and by the tabs, but not by the page inside.
@SuppressLint("ViewConstructor")
class Sheet(context: Context, private val pull: Pull) : LinearLayout(context) {
    interface Pull {
        fun begin()
        fun move(by: Float)
        fun end(by: Float, speed: Float)
    }

    var grips: List<View> = emptyList()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var onGrip = false
    private var pulling = false
    private var speed: VelocityTracker? = null

    init { orientation = VERTICAL; isClickable = true }

    // the sheet moves with the finger, so only positions on the screen are of use
    private fun track(e: MotionEvent) {
        val copy = MotionEvent.obtain(e)
        copy.setLocation(e.rawX, e.rawY)
        (speed ?: VelocityTracker.obtain().also { speed = it }).addMovement(copy)
        copy.recycle()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = e.rawX; downY = e.rawY
            pulling = false
            onGrip = grips.any { it.visibility == VISIBLE && e.y >= it.top && e.y < it.bottom }
            speed?.recycle(); speed = null
        }
        if (onGrip) track(e)
        return e.actionMasked == MotionEvent.ACTION_MOVE && starts(e)
    }

    private fun starts(e: MotionEvent): Boolean {
        if (pulling) return true
        if (!onGrip || abs(e.rawY - downY) < slop || abs(e.rawY - downY) < abs(e.rawX - downX)) return false
        pulling = true
        downY = e.rawY
        pull.begin()
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN && onGrip) track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (starts(e)) pull.move(e.rawY - downY)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    speed?.computeCurrentVelocity(1000)
                    pull.end(e.rawY - downY, speed?.yVelocity ?: 0f)
                }
                pulling = false; onGrip = false
                speed?.recycle(); speed = null
            }
        }
        return true
    }
}
