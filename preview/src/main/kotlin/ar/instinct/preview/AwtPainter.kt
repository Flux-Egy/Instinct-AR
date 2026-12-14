package ar.instinct.preview

import ar.instinct.core.Canvas2D
import ar.instinct.core.TextAlign
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.font.TextLayout
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D

/**
 * Java2D implementation of the core drawing surface. It exists so the desktop preview runs the same
 * ScenePainter the phone runs, which is what makes the preview useful as visual evidence.
 */
class AwtPainter(private val g: Graphics2D) : Canvas2D {

    private data class State(val transform: java.awt.geom.AffineTransform, val clip: Shape?)

    private val stack = ArrayDeque<State>()

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    }

    override fun save() {
        stack.addLast(State(g.transform, g.clip))
    }

    override fun restore() {
        val s = stack.removeLastOrNull() ?: return
        g.transform = s.transform
        g.clip = s.clip
    }

    override fun translate(dx: Float, dy: Float) {
        g.translate(dx.toDouble(), dy.toDouble())
    }

    override fun scale(sx: Float, sy: Float) {
        g.scale(sx.toDouble(), sy.toDouble())
    }

    override fun clipRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float) {
        val shape = RoundRectangle2D.Float(l, t, r - l, b - t, radius * 2f, radius * 2f)
        g.clip = if (g.clip == null) shape else g.clip.let { java.awt.geom.Area(it).apply { intersect(java.awt.geom.Area(shape)) } }
    }

    override fun fillRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) {
        g.color = color.toColor()
        g.fill(RoundRectangle2D.Float(l, t, r - l, b - t, radius * 2f, radius * 2f))
    }

    override fun strokeRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int, width: Float) {
        g.color = color.toColor()
        g.stroke = BasicStroke(width)
        g.draw(RoundRectangle2D.Float(l, t, r - l, b - t, radius * 2f, radius * 2f))
    }

    override fun fillCircle(cx: Float, cy: Float, radius: Float, color: Int) {
        g.color = color.toColor()
        g.fill(Ellipse2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f))
    }

    override fun strokeCircle(cx: Float, cy: Float, radius: Float, color: Int, width: Float) {
        g.color = color.toColor()
        g.stroke = BasicStroke(width)
        g.draw(Ellipse2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f))
    }

    override fun fillPie(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float, color: Int) {
        g.color = color.toColor()
        g.fill(Arc2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f, -startDeg, -sweepDeg, Arc2D.PIE))
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        g.color = color.toColor()
        g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(java.awt.geom.Line2D.Float(x1, y1, x2, y2))
    }

    override fun polyline(points: FloatArray, color: Int, width: Float) {
        if (points.size < 4) return
        g.color = color.toColor()
        g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val path = Path2D.Float()
        path.moveTo(points[0], points[1])
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(points[i], points[i + 1])
            i += 2
        }
        g.draw(path)
    }

    override fun fillPolygon(points: FloatArray, color: Int) {
        if (points.size < 6) return
        g.color = color.toColor()
        val path = Path2D.Float()
        path.moveTo(points[0], points[1])
        var i = 2
        while (i + 1 < points.size) {
            path.lineTo(points[i], points[i + 1])
            i += 2
        }
        path.closePath()
        g.fill(path)
    }

    override fun drawEquirect(id: String, yawDeg: Float, fovDeg: Float, dl: Float, dt: Float, dr: Float, db: Float) {
        val pano = loadEnv(id) ?: return
        val srcW = (pano.width * (fovDeg / 360.0)).toInt().coerceAtLeast(1)
        val srcH = (srcW * ((db - dt) / (dr - dl))).toInt().coerceAtMost(pano.height)
        val srcY = ((pano.height - srcH) * 0.45).toInt().coerceAtLeast(0)
        var srcX = (((yawDeg / 360.0) * pano.width + pano.width / 2.0) - srcW / 2.0).toInt()
        srcX = ((srcX % pano.width) + pano.width) % pano.width
        val firstW = minOf(srcW, pano.width - srcX)
        val dstFirst = dl + (dr - dl) * (firstW.toFloat() / srcW)
        g.drawImage(pano, dl.toInt(), dt.toInt(), dstFirst.toInt(), db.toInt(),
            srcX, srcY, srcX + firstW, srcY + srcH, null)
        if (firstW < srcW) {
            val restW = srcW - firstW
            val dstRest = dstFirst + (dr - dl) * (restW.toFloat() / srcW)
            g.drawImage(pano, dstFirst.toInt(), dt.toInt(), dstRest.toInt(), db.toInt(),
                0, srcY, restW, srcY + srcH, null)
        }
    }

    private fun loadEnv(id: String): java.awt.image.BufferedImage? {
        cache[id]?.let { return it }
        val candidates = listOf(
            java.io.File("app/src/main/assets/envs/$id.jpg"),
            java.io.File("../app/src/main/assets/envs/$id.jpg")
        )
        val file = candidates.firstOrNull { it.exists() } ?: return null
        val img = javax.imageio.ImageIO.read(file) ?: return null
        cache[id] = img
        return img
    }

    private val cache = HashMap<String, java.awt.image.BufferedImage>()

    override fun fillRoundRectGradient(l: Float, t: Float, r: Float, b: Float, radius: Float, topColor: Int, bottomColor: Int) {
        val previous = g.paint
        g.paint = java.awt.GradientPaint(0f, t, topColor.toColor(), 0f, b, bottomColor.toColor())
        g.fill(RoundRectangle2D.Float(l, t, r - l, b - t, radius * 2f, radius * 2f))
        g.paint = previous
    }

    override fun text(s: String, x: Float, y: Float, sizePx: Float, color: Int, align: TextAlign) {
        if (s.isEmpty()) return
        g.color = color.toColor()
        val font = Font("DejaVu Sans", Font.PLAIN, sizePx.toInt().coerceAtLeast(1))
        val layout = TextLayout(s, font, g.fontRenderContext)
        val w = layout.bounds.width.toFloat()
        val dx = when (align) {
            TextAlign.LEFT -> 0f
            TextAlign.CENTER -> -w / 2f
            TextAlign.RIGHT -> -w
        }
        layout.draw(g, x + dx, y)
    }

    override fun measureText(s: String, sizePx: Float): Float {
        if (s.isEmpty()) return 0f
        val font = Font("DejaVu Sans", Font.PLAIN, sizePx.toInt().coerceAtLeast(1))
        return TextLayout(s, font, g.fontRenderContext).bounds.width.toFloat()
    }

    private fun Int.toColor(): Color = Color(
        (this shr 16) and 0xFF,
        (this shr 8) and 0xFF,
        this and 0xFF,
        (this ushr 24) and 0xFF
    )
}
