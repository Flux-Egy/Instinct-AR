package ar.instinct.core

enum class PanelKind { VIDEO, WEB, GAME, IMAGE }

enum class PillIcon { REWIND, PLAY, PAUSE, FORWARD, VOLUME, MUTE, EXPAND, COLLAPSE, CLOSE, BACK, RELOAD }

/**
 * A floating panel. Coordinates are in the reference frame's space (see Spec).
 * Chrome belongs to the panel: the control pill, the media bar, the handle bar and the corner bracket.
 */
data class Panel(
    val id: String,
    val kind: PanelKind,
    val centerX: Float,
    val centerY: Float,
    val width: Float = Spec.PANEL_DEFAULT_W,
    val height: Float = Spec.PANEL_DEFAULT_H,
    val focused: Boolean = false,
    val curved: Boolean = false,
    val barActive: Boolean = false,
    val handleGrabbed: Boolean = false,
    val showBracket: Boolean = true,
    val pillBelow: Boolean = false,
    val progress: Float = 0.35f,
    val playing: Boolean = true,
    val muted: Boolean = false,
    val title: String = "",
    /** When set, the phone shows real content (a web page or a video) inside this panel. */
    val contentUrl: String? = null,
    /**
     * When set, that installed app runs on a display of its own and this panel shows that display.
     * Android cannot move another app's window into a view, so the app keeps its own window and
     * renders onto a virtual display instead.
     */
    val contentPackage: String? = null
) {
    val left: Float get() = centerX - width / 2f
    val top: Float get() = centerY - height / 2f
    val right: Float get() = centerX + width / 2f
    val bottom: Float get() = centerY + height / 2f
    val aspect: Float get() = if (height == 0f) 1f else width / height

    /** The pill sits on the edge nearer the middle of the frame. */
    fun pillCenterY(): Float =
        if (pillBelow) bottom + Spec.CONTROL_PILL_H / 2f + 6f else top - Spec.CONTROL_PILL_H / 2f - 6f

    fun pillIcons(): List<PillIcon> =
        if (contentPackage != null) {
            // An app in a panel has no clip to scrub and no page to reload, so the pill carries only
            // what acts on the panel itself.
            listOf(PillIcon.EXPAND, PillIcon.COLLAPSE, PillIcon.CLOSE)
        } else when (kind) {
        PanelKind.WEB -> listOf(PillIcon.BACK, PillIcon.RELOAD, PillIcon.EXPAND, PillIcon.CLOSE)
        else -> listOf(
            PillIcon.REWIND,
            if (playing) PillIcon.PLAY else PillIcon.PAUSE,
            PillIcon.FORWARD,
            if (muted) PillIcon.MUTE else PillIcon.VOLUME,
            PillIcon.EXPAND,
            PillIcon.COLLAPSE,
            PillIcon.CLOSE
        )
    }
}

enum class TileGlyph {
    CHAT, WHATSAPP, NOTE, CAMERA, PLAY, PHOTOS, COMPASS, ASTERISK, SPARKLE, GAME_DARK, GAME_PUZZLE
}

data class LauncherTile(
    val id: String,
    val label: String,
    val glyph: TileGlyph,
    val fill: Int,
    val glyphColor: Int = Palette.GLYPH,
    /** When set, the tile shows that package's real launcher icon and opens the app. */
    val packageName: String? = null
)

data class LauncherPage(val tiles: List<LauncherTile>)

data class PalmButton(val cx: Float, val cy: Float, val launcherOpen: Boolean)

data class LauncherState(
    val pageIndex: Int = 0,
    val alpha: Float = 1f,
    val palm: PalmButton? = null,
    /** Tiles to show instead of the built-in catalogue, usually the user's real apps. */
    val tiles: List<LauncherTile>? = null
)

/**
 * Tile order matches 03 00:06 (row one: chat, WhatsApp, TikTok, Instagram, YouTube;
 * row two: photos, browser, asterisk assistant, sparkle assistant) and 05 00:00 for page two.
 * Brand marks are deliberately replaced by neutral glyphs of the same size and weight.
 */
object LauncherCatalog {
    private fun tile(id: String, label: String, glyph: TileGlyph, fill: Int, ink: Int = Palette.GLYPH) =
        LauncherTile(id, label, glyph, fill, ink)

    val pageOne = LauncherPage(
        listOf(
            tile("chat", "مساعد", TileGlyph.CHAT, 0xFFFFFFFF.toInt(), 0xFF111111.toInt()),
            tile("whatsapp", "واتساب", TileGlyph.WHATSAPP, 0xFF25D366.toInt()),
            tile("short", "فيديو قصير", TileGlyph.NOTE, 0xFF101010.toInt()),
            tile("photos-social", "صور", TileGlyph.CAMERA, 0xFFE1306C.toInt()),
            tile("video", "فيديو", TileGlyph.PLAY, 0xFFFFFFFF.toInt(), 0xFFE0342B.toInt()),
            tile("gallery", "المعرض", TileGlyph.PHOTOS, 0xFF2A2A2E.toInt()),
            tile("browser", "متصفح", TileGlyph.COMPASS, 0xFF2A2A2E.toInt()),
            tile("assistant", "مساعد ٢", TileGlyph.ASTERISK, 0xFFD97757.toInt()),
            tile("assistant2", "مساعد ٣", TileGlyph.SPARKLE, 0xFFFFFFFF.toInt(), 0xFF111111.toInt())
        )
    )

    val pageTwo = LauncherPage(
        listOf(
            tile("backrooms", "الممرات", TileGlyph.GAME_DARK, 0xFF1C1C1E.toInt()),
            tile("cubes", "مكعبات", TileGlyph.GAME_PUZZLE, 0xFF3A3A3C.toInt())
        )
    )

