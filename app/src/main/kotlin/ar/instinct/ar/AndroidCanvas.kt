package ar.instinct.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import ar.instinct.core.Canvas2D
import ar.instinct.core.Equirect
import ar.instinct.core.Projection
import ar.instinct.core.TextAlign
import ar.instinct.core.TextWeight

/**
 * android.graphics.Canvas implementation of the shared drawing surface, so the phone and the
 * desktop preview run the same ScenePainter code. It also owns the two device-only drawing jobs:
 * real app icons and the blurred backdrop behind frosted glass.
 */
class AndroidCanvas : Canvas2D {

    /**
     * The target canvas is attached per frame instead of being held in a constructor. This object
     * outlives a frame: it owns the decoded panoramas and the scratch paint, and building it fresh
     * for every draw meant the panorama cache was always empty, so a 360 JPEG was decoded from
     * assets on every single frame.
     */
    private lateinit var canvas: Canvas

    var assets: android.content.res.AssetManager? = null
    var apps: AppRepository? = null
    var backdrop: BackdropBlur? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val windowMatrix = android.graphics.Matrix()
    private val rect = RectF()
    private val path = Path()
    private val stack = ArrayDeque<Int>()

    /** Points this painter at the canvas of the frame about to be drawn. */
    fun attach(target: Canvas) {
        canvas = target
        stack.clear()
    }

    /** Drops decoded panoramas so a trim-memory request can take them back. */
    fun clearCaches() {
        cache.clear()
    }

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

    override fun drawPackageIcon(packageName: String, cx: Float, cy: Float, radius: Float): Boolean {
        val bitmap = apps?.icon(packageName) ?: return false
        canvas.save()
        path.reset()
        path.addCircle(cx, cy, radius, Path.Direction.CW)
        canvas.clipPath(path)
        val dst = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        canvas.drawBitmap(bitmap, null, dst, paint)
        canvas.restore()
        return true
    }

