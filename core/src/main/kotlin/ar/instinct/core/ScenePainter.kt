package ar.instinct.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws a whole scene in the reference frame's coordinate space (576 x 1024).
 * Both the Android overlay view and the desktop preview call this, so what the preview shows is the
 * same painting code the phone runs. Panel content is a placeholder here; the phone composites the
 * real camera frame, video, web page or game under the chrome drawn by this painter.
 */
class ScenePainter(private val glassEnabled: Boolean = true) {

    companion object {
        /** Horizontal field of view of the environment window, matching the reference scenes. */
        const val ENV_FOV_DEG = 70f
    }

    fun paint(c: Canvas2D, scene: Scene, viewW: Float, viewH: Float) {
        val s = if (viewW <= 0f) 1f else viewW / Spec.REF_W
        c.save()
        c.scale(s, s)
        if (scene.vrMode) drawVr(c, scene) else drawWorld(c, scene)
        c.restore()
    }

    // ---------------------------------------------------------------- world

    private fun drawWorld(c: Canvas2D, scene: Scene) {
        val environment = scene.environment
        if (environment != null) {
            c.drawEquirect(environment, scene.yawDeg, ENV_FOV_DEG, 0f, 0f, Spec.REF_W, Spec.REF_H)
        } else if (scene.roomAlpha < 1f) {
            c.fillRoundRect(0f, 0f, Spec.REF_W, Spec.REF_H, 0f, alphaOf(Palette.BLACK, scene.roomAlpha))
        }
        // The launcher owns the frame while it is open: panels are not drawn under it, so a tile can
        // never sit on top of panel text or a button.
        val launcherOpen = (scene.launcher?.alpha ?: 0f) > 0.5f
        if (!launcherOpen) for (panel in scene.panelsInDrawOrder()) drawPanel(c, panel)
        scene.launcher?.let { drawLauncher(c, it) }
        scene.hud?.let { drawHud(c, it) }
        scene.hand?.takeIf { it.visible }?.let { drawHand(c, it) }
        scene.cursor?.takeIf { it.visible }?.let { drawCursor(c, it) }
        if (scene.envMenu) drawEnvMenu(c, scene.envSelected)
    }

    private fun drawVr(c: Canvas2D, scene: Scene) {
        c.fillRoundRect(0f, 0f, Spec.REF_W, Spec.REF_H, 0f, Palette.BLACK)
        val totalW = Spec.VR_VIEW_W * 2f + Spec.VR_GAP
        val left = (Spec.REF_W - totalW) / 2f
        val top = (Spec.REF_H - Spec.VR_VIEW_H) / 2f
        for (eye in 0..1) {
            val x = left + eye * (Spec.VR_VIEW_W + Spec.VR_GAP)
            c.save()
            c.clipRoundRect(x, top, x + Spec.VR_VIEW_W, top + Spec.VR_VIEW_H, Spec.VR_VIEW_RADIUS)
            c.translate(x, top)
            val eyeScale = Spec.VR_VIEW_W / Spec.REF_W
            c.scale(eyeScale, eyeScale)
            // Each eye shows the same world, framed on the launcher, as at 04 00:07-00:11.
            c.translate(-Spec.REF_W * 0.02f, -Spec.REF_H * 0.30f)
            drawWorld(c, scene.copy(vrMode = false, envMenu = false, cursor = null))
            c.restore()
        }
    }

    // ---------------------------------------------------------------- panel

    private fun drawPanel(c: Canvas2D, p: Panel) {
        val alpha = if (p.focused) 1f else 0.85f
        // Content
        c.save()
        // A panel that hosts a real page, a real clip or a real app leaves its body to that view:
        // anything painted here would sit under it, and a hint drawn under a transparent window
        // would show through the app.
        if (p.contentUrl == null && p.contentPackage == null) {
            c.fillRoundRect(p.left, p.top, p.right, p.bottom, Spec.PANEL_RADIUS, alphaOf(contentFill(p), alpha))
            if (p.curved) drawCurvature(c, p, alpha)
        }
        c.strokeRoundRect(p.left, p.top, p.right, p.bottom, Spec.PANEL_RADIUS, alphaOf(Palette.CONTENT_EDGE, alpha), Theme.STROKE_HAIRLINE)
        if (p.contentUrl == null && p.contentPackage == null) drawContentHint(c, p, alpha)
        c.restore()

        if (!p.focused) {
            c.fillRoundRect(p.left, p.top, p.right, p.bottom, Spec.PANEL_RADIUS, Palette.UNFOCUSED_SCRIM)
        }

        drawHandle(c, p)
        drawMediaBar(c, p)
        drawControlPill(c, p)
        if (p.showBracket) drawBracket(c, p)
    }

    private fun contentFill(p: Panel): Int = when (p.kind) {
        PanelKind.WEB -> Palette.CONTENT_WHITE
        PanelKind.IMAGE -> 0xFF2B3A44.toInt()
        PanelKind.VIDEO -> 0xFF1A2420.toInt()
        PanelKind.GAME -> 0xFF3A3A2E.toInt()
    }