    val pages = listOf(pageOne, pageTwo)
}

enum class EnvGlyph { PHOTO, FILM, FRAME }

/**
 * One slot in the environment menu. [panorama] is the asset the slot draws its thumbnail from; the
 * two slots that have no panorama (the dark cinema and the live room) keep a drawn glyph.
 */
data class EnvOption(val id: String, val label: String, val glyph: EnvGlyph, val panorama: String? = null)

/** Labels and order from 03 00:34. */
object Environments {
    val options = listOf(
        EnvOption("beach", "شاطئ", EnvGlyph.PHOTO, panorama = "beach"),
        EnvOption("cinema", "سينما مظلمة", EnvGlyph.FILM),
        EnvOption("room", "الغرفة", EnvGlyph.FRAME),
        EnvOption("lounge", "صالة فخمة", EnvGlyph.PHOTO, panorama = "lounge"),
        EnvOption("stars", "ليلة النجوم", EnvGlyph.PHOTO, panorama = "stars"),
        EnvOption("lake", "بحيرة", EnvGlyph.PHOTO, panorama = "lake"),
        EnvOption("night-forest", "غابة الليل", EnvGlyph.PHOTO, panorama = "night-forest"),
        EnvOption("desert", "صحراء", EnvGlyph.PHOTO, panorama = "desert"),
        EnvOption("snow", "ثلج", EnvGlyph.PHOTO, panorama = "snow"),
        EnvOption("day-forest", "غابة النهار", EnvGlyph.PHOTO, panorama = "day-forest")
    )

    fun indexOf(id: String): Int = options.indexOfFirst { it.id == id }.coerceAtLeast(0)
}

data class CursorState(
    val visible: Boolean = true,
    val dwellProgress: Float = 0f,
    val targetActive: Boolean = false
)

/**
 * Hand overlay as drawn at 01 00:36-00:41: 21 joints, straight bones, a larger dot at the pinch
 * and a soft glow around it. Coordinates are reference-frame pixels.
 */
data class HandState(
    val joints: FloatArray,
    val bones: IntArray,
    val pinchIndex: Int = 4,
    val visible: Boolean = true,
    val glow: Boolean = true
) {
    init {
        require(joints.size % 2 == 0) { "joints must be x,y pairs" }
        require(bones.size % 2 == 0) { "bones must be index pairs" }
    }

    val jointCount: Int get() = joints.size / 2

    fun x(i: Int) = joints[i * 2]
    fun y(i: Int) = joints[i * 2 + 1]
    fun pinchX() = x(pinchIndex)
    fun pinchY() = y(pinchIndex)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HandState) return false
        return joints.contentEquals(other.joints) && bones.contentEquals(other.bones) &&
            pinchIndex == other.pinchIndex && visible == other.visible && glow == other.glow
    }

    override fun hashCode(): Int {
        var result = joints.contentHashCode()
        result = 31 * result + bones.contentHashCode()
        result = 31 * result + pinchIndex
        result = 31 * result + visible.hashCode()
        result = 31 * result + glow.hashCode()
        return result
    }

    companion object {
        /** Bone pairs for a 21-joint hand (MediaPipe ordering). */
        val DEFAULT_BONES = intArrayOf(
            0, 1, 1, 2, 2, 3, 3, 4,
            0, 5, 5, 6, 6, 7, 7, 8,
            5, 9, 9, 10, 10, 11, 11, 12,
            9, 13, 13, 14, 14, 15, 15, 16,
            13, 17, 17, 18, 18, 19, 19, 20,
            0, 17
        )

        /**
         * A right hand seen from the back, matching 01 00:36: fingers up and to the left,
         * thumb pinching toward the index tip at the handle bar.
         */
        fun referencePinchHand(cx: Float = 330f, cy: Float = 620f, scale: Float = 1f): HandState {
            val base = floatArrayOf(
                // wrist, thumb cmc, mcp, ip, tip
                0f, 0f,
                -38f, -18f,
                -66f, -44f,
                -78f, -74f,
                -92f, -100f,
                // index mcp, pip, dip, tip
                -22f, -92f,
                -28f, -140f,
                -34f, -176f,
                -44f, -206f,
                // middle
                4f, -96f,
                6f, -148f,
                8f, -186f,
                8f, -218f,
                // ring
                30f, -92f,
                38f, -140f,
                42f, -172f,
                44f, -198f,
                // little
                54f, -84f,
                66f, -122f,
                70f, -148f,
                72f, -168f
            )
            val scaled = FloatArray(base.size)
            for (i in base.indices step 2) {
                scaled[i] = cx + base[i] * scale
                scaled[i + 1] = cy + base[i + 1] * scale
            }
            return HandState(scaled, DEFAULT_BONES, pinchIndex = 4)
        }
    }
}

data class HudState(
    val hintLines: List<String> = emptyList(),
    val counter: String = "",
    val progress: Float? = null
)

data class Scene(
    val panels: List<Panel> = emptyList(),
    val launcher: LauncherState? = null,
    val cursor: CursorState? = null,
    val hand: HandState? = null,
    val hud: HudState? = null,
    val envMenu: Boolean = false,
    val envSelected: Int = 2,
    val vrMode: Boolean = false,
    val roomAlpha: Float = 1f,
    /** Environment slot from app/src/main/assets/envs, or null for the live camera room. */
    val environment: String? = null,
    val yawDeg: Float = 0f
) {
    /** Back to front: unfocused panels first, the addressed one last. */
    fun panelsInDrawOrder(): List<Panel> =
        panels.sortedBy { if (it.focused) 1 else 0 }
}
