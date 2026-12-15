package ar.instinct.core

import kotlin.math.abs
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The interface was drawn for gaze and hand tracking, so its controls are thinner than a fingertip.
 * These tests hold the touch layer to what a finger needs: every control reachable, nothing drawn
 * without a hit box, and no two controls fighting over the same square.
 */
class TouchTargetTest {

    private val ciWidthDp = 576f
    private val phoneWidthDp = 411f

    private fun targets(scene: Scene, widthDp: Float = ciWidthDp): List<TouchTarget> =
        Touch.targets(scene, Touch.minTargetRef(widthDp))

    private fun hit(scene: Scene, x: Float, y: Float, widthDp: Float = ciWidthDp): TouchTarget? =
        Touch.hit(scene, x, y, Touch.minTargetRef(widthDp))

    @Test
    fun oneDpIsWorthMoreReferencePixelsOnANarrowerFrame() {
        assertEquals(48f, Touch.minTargetRef(ciWidthDp), 0.01f)
        val onPhone = Touch.minTargetRef(phoneWidthDp)
        assertTrue(onPhone > 48f, "a 411 dp frame spends more reference pixels per dp")
        assertEquals(48f, onPhone * phoneWidthDp / Spec.REF_W, 0.01f)
    }

    @Test
    fun everyControlIsAtLeast48DpTall() {
        val scenes = listOf(Fixtures.launcher, Fixtures.web, Fixtures.dwell, Fixtures.envMenu)
        for (widthDp in listOf(ciWidthDp, phoneWidthDp)) {
            val minRef = Touch.minTargetRef(widthDp)
            for (scene in scenes) {
                for (target in Touch.targets(scene, minRef)) {
                    assertTrue(
                        target.hitHeight >= minRef - 0.01f,
                        "${target.id} is ${target.hitHeight} reference px tall on a ${widthDp}dp frame"
                    )
                }
            }
        }
    }

    @Test
    fun everyControlThatIsNotAPillSegmentIsAtLeast48DpWide() {
        val scenes = listOf(Fixtures.launcher, Fixtures.web, Fixtures.dwell, Fixtures.envMenu)
        for (widthDp in listOf(ciWidthDp, phoneWidthDp)) {
            val minRef = Touch.minTargetRef(widthDp)
            for (scene in scenes) {
                for (target in Touch.targets(scene, minRef)) {
                    if (target.isSegment) continue
                    assertTrue(
                        target.hitWidth >= minRef - 0.01f,
                        "${target.id} is ${target.hitWidth} reference px wide on a ${widthDp}dp frame"
                    )
                }
            }
        }
    }

    @Test
    fun aPillSegmentKeepsTheCellItsGlyphIsDrawnIn() {
        val scene = Fixtures.web
        val glyphs = targets(scene).filter { it.kind == TouchTarget.Kind.PANEL_PILL_GLYPH }
        val panel = scene.panels.first()
        assertEquals(panel.pillIcons().size, glyphs.size)
        // Consecutive cells share an edge: there is no dead strip between two glyphs of one pill.
        glyphs.sortedBy { it.paintCx }.zipWithNext { a, b ->
            assertEquals(a.hitRight, b.hitLeft, 0.01f, "a gap between ${a.id} and ${b.id}")
        }
        assertTrue(glyphs.all { it.hitWidth > 20f })
    }

    @Test
    fun theGlyphNearestTheFingerWins() {
        val scene = Fixtures.web
        val icons = scene.panels.first().pillIcons()
        val glyphs = targets(scene)
            .filter { it.kind == TouchTarget.Kind.PANEL_PILL_GLYPH }
            .sortedBy { it.paintCx }
        icons.forEachIndexed { index, icon ->
            val target = glyphs[index]
            assertEquals("panel:web:${icon.name}", assertNotNull(hit(scene, target.paintCx, target.paintCy)).id)
            // A finger 10 px off the glyph still lands on it rather than on its neighbour.
            val offset = if (index == 0) 10f else -10f
            assertEquals(
                "panel:web:${icon.name}",
                assertNotNull(hit(scene, target.paintCx + offset, target.paintCy)).id
            )
        }
    }

