package ar.instinct.preview

import ar.instinct.core.Canvas2D
import ar.instinct.core.Equirect
import ar.instinct.core.TextAlign
import ar.instinct.core.TextWeight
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

    override fun strokeArc(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float, color: Int, width: Float) {
        g.color = color.toColor()
        g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Arc2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f, -startDeg, -sweepDeg, Arc2D.OPEN))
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

    /** Previews blur their own background image so the frost is visible off-device too. */
    var background: java.awt.image.BufferedImage? = null

    private var blurred: java.awt.image.BufferedImage? = null

    override fun drawFrostedBackdrop(l: Float, t: Float, r: Float, b: Float, radius: Float): Boolean {
        val source = background ?: return false
        val blur = blurred ?: blurOf(source).also { blurred = it }
        val scaleX = source.width / 576.0
        val scaleY = source.height / 1024.0
        val previous = g.clip
        g.clip = RoundRectangle2D.Float(l, t, r - l, b - t, radius * 2f, radius * 2f)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(
            blur,
            l.toInt(), t.toInt(), r.toInt(), b.toInt(),
            (l * scaleX).toInt(), (t * scaleY).toInt(), (r * scaleX).toInt(), (b * scaleY).toInt(), null
        )
        g.clip = previous
        return true
    }

    private fun blurOf(source: java.awt.image.BufferedImage): java.awt.image.BufferedImage {
        val small = java.awt.image.BufferedImage(72, 128, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val sg = small.createGraphics()
        sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        sg.drawImage(source, 0, 0, 72, 128, null)
        sg.dispose()
        val pixels = IntArray(72 * 128)
        small.getRGB(0, 0, 72, 128, pixels, 0, 72)
        boxBlur(pixels, 72, 128, 3, 3)
        small.setRGB(0, 0, 72, 128, pixels, 0, 72)
        return small
    }

    private fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        repeat(passes) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var r = 0; var g2 = 0; var b = 0; var n = 0
                    for (dy in -radius..radius) {
                        val yy = (y + dy).coerceIn(0, height - 1)
                        for (dx in -radius..radius) {
                            val xx = (x + dx).coerceIn(0, width - 1)
                            val c = pixels[yy * width + xx]
                            r += (c shr 16) and 0xFF; g2 += (c shr 8) and 0xFF; b += c and 0xFF; n++
                        }
                    }
                    pixels[y * width + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g2 / n) shl 8) or (b / n)
                }
            }
        }
    }

    override fun drawPackageIcon(packageName: String, cx: Float, cy: Float, radius: Float): Boolean {
        // Previews run on a desktop, so there are no device packages to read. Draw a neutral mark.
        g.color = Color(0xFF3A3A3E.toInt(), true)
        g.fill(Ellipse2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f))
        val initial = packageName.substringAfterLast('.').take(1).uppercase()
        val font = Font("DejaVu Sans", Font.BOLD, (radius * 0.9f).toInt())
        val layout = TextLayout(initial, font, g.fontRenderContext)
        g.color = Color.WHITE
        layout.draw(g, cx - layout.bounds.width.toFloat() / 2f, cy + layout.bounds.height.toFloat() / 3f)
        return true
    }

    override fun pushWindowTransform(left: Float, top: Float, width: Float, height: Float, tiltDeg: Float): Boolean =
        // AffineTransform cannot express a perspective divide. The preview is a layout aid, so it draws
        // the flat window and leaves the tilt to the device captures.
        false

    override fun drawEquirect(id: String, yawDeg: Float, fovDeg: Float, dl: Float, dt: Float, dr: Float, db: Float) {
        val pano = loadEnv(id) ?: return
        val dstW = dr - dl
        val dstH = db - dt
        if (dstW <= 0f || dstH <= 0f) return
        val srcW = (pano.width * (fovDeg / 360.0)).toInt().coerceIn(1, pano.width)
        var srcX = (((yawDeg / 360.0) * pano.width + pano.width / 2.0) - srcW / 2.0).toInt()
        srcX = ((srcX % pano.width) + pano.width) % pano.width
        // Strip by strip, so the rows follow a rectilinear view instead of the panorama's row order.
        val vFov = Equirect.verticalFovDeg(fovDeg, dstW, dstH)
        for (band in 0 until Equirect.BANDS) {
            val (rowTop, rowBottom) = Equirect.bandRows(band, Equirect.BANDS, vFov)
            val srcTop = (rowTop * pano.height).toInt().coerceIn(0, pano.height - 1)
            val srcBottom = (rowBottom * pano.height).toInt().coerceIn(srcTop + 1, pano.height)
            val bandTop = dt + dstH * band / Equirect.BANDS
            val bandBottom = dt + dstH * (band + 1) / Equirect.BANDS
            drawPanoBand(pano, srcX, srcW, srcTop, srcBottom, dl, bandTop, dr, bandBottom)
        }
    }

    private fun drawPanoBand(
        pano: java.awt.image.BufferedImage,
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
        g.drawImage(pano, dl.toInt(), dt.toInt(), dstFirst.toInt(), db.toInt(),
            srcX, srcTop, srcX + firstW, srcBottom, null)
        if (firstW < srcW) {
            val restW = srcW - firstW
            val dstRest = dstFirst + (dr - dl) * (restW.toFloat() / srcW)
            g.drawImage(pano, dstFirst.toInt(), dt.toInt(), dstRest.toInt(), db.toInt(),
                0, srcTop, restW, srcBottom, null)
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

    override fun fillRectGradientH(l: Float, t: Float, r: Float, b: Float, leftColor: Int, rightColor: Int) {
        val previous = g.paint
        g.paint = java.awt.GradientPaint(l, 0f, leftColor.toColor(), r, 0f, rightColor.toColor())
        g.fillRect(l.toInt(), t.toInt(), (r - l).toInt() + 1, (b - t).toInt() + 1)
        g.paint = previous
    }

    override fun text(s: String, x: Float, y: Float, sizePx: Float, color: Int, align: TextAlign, weight: TextWeight) {
        if (s.isEmpty()) return
        g.color = color.toColor()
        val layout = TextLayout(s, fontFor(sizePx, weight), g.fontRenderContext)
        val w = layout.bounds.width.toFloat()
        val dx = when (align) {
            TextAlign.LEFT -> 0f
            TextAlign.CENTER -> -w / 2f
            TextAlign.RIGHT -> -w
        }
        layout.draw(g, x + dx, y)
    }

    override fun measureText(s: String, sizePx: Float, weight: TextWeight): Float {
        if (s.isEmpty()) return 0f
        return TextLayout(s, fontFor(sizePx, weight), g.fontRenderContext).bounds.width.toFloat()
    }

    override fun textInk(s: String, sizePx: Float, weight: TextWeight): FloatArray {
        if (s.isEmpty()) return floatArrayOf(0f, 0f)
        val bounds = TextLayout(s, fontFor(sizePx, weight), g.fontRenderContext).bounds
        return floatArrayOf(bounds.y.toFloat(), (bounds.y + bounds.height).toFloat())
    }

    /**
     * The family the preview draws chrome text in. The reference's labels are Arabic, and the default
     * desktop face has no Arabic at all, so the preview asks for a real Arabic family and only falls
     * back to the logical sans when the machine has none.
     */
    private val chromeFamily: String? by lazy {
        val available = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            .availableFontFamilyNames.toHashSet()
        // Noto Naskh Arabic is what an Android phone draws Arabic in by default, so the preview asks
        // for the same face: a review image in a different family is not a review of the phone.
        listOf("Noto Naskh Arabic", "Noto Sans Arabic", "Noto Sans")
            .firstOrNull { it in available }
    }

    private val chromeFamilyMedium: String? by lazy {
        val available = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            .availableFontFamilyNames.toHashSet()
        listOf("Noto Naskh Arabic Medium", "Noto Naskh Arabic Semi Bold")
            .firstOrNull { it in available }
    }

    private fun fontFor(sizePx: Float, weight: TextWeight): Font {
        val size = sizePx.toInt().coerceAtLeast(1)
        if (weight == TextWeight.MEDIUM) {
            chromeFamilyMedium?.let { return Font(it, Font.PLAIN, size) }
        }
        val style = if (weight == TextWeight.MEDIUM) Font.BOLD else Font.PLAIN
        val family = chromeFamily
        return if (family != null) Font(family, style, size) else Font(Font.SANS_SERIF, style, size)
    }

    private fun Int.toColor(): Color = Color(
        (this shr 16) and 0xFF,
        (this shr 8) and 0xFF,
        this and 0xFF,
        (this ushr 24) and 0xFF
    )
}
