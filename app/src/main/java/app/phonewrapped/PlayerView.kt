package app.phonewrapped

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.min

/** Plays the Wrapped like a story: tap right or left to move between scenes, hold to pause. */
@SuppressLint("ViewConstructor")
class PlayerView(ctx: Context, private val renderer: Renderer) : View(ctx) {
    private var time = 0f
    private var last = 0L
    private var held = false
    private var downAt = 0L
    private val clip = Path()
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = resources.displayMetrics.density
    var playing = true
        set(v) { field = v; last = 0; if (v) invalidate() }

    init { contentDescription = renderer.summary; isFocusable = true }

    fun replay() { time = 0f; last = 0; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (playing && !held && last != 0L) time = min(renderer.duration, time + (now - last) / 1000f)
        last = now
        val s = min(width / W, height / H); val w = W * s; val h = H * s
        val x = (width - w) / 2; val y = (height - h) / 2
        canvas.save(); canvas.translate(x, y)
        clip.reset(); clip.addRoundRect(0f, 0f, w, h, 14 * dp, 14 * dp, Path.Direction.CW); canvas.clipPath(clip)
        canvas.save(); canvas.scale(s, s); renderer.draw(canvas, time); canvas.restore()
        val starts = renderer.starts; val gap = 4 * dp; val pad = 12 * dp; val bw = (w - 2 * pad - gap * (starts.size - 1)) / starts.size
        starts.forEachIndexed { i, a ->
            val b = starts.getOrElse(i + 1) { renderer.duration }; val bx = pad + i * (bw + gap); val f = ((time - a) / (b - a)).coerceIn(0f, 1f)
            // A dark rim keeps the white bars readable on the pale scenes.
            bar.color = 0x59260C16; canvas.drawRoundRect(bx - dp, 11 * dp, bx + bw + dp, 16 * dp, 3 * dp, 3 * dp, bar)
            bar.color = 0x73FFFFFF; canvas.drawRoundRect(bx, 12 * dp, bx + bw, 15 * dp, 2 * dp, 2 * dp, bar)
            bar.color = -1; if (f > 0) canvas.drawRoundRect(bx, 12 * dp, bx + bw * f, 15 * dp, 2 * dp, 2 * dp, bar)
        }
        canvas.restore()
        if (playing && !held && time < renderer.duration) postInvalidateOnAnimation()
    }

    private fun jump(forward: Boolean) {
        val i = renderer.starts.indexOfLast { it <= time }
        time = when {
            forward -> renderer.starts.getOrElse(i + 1) { renderer.duration }
            // Like a story: go back to the start of this scene first, and to the one before if already near its start.
            time - renderer.starts[i] > 1.5f || i == 0 -> renderer.starts[i]
            else -> renderer.starts[i - 1]
        }
        last = 0; invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { held = true; downAt = e.eventTime }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false; last = 0
                if (e.actionMasked == MotionEvent.ACTION_UP && e.eventTime - downAt < 250) jump(e.x > width / 3f)
                invalidate()
            }
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, args: android.os.Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { jump(true); true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { jump(false); true }
        else -> super.performAccessibilityAction(action, args)
    }
}