    @Test
    fun thePillBandIsReachableAboveAndBelowTheGlyphs() {
        val scene = Fixtures.web
        val panel = scene.panels.first()
        val back = assertNotNull(hit(scene, panel.centerX - Spec.CONTROL_PILL_W / 2f + 14f, panel.pillCenterY()))
        assertEquals("panel:web:BACK", back.id)
        // The painted pill is 36 px tall; the band that answers a finger is 48.
        assertEquals(
            "panel:web:BACK",
            assertNotNull(hit(scene, back.paintCx, panel.pillCenterY() + 22f)).id,
            "22 px under the glyph is still inside the pill's touch band"
        )
        assertEquals(
            "panel:web:BACK",
            assertNotNull(hit(scene, back.paintCx, panel.pillCenterY() - 22f)).id,
            "and 22 px above it"
        )
    }

    @Test
    fun aDragStartsOnThePanelUnderTheFinger() {
        val scene = Fixtures.panels
        val side = scene.panels.first { it.id == "side" }
        val target = assertNotNull(hit(scene, side.centerX, side.bottom - Spec.HANDLE_H / 2f))
        assertEquals("panel:side:handle", target.id)
        assertEquals("side", Touch.panelIdOf(target.id))
    }

    @Test
    fun theGripAndTheScrubberEachOwnABand() {
        val scene = Fixtures.dwell
        val grip = assertNotNull(targets(scene).firstOrNull { it.id == "panel:video:handle" })
        val bar = assertNotNull(targets(scene).firstOrNull { it.id == "panel:video:bar" })
        assertTrue(grip.hitBottom <= bar.hitTop + 0.01f, "the grip and the scrubber must not overlap")
        assertTrue(grip.hitTop < grip.paintBottom, "the grip's own band must contain the grip it draws")
        assertTrue(bar.hitTop < bar.paintBottom && bar.hitBottom > bar.paintTop, "the band must contain the bar")
    }

    @Test
    fun theDeadTopGlyphStealsNoTaps() {
        val scene = Fixtures.launcher
        val gx = Spec.REF_W / 2f
        // The left glyph is drawn only (docs/LIMITS.md): no invisible box may cover it.
        assertNull(hit(scene, gx - 34f, Spec.TOP_PILL_Y), "the drawn-only glyph has no hit box")
        assertEquals("top:env", assertNotNull(hit(scene, gx, Spec.TOP_PILL_Y)).id)
        assertEquals("top:apps", assertNotNull(hit(scene, gx + 34f, Spec.TOP_PILL_Y)).id)
    }

    @Test
    fun theActionPillsAnswerFromTheirEdges() {
        val scene = Fixtures.launcher
        // Each pill is 30 px tall and 132 wide, centred on y 570.
        assertEquals("pill:exit", assertNotNull(hit(scene, 144f, 570f)).id)
        assertEquals("pill:arrange", assertNotNull(hit(scene, 288f, 570f)).id)
        assertEquals("pill:open", assertNotNull(hit(scene, 420f, 570f)).id)
        assertEquals("pill:open", assertNotNull(hit(scene, 420f, 570f + 22f)).id, "the pill answers below its paint")
        assertEquals("pill:open", assertNotNull(hit(scene, 420f, 570f - 22f)).id, "and above it")
        assertNull(hit(scene, 420f, 570f + 40f), "past the band nothing is hit")
    }

    @Test
    fun thePalmButtonAnswersPastItsPaintedCircle() {
        val scene = Fixtures.launcher
        val palm = assertNotNull(scene.launcher?.palm)
        assertEquals("palm", assertNotNull(hit(scene, palm.cx, palm.cy)).id)
        assertEquals("palm", assertNotNull(hit(scene, palm.cx, palm.cy + 22f)).id)
    }

