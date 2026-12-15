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
 *
 * Two backgrounds are available:
 *  - default: a stand-in for the camera image (preview-only, not part of the app).
 *  - --env=<slot>: one of the licensed 360 panoramas in app/src/main/assets/envs, cropped to a
 *    70-degree window the way the app will show it.
 *
 * These are NOT device captures and prove nothing about runtime, latency or hand tracking.
 */
fun main(args: Array<String>) {
    val flat = args.contains("--flat")
    val envSlot = args.firstOrNull { it.startsWith("--env=") }?.substringAfter("=")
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
        val img = BufferedImage(576, 1024, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        if (envSlot == null) drawRoomStandIn(g)
        val effective = if (envSlot != null) scene.copy(environment = envSlot) else scene
        val awt = AwtPainter(g)
        awt.background = backgroundFor(envSlot)
        painter.paint(awt, effective, 576f, 1024f)
        g.dispose()
        val file = File(outDir, "$name.png")
        ImageIO.write(img, "png", file)
        println("wrote ${file.absolutePath}")
    }
}

/** The same background the painter draws, kept as an image so frosted glass has something to blur. */
private fun backgroundFor(envSlot: String?): BufferedImage {
    val bg = BufferedImage(576, 1024, BufferedImage.TYPE_INT_RGB)
    val g = bg.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    if (envSlot == null) drawRoomStandIn(g) else drawEnvironment(g, envSlot)
    g.dispose()
    return bg
}

/** Crops a 70-degree window out of an equirectangular panorama and fills the 9:16 frame with it. */
private fun drawEnvironment(g: java.awt.Graphics2D, slot: String) {
    // Gradle runs this module from preview/, so try both the module dir and the repo root.
    val candidates = listOf(
        File("app/src/main/assets/envs/$slot.jpg"),
        File("../app/src/main/assets/envs/$slot.jpg")
    )
    val file = candidates.firstOrNull { it.exists() }
    if (file == null) {
        println("missing environment asset: $slot (looked in ${candidates.joinToString { it.path }})")
        drawRoomStandIn(g)
        return
    }
    val pano = ImageIO.read(file)
    val srcW = (pano.width * (70.0 / 360.0)).toInt().coerceAtLeast(1)
    val srcH = (srcW * 1024.0 / 576.0).toInt().coerceAtMost(pano.height)
    val srcX = ((pano.width - srcW) / 2)
    val srcY = ((pano.height - srcH) * 0.45).toInt().coerceAtLeast(0)
    g.drawImage(pano, 0, 0, 576, 1024, srcX, srcY, srcX + srcW, srcY + srcH, null)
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