    /**
     * A skeleton of the content a panel will hold, so a preview reads as a page or a clip rather than
     * an empty rectangle. On the phone the real WebView or video sits here instead.
     */
    private fun drawContentHint(c: Canvas2D, p: Panel, alpha: Float) {
        val pad = p.width * 0.075f
        val l = p.left + pad
        val r = p.right - pad
        when (p.kind) {
            PanelKind.WEB -> {
                // Header bar, a media block, then text lines: the shape of a page at a glance.
                val headerH = p.height * 0.075f
                c.fillRoundRect(l, p.top + p.height * 0.055f, r, p.top + p.height * 0.055f + headerH, headerH * 0.35f, alphaOf(0x14000000, alpha))
                c.fillCircle(l + headerH * 0.5f, p.top + p.height * 0.055f + headerH * 0.5f, headerH * 0.22f, alphaOf(0x22000000, alpha))
                val mediaTop = p.top + p.height * 0.17f
                val mediaBottom = mediaTop + p.height * 0.32f
                c.fillRoundRect(l, mediaTop, r, mediaBottom, 6f, alphaOf(0x0F000000, alpha))
                var y = mediaBottom + p.height * 0.07f
                var i = 0
                while (y < p.bottom - p.height * 0.12f && i < 6) {
                    val w = (r - l) * (if (i == 5) 0.45f else 0.94f)
                    c.fillRoundRect(l, y, l + w, y + p.height * 0.022f, p.height * 0.011f, alphaOf(0x1A000000, alpha))
                    y += p.height * 0.055f
                    i++
                }
            }
            PanelKind.VIDEO -> {
                val cy = p.centerY
                c.fillCircle(p.centerX, cy, 34f, alphaOf(0x33FFFFFF, alpha))
                c.fillPolygon(
                    floatArrayOf(p.centerX - 10f, cy - 16f, p.centerX + 18f, cy, p.centerX - 10f, cy + 16f),
                    alphaOf(0xCCFFFFFF.toInt(), alpha)
                )
                c.fillRectGradientH(p.left + 2f, p.top + 2f, p.right - 2f, p.bottom - 2f, alphaOf(0x00000000, alpha), alphaOf(0x22000000, alpha))
            }
            PanelKind.IMAGE, PanelKind.GAME -> {
                var y = p.top + p.height * 0.18f
                var i = 0
                while (y < p.bottom - p.height * 0.25f && i < 9) {
                    val w = p.width * (if (i % 3 == 2) 0.45f else 0.72f)
                    c.fillRoundRect(l, y, l + w, y + 10f, 5f, alphaOf(0x33FFFFFF, alpha))
                    y += 18f
                    i++
                }
            }
        }
    }

    private fun drawHandle(c: Canvas2D, p: Panel) {
        val hx = p.centerX
        val hy = p.bottom - Spec.HANDLE_H
        val color = if (p.handleGrabbed) Palette.GRAB_TINT else alphaOf(Palette.BAR_IDLE, 0.95f)
        // A shadow under the bar keeps it visible on white page content as well as on a dark video.
        c.fillRoundRect(
            hx - Spec.HANDLE_W / 2f, hy - Spec.HANDLE_H / 2f + 1f,
            hx + Spec.HANDLE_W / 2f, hy + Spec.HANDLE_H / 2f + 1f,
            Spec.HANDLE_H / 2f, alphaOf(Theme.SHADOW_CONTACT, 0.55f)
        )
        c.fillRoundRect(
            hx - Spec.HANDLE_W / 2f, hy - Spec.HANDLE_H / 2f,
            hx + Spec.HANDLE_W / 2f, hy + Spec.HANDLE_H / 2f,
            Spec.HANDLE_H / 2f, color
        )
    }

    private fun drawMediaBar(c: Canvas2D, p: Panel) {
        if (p.kind == PanelKind.WEB) return
        val barY = p.bottom + Spec.MEDIA_BAR_H + 6f
        val color = if (p.barActive) Palette.ACCENT else Palette.BAR_IDLE
        val l = p.centerX - Spec.MEDIA_BAR_W / 2f
        val r = p.centerX + Spec.MEDIA_BAR_W / 2f
        c.fillRoundRect(
            l - 2f, barY - Spec.MEDIA_BAR_H / 2f + 1f, r + 2f, barY + Spec.MEDIA_BAR_H / 2f + 1f,
            Spec.MEDIA_BAR_H / 2f + 1f, alphaOf(Theme.SHADOW_CONTACT, 0.5f)
        )
        c.fillRoundRect(l, barY - Spec.MEDIA_BAR_H / 2f, r, barY + Spec.MEDIA_BAR_H / 2f, Spec.MEDIA_BAR_H / 2f, color)
        val kx = l + (r - l) * p.progress.coerceIn(0f, 1f)
        val kr = Spec.MEDIA_KNOB / 2f
        c.fillCircle(kx, barY + 1f, kr + 0.5f, alphaOf(Theme.SHADOW_CONTACT, 0.6f))
        c.fillCircle(kx, barY, kr, Palette.BAR_IDLE)
        c.strokeCircle(kx, barY, kr - 0.5f, alphaOf(Theme.RIM_DARK, 0.5f), Theme.STROKE_HAIRLINE)
    }