    @Test
    fun aLauncherTileAndItsNeighbourBothAnswer() {
        val scene = Fixtures.launcher
        val slots = Gestures.launcherSlots(LauncherCatalog.pageOne.tiles.size)
        slots.forEachIndexed { index, (x, y) ->
            assertEquals("tile:$index", assertNotNull(hit(scene, x, y)).id)
        }
        // Halfway between two tiles the nearer one wins; there is no dead strip between them.
        val (ax, ay) = slots[0]
        val (bx, _) = slots[1]
        assertEquals("tile:0", assertNotNull(hit(scene, (ax + bx) / 2f - 6f, ay)).id)
        assertEquals("tile:1", assertNotNull(hit(scene, (ax + bx) / 2f + 6f, ay)).id)
    }

    @Test
    fun nothingInTheLauncherIsTouchableWhileAPanelIsOpen() {
        val scene = Fixtures.launcher.copy(launcher = null, panels = Fixtures.web.panels)
        assertTrue(targets(scene).none { it.kind == TouchTarget.Kind.TILE })
        assertTrue(targets(scene).none { it.kind == TouchTarget.Kind.ACTION_PILL })
    }

    @Test
    fun anOpenEnvironmentMenuPicksASlotAndClosesOnAnythingElse() {
        val scene = Fixtures.envMenu
        assertEquals("env:cinema", assertNotNull(hit(scene, 47f + 66f, Spec.ENV_ROW1_Y)).id)
        assertEquals("env:dismiss", assertNotNull(hit(scene, 500f, 900f)).id)
    }

