package ar.instinct.preview

import ar.instinct.core.Fixtures
import ar.instinct.core.ScenePainter
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders the app's own scene painter to PNGs so the design can be checked without a phone.
 *
 * Two backgrounds are available:
 *  - default: a stand-in for the camera image (preview-only, not part of the app).
 *  - --env=<slot>: one of the licensed 360 panoramas in app/src/main/assets/envs, cropped to a
 *    70-degree window the way the app will show it.
 *
 * `--size=1080x1920` renders at a phone's pixel size instead of the reference frame's 576 x 1024; the
 * painter scales itself by width / 576, so this is the same drawing at a device's resolution and is
 * what the review sheets are made from.
 *
 * These are NOT device captures and prove nothing about runtime, latency or hand tracking.
 */
fun main(args: Array<String>) {
    val flat = args.contains("--flat")
    val envSlot = args.firstOrNull { it.startsWith("--env=") }?.substringAfter("=")
    val (outW, outH) = args.firstOrNull { it.startsWith("--size=") }
        ?.substringAfter("=")
        ?.split("x")
        ?.mapNotNull { it.toIntOrNull() }
        ?.takeIf { it.size == 2 }
        ?.let { it[0] to it[1] }
        ?: (576 to 1024)
    val outDir = File(
        when {
            args.any { !it.startsWith("--") } -> args.first { !it.startsWith("--") }
            envSlot != null -> "preview-out-env-$envSlot"
            flat -> "preview-out-flat"
            else -> "preview-out"
        }
    )
    outDir.mkdirs()
    val painter = ScenePainter(glassEnabled = !flat)

    val scenes = if (envSlot != null) {
        Fixtures.all.filterKeys { it in setOf("launcher", "panels", "dwell", "hud", "hand") }
    } else {
        Fixtures.all
    }

    for ((name, scene) in scenes) {
        val img = BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        if (envSlot == null) drawRoomStandIn(g, outW, outH)
        val effective = if (envSlot != null) scene.copy(environment = envSlot) else scene
        val awt = AwtPainter(g)
        awt.background = backgroundFor(envSlot, outW, outH)
        painter.paint(awt, effective, outW.toFloat(), outH.toFloat())
        g.dispose()
        val file = File(outDir, "$name.png")
        ImageIO.write(img, "png", file)
        println("wrote ${file.absolutePath}")
    }
}

/** The same background the painter draws, kept as an image so frosted glass has something to blur. */
private fun backgroundFor(envSlot: String?, w: Int, h: Int): BufferedImage {
    val bg = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = bg.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    if (envSlot == null) drawRoomStandIn(g, w, h) else drawEnvironment(g, envSlot, w, h)
    g.dispose()
    return bg
}

/** Crops a 70-degree window out of an equirectangular panorama and fills the 9:16 frame with it. */
private fun drawEnvironment(g: java.awt.Graphics2D, slot: String, w: Int, h: Int) {
    // Gradle runs this module from preview/, so try both the module dir and the repo root.
    val candidates = listOf(
        File("app/src/main/assets/envs/$slot.jpg"),
        File("../app/src/main/assets/envs/$slot.jpg")
    )
    val file = candidates.firstOrNull { it.exists() }
    if (file == null) {
        println("missing environment asset: $slot (looked in ${candidates.joinToString { it.path }})")
        drawRoomStandIn(g, w, h)
        return
    }
    val pano = ImageIO.read(file)
    val srcW = (pano.width * (70.0 / 360.0)).toInt().coerceAtLeast(1)
    val srcH = (srcW * h.toDouble() / w.toDouble()).toInt().coerceAtMost(pano.height)
    val srcX = ((pano.width - srcW) / 2)
    val srcY = ((pano.height - srcH) * 0.45).toInt().coerceAtLeast(0)
    g.drawImage(pano, 0, 0, w, h, srcX, srcY, srcX + srcW, srcY + srcH, null)
}

/**
 * A stand-in for the camera image: a dim room with a bright window, a desk and a chair, only so the
 * chrome has a real photographic problem to solve (a bright patch, a dark patch, a busy edge).
 *
 * It is preview-only scenery and never ships. It used to be six grey columns on a white band, which
 * read as a broken layout in every review image and made the chrome impossible to judge.
 */
private fun drawRoomStandIn(g: java.awt.Graphics2D, w: Int, h: Int) {
    val sx = w / 576f
    val sy = h / 1024f
    fun x(v: Float) = v * sx
    fun y(v: Float) = v * sy

    // Wall: a warm mid-tone, the hardest case for chrome, because white labels and dark glass both
    // have to survive it.
    g.paint = GradientPaint(0f, 0f, Color(0x7A7264), 0f, y(1024f), Color(0x4E4941))
    g.fillRect(0, 0, w, h)

    // Window on the left: the bright patch the frosted chrome has to survive.
    g.paint = GradientPaint(x(40f), y(120f), Color(0xD8E6F2), x(40f), y(520f), Color(0x93AFC4))
    g.fill(RoundRectangle2D.Float(x(40f), y(120f), x(210f), y(400f), x(10f), y(10f)))
    g.color = Color(0x2B2926)
    g.stroke = BasicStroke(x(9f))
    g.draw(RoundRectangle2D.Float(x(40f), y(120f), x(210f), y(400f), x(10f), y(10f)))
    g.drawLine(x(145f).toInt(), y(120f).toInt(), x(145f).toInt(), y(520f).toInt())
    g.drawLine(x(40f).toInt(), y(320f).toInt(), x(250f).toInt(), y(320f).toInt())

    // Curtain on the right of the window.
    g.color = Color(0x6E6656)
    g.fill(RoundRectangle2D.Float(x(250f), y(90f), x(70f), y(470f), x(20f), y(20f)))

    // Desk across the lower third, with a laptop and a mug.
    g.color = Color(0x8A7256)
    g.fillRect(0, y(690f).toInt(), w, y(46f).toInt())
    g.color = Color(0x5C4A38)
    g.fillRect(0, y(736f).toInt(), w, y(288f).toInt())
    g.color = Color(0x2C2C30)
    g.fill(RoundRectangle2D.Float(x(300f), y(560f), x(230f), y(130f), x(8f), y(8f)))
    g.color = Color(0x4A4A52)
    g.fill(RoundRectangle2D.Float(x(292f), y(686f), x(246f), y(12f), x(4f), y(4f)))
    g.color = Color(0xB9B3A8)
    g.fill(Ellipse2D.Float(x(120f), y(640f), x(46f), y(46f)))

    // A dark chair back at the bottom right, so the lower chrome sits on something dark too.
    g.color = Color(0x2A2724)
    g.fill(RoundRectangle2D.Float(x(360f), y(800f), x(210f), y(230f), x(40f), y(40f)))

    // Vignette: the corners of a real camera frame are always a little darker.
    val vignette = RadialGradientPaint(
        w / 2f, h / 2f, (w * 0.78f),
        floatArrayOf(0f, 1f),
        arrayOf(Color(0, 0, 0, 0), Color(0, 0, 0, 90))
    )
    g.paint = vignette
    g.fillRect(0, 0, w, h)
}