    /** Frosted glass: draw the blurred backdrop inside the shape, before the glass tint. */
    override fun drawFrostedBackdrop(l: Float, t: Float, r: Float, b: Float, radius: Float): Boolean {
        val viewWidth = canvas.width.toFloat()
        val viewHeight = canvas.height.toFloat()
        val source = backdrop?.bitmap ?: return false
        val scale = viewWidth / 576f
        val left = l * scale
        val top = t * scale
        val right = r * scale
        val bottom = b * scale
        canvas.save()
        path.reset()
        rect.set(left, top, right, bottom)
        path.addRoundRect(rect, radius * scale, radius * scale, Path.Direction.CW)
        canvas.clipPath(path)
        val src = Rect(
            ((left / viewWidth) * source.width).toInt().coerceIn(0, source.width - 1),
            ((top / viewHeight) * source.height).toInt().coerceIn(0, source.height - 1),
            ((right / viewWidth) * source.width).toInt().coerceIn(1, source.width),
            ((bottom / viewHeight) * source.height).toInt().coerceIn(1, source.height)
        )
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        canvas.drawBitmap(source, src, rect, paint)
        canvas.restore()
        return true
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

    override fun strokeArc(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float, color: Int, width: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = color
        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(rect, startDeg, sweepDeg, false, paint)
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

    override fun text(s: String, x: Float, y: Float, sizePx: Float, color: Int, align: TextAlign, weight: TextWeight) {
        if (s.isEmpty()) return
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = sizePx
        paint.typeface = typefaceFor(weight)
        val w = paint.measureText(s)
        val dx = when (align) {
            TextAlign.LEFT -> 0f
            TextAlign.CENTER -> -w / 2f
            TextAlign.RIGHT -> -w
        }
        canvas.drawText(s, x + dx, y, paint)
    }

    override fun measureText(s: String, sizePx: Float, weight: TextWeight): Float {
        if (s.isEmpty()) return 0f
        paint.reset()
        paint.textSize = sizePx
        paint.typeface = typefaceFor(weight)
        return paint.measureText(s)
    }

    override fun textInk(s: String, sizePx: Float, weight: TextWeight): FloatArray {
        if (s.isEmpty()) return floatArrayOf(0f, 0f)
        paint.reset()
        paint.textSize = sizePx
        paint.typeface = typefaceFor(weight)
        val rect = android.graphics.Rect()
        paint.getTextBounds(s, 0, s.length, rect)
        return floatArrayOf(rect.top.toFloat(), rect.bottom.toFloat())
    }

    /**
     * Chrome text on the device. The medium face is the platform's own: for Arabic that is Noto
     * Naskh Arabic at a heavier weight, which is what keeps a white label readable over a bright
     * room. No font is bundled with the app.
     */
    private fun typefaceFor(weight: TextWeight): Typeface =
        if (weight == TextWeight.MEDIUM) Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else Typeface.DEFAULT

    override fun pushWindowTransform(left: Float, top: Float, width: Float, height: Float, tiltDeg: Float): Boolean {
        if (tiltDeg == 0f) return false
        val quad = Projection.quad(left, top, width, height, tiltDeg)
        val src = floatArrayOf(left, top, left + width, top, left + width, top + height, left, top + height)
        windowMatrix.reset()
        // Four corners to four corners is exactly the homography the projection describes, and it is
        // the same plane the tap travels back through in Projection.toWindow.
        if (!windowMatrix.setPolyToPoly(src, 0, quad, 0, 4)) return false
        canvas.save()
        canvas.concat(windowMatrix)
        return true
    }

    override fun drawEquirect(id: String, yawDeg: Float, fovDeg: Float, dl: Float, dt: Float, dr: Float, db: Float) {
        val pano = loadEnv(id) ?: return
        val dstW = dr - dl
        val dstH = db - dt
        if (dstW <= 0f || dstH <= 0f) return
        val srcW = (pano.width * (fovDeg / 360f)).toInt().coerceIn(1, pano.width)
        var srcX = (((yawDeg / 360f) * pano.width + pano.width / 2f) - srcW / 2f).toInt()
        srcX = ((srcX % pano.width) + pano.width) % pano.width
        // The frame is drawn in strips so the rows can follow a rectilinear view instead of the
        // panorama's own row order; see Equirect.
        val vFov = Equirect.verticalFovDeg(fovDeg, dstW, dstH)
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        for (band in 0 until Equirect.BANDS) {
            val (rowTop, rowBottom) = Equirect.bandRows(band, Equirect.BANDS, vFov)
            val srcTop = (rowTop * pano.height).toInt().coerceIn(0, pano.height - 1)
            val srcBottom = (rowBottom * pano.height).toInt().coerceIn(srcTop + 1, pano.height)
            val bandTop = dt + dstH * band / Equirect.BANDS
            val bandBottom = dt + dstH * (band + 1) / Equirect.BANDS
            drawPanoBand(pano, srcX, srcW, srcTop, srcBottom, dl, bandTop, dr, bandBottom)
        }
    }

    /** One strip of the panorama, wrapped around the seam when the window crosses it. */
    private fun drawPanoBand(
        pano: Bitmap,
        srcX: Int,
        srcW: Int,
        srcTop: Int,
        srcBottom: Int,
        dl: Float,
        dt: Float,
        dr: Float,
        db: Float
    ) {
        val firstW = minOf(srcW, pano.width - srcX)
        val dstFirst = dl + (dr - dl) * (firstW.toFloat() / srcW)
        srcRect.set(srcX, srcTop, srcX + firstW, srcBottom)
        dstRect.set(dl, dt, dstFirst, db)
        canvas.drawBitmap(pano, srcRect, dstRect, paint)
        if (firstW < srcW) {
            val restW = srcW - firstW
            val dstRest = dstFirst + (dr - dl) * (restW.toFloat() / srcW)
            srcRect.set(0, srcTop, restW, srcBottom)
            dstRect.set(dstFirst, dt, dstRest, db)
            canvas.drawBitmap(pano, srcRect, dstRect, paint)
        }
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

    override fun fillRectGradientH(l: Float, t: Float, r: Float, b: Float, leftColor: Int, rightColor: Int) {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(l, 0f, r, 0f, leftColor, rightColor, Shader.TileMode.CLAMP)
        rect.set(l, t, r, b)
        canvas.drawRect(rect, paint)
        paint.shader = null
    }

    private fun loadEnv(id: String): Bitmap? {
        cache[id]?.let { return it }
        val manager = assets ?: return null
        return try {
            manager.open("envs/$id.jpg").use { stream ->
                BitmapFactory.decodeStream(stream)?.also { cache[id] = it }
            }
        } catch (error: Exception) {
            null
        }
    }

    private val cache = HashMap<String, Bitmap>()
    private val srcRect = Rect()
    private val dstRect = RectF()
}
