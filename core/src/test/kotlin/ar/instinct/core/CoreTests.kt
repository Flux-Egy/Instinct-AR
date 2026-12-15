package ar.instinct.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DwellControllerTest {

    @Test
    fun firesOnceWhenTheDwellCompletes() {
        val dwell = DwellController(dwellMs = 1000L)
        var fires = 0
        repeat(100) { step ->
            if (dwell.update("handle", 20L)) fires++
            if (step == 49) assertEquals(1f, dwell.progress, 0.001f)
        }
        assertEquals(1, fires, "dwell must fire exactly once per target")
    }

    @Test
    fun doesNotFireBeforeTheDwellTime() {
        val dwell = DwellController(dwellMs = 1900L)
        repeat(94) { dwell.update("handle", 20L) } // 1880 ms
        assertEquals(0, dwell.fireCount)
        assertTrue(dwell.progress > 0.98f && dwell.progress < 1f)
    }

    @Test
    fun resetsWhenTheGazeTargetChanges() {
        val dwell = DwellController(dwellMs = 1000L)
        repeat(30) { dwell.update("a", 20L) }
        dwell.update("b", 20L)
        assertEquals("b", dwell.target)
        assertEquals(0.02f, dwell.progress, 0.001f)
        assertEquals(0, dwell.fireCount)
    }

    @Test
    fun clearsWhenThereIsNoTarget() {
        val dwell = DwellController(dwellMs = 1000L)
        repeat(10) { dwell.update("a", 20L) }
        dwell.update(null, 20L)
        assertEquals(null, dwell.target)
        assertEquals(0f, dwell.progress)
    }

    @Test
    fun firesAgainAfterLookingAwayAndBack() {
        val dwell = DwellController(dwellMs = 200L)
        repeat(12) { dwell.update("a", 20L) }
        assertEquals(1, dwell.fireCount)
        dwell.update(null, 20L)
        repeat(12) { dwell.update("a", 20L) }
        assertEquals(2, dwell.fireCount)
    }
}

class GesturesTest {

    private val panel = Panel(
        id = "p", kind = PanelKind.VIDEO,
        centerX = 288f, centerY = 500f,
        width = 330f, height = 480f
    )

    @Test
    fun handleIsAboveTheCornerInPriority() {
        val x = panel.centerX
        val y = panel.bottom - Spec.HANDLE_H
        assertEquals(GrabTarget.HANDLE, Gestures.resolve(panel, x, y))
    }

    @Test
    fun cornerIsDetectedAtTheBottomRight() {
        assertEquals(GrabTarget.CORNER, Gestures.resolve(panel, panel.right, panel.bottom))
    }

    @Test
    fun controlPillIsDetectedAboveThePanel() {
        assertEquals(GrabTarget.CONTROL_PILL, Gestures.resolve(panel, panel.centerX, panel.pillCenterY()))
    }

    @Test
    fun moveTranslatesByExactlyTheDelta() {
        val moved = Gestures.move(panel, 40f, -25f)
        assertEquals(panel.centerX + 40f, moved.centerX)
        assertEquals(panel.centerY - 25f, moved.centerY)
        assertEquals(panel.width, moved.width)
        assertEquals(panel.height, moved.height)
    }

    @Test
    fun resizeKeepsTheAspectRatio() {
        val resized = Gestures.resize(panel, 60f, 10f)
        assertTrue(abs(resized.aspect - panel.aspect) < 0.01f, "aspect must hold: ${resized.aspect} vs ${panel.aspect}")
        assertTrue(resized.width > panel.width)
        assertEquals(panel.left, resized.left, 0.01f)
        assertEquals(panel.top, resized.top, 0.01f)
    }

    @Test
    fun resizeClampsToTheMinimumSize() {
        val resized = Gestures.resize(panel, -10000f, -10000f)
        assertTrue(resized.width >= Spec.MIN_PANEL_W - 0.01f)
        assertTrue(resized.height >= Spec.MIN_PANEL_H - 0.01f)
        assertTrue(abs(resized.aspect - panel.aspect) < 0.01f)
    }

