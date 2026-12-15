package ar.instinct.core

/**
 * Colours read from the reference frames (576 x 1024, 01.mp4 to 07.mp4).
 * Values are ARGB ints so both the Android canvas and the desktop preview use the same numbers.
 */
object Palette {
    const val CHROME_FILL = 0x8C141416.toInt()
    const val CHROME_FILL_STRONG = 0xB3141416.toInt()
    const val CHROME_FILL_SOFT = 0x66141416
    const val GLYPH = 0xFFFFFFFF.toInt()
    const val GLYPH_DIM = 0xD9FFFFFF.toInt()
    const val ACCENT = 0xFF2F7BFF.toInt()
    const val BAR_IDLE = 0xFFFFFFFF.toInt()
    const val GRAB_TINT = 0x99FF8FA3.toInt()
    const val DANGER = 0xFFFF3B30.toInt()
    const val CONTENT_WHITE = 0xFFFFFFFF.toInt()
    const val CONTENT_EDGE = 0x33FFFFFF
    const val SELECTION = 0xFFFFFFFF.toInt()
    const val HUD_FILL = 0xA62A2A2E.toInt()
    const val HUD_FILL_STRONG = 0xCC1E1E22.toInt()
    const val OVERLAY = 0xE6FFFFFF.toInt()
    const val OVERLAY_SOFT = 0x66FFFFFF
    const val BLACK = 0xFF000000.toInt()
    const val UNFOCUSED_SCRIM = 0x1A000000
}

enum class TextAlign { LEFT, CENTER, RIGHT }

/**
 * The drawing surface the scene painter needs. Implemented by android.graphics.Canvas on the phone
 * and by java.awt.Graphics2D in the desktop preview, so the preview exercises the same painting code.
 */
interface Canvas2D {
    fun save()
    fun restore()
    fun translate(dx: Float, dy: Float)
    fun scale(sx: Float, sy: Float)
    fun clipRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float)
    fun fillRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int)
    fun strokeRoundRect(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int, width: Float)
    fun fillCircle(cx: Float, cy: Float, radius: Float, color: Int)
    fun strokeCircle(cx: Float, cy: Float, radius: Float, color: Int, width: Float)
    fun fillPie(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float, color: Int)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float)
    fun polyline(points: FloatArray, color: Int, width: Float)
    fun fillPolygon(points: FloatArray, color: Int)
    /** Draws a blurred copy of what is behind the chrome, clipped to the shape. False when unavailable. */
    fun drawFrostedBackdrop(l: Float, t: Float, r: Float, b: Float, radius: Float): Boolean
    /** Draws a package's real launcher icon, clipped to a circle. Returns false when unavailable. */
    fun drawPackageIcon(packageName: String, cx: Float, cy: Float, radius: Float): Boolean
    /** Draws a 360 equirectangular panorama as a window of [fovDeg] degrees centred on [yawDeg]. */
    fun drawEquirect(id: String, yawDeg: Float, fovDeg: Float, dl: Float, dt: Float, dr: Float, db: Float)
    fun fillRoundRectGradient(l: Float, t: Float, r: Float, b: Float, radius: Float, topColor: Int, bottomColor: Int)
    /** Fills a rectangle with a left-to-right two-colour gradient, used for the panel curvature shading. */
    fun fillRectGradientH(l: Float, t: Float, r: Float, b: Float, leftColor: Int, rightColor: Int)
    fun text(s: String, x: Float, y: Float, sizePx: Float, color: Int, align: TextAlign)
    fun measureText(s: String, sizePx: Float): Float
}

/**
 * Every dimension here is in the reference frame's pixel space (576 wide).
 * ScenePainter scales by viewWidth / REF_W, so these are proportions, not dp.
 * Source: docs/UI-SPEC.md, section 2, 4, 5, 6, 7 and 10.
 */
object Spec {
    const val REF_W = 576f
    const val REF_H = 1024f

    // Panel and chrome
    const val PANEL_RADIUS = 12f
    const val PANEL_DEFAULT_W = 415f
    const val PANEL_DEFAULT_H = 560f
    const val PANEL_GAP = 35f
    const val CONTROL_PILL_W = 205f
    const val CONTROL_PILL_H = 36f
    const val CONTROL_GLYPH = 20f
    const val CONTROL_PITCH = 32f
    const val PLAY_CIRCLE = 25f
    const val MEDIA_BAR_W = 200f
    const val MEDIA_BAR_H = 6f
    const val MEDIA_KNOB = 26f
    const val HANDLE_W = 120f
    const val HANDLE_H = 6f
    const val BRACKET_ARM = 26f
    const val BRACKET_STROKE = 2f
    /** How dark the panel shading gets at its vertical edges, i.e. how strongly it reads as curved. */
    const val CURVATURE_SHADE = 0.34f

    // Launcher
    const val TOP_PILL_W = 120f
    const val TOP_PILL_H = 29f
    const val TOP_PILL_Y = 258f
    const val ICON_D = 44f
    const val ICON_PITCH_X = 66f
    const val ICON_PITCH_Y = 100f
    const val ICON_ROW1_Y = 370f
    const val ICON_ROW2_Y = 470f
    const val ICON_LABEL = 20f
    const val ICON_LABEL_GAP = 12f
    const val ACTION_PILL_W = 132f
    const val ACTION_PILL_H = 30f
    const val ACTION_PILL_Y = 570f
    /** Label size for the launcher's action pills; Arabic must stay legible on a 1080-wide phone. */
    const val ACTION_LABEL = 18f
    const val PALM_BUTTON = 34f

    // Cursor and dwell
    const val CURSOR_D = 19f
    const val CURSOR_STROKE = 2f
    const val DWELL_MS = 1900L

    // Hand overlay
    const val JOINT_D = 7f
    const val FINGERTIP_D = 9f
    const val BONE_W = 2f
    const val PINCH_DOT = 14f
    const val PINCH_GLOW = 34f

    // Environment menu
    const val ENV_THUMB = 55f
    const val ENV_PITCH = 66f
    const val ENV_PILL_W = 120f
    const val ENV_PILL_H = 34f
    const val ENV_LABEL = 17f
    const val ENV_ROW1_Y = 420f
    const val ENV_ROW2_Y = 520f
    const val ENV_LEFT = 20f

    // HUD
    const val HUD_HINT_W = 255f
    const val HUD_HINT_Y = 100f
    const val HUD_HINT_PAD = 12f
    const val HUD_TEXT = 18f
    const val HUD_COUNTER_W = 85f
    const val HUD_COUNTER_H = 24f
    const val HUD_COUNTER_Y = 962f

    // VR mode
    const val VR_VIEW_W = 219f
    const val VR_VIEW_H = 245f
    const val VR_GAP = 29f
    const val VR_VIEW_RADIUS = 18f

    const val MIN_PANEL_W = 160f
    const val MIN_PANEL_H = 120f
}
