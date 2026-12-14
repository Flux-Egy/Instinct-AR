package ar.instinct.preview

import ar.instinct.core.Fixtures
import ar.instinct.core.ScenePainter
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders the app's own scene painter to PNGs so the design can be checked without a phone.
 * The room behind the panels is a stand-in for the camera image: it is preview-only and is not part
 * of the app. These are NOT device captures and prove nothing about runtime, latency or hand tracking.
 */
fun main(args: Array<String>) {
    val outDir = File(if (args.isNotEmpty()) args[0] else "preview-out")
    outDir.mkdirs()
    val painter = ScenePainter()

    for ((name, scene) in Fixtures.all) {
        val img = BufferedImage(576, 1024, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        drawRoomStandIn(g)
        painter.paint(AwtPainter(g), scene, 576f, 1024f)
        g.dispose()
        val file = File(outDir, "$name.png")
        ImageIO.write(img, "png", file)
        println("wrote ${file.absolutePath}")
    }
}

/** A stand-in for the camera image, only so panels have something to sit against in previews. */
private fun drawRoomStandIn(g: java.awt.Graphics2D) {
    g.paint = GradientPaint(0f, 0f, Color(0xD9D2C4), 0f, 1024f, Color(0x8A8578))
    g.fillRect(0, 0, 576, 1024)
    g.color = Color(0xC9C0AE)
    for (i in 0 until 6) {
        val x = 20 + i * 100
        g.fill(RoundRectangle2D.Float(x.toFloat(), 0f, 46f, 760f, 20f, 20f))
    }
    g.color = Color(0xF2F2EF)
    g.fill(RoundRectangle2D.Float(0f, 760f, 576f, 264f, 6f, 6f))
    g.color = Color(0x1E8A6E)
    g.fill(RoundRectangle2D.Float(0f, 900f, 576f, 124f, 4f, 4f))
    g.color = Color(0x1A1A1A)
    g.fill(RoundRectangle2D.Float(10f, 930f, 430f, 90f, 8f, 8f))
}
