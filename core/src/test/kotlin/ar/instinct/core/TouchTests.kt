package ar.instinct.core

import kotlin.math.abs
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
}