    private fun drawControlPill(c: Canvas2D, p: Panel) {
        val icons = p.pillIcons()
        val pillW = Spec.CONTROL_PILL_W
        val cy = p.pillCenterY()
        val l = p.centerX - pillW / 2f
        val r = p.centerX + pillW / 2f
        Glass.surface(c, l, cy - Spec.CONTROL_PILL_H / 2f, r, cy + Spec.CONTROL_PILL_H / 2f, Spec.CONTROL_PILL_H / 2f, glassEnabled)
        val pitch = (pillW - 28f) / (icons.size - 1).coerceAtLeast(1)
        val startX = l + 14f
        icons.forEachIndexed { index, icon ->
            drawPillIcon(c, icon, startX + pitch * index, cy)
        }
    }

    private fun drawPillIcon(c: Canvas2D, icon: PillIcon, x: Float, y: Float) {
        val g = Spec.CONTROL_GLYPH
        val stroke = Theme.STROKE_GLYPH
        when (icon) {
            PillIcon.PLAY -> {
                c.fillCircle(x, y, Spec.PLAY_CIRCLE / 2f, Palette.GLYPH)
                c.fillPolygon(
                    floatArrayOf(x - g * 0.12f, y - g * 0.22f, x + g * 0.24f, y, x - g * 0.12f, y + g * 0.22f),
                    Palette.BLACK
                )
            }
            PillIcon.PAUSE -> {
                c.fillCircle(x, y, Spec.PLAY_CIRCLE / 2f, Palette.GLYPH)
                c.fillRoundRect(x - g * 0.17f, y - g * 0.21f, x - g * 0.05f, y + g * 0.21f, 1.4f, Palette.BLACK)
                c.fillRoundRect(x + g * 0.05f, y - g * 0.21f, x + g * 0.17f, y + g * 0.21f, 1.4f, Palette.BLACK)
            }
            PillIcon.REWIND -> {
                chevron(c, x + 2f, y, g * 0.26f, 1f, Palette.GLYPH, stroke)
                chevron(c, x - 3f, y, g * 0.26f, 1f, Palette.GLYPH, stroke)
            }
            PillIcon.FORWARD -> {
                chevron(c, x - 2f, y, g * 0.26f, -1f, Palette.GLYPH, stroke)
                chevron(c, x + 3f, y, g * 0.26f, -1f, Palette.GLYPH, stroke)
            }
            PillIcon.VOLUME, PillIcon.MUTE -> {
                val speaker = floatArrayOf(
                    x - g * 0.30f, y - g * 0.09f,
                    x - g * 0.13f, y - g * 0.09f,
                    x + g * 0.05f, y - g * 0.27f,
                    x + g * 0.05f, y + g * 0.27f,
                    x - g * 0.13f, y + g * 0.09f,
                    x - g * 0.30f, y + g * 0.09f
                )
                c.fillPolygon(speaker, Palette.GLYPH)
                if (icon == PillIcon.VOLUME) {
                    // Two sound waves, drawn as real arcs rather than a circle, so the glyph reads as
                    // a speaker at a glance instead of a letter O next to a box.
                    c.strokeArc(x + g * 0.10f, y, g * 0.20f, -55f, 110f, Palette.GLYPH, stroke * 0.85f)
                    c.strokeArc(x + g * 0.10f, y, g * 0.36f, -55f, 110f, Palette.GLYPH, stroke * 0.85f)
                } else {
                    c.line(x + g * 0.16f, y - g * 0.15f, x + g * 0.34f, y + g * 0.15f, Palette.GLYPH, stroke)
                    c.line(x + g * 0.34f, y - g * 0.15f, x + g * 0.16f, y + g * 0.15f, Palette.GLYPH, stroke)
                }
            }
            PillIcon.EXPAND -> {
                // One arrow per diagonal, out from the middle: four heads crowded into 20 px read as
                // a single crossed blob.
                arrow(c, x - g * 0.04f, y + g * 0.04f, x + g * 0.30f, y - g * 0.30f, Palette.GLYPH, stroke)
                arrow(c, x + g * 0.04f, y - g * 0.04f, x - g * 0.30f, y + g * 0.30f, Palette.GLYPH, stroke)
            }
            PillIcon.COLLAPSE -> {
                arrow(c, x + g * 0.30f, y - g * 0.30f, x - g * 0.04f, y + g * 0.04f, Palette.GLYPH, stroke)
                arrow(c, x - g * 0.30f, y + g * 0.30f, x + g * 0.04f, y - g * 0.04f, Palette.GLYPH, stroke)
            }
            PillIcon.CLOSE -> {
                val a = g * 0.25f
                c.line(x - a, y - a, x + a, y + a, Palette.DANGER, Theme.STROKE_DANGER)
                c.line(x + a, y - a, x - a, y + a, Palette.DANGER, Theme.STROKE_DANGER)
            }
            PillIcon.BACK -> chevron(c, x, y, g * 0.32f, 1f, Palette.GLYPH, stroke)
            PillIcon.RELOAD -> {
                // An open ring with a head, the way a reload glyph reads: not a closed circle.
                c.strokeArc(x, y, g * 0.28f, -50f, 280f, Palette.GLYPH, stroke)
                c.fillPolygon(
                    floatArrayOf(x + g * 0.30f, y - g * 0.34f, x + g * 0.52f, y - g * 0.18f, x + g * 0.24f, y - g * 0.02f),
                    Palette.GLYPH
                )
            }
        }
    }

