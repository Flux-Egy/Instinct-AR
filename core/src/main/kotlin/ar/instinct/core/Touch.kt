package ar.instinct.core

import kotlin.math.max

/**
 * Where a finger can land, in reference-frame pixels.
 *
 * The interface is drawn in a 576 x 1024 frame and was sized for gaze and hand tracking, so several
 * controls are thinner than a fingertip: an action pill is 30 px tall, which is 21 dp on a 411 dp
 * phone. Nothing painted changes here. Every control gets a hit box grown around the pixels it is
 * drawn on until it is at least 48 dp across, and the box that wins a touch is the highest-priority
 * one, then the one nearest the finger. The painted rectangle is kept beside the hit box so a press
 * can be drawn on the control itself rather than on the invisible margin around it.
 */
data class TouchTarget(
    val id: String,
    val kind: Kind,
    val hitLeft: Float,
    val hitTop: Float,
    val hitRight: Float,
    val hitBottom: Float,
    val paintLeft: Float,
    val paintTop: Float,
    val paintRight: Float,
    val paintBottom: Float,
    val priority: Int
) {
    enum class Kind {
        TILE,
        TOP_GLYPH,
        ACTION_PILL,
        PAGE_ARROW,
        PALM,
        ENV_SLOT,
        ENV_DISMISS,
        PANEL_PILL_GLYPH,
        PANEL_CORNER,
        PANEL_HANDLE,
        PANEL_MEDIA_BAR,
        PANEL_BODY
    }

    val hitWidth: Float get() = hitRight - hitLeft
    val hitHeight: Float get() = hitBottom - hitTop
    val paintWidth: Float get() = paintRight - paintLeft
    val paintHeight: Float get() = paintBottom - paintTop
    val paintCx: Float get() = (paintLeft + paintRight) / 2f
    val paintCy: Float get() = (paintTop + paintBottom) / 2f

    /** A segment is one glyph inside a pill: its width stays the glyph's cell, only its band grows. */
    val isSegment: Boolean
        get() = kind == Kind.PANEL_PILL_GLYPH || kind == Kind.TOP_GLYPH

    fun contains(x: Float, y: Float): Boolean =
        x >= hitLeft && x <= hitRight && y >= hitTop && y <= hitBottom

    fun distanceSquared(x: Float, y: Float): Float {
        val dx = x - paintCx
        val dy = y - paintCy
        return dx * dx + dy * dy
    }
}

object Touch {

    /** The smallest box a finger hits reliably; Material's minimum touch target. */
    const val MIN_TARGET_DP = 48f

    const val PRIORITY_SEGMENT = 100
    const val PRIORITY_MEDIA_BAR = 95
    const val PRIORITY_CORNER = 90
    const val PRIORITY_HANDLE = 85
    const val PRIORITY_CONTROL = 70
    const val PRIORITY_ARROW = 65
    const val PRIORITY_PALM = 60
    const val PRIORITY_TILE = 50
    const val PRIORITY_BODY = 10
    const val PRIORITY_DISMISS = 1

    /**
     * How many reference pixels one dp is worth on a frame [widthDp] dp wide. The frame is 576
     * reference pixels across whatever the device is, so a 411 dp phone spends 1.4 reference pixels
     * per dp and needs a 67 px box for 48 dp, while a 576 dp frame needs only 48.
     */
    fun minTargetRef(widthDp: Float): Float =
        MIN_TARGET_DP * Spec.REF_W / max(1f, widthDp)

    /** The panel a chrome target belongs to, or null for a launcher target. */
    fun panelIdOf(id: String): String? =
        if (id.startsWith("panel:")) id.removePrefix("panel:").substringBeforeLast(':') else null

    /** The glyph a panel pill target stands for. */
    fun pillIconOf(id: String): PillIcon? {
        if (!id.startsWith("panel:")) return null
        val name = id.substringAfterLast(':')
        return PillIcon.values().firstOrNull { it.name == name }
    }

