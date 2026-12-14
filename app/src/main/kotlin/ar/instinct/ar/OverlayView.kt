package ar.instinct.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import ar.instinct.core.Scene
import ar.instinct.core.ScenePainter
import ar.instinct.core.withYawDegrees

/**
 * Draws the whole interface with the shared ScenePainter. In live mode the camera image sits behind
 * this view; in screenshot mode a neutral stand-in background is drawn here so captures are stable.
 */
class OverlayView(context: Context) : View(context) {

    private val painter = ScenePainter(glassEnabled = DeviceProfile.glassEnabled(context))
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    var scene: Scene = Scene()
        set(value) {
            field = value
            invalidate()
        }

    /** Draw the stand-in background instead of relying on the camera behind this view. */
    var drawStandInBackground: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var yawDeg = 0f

    fun setYaw(degrees: Float) {
        if (kotlin.math.abs(degrees - yawDeg) < 0.1f) return
        yawDeg = degrees
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        backgroundPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF2A2A2E.toInt(), 0xFF141416.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (drawStandInBackground) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        }
        val effective = scene.withYawDegrees(yawDeg)
        painter.paint(AndroidCanvas(canvas), effective, width.toFloat(), height.toFloat())
    }
}