    private fun chevron(
        c: Canvas2D, x: Float, y: Float, r: Float, dir: Float,
        color: Int = Palette.GLYPH, width: Float = Theme.STROKE_GLYPH
    ) {
        c.polyline(
            floatArrayOf(x + r * dir, y - r, x - r * dir, y, x + r * dir, y + r),
            color, width
        )
    }

    private fun arrow(c: Canvas2D, fromX: Float, fromY: Float, toX: Float, toY: Float, color: Int, width: Float = Theme.STROKE_GLYPH) {
        c.line(fromX, fromY, toX, toY, color, width)
        val dx = toX - fromX
        val dy = toY - fromY
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        if (len < 0.01f) return
        val ux = dx / len
        val uy = dy / len
        val head = 3.8f
        c.line(toX, toY, toX - ux * head - uy * head * 0.7f, toY - uy * head + ux * head * 0.7f, color, width)
        c.line(toX, toY, toX - ux * head + uy * head * 0.7f, toY - uy * head - ux * head * 0.7f, color, width)
    }

    private fun doubleArrow(c: Canvas2D, fromX: Float, fromY: Float, toX: Float, toY: Float, color: Int) {
        c.line(fromX, fromY, toX, toY, color, 1.8f)
        val dx = toX - fromX
        val dy = toY - fromY
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        if (len < 0.01f) return
        val ux = dx / len
        val uy = dy / len
        val head = 4.5f
        for (sign in listOf(1f, -1f)) {
            val px = if (sign > 0) toX else fromX
            val py = if (sign > 0) toY else fromY
            c.line(px, py, px - ux * head * sign - uy * head * 0.7f * sign, py - uy * head * sign + ux * head * 0.7f * sign, color, 1.8f)
            c.line(px, py, px - ux * head * sign + uy * head * 0.7f * sign, py - uy * head * sign - ux * head * 0.7f * sign, color, 1.8f)
        }
    }

    private fun drawBracket(c: Canvas2D, p: Panel) {
        val arm = Spec.BRACKET_ARM
        val x = p.right + 6f
        val y = p.bottom + 6f
        // Shadow pass first: the bracket also sits over white page content.
        c.polyline(floatArrayOf(x - arm, y + 1f, x + 1f, y + 1f, x + 1f, y - arm), alphaOf(Theme.SHADOW_CONTACT, 0.55f), Spec.BRACKET_STROKE)
        c.polyline(floatArrayOf(x - arm, y, x, y, x, y - arm), Palette.SELECTION, Spec.BRACKET_STROKE)
    }

    // ---------------------------------------------------------------- launcher

    private fun drawLauncher(c: Canvas2D, state: LauncherState) {
        val sheetAlpha = state.alpha
        if (sheetAlpha > 0.5f) {
            // The reference has no scrim behind the launcher; this is the least dim that keeps white
            // Arabic readable over a bright wall, and it leaves the room visible.
            c.fillRoundRect(0f, 0f, Spec.REF_W, Spec.REF_H, 0f, alphaOf(Palette.BLACK, Theme.LAUNCHER_SCRIM * sheetAlpha))
        }
        val page = state.tiles?.let { LauncherPage(it) }
            ?: LauncherCatalog.pages[state.pageIndex.coerceIn(0, LauncherCatalog.pages.size - 1)]
        val a = state.alpha
        // A closed launcher keeps only its palm button: the button is what brings the launcher back,
        // so it must stay lit while every other piece of launcher chrome goes away.
        if (a <= 0.5f) {
            state.palm?.let { drawPalmButton(c, it, 1f) }
            return
        }
        // Top pill with three glyphs, the middle one (environments) active.
        val pillL = Spec.REF_W / 2f - Spec.TOP_PILL_W / 2f
        val pillR = Spec.REF_W / 2f + Spec.TOP_PILL_W / 2f
        Glass.surface(c, pillL, Spec.TOP_PILL_Y - Spec.TOP_PILL_H / 2f, pillR, Spec.TOP_PILL_Y + Spec.TOP_PILL_H / 2f, Spec.TOP_PILL_H / 2f, glassEnabled && a > 0.99f)
        val gx = Spec.REF_W / 2f
        listGlyph(c, gx - 34f, Spec.TOP_PILL_Y, a)
        mountainGlyph(c, gx, Spec.TOP_PILL_Y, a, active = true)
        gridGlyph(c, gx + 34f, Spec.TOP_PILL_Y, a)

        val slots = Gestures.launcherSlots(page.tiles.size)
        page.tiles.forEachIndexed { index, tile ->
            val (x, y) = slots[index]
            val packageName = tile.packageName
            val drewIcon = packageName != null && a > 0.99f &&
                c.drawPackageIcon(packageName, x, y, Spec.ICON_D / 2f)
            drawTilePlate(c, tile, x, y, a, drawPlate = !drewIcon)
            if (!drewIcon) drawTileGlyph(c, tile.glyph, x, y, a, tile.glyphColor)
            if (tile.label.isNotEmpty()) {
                val labelCentre = y + Spec.ICON_D / 2f + Theme.LABEL_GAP_TILE + Theme.LABEL_TILE * 0.5f
                val room = Spec.ICON_PITCH_X - Theme.LABEL_TRIM * 2f
                val text = fittedLabel(c, tile.label, room, Theme.LABEL_TILE, TextWeight.MEDIUM)
                if (text.isNotEmpty()) {
                    val baseline = centredBaseline(c, text, Theme.LABEL_TILE, labelCentre, TextWeight.MEDIUM)
                    // A shadow pass instead of a plate behind the text: the room stays visible and
                    // the label still reads over a white wall.
                    c.text(
                        text, x + 0.6f, baseline + 0.9f, Theme.LABEL_TILE,
                        alphaOf(Theme.LABEL_SHADOW, a), TextAlign.CENTER, TextWeight.MEDIUM
                    )
                    c.text(
                        text, x, baseline, Theme.LABEL_TILE,
                        alphaOf(Palette.GLYPH, a), TextAlign.CENTER, TextWeight.MEDIUM
                    )
                }
            }
        }

        // Action pills
        val gap = 12f
        val totalW = Spec.ACTION_PILL_W * 3f + gap * 2f
        val startX = Spec.REF_W / 2f - totalW / 2f
        actionPill(c, startX, "خروج", a)
        actionPill(c, startX + Spec.ACTION_PILL_W + gap, "إضافة تطبيقات", a)
        actionPill(c, startX + (Spec.ACTION_PILL_W + gap) * 2f, "فتح لوحة", a)

        // Page arrow
        chevron(c, Spec.REF_W / 2f + totalW / 2f + 22f, Spec.ACTION_PILL_Y, 7.5f, -1f, Palette.GLYPH, Theme.STROKE_GLYPH + 0.3f)

        state.palm?.let { drawPalmButton(c, it, 1f) }
    }

