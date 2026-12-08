package za.co.houtenhuiz.taxilive

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View

/** Live, touchable preview of the wallpaper inside the settings screen. */
class SceneView(context: Context, private val scene: TaxiScene) : View(context) {

    private var last = 0L
    private var running = true

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scene.resize(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
        last = now
        scene.update(dt)
        scene.draw(canvas)
        if (running && isAttachedToWindow) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        scene.handleTouch(event)
        return true
    }

    fun resume() {
        running = true
        last = 0L
        postInvalidateOnAnimation()
    }

    fun pause() {
        running = false
    }
}