    fun targets(scene: Scene, minRef: Float): List<TouchTarget> {
        val out = ArrayList<TouchTarget>(40)
        if (scene.envMenu) {
            // The menu owns the frame while it is open: a slot picks, anything else closes it.
            out.add(
                box(
                    "env:dismiss", TouchTarget.Kind.ENV_DISMISS,
                    Spec.REF_W / 2f, Spec.REF_H / 2f, Spec.REF_W / 2f, Spec.REF_H / 2f,
                    minRef, PRIORITY_DISMISS, segment = true
                )
            )
            Environments.options.forEachIndexed { index, option ->
                val row = index / 5
                val col = index % 5
                val cx = Spec.ENV_LEFT + Spec.ENV_THUMB / 2f + col * Spec.ENV_PITCH
                val cy = if (row == 0) Spec.ENV_ROW1_Y else Spec.ENV_ROW2_Y
                out.add(
                    box(
                        "env:${option.id}", TouchTarget.Kind.ENV_SLOT, cx, cy,
                        Spec.ENV_THUMB / 2f, Spec.ENV_THUMB / 2f, minRef, PRIORITY_SEGMENT,
                        hitHalfW = Spec.ENV_PITCH / 2f, hitHalfH = 50f
                    )
                )
            }
            return out
        }
        val launcher = scene.launcher
        val launcherOpen = (launcher?.alpha ?: 0f) > 0.5f
        // A panel is not drawn while the launcher is open, so it must not be touchable either.
        if (!launcherOpen) addPanels(scene, minRef, out)
        if (launcher != null) {
            if (launcherOpen) addLauncher(launcher, minRef, out)
            // The palm button stays lit and tappable while the launcher is closed: it is the only way back.
            launcher.palm?.let { palm ->
                out.add(
                    box(
                        "palm", TouchTarget.Kind.PALM, palm.cx, palm.cy,
                        Spec.PALM_BUTTON / 2f, Spec.PALM_BUTTON / 2f, minRef, PRIORITY_PALM
                    )
                )
            }
        }
        return out
    }

    fun hit(scene: Scene, x: Float, y: Float, minRef: Float): TouchTarget? {
        var best: TouchTarget? = null
        var bestDistance = Float.MAX_VALUE
        for (target in targets(scene, minRef)) {
            if (!target.contains(x, y)) continue
            val current = best
            val distance = target.distanceSquared(x, y)
            if (current == null || target.priority > current.priority ||
                (target.priority == current.priority && distance < bestDistance)
            ) {
                best = target
                bestDistance = distance
            }
        }
        return best
    }

    private fun addLauncher(state: LauncherState, minRef: Float, out: MutableList<TouchTarget>) {
        val gx = Spec.REF_W / 2f
        // The middle glyph opens the environment menu and the right one the list of the user's apps.
        // The left glyph is drawn only (docs/LIMITS.md), so it has no target: an honest dead mark
        // rather than an invisible box that would steal the tap meant for its neighbour.
        out.add(
            box(
                "top:env", TouchTarget.Kind.TOP_GLYPH, gx, Spec.TOP_PILL_Y,
                17f, Spec.TOP_PILL_H / 2f, minRef, PRIORITY_CONTROL, segment = true
            )
        )
        out.add(
            box(
                "top:apps", TouchTarget.Kind.TOP_GLYPH, gx + 34f, Spec.TOP_PILL_Y,
                17f, Spec.TOP_PILL_H / 2f, minRef, PRIORITY_CONTROL, segment = true
            )
        )

        val gap = 12f
        val totalW = Spec.ACTION_PILL_W * 3f + gap * 2f
        val startX = Spec.REF_W / 2f - totalW / 2f
        val pills = listOf("pill:exit", "pill:arrange", "pill:open")
        pills.forEachIndexed { index, id ->
            val left = startX + (Spec.ACTION_PILL_W + gap) * index
            out.add(
                box(
                    id, TouchTarget.Kind.ACTION_PILL,
                    left + Spec.ACTION_PILL_W / 2f, Spec.ACTION_PILL_Y,
                    Spec.ACTION_PILL_W / 2f, Spec.ACTION_PILL_H / 2f,
                    minRef, PRIORITY_CONTROL
                )
            )
        }
        out.add(
            box(
                "arrow:next", TouchTarget.Kind.PAGE_ARROW,
                Spec.REF_W / 2f + totalW / 2f + 22f, Spec.ACTION_PILL_Y,
                14f, 14f, minRef, PRIORITY_ARROW
            )
        )

        val page = state.tiles?.let { LauncherPage(it) }
            ?: LauncherCatalog.pages[state.pageIndex.coerceIn(0, LauncherCatalog.pages.size - 1)]
        val slots = Gestures.launcherSlots(page.tiles.size)
        page.tiles.indices.forEach { index ->
            val (x, y) = slots[index]
            out.add(
                box(
                    "tile:$index", TouchTarget.Kind.TILE, x, y,
                    Spec.ICON_D / 2f, Spec.ICON_D / 2f, minRef, PRIORITY_TILE,
                    hitHalfW = Spec.ICON_PITCH_X / 2f, hitHalfH = Spec.ICON_PITCH_Y / 2f
                )
            )
        }
    }