    @Test
    fun panelBodyIsNotAChromeTarget() {
        assertEquals(GrabTarget.NONE, Gestures.resolve(panel, panel.centerX, panel.centerY))
    }

    @Test
    fun launcherSlotsMatchTheReferenceGrid() {
        val slots = Gestures.launcherSlots(9)
        assertEquals(9, slots.size)
        assertEquals(Spec.ICON_ROW1_Y, slots[0].second)
        assertEquals(Spec.ICON_ROW2_Y, slots[5].second)
        // Row one is centred: five icons, pitch 66.
        assertEquals(Spec.REF_W / 2f - 2 * Spec.ICON_PITCH_X, slots[0].first, 0.01f)
        assertEquals(Spec.REF_W / 2f, slots[2].first, 0.01f)
        // Row two is centred under row one: four icons.
        assertEquals(Spec.REF_W / 2f - 1.5f * Spec.ICON_PITCH_X, slots[5].first, 0.01f)
    }
}

class LayoutSpecTest {

    @Test
    fun specRatiosMatchTheMeasuredReferenceFrame() {
        assertEquals(0.076f, Spec.ICON_D / Spec.REF_W, 0.002f)
        assertEquals(0.033f, Spec.CURSOR_D / Spec.REF_W, 0.002f)
        assertEquals(0.356f, Spec.CONTROL_PILL_W / Spec.REF_W, 0.005f)
        assertEquals(0.208f, Spec.HANDLE_W / Spec.REF_W, 0.004f)
    }

    @Test
    fun pillSitsAboveThePanelUnlessItIsBelow() {
        val p = Panel("p", PanelKind.VIDEO, 288f, 500f, 330f, 480f)
        assertTrue(p.pillCenterY() < p.top)
        val below = p.copy(pillBelow = true)
        assertTrue(below.pillCenterY() > below.bottom)
    }

    @Test
    fun webPanelsCarryBrowserChromeAndVideoPanelsCarryMediaChrome() {
        val web = Panel("w", PanelKind.WEB, 288f, 500f)
        assertEquals(listOf(PillIcon.BACK, PillIcon.RELOAD, PillIcon.EXPAND, PillIcon.COLLAPSE, PillIcon.CLOSE), web.pillIcons())
        val video = Panel("v", PanelKind.VIDEO, 288f, 500f, playing = true, muted = true)
        assertEquals(7, video.pillIcons().size)
        assertEquals(PillIcon.PLAY, video.pillIcons()[1])
        assertEquals(PillIcon.MUTE, video.pillIcons()[3])
        assertEquals(PillIcon.PAUSE, video.copy(playing = false).pillIcons()[1])
    }

    @Test
    fun environmentsMatchTheReferenceMenu() {
        assertEquals(10, Environments.options.size)
        // The reference menu says "غرفتك"; the user asked for Modern Standard Arabic in the app.
        assertEquals("الغرفة", Environments.options[Environments.indexOf("room")].label)
        assertEquals(EnvGlyph.FILM, Environments.options[Environments.indexOf("cinema")].glyph)
    }

    @Test
    fun launcherHasTwoPagesAndTheSecondHoldsTheGames() {
        assertEquals(2, LauncherCatalog.pages.size)
        assertEquals(9, LauncherCatalog.pages[0].tiles.size)
        assertEquals(2, LauncherCatalog.pages[1].tiles.size)
        assertEquals(TileGlyph.GAME_DARK, LauncherCatalog.pages[1].tiles[0].glyph)
    }

    @Test
    fun handOverlayHasTwentyOneJointsAndValidBones() {
        val hand = HandState.referencePinchHand()
        assertEquals(21, hand.jointCount)
        for (i in hand.bones.indices) {
            assertTrue(hand.bones[i] in 0 until hand.jointCount)
        }
        assertFalse(hand.bones.size % 2 != 0)
    }
}
