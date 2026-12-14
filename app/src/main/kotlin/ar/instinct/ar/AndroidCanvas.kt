package ar.instinct.ar

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.Typeface
import ar.instinct.core.Canvas2D
import ar.instinct.core.TextAlign

/**
 * android.graphics.Canvas implementation of the shared drawing surface, so the phone and the
 * desktop preview run the same ScenePainter code.
 */
class AndroidCanvas(private val canvas: Canvas) : Canvas2D {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val stack = ArrayDeque<Int>()

    override fun save() {
        stack.addLast(canvas.save())
    }

    override fun restore() {
        if (stack.isNotEmpty()) canvas.restoreToCount(stack.removeLast())
    }

    override fun translate(dx: Float, dy: Float) {
        canvas.translate(dx, dy)
    }

    override fun scale(sx: Float, sy: Float) {
        canvas.scale(sx, sy)
    }

    override fun clipRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float) {
        path.reset()
        rect.set(l, t, r, b)
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.clipPath(path)
    }

    override fun fillRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    override fun strokeRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    override fun fillCircle(cx: Float, cy: Float, radius: Float, color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(cx, cy, radius, paint)
    }

    override fun strokeCircle(cx: Float, cy: Float, radius: Float, color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        canvas.drawCircle(cx, cy, radius, paint)
    }

    override fun fillPie(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float, color: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(rect, startDeg, sweepDeg, true, paint)
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x1, y1, x2, y2, paint)
    }

    override fun polyline(points: FloatArray, color: Int, width: Float) {
        if (points.size < 4) return
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(points[0], points[1])
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(points[i], points[i + 1])
            i += 2
        }
        canvas.drawPath(path, paint)
    }

    override fun fillPolygon(points: FloatArray, color: Int) {
        if (points.size < 6) return
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        path.reset()
        path.moveTo(points[0], points[1])
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(points[i], points[i + 1])
            i += 2
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    override fun fillRoundRectGradient(l: Float, t: Float, r: Float, b: Float, radius: Float, topColor: Int, bottomColor: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, t, 0f, b, topColor, bottomColor, Shader.TileMode.CLAMP)
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.shader = null
    }

    override fun text(s: String, x: Float, y: Float, sizePx: Float, color: Int, align: TextAlign) {
        if (s.isEmpty()) return
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = sizePx
        paint.typeface = Typeface.DEFAULT
        val w = paint.measureText(s)
        val dx = when (align) {
            TextAlign.LEFT -> 0f
            TextAlign.CENTER -> -w / 2f
            TextAlign.RIGHT -> -w
        }
        canvas.drawText(s, x + dx, y, paint)
    }

    override fun measureText(s: String, sizePx: Float): Float {
        if (s.isEmpty()) return 0f
        paint.reset()
        paint.textSize = sizePx
        paint.typeface = Typeface.DEFAULT
        return paint.measureText(s)
    }
}