    private fun actionPill(c: Canvas2D, left: Float, label: String, alpha: Float) {
        Glass.surface(c, left, Spec.ACTION_PILL_Y - Spec.ACTION_PILL_H / 2f, left + Spec.ACTION_PILL_W, Spec.ACTION_PILL_Y + Spec.ACTION_PILL_H / 2f, Spec.ACTION_PILL_H / 2f, glassEnabled && alpha > 0.99f)
        val room = Spec.ACTION_PILL_W - Theme.LABEL_TRIM * 2f
        val text = fittedLabel(c, label, room, Theme.LABEL_ACTION, TextWeight.MEDIUM)
        if (text.isEmpty()) return
        val baseline = centredBaseline(c, text, Theme.LABEL_ACTION, Spec.ACTION_PILL_Y, TextWeight.MEDIUM)
        c.text(
            text, left + Spec.ACTION_PILL_W / 2f, baseline, Theme.LABEL_ACTION,
            alphaOf(Palette.GLYPH, alpha), TextAlign.CENTER, TextWeight.MEDIUM
        )
    }

    private fun drawPalmButton(c: Canvas2D, palm: PalmButton, alpha: Float) {
        val r = Spec.PALM_BUTTON / 2f
        Glass.circle(c, palm.cx, palm.cy, r, glassEnabled && alpha > 0.99f)
        if (palm.launcherOpen) {
            c.line(palm.cx - 6f, palm.cy - 6f, palm.cx + 6f, palm.cy + 6f, alphaOf(Palette.GLYPH, alpha), 2f)
            c.line(palm.cx + 6f, palm.cy - 6f, palm.cx - 6f, palm.cy + 6f, alphaOf(Palette.GLYPH, alpha), 2f)
        } else {
            gridGlyph(c, palm.cx, palm.cy, alpha)
        }
    }

    /**
     * A tile's circle, drawn under its icon: a contact shadow so it lifts off the wall, the tile's own
     * fill, a soft highlight in the upper half and a hairline ring. The ring is dark on a light tile
     * and light on a dark one, so a white icon on a white tile still has an edge.
     */
    private fun drawTilePlate(c: Canvas2D, tile: LauncherTile, x: Float, y: Float, alpha: Float, drawPlate: Boolean) {
        val r = Spec.ICON_D / 2f
        c.fillCircle(x, y + 1.4f, r + 1f, alphaOf(Theme.SHADOW_SOFT, alpha))
        if (drawPlate) {
            c.fillCircle(x, y, r, alphaOf(tile.fill, alpha))
            c.fillCircle(x, y - r * 0.26f, r * 0.74f, alphaOf(0x14FFFFFF, alpha))
        }
        val light = luminance(tile.fill) > 0.55f
        val ring = if (light) Theme.RIM_DARK else Theme.RIM_LIGHT
        c.strokeCircle(x, y, r - 0.5f, alphaOf(ring, alpha), Theme.STROKE_HAIRLINE)
    }