    private fun addPanels(scene: Scene, minRef: Float, out: MutableList<TouchTarget>) {
        for (panel in scene.panels) {
            val icons = panel.pillIcons()
            val pillCy = panel.pillCenterY()
            val pillLeft = panel.centerX - Spec.CONTROL_PILL_W / 2f
            val pitch = (Spec.CONTROL_PILL_W - 28f) / (icons.size - 1).coerceAtLeast(1)
            icons.forEachIndexed { index, icon ->
                out.add(
                    box(
                        "panel:${panel.id}:${icon.name}", TouchTarget.Kind.PANEL_PILL_GLYPH,
                        pillLeft + 14f + pitch * index, pillCy,
                        pitch / 2f, Spec.CONTROL_PILL_H / 2f,
                        minRef, PRIORITY_SEGMENT, segment = true
                    )
                )
            }
            out.add(
                box(
                    "panel:${panel.id}:corner", TouchTarget.Kind.PANEL_CORNER,
                    panel.right, panel.bottom,
                    Spec.BRACKET_ARM / 2f + 8f, Spec.BRACKET_ARM / 2f + 8f,
                    minRef, PRIORITY_CORNER
                )
            )
            // A video panel draws a scrubber 12 px under its bottom edge, so its grip sits in the
            // band above that edge and the scrubber takes the band below it. Two controls cannot
            // both own the same 48 dp, and the split keeps each one centred on what it moves.
            val gripCy = if (panel.kind == PanelKind.WEB) panel.bottom else panel.bottom - minRef / 2f
            out.add(
                box(
                    "panel:${panel.id}:handle", TouchTarget.Kind.PANEL_HANDLE,
                    panel.centerX, panel.bottom - Spec.HANDLE_H / 2f,
                    Spec.HANDLE_W / 2f, Spec.HANDLE_H / 2f,
                    minRef, PRIORITY_HANDLE,
                    hitCy = gripCy, hitHalfW = Spec.HANDLE_W / 2f + 12f
                )
            )
            if (panel.kind != PanelKind.WEB) {
                out.add(
                    box(
                        "panel:${panel.id}:bar", TouchTarget.Kind.PANEL_MEDIA_BAR,
                        panel.centerX, panel.bottom + Spec.MEDIA_BAR_H + 6f,
                        Spec.MEDIA_BAR_W / 2f, Spec.MEDIA_BAR_H / 2f + 10f,
                        minRef, PRIORITY_MEDIA_BAR,
                        hitCy = panel.bottom + minRef / 2f,
                        hitHalfW = Spec.MEDIA_BAR_W / 2f + 10f
                    )
                )
            }
            out.add(
                box(
                    "panel:${panel.id}:body", TouchTarget.Kind.PANEL_BODY,
                    panel.centerX, panel.centerY, panel.width / 2f, panel.height / 2f,
                    minRef, PRIORITY_BODY
                )
            )
        }
    }

    /**
     * One target. The hit box is the painted box grown to the minimum touch size unless the control
     * is a segment of a pill, in which case only its band grows so its neighbour keeps its half.
     */
    private fun box(
        id: String,
        kind: TouchTarget.Kind,
        cx: Float,
        cy: Float,
        paintHalfW: Float,
        paintHalfH: Float,
        minRef: Float,
        priority: Int,
        segment: Boolean = false,
        hitCx: Float = cx,
        hitCy: Float = cy,
        hitHalfW: Float = paintHalfW,
        hitHalfH: Float = paintHalfH
    ): TouchTarget {
        val halfW = if (segment) hitHalfW else max(hitHalfW, minRef / 2f)
        val halfH = max(hitHalfH, minRef / 2f)
        return TouchTarget(
            id = id,
            kind = kind,
            hitLeft = hitCx - halfW,
            hitTop = hitCy - halfH,
            hitRight = hitCx + halfW,
            hitBottom = hitCy + halfH,
            paintLeft = cx - paintHalfW,
            paintTop = cy - paintHalfH,
            paintRight = cx + paintHalfW,
            paintBottom = cy + paintHalfH,
            priority = priority
        )
    }
}