    @Test
    fun twoControlsNeverClaimTheSamePointWithoutAPriority() {
        val scenes = listOf(Fixtures.launcher, Fixtures.web, Fixtures.dwell, Fixtures.envMenu)
        for (scene in scenes) {
            val all = targets(scene)
            for (a in all) {
                for (b in all) {
                    if (a.id >= b.id) continue
                    val overlaps = a.hitLeft < b.hitRight && b.hitLeft < a.hitRight &&
                        a.hitTop < b.hitBottom && b.hitTop < a.hitBottom
                    if (!overlaps) continue
                    // Overlapping is allowed only where one of them wins everywhere in the overlap,
                    // and the winner is decided by priority rather than by which was built first.
                    assertTrue(
                        a.priority != b.priority || a.isSegment || b.isSegment,
                        "${a.id} and ${b.id} overlap with the same priority"
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- windows

    private val windowScenes = listOf(Fixtures.desktop, Fixtures.desktopTwo, Fixtures.desktopLight)

    @Test
    fun everyWindowControlIsAsLargeAsItsBandAllowsAndNeverBiggerThanIt() {
        for (widthDp in listOf(ciWidthDp, phoneWidthDp)) {
            val minRef = Touch.minTargetRef(widthDp)
            for (scene in windowScenes) {
                for (target in Touch.targets(scene, minRef)) {
                    if (!target.isWindow) continue
                    val band = assertNotNull(target.band, "${target.id} has no band")
                    assertTrue(
                        target.hitLeft >= band.left - 0.01f && target.hitRight <= band.right + 0.01f,
                        "${target.id} reaches outside its band horizontally"
                    )
                    assertTrue(
                        target.hitTop >= band.top - 0.01f && target.hitBottom <= band.bottom + 0.01f,
                        "${target.id} reaches outside its band vertically"
                    )
                    if (!target.isSegment) {
                        assertTrue(
                            target.hitWidth >= min(minRef, band.width) - 0.01f,
                            "${target.id} is ${target.hitWidth} wide on a ${widthDp}dp frame"
                        )
                    }
                    assertTrue(
                        target.hitHeight >= min(minRef, band.height) - 0.01f,
                        "${target.id} is ${target.hitHeight} tall on a ${widthDp}dp frame"
                    )
                }
            }
        }
    }

    @Test
    fun theCloseButtonAnswersOutsideItsPaintedCircle() {
        val scene = Fixtures.desktopLight
        val window = assertNotNull(scene.desktop?.focused())
        val close = scene.chrome.closeRect(window)
        val minRef = Touch.minTargetRef(ciWidthDp)
        // The light chrome draws a 24 unit button; the box around it is a fingertip, so a finger just
        // off the painted circle still closes the window.
        assertEquals(
            "window:${window.id}:close",
            assertNotNull(Touch.hit(scene, close.centerX - 24f, close.centerY, minRef)).id
        )
        assertEquals(
            "window:${window.id}:close",
            assertNotNull(Touch.hit(scene, close.centerX, close.centerY - 20f, minRef)).id
        )
    }

    @Test
    fun aTapOutsideTheWindowNeverClosesIt() {
        // The box grew for a fingertip, but it may not grow out of the window: 15 px past the right
        // edge at title-bar height is a tap on nothing, not a tap that closes the window.
        val scene = Fixtures.desktopLight
        val window = assertNotNull(scene.desktop?.focused())
        val minRef = Touch.minTargetRef(phoneWidthDp)
        assertNull(Touch.hit(scene, window.right + 15f, window.top + ChromeTokens.TITLE_H / 2f, minRef))
    }

    @Test
    fun thePillBandNeverReachesIntoTheWindowContent() {
        // The light chrome's pill hangs below the window, and its band stops at the bottom edge, so a
        // tap just inside the window on the page is the page's rather than a glyph's. Inert while a
        // real view hosts the page; live the moment the window paints its own content.
        val scene = Fixtures.desktopLight
        val window = assertNotNull(scene.desktop?.focused())
        val minRef = Touch.minTargetRef(phoneWidthDp)
        val inside = assertNotNull(Touch.hit(scene, window.centerX, window.bottom - 4f, minRef))
        assertEquals("window:${window.id}:content", inside.id)
    }

    @Test
    fun aWindowDragsFromAnywhereOnItsTitleBar() {
        val scene = Fixtures.desktopLight
        val window = assertNotNull(scene.desktop?.focused())
        val minRef = Touch.minTargetRef(ciWidthDp)
        assertEquals(
            "window:${window.id}:drag",
            assertNotNull(Touch.hit(scene, window.left + 30f, window.top + 4f, minRef)).id,
            "the leading end of the title bar drags"
        )
        assertEquals(
            "window:${window.id}:drag",
            assertNotNull(Touch.hit(scene, window.right - 200f, window.top + ChromeTokens.TITLE_H - 2f, minRef)).id,
            "so does the trailing end, short of the window buttons"
        )
    }

    @Test
    fun aDarkChromeWindowDragsFromItsGripBand() {
        val scene = Fixtures.desktop
        val window = assertNotNull(scene.desktop?.focused())
        val minRef = Touch.minTargetRef(ciWidthDp)
        // A window target's box is measured in window space, so the check is behavioural: the band
        // has to reach past the bottom edge, where a finger is, and up into the strip above it.
        assertEquals(
            "window:${window.id}:drag",
            assertNotNull(Touch.hit(scene, window.centerX, window.bottom + 18f, minRef)).id,
            "the band reaches past the bottom edge"
        )
        assertEquals(
            "window:${window.id}:drag",
            assertNotNull(Touch.hit(scene, window.centerX, window.bottom - 12f, minRef)).id,
            "and up into the strip inside the edge"
        )
    }

    @Test
    fun aTapInsideTheFrontWindowNeverReachesTheOneBehind() {
        val scene = Fixtures.desktopTwo
        val desktop = assertNotNull(scene.desktop)
        val front = assertNotNull(desktop.focused())
        val minRef = Touch.minTargetRef(ciWidthDp)
        assertEquals(front.id, Touch.windowIdOf(assertNotNull(Touch.hit(scene, front.centerX, front.centerY, minRef)).id))
        // The back window's own body still answers where it shows.
        val back = desktop.visible().first { it.id != front.id }
        val shown = Touch.hit(scene, back.left + 4f, back.centerY, minRef)
        assertEquals(back.id, Touch.windowIdOf(assertNotNull(shown).id))
    }

    @Test
    fun aTaskbarSlotBringsBackEachMinimisedWindow() {
        val scene = Fixtures.desktopTwo
        val desktop = assertNotNull(scene.desktop)
        val minimised = desktop.minimize(desktop.visible().first().id)
        val hidden = minimised.minimized().first()
        val withMinimised = scene.copy(desktop = minimised)
        val minRef = Touch.minTargetRef(ciWidthDp)
        // With no strip passed there is no slot: the strip is an argument, not a number invented here.
        assertTrue(Touch.targets(withMinimised, minRef).none { it.kind == TouchTarget.Kind.TASKBAR_SLOT })
        val strip = Taskbar.strip()
        val slots = Touch.targets(withMinimised, minRef, strip).filter { it.kind == TouchTarget.Kind.TASKBAR_SLOT }
        // One slot per open window, the minimised one included, in stacking order.
        assertEquals(minimised.windows.size, slots.size)
        assertEquals("taskbar:${hidden.id}", slots.first().id)
        assertEquals(
            "taskbar:${hidden.id}",
            assertNotNull(Touch.hit(withMinimised, slots.first().paintCx, slots.first().paintCy, minRef, strip)).id
        )
    }

    @Test
    fun aWindowIsNotTouchableWhileTheLauncherIsOpen() {
        val scene = Fixtures.desktop.copy(launcher = Fixtures.launcher.launcher)
        assertTrue(Touch.targets(scene, Touch.minTargetRef(ciWidthDp)).none { it.isWindow })
    }

    @Test
    fun aGlyphIsNamedByTheGlyphNotItsPosition() {
        val scene = Fixtures.desktop
        val window = assertNotNull(scene.desktop?.focused())
        val minRef = Touch.minTargetRef(ciWidthDp)
        val glyphs = scene.chrome.pillGlyphs(window)
        glyphs.forEachIndexed { index, icon ->
            val (gx, gy) = scene.chrome.pillGlyphCenter(window, index)
            val target = assertNotNull(Touch.hit(scene, gx, gy, minRef))
            assertEquals("window:${window.id}:glyph:${icon.name}", target.id)
            assertEquals(icon, Touch.pillIconOf(target.id))
        }
    }

    @Test
    fun aTurnedWindowIsHitWhereItIsDrawnNotWhereItsFlatRectangleWas() {
        val window = Fixtures.browserWindow()
        val tilt = 26f
        val scene = Scene(desktop = Desktop(listOf(window)), chrome = DarkPillChrome)
        val minRef = Touch.minTargetRef(ciWidthDp)
        fun hitAt(x: Float, y: Float, deg: Float) = Touch.hit(scene, x, y, minRef, tiltOf = { deg })

        // The centre of a window is the fixed point of the turn, so it hits at any angle.
        assertEquals("window:browser:content", assertNotNull(hitAt(window.centerX, window.centerY, tilt)).id)
        // The pill travels with the window: its glyph is hit at the glyph's own centre.
        val (gx, gy) = DarkPillChrome.pillGlyphCenter(window, 0)
        assertEquals("window:browser:glyph:BACK", assertNotNull(hitAt(gx, gy, tilt)).id)
        // A point just inside the flat rectangle's far edge is off the turned window, and the same
        // point does hit when the window stands flat. This is the whole reason the tap is projected.
        val farX = window.left + 2f
        val inWindowSpace = Projection.toWindow(
            window.left, window.top, window.width, window.height, tilt, farX, window.top + 40f
        )
        assertTrue(inWindowSpace[0] < 0f, "the flat edge is outside the turned window")
        assertNull(hitAt(farX, window.top + 40f, tilt))
        assertNotNull(hitAt(farX, window.top + 40f, 0f))
    }

    @Test
    fun theExactPointsTheCaptureScriptTapsLandOnTheTargetTheyName() {
        // The emulator steps in scripts/capture-scenes.sh tap these exact points, on the same window
        // the capture scenes open: the wide window, 500 x 285 at (288, 600). Holding them here means a
        // failed capture step is about the device, not about the geometry going stale.
        val minRef = Touch.minTargetRef(576f)
        val dark = Scene(desktop = Desktop(listOf(Fixtures.browserWindow())), chrome = DarkPillChrome)
        // 23 px under the EXPAND glyph's centre: outside the paint, inside the 48 dp box.
        assertEquals("window:browser:glyph:EXPAND", assertNotNull(Touch.hit(dark, 304f, 454f, minRef)).id)
        // 21 px under the painted grip: outside the old tolerance, inside the band.
        assertEquals("window:browser:drag", assertNotNull(Touch.hit(dark, 300f, 755f, minRef)).id)

        val light = Scene(desktop = Desktop(listOf(Fixtures.browserWindow())), chrome = LightBarChrome)
        // The close button's centre, and a point on the title bar clear of the window buttons.
        assertEquals("window:browser:close", assertNotNull(Touch.hit(light, 520f, 472f, minRef)).id)
        assertEquals("window:browser:drag", assertNotNull(Touch.hit(light, 200f, 462f, minRef)).id)
    }


    @Test
    fun anExpandedWindowIsHitWhereItIsDrawnWhenTheHeadTurns() {
        // EXPAND fills most of the frame: 544 x 804 in the middle of the 576 x 1024 room. Almost the
        // whole glass is covered, so what keeps it a window standing in the room rather than a picture
        // pasted on the glass is that the turn moves it. Ten degrees moves it fifty pixels like every
        // other window, and a tap has to follow it there.
        val expanded = Window(
            id = "win-browser",
            kind = WindowKind.WEB,
            title = "",
            centerX = Spec.REF_W / 2f,
            centerY = Spec.REF_H / 2f,
            width = Spec.REF_W - 32f,
            height = Spec.REF_H - 220f
        )
        val flat = Scene(desktop = Desktop(listOf(expanded)))
        val turned = flat.withYawDegrees(10f)
        val drawn = turned.desktop!!.byId("win-browser")!!
        assertEquals(Spec.REF_W / 2f - 50f, drawn.centerX, 0.01f, "ten degrees moves the window fifty pixels")
        assertEquals(expanded.width, drawn.width, 0.01f, "the turn moves the window, it does not resize it")
        // x = 540 is inside the flat rectangle (16..560) and outside the turned one (-34..510).
        assertNotNull(hit(flat, 540f, 200f), "the flat rectangle covers 540")
        assertNull(hit(turned, 540f, 200f), "a tap past the edge the window is drawn at lands on nothing")
        assertNotNull(hit(turned, 480f, 200f), "a tap inside the drawn edge still lands on the window")
    }

    @Test
    fun everyTaskbarSlotSitsInsideTheStripAndNeverOverlapsAWindow() {
        val scene = Fixtures.desktopTwo
        val desktop = assertNotNull(scene.desktop)
        val strip = Taskbar.strip()
        val slots = Taskbar.slots(desktop)
        assertEquals(desktop.windows.size, slots.size, "the strip lists every open window")
        for (slot in slots) {
            assertTrue(slot.rect.top >= strip.top - 0.01f, "${slot.windowId}: the slot is inside the strip")
            assertTrue(slot.rect.bottom <= strip.bottom + 0.01f, "${slot.windowId}: the slot is inside the strip")
            assertTrue(slot.rect.height >= Touch.minTargetRef(ciWidthDp) - 0.01f, "${slot.windowId}: 48 dp tall")
        }
        // The strip is reserved room: no window may be placed so that it reaches under the strip.
        val pushed = desktop.place(desktop.windows.first().id, 288f, Spec.REF_H)
        for (window in pushed.windows) {
            assertTrue(window.bottom <= strip.top + 0.01f, "${window.id} stops at the strip's top edge")
        }
        // And a window's own body never answers inside the strip, so a slot cannot be swallowed.
        val targets = Touch.targets(scene, Touch.minTargetRef(ciWidthDp), strip)
        for (target in targets.filter { it.isWindow }) {
            assertTrue(target.paintBottom <= strip.top + 0.01f, "${target.id} reaches into the strip")
        }
    }

    @Test
    fun twoWindowsOfTheSameKindAreStillToldApartInTheStrip() {
        // Two web windows carry the same kind glyph, so the strip numbers every slot in strip order and
        // the numeral is what tells them apart. Without it the strip lists two identical slots.
        val first = Fixtures.browserWindow(z = 1)
        val second = first.copy(id = "win-short", appId = "short", z = 2)
        val desktop = Desktop(listOf(first, second))
        val slots = Taskbar.slots(desktop)
        assertEquals(2, slots.size)
        assertEquals(listOf(1, 2), slots.map { it.index }, "slots keep their place in the strip")
        assertEquals(first.kind, second.kind, "the glyph alone cannot tell these two apart")
        assertEquals(listOf("١", "٢"), slots.map { it.badge }, "each carries its place as a numeral")
        // A kind that appears once carries no numeral: its glyph already says what it is.
        val lone = Taskbar.slots(Desktop(listOf(Fixtures.videoWindow())))
        assertEquals(1, lone.size)
        assertNull(lone[0].badge, "a lone window needs no number")
        // And in a strip of three, only the duplicated pair is numbered, by its place.
        val mixed = Taskbar.slots(Desktop(listOf(first, second, Fixtures.videoWindow(z = 3))))
        assertEquals(listOf("١", "٢", null), mixed.map { it.badge })
        // The one in front is the one the strip marks as focused.
        assertTrue(slots[1].focused)
        assertTrue(!slots[0].focused)
    }

    @Test
    fun aSlotIsHitAcrossItsWholePitchWithNoDeadGap() {
        // A tap between two slots still belongs to the nearer one: a taskbar with dead gaps reads as a
        // strip that stopped working at the seams.
        val scene = Fixtures.desktopTwo
        val minRef = Touch.minTargetRef(ciWidthDp)
        val strip = Taskbar.strip()
        val slots = Taskbar.slots(assertNotNull(scene.desktop))
        val seam = slots[0].rect.right + 1f
        val target = Touch.hit(scene, seam, strip.centerY, minRef, strip)
        assertNotNull(target, "a tap on the seam between two slots lands on a slot")
        assertEquals(TouchTarget.Kind.TASKBAR_SLOT, target!!.kind)
    }

    @Test
    fun everyWindowTargetIdReadsBackToTheWindowItBelongsTo() {
        // The overlay resolves a tapped target by parsing its id back to a window. A glyph target has
        // one more segment than a drag target, and reading back from the last colon turned
        // window:win-browser:glyph:EXPAND into win-browser:glyph, which named no window, so the glyph
        // logged as hit and then did nothing.
        for (scene in windowScenes) {
            val minRef = Touch.minTargetRef(ciWidthDp)
            // The strip is passed too: a slot stands for a window, and its id has to read back the same way.
            for (target in Touch.targets(scene, minRef, Taskbar.strip())) {
                if (!target.isWindow && target.kind != TouchTarget.Kind.TASKBAR_SLOT) continue
                val id = Touch.windowIdOf(target.id)
                assertNotNull(id, "${target.id} names no window")
                assertNotNull(scene.desktop?.byId(id!!), "${target.id} names $id, which is not a window")
            }
        }
    }
}