    /** Rough perceived brightness of a colour, used to pick a ring that contrasts with the tile. */
    private fun luminance(color: Int): Float {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /**
     * A tile label has one column of width [maxWidth] to live in. Real app names are longer than
     * that, so the name is shortened with an ellipsis rather than allowed to run into its neighbour.
     */
    private fun fittedLabel(
        c: Canvas2D, label: String, maxWidth: Float,
        size: Float = Theme.LABEL_TILE, weight: TextWeight = TextWeight.REGULAR
    ): String {
        if (label.isEmpty()) return label
        if (c.measureText(label, size, weight) <= maxWidth) return label
        var end = label.length - 1
        while (end > 1) {
            val candidate = label.substring(0, end).trimEnd() + "..."
            if (c.measureText(candidate, size, weight) <= maxWidth) return candidate
            end--
        }
        return ""
    }

    /**
     * The baseline that puts a string's ink, not its font box, in the middle of a line of height
     * [centreY]. Arabic has deep descenders and a shallow cap, so centring on the font box left every
     * label sitting low in its pill.
     */
    private fun centredBaseline(
        c: Canvas2D, text: String, size: Float, centreY: Float,
        weight: TextWeight = TextWeight.REGULAR
    ): Float {
        val ink = c.textInk(text, size, weight)
        return centreY - (ink[0] + ink[1]) / 2f
    }

    private fun listGlyph(c: Canvas2D, x: Float, y: Float, alpha: Float) {
        val w = 15f
        val h = 2.4f
        for (i in -1..1) {
            val cy = y + i * 5.5f
            c.fillRoundRect(x - w / 2f, cy - h / 2f, x + w / 2f, cy + h / 2f, h / 2f, alphaOf(Palette.GLYPH, alpha))
        }
    }

    private fun mountainGlyph(c: Canvas2D, x: Float, y: Float, alpha: Float, active: Boolean) {
        val color = if (active) Palette.GLYPH else alphaOf(Palette.GLYPH_DIM, alpha)
        val w = 2f
        // One ridge line with two peaks, drawn in the same 15 x 12 box as the other pill glyphs.
        c.polyline(
            floatArrayOf(
                x - 7.5f, y + 5.5f, x - 2.5f, y - 5.5f, x + 1.5f, y + 5.5f
            ),
            color, w
        )
        c.polyline(
            floatArrayOf(
                x + 0.5f, y + 5.5f, x + 4.5f, y - 1.5f, x + 7.5f, y + 5.5f
            ),
            color, w
        )
    }

    private fun gridGlyph(c: Canvas2D, x: Float, y: Float, alpha: Float) {
        val d = 6.4f
        val gap = 1.6f
        for (dx in listOf(-1f, 1f)) {
            for (dy in listOf(-1f, 1f)) {
                val cx = x + dx * (d / 2f + gap / 2f)
                val cy = y + dy * (d / 2f + gap / 2f)
                c.fillRoundRect(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, 1.7f, alphaOf(Palette.GLYPH, alpha))
            }
        }
    }

    private fun drawTileGlyph(c: Canvas2D, glyph: TileGlyph, x: Float, y: Float, alpha: Float, color: Int) {
        val ink = alphaOf(color, alpha)
        val stroke = 2.2f
        c.save()
        // Glyphs are drawn on a 20 px optical box and scaled up to sit comfortably in the 44 px
        // circle; at 1:1 they read as tiny marks floating in a big disc.
        c.translate(x, y)
        c.scale(1.16f, 1.16f)
        c.translate(-x, -y)
        when (glyph) {
            TileGlyph.CHAT -> {
                c.strokeRoundRect(x - 10f, y - 9f, x + 10f, y + 4f, 5f, ink, stroke)
                c.fillPolygon(floatArrayOf(x - 4f, y + 3f, x - 1f, y + 9f, x + 3f, y + 3f), ink)
                for (i in -1..1) c.fillCircle(x + i * 4.4f, y - 2.5f, 1.1f, ink)
            }
            TileGlyph.WHATSAPP -> {
                c.fillPolygon(
                    floatArrayOf(x - 9f, y - 9f, x + 9f, y - 9f, x + 9f, y + 4f, x + 1f, y + 4f, x - 3f, y + 9f, x - 3f, y + 4f, x - 9f, y + 4f),
                    ink
                )
            }
            TileGlyph.NOTE -> {
                c.line(x - 3f, y + 5f, x - 3f, y - 8f, ink, stroke)
                c.line(x - 3f, y - 8f, x + 6f, y - 5f, ink, stroke)
                c.fillCircle(x - 6f, y + 6f, 3.6f, ink)
                c.fillCircle(x + 3f, y + 3f, 3.6f, ink)
            }
            TileGlyph.CAMERA -> {
                c.strokeRoundRect(x - 10f, y - 7f, x + 10f, y + 7f, 3.4f, ink, stroke)
                c.strokeCircle(x, y, 4.2f, ink, stroke)
                c.fillCircle(x + 6.4f, y - 4f, 1.2f, ink)
            }
            TileGlyph.PLAY -> {
                c.fillRoundRect(x - 10f, y - 7f, x + 10f, y + 7f, 3.4f, ink)
                c.fillPolygon(floatArrayOf(x - 3.2f, y - 4.2f, x + 4.6f, y, x - 3.2f, y + 4.2f), alphaOf(Palette.GLYPH, alpha))
            }
            TileGlyph.PHOTOS -> {
                c.strokeRoundRect(x - 10f, y - 9f, x + 10f, y + 9f, 2.6f, ink, stroke)
                c.fillPolygon(floatArrayOf(x - 8f, y + 7f, x - 1f, y - 3f, x + 4f, y + 3f, x + 7f, y - 1f, x + 9f, y + 7f), ink)
            }
            TileGlyph.COMPASS -> {
                c.strokeCircle(x, y, 10f, ink, stroke)
                c.fillPolygon(floatArrayOf(x - 3.4f, y + 3.4f, x, y - 6.5f, x + 3.4f, y - 3.4f, x, y + 6.5f), ink)
            }
            TileGlyph.ASTERISK -> {
                for (i in 0 until 6) {
                    val a = Math.toRadians(i * 60.0)
                    c.line(x, y, x + (cos(a) * 10).toFloat(), y + (sin(a) * 10).toFloat(), ink, stroke)
                }
            }
            TileGlyph.SPARKLE -> {
                c.fillPolygon(
                    floatArrayOf(
                        x, y - 11f, x + 3f, y - 3f, x + 11f, y, x + 3f, y + 3f,
                        x, y + 11f, x - 3f, y + 3f, x - 11f, y, x - 3f, y - 3f
                    ),
                    ink
                )
            }
            TileGlyph.GAME_DARK -> {
                c.strokeRoundRect(x - 11f, y - 7.5f, x + 11f, y + 7.5f, 6f, ink, stroke)
                c.line(x - 6f, y, x - 2f, y, ink, stroke)
                c.line(x - 4f, y - 2f, x - 4f, y + 2f, ink, stroke)
                c.fillCircle(x + 5f, y - 1.4f, 1.7f, ink)
                c.fillCircle(x + 8f, y + 1.8f, 1.7f, ink)
            }
            TileGlyph.GAME_PUZZLE -> {
                for (i in 0 until 3) {
                    for (j in 0 until 3) {
                        c.fillRoundRect(x - 9.5f + i * 6.6f, y - 9.5f + j * 6.6f, x - 9.5f + i * 6.6f + 5.2f, y - 9.5f + j * 6.6f + 5.2f, 1.4f, ink)
                    }
                }
            }
        }
        c.restore()
    }

    // ---------------------------------------------------------------- cursor and hand

    private fun drawCursor(c: Canvas2D, cursor: CursorState) {
        val cx = Spec.REF_W / 2f
        val cy = Spec.REF_H / 2f
        val r = Spec.CURSOR_D / 2f
        if (cursor.dwellProgress > 0f) {
            c.fillPie(cx, cy, r, -90f, 360f * cursor.dwellProgress.coerceIn(0f, 1f), Palette.OVERLAY)
        }
        c.strokeCircle(cx, cy, r, Palette.GLYPH, Spec.CURSOR_STROKE)
    }

    private fun drawHand(c: Canvas2D, hand: HandState) {
        if (hand.glow) {
            c.fillCircle(hand.pinchX(), hand.pinchY(), Spec.PINCH_GLOW / 2f, Palette.OVERLAY_SOFT)
        }
        for (i in hand.bones.indices step 2) {
            val a = hand.bones[i]
            val b = hand.bones[i + 1]
            if (a >= hand.jointCount || b >= hand.jointCount) continue
            c.line(hand.x(a), hand.y(a), hand.x(b), hand.y(b), Palette.OVERLAY, Spec.BONE_W)
        }
        for (i in 0 until hand.jointCount) {
            val d = if (i == hand.pinchIndex) Spec.PINCH_DOT else Spec.JOINT_D
            c.fillCircle(hand.x(i), hand.y(i), d / 2f, Palette.OVERLAY)
        }
    }

    // ---------------------------------------------------------------- hud and environment menu

    private fun drawHud(c: Canvas2D, hud: HudState) {
        if (hud.hintLines.isNotEmpty()) {
            val lineH = Spec.HUD_TEXT * 1.5f
            val h = hud.hintLines.size * lineH + Spec.HUD_HINT_PAD * 2f
            val l = Spec.REF_W / 2f - Spec.HUD_HINT_W / 2f
            val r = Spec.REF_W / 2f + Spec.HUD_HINT_W / 2f
            val t = Spec.HUD_HINT_Y
            Glass.surface(c, l, t, r, t + h, 14f, glassEnabled)
            hud.hintLines.forEachIndexed { index, line ->
                val centreY = t + Spec.HUD_HINT_PAD + lineH * (index + 0.5f)
                val baseline = centredBaseline(c, line, Theme.TEXT_HUD, centreY, TextWeight.MEDIUM)
                c.text(line, Spec.REF_W / 2f, baseline, Theme.TEXT_HUD, Palette.GLYPH, TextAlign.CENTER, TextWeight.MEDIUM)
            }
        }
        if (hud.counter.isNotEmpty()) {
            val l = Spec.REF_W / 2f - Spec.HUD_COUNTER_W / 2f
            val r = Spec.REF_W / 2f + Spec.HUD_COUNTER_W / 2f
            val t = Spec.HUD_COUNTER_Y
            Glass.surface(c, l, t, r, t + Spec.HUD_COUNTER_H, Spec.HUD_COUNTER_H / 2f, glassEnabled)
            val counterBaseline = centredBaseline(c, hud.counter, Theme.TEXT_COUNTER, t + Spec.HUD_COUNTER_H / 2f, TextWeight.MEDIUM)
            c.text(hud.counter, Spec.REF_W / 2f, counterBaseline, Theme.TEXT_COUNTER, Palette.GLYPH, TextAlign.CENTER, TextWeight.MEDIUM)
            hud.progress?.let { p ->
                val barY = t - 14f
                c.fillRoundRect(l, barY, r, barY + 4f, 2f, 0x55FFFFFF)
                c.fillRoundRect(l, barY, l + (r - l) * p.coerceIn(0f, 1f), barY + 4f, 2f, Palette.GLYPH)
            }
        }
    }

    private fun drawEnvMenu(c: Canvas2D, selected: Int) {
        // The room disappears while the menu is open (03 00:34).
        c.fillRoundRect(0f, 0f, Spec.REF_W, Spec.REF_H, 0f, Palette.BLACK)
        val pillL = Spec.ENV_LEFT
        val pillT = 300f
        Glass.surface(c, pillL, pillT, pillL + Spec.ENV_PILL_W, pillT + Spec.ENV_PILL_H, Spec.ENV_PILL_H / 2f, glassEnabled)
        listGlyph(c, pillL + 24f, pillT + Spec.ENV_PILL_H / 2f, 1f)
        mountainGlyph(c, pillL + 60f, pillT + Spec.ENV_PILL_H / 2f, 1f, active = true)
        gridGlyph(c, pillL + 96f, pillT + Spec.ENV_PILL_H / 2f, 1f)

        Environments.options.forEachIndexed { index, option ->
            // Five thumbnails per row, two rows: all ten slots fit without overlapping.
            val row = index / 5
            val col = index % 5
            val cx = Spec.ENV_LEFT + Spec.ENV_THUMB / 2f + col * Spec.ENV_PITCH
            val cy = if (row == 0) Spec.ENV_ROW1_Y else Spec.ENV_ROW2_Y
            val r = Spec.ENV_THUMB / 2f
            c.fillCircle(cx, cy + 1.4f, r + 1f, alphaOf(Theme.SHADOW_SOFT, 1f))
            if (option.panorama != null) {
                // A slot that has a real panorama shows that panorama, cropped to its own circle:
                // ten identical grey placeholders told the user nothing about where he was going.
                c.save()
                c.clipRoundRect(cx - r, cy - r, cx + r, cy + r, r)
                c.drawEquirect(option.panorama, 0f, 110f, cx - r, cy - r, cx + r, cy + r)
                c.restore()
            } else when (option.glyph) {
                EnvGlyph.PHOTO -> {
                    c.fillCircle(cx, cy, r, 0xFF6E7C84.toInt())
                    c.fillRoundRect(cx - r + 3f, cy - r * 0.1f, cx + r - 3f, cy + r - 3f, 6f, 0xFF3E5A48.toInt())
                    c.fillCircle(cx + r * 0.35f, cy - r * 0.45f, r * 0.22f, 0xFFF0E6C8.toInt())
                }
                EnvGlyph.FILM -> {
                    c.fillCircle(cx, cy, r, 0xFF101014.toInt())
                    c.strokeRoundRect(cx - 11f, cy - 8f, cx + 11f, cy + 8f, 2.5f, Palette.GLYPH, 1.6f)
                    for (i in -1..1) {
                        c.fillCircle(cx + i * 7f, cy - 6f, 1.6f, Palette.GLYPH)
                        c.fillCircle(cx + i * 7f, cy + 6f, 1.6f, Palette.GLYPH)
                    }
                }
                EnvGlyph.FRAME -> {
                    c.fillCircle(cx, cy, r, 0xFF1C1C20.toInt())
                    c.strokeRoundRect(cx - 9f, cy - 7f, cx + 9f, cy + 7f, 2f, Palette.GLYPH, 1.6f)
                }
            }
            c.strokeCircle(cx, cy, r - 0.5f, alphaOf(Theme.RIM_LIGHT, 1f), Theme.STROKE_HAIRLINE)
            if (index == selected) {
                c.strokeCircle(cx, cy, r + 3.5f, alphaOf(Palette.SELECTION, 0.9f), Theme.STROKE_HAIRLINE + 0.6f)
            }
            val room = Spec.ENV_PITCH - 4f
            val label = fittedLabel(c, option.label, room, Theme.LABEL_ENV, TextWeight.MEDIUM)
            if (label.isNotEmpty()) {
                val baseline = centredBaseline(c, label, Theme.LABEL_ENV, cy + r + Theme.LABEL_ENV_ROOM * 0.62f, TextWeight.MEDIUM)
                c.text(label, cx, baseline, Theme.LABEL_ENV, Palette.GLYPH, TextAlign.CENTER, TextWeight.MEDIUM)
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun alphaOf(color: Int, alpha: Float): Int {
        val a = ((color ushr 24) and 0xFF) * alpha.coerceIn(0f, 1f)
        return (a.toInt() shl 24) or (color and 0x00FFFFFF)
    }

    /** A rectangle whose four edges bow outward, the way the wide panels read at 03 00:12. */
    /**
     * The screen curvature of the reference's wide panels: the surface rolls away from the viewer at
     * both vertical edges, so the shading deepens toward the left and right edges. Drawn as vertical
     * shading bands inside the panel's own rounded outline, which keeps the shape crisp.
     */
    private fun drawCurvature(c: Canvas2D, p: Panel, alpha: Float) {
        c.save()
        c.clipRoundRect(p.left, p.top, p.right, p.bottom, Spec.PANEL_RADIUS)
        val shade = alphaOf(Palette.BLACK, Spec.CURVATURE_SHADE * alpha)
        val clear = alphaOf(Palette.BLACK, 0f)
        // Only the outer band curves away. Shading the whole half turned a white page into a
        // glossy sheet with a shine down the middle.
        val band = p.width * 0.16f
        c.fillRectGradientH(p.left, p.top, p.left + band, p.bottom, shade, clear)
        c.fillRectGradientH(p.right - band, p.top, p.right, p.bottom, clear, shade)
        c.restore()
    }

}
