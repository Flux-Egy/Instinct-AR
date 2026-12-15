package ar.instinct.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The window system's behaviour, proved without a screen: stacking, focus, closing and dragging. */
class DesktopTest {

    private fun window(
        id: String,
        appId: String = id,
        kind: WindowKind = WindowKind.WEB,
        z: Int = 0,
        centerX: Float = 288f,
        centerY: Float = 420f
    ) = Window(
        id = id,
        kind = kind,
        title = id,
        centerX = centerX,
        centerY = centerY,
        width = 400f,
        height = 300f,
        z = z,
        appId = appId
    )

    @Test
    fun openingAWindowPutsItInFrontAndFocusesIt() {
        val desktop = Desktop().open(window("a")).open(window("b"))
        assertEquals(2, desktop.windows.size)
        assertEquals("b", desktop.focused()?.id)
        assertTrue(desktop.isFocused("b"))
    }

    @Test
    fun openingTheSameAppAgainBringsItForwardInsteadOfStackingASecondCopy() {
        val desktop = Desktop().open(window("a", appId = "browser"))
            .open(window("b", appId = "video"))
        assertEquals("b", desktop.focused()?.id)
        val again = desktop.open(window("a2", appId = "browser"))
        assertEquals(2, again.windows.size, "one window per app: no second copy")
        assertEquals("a", again.focused()?.id, "the app's existing window comes forward")
    }

    @Test
    fun openingAMinimizedAppRestoresIt() {
        val desktop = Desktop().open(window("a", appId = "browser")).minimize("a")
        assertNull(desktop.focused())
        val restored = desktop.open(window("a", appId = "browser"))
        assertEquals("a", restored.focused()?.id)
        assertTrue(restored.visible().any { it.id == "a" })
    }

    @Test
    fun raisingTheBackWindowMakesItTheFocusedOne() {
        val desktop = Desktop().open(window("a")).open(window("b"))
        val raised = desktop.raise("a")
        assertEquals("a", raised.focused()?.id)
        assertEquals(listOf("b", "a"), raised.visible().map { it.id }, "draw order follows z")
    }

    @Test
    fun closingTheFocusedWindowHandsFocusToTheOneUnderIt() {
        val desktop = Desktop().open(window("a")).open(window("b"))
        val closed = desktop.close("b")
        assertEquals(1, closed.windows.size)
        assertEquals("a", closed.focused()?.id)
    }

    @Test
    fun closingTheLastWindowLeavesAnEmptyDesktop() {
        val closed = Desktop().open(window("a")).close("a")
        assertTrue(closed.isEmpty())
        assertNull(closed.focused())
    }

    @Test
    fun minimizeTakesTheWindowOffTheDesktopButKeepsIt() {
        val desktop = Desktop().open(window("a")).minimize("a")
        assertTrue(desktop.visible().isEmpty())
        assertEquals(1, desktop.windows.size)
        assertEquals(listOf("a"), desktop.minimized().map { it.id })
        assertEquals("a", desktop.restore("a").focused()?.id)
    }

    @Test
    fun aDragMovesTheWindowOneToOne() {
        val desktop = Desktop().open(window("a", centerX = 288f, centerY = 420f))
        val moved = desktop.moveBy("a", 40f, -30f)
        assertEquals(328f, moved.byId("a")!!.centerX, 0.01f)
        assertEquals(390f, moved.byId("a")!!.centerY, 0.01f)
    }

    @Test
    fun aDragCannotPushTheWindowOutOfReach() {
        val desktop = Desktop().open(window("a"))
        val far = desktop.moveBy("a", 5000f, 5000f).byId("a")!!
        assertTrue(far.left < Spec.REF_W, "some of the window stays in the frame")
        assertTrue(far.left >= Spec.REF_W - ChromeTokens.KEEP_VISIBLE - 0.5f)
        assertTrue(far.top < Spec.REF_H)
        val back = desktop.moveBy("a", -5000f, -5000f).byId("a")!!
        assertTrue(back.right > 0f)
        assertTrue(back.top <= Spec.REF_H - ChromeTokens.KEEP_VISIBLE + 0.5f)
    }

    @Test
    fun theContentAreaSitsInsideTheWindowAndClearOfTheChrome() {
        listOf(DarkPillChrome, LightBarChrome).forEach { chrome ->
            val w = window("a")
            val content = chrome.contentRect(w)
            assertTrue(content.left >= w.left, "${chrome.id}: content starts inside the left edge")
            assertTrue(content.right <= w.right, "${chrome.id}: content ends inside the right edge")
            assertTrue(content.top >= w.top, "${chrome.id}: content starts below the top edge")
            assertTrue(content.bottom <= w.bottom, "${chrome.id}: content ends above the bottom edge")
            assertTrue(content.height > 40f, "${chrome.id}: there is room for content")
        }
    }

    @Test
    fun theLightTitleBarCarvesItselfOffTheContentAndCarriesTheDragStrip() {
        val w = window("a")
        val content = LightBarChrome.contentRect(w)
        assertEquals(w.top + ChromeTokens.TITLE_H, content.top, 0.01f)
        val drag = LightBarChrome.dragRect(w)
        assertTrue(drag.contains(w.centerX, w.top + 4f), "the title bar is the drag strip")
        assertTrue(!drag.contains(w.centerX, content.centerY), "the content is not a drag strip")
    }

    @Test
    fun theCloseControlIsWhereTheChromeDrawsIt() {
        val w = window("a")
        // Light chrome: a button at the trailing end of the title bar.
        val close = LightBarChrome.closeRect(w)
        assertTrue(close.right <= w.right && close.right > w.right - 40f)
        assertTrue(close.centerY < w.top + ChromeTokens.TITLE_H)
        // Dark chrome: the red X at the end of the floating pill.
        val pillClose = DarkPillChrome.closeRect(w)
        val glyphs = DarkPillChrome.pillGlyphs(w)
        val (gx, gy) = DarkPillChrome.pillGlyphCenter(w, glyphs.size - 1)
        assertEquals(gx, pillClose.centerX, 0.01f)
        assertEquals(gy, pillClose.centerY, 0.01f)
        assertEquals(PillIcon.CLOSE, glyphs.last())
    }

    @Test
    fun aTapLandsOnTheGlyphThatWasDrawnThere() {
        val w = window("clip", kind = WindowKind.VIDEO)
        val minRef = Touch.minTargetRef(576f)
        listOf(DarkPillChrome, LightBarChrome).forEach { chrome ->
            val glyphs = chrome.pillGlyphs(w)
            assertEquals(6, glyphs.size, "${chrome.id}: a clip window's pill drives playback")
            val scene = Scene(desktop = Desktop(listOf(w)), chrome = chrome)
            glyphs.indices.forEach { index ->
                val (gx, gy) = chrome.pillGlyphCenter(w, index)
                // The one hit test the app runs, asked the same question the finger asks.
                val target = assertNotNull(Touch.hit(scene, gx, gy, minRef), "${chrome.id}: glyph $index")
                assertEquals(glyphs[index], Touch.pillIconOf(target.id))
                assertEquals("window:clip:glyph:${glyphs[index].name}", target.id)
            }
            assertNull(
                Touch.hit(scene, w.centerX, w.bottom + 200f, minRef),
                "${chrome.id}: far below the pill is nothing"
            )
        }
    }

    @Test
    fun thePillStaysInsideTheFrameNearTheTopAndBottomEdges() {
        val high = window("a", centerY = 120f)
        val low = window("b", centerY = 940f)
        listOf(DarkPillChrome, LightBarChrome).forEach { chrome ->
            val highRect = chrome.pillRect(high)
            assertTrue(highRect.top >= 0f, "${chrome.id}: the pill above a high window stays on screen")
            val lowRect = chrome.pillRect(low)
            assertTrue(lowRect.bottom <= Spec.REF_H, "${chrome.id}: the pill below a low window stays on screen")
        }
    }

    @Test
    fun aTapOnAWindowResolvesToOneNamedTarget() {
        // One hit test for the whole app: the same Touch map the overlay uses, so this asserts the
        // exact target id a tap would log.
        val w = window("browser")
        val minRef = Touch.minTargetRef(576f)
        val light = Scene(desktop = Desktop(listOf(w.copy(z = 1))), chrome = LightBarChrome)
        val dark = Scene(desktop = Desktop(listOf(w.copy(z = 1))), chrome = DarkPillChrome)
        fun targetAt(scene: Scene, x: Float, y: Float) = Touch.hit(scene, x, y, minRef)?.id

        assertEquals("window:browser:drag", targetAt(light, w.centerX, w.top + 6f), "the title bar drags")
        val close = LightBarChrome.closeRect(w)
        assertEquals("window:browser:close", targetAt(light, close.centerX, close.centerY), "the close button closes")
        assertEquals("window:browser:content", targetAt(light, w.centerX, w.centerY), "the content slot holds the page")
        val (gx, gy) = DarkPillChrome.pillGlyphCenter(w, 0)
        assertEquals("window:browser:glyph:BACK", targetAt(dark, gx, gy), "a glyph is named by the glyph")
    }

    @Test
    fun theTopmostWindowAnswersATapWhereTheyOverlap() {
        // The back window sits up and to the left, so part of it shows beside the front one.
        val back = window("back", z = 1, centerX = 180f, centerY = 300f)
        val front = window("front", z = 2)
        val scene = Scene(desktop = Desktop(listOf(back, front)), chrome = LightBarChrome)
        val minRef = Touch.minTargetRef(576f)
        val frontHit = assertNotNull(Touch.hit(scene, front.centerX, front.centerY, minRef))
        assertEquals("front", Touch.windowIdOf(frontHit.id))
        val backHit = assertNotNull(Touch.hit(scene, back.left + 6f, back.top + 60f, minRef))
        assertEquals("back", Touch.windowIdOf(backHit.id), "a tap on the part of the back window that shows reaches it")
    }

    @Test
    fun theBrowserAndClipWindowsCarryTheirSlots() {
        val browser = Fixtures.browserWindow()
        assertEquals(3, browser.tabs.size)
        val clip = Fixtures.videoWindow()
        assertTrue(clip.controlBar)
        listOf(DarkPillChrome, LightBarChrome).forEach { chrome ->
            val tabs = chrome.topSlotRect(browser)
            assertNotNull(tabs, "${chrome.id}: a browser window exposes a top slot")
            assertEquals(ChromeTokens.TOP_SLOT_H, tabs.height, 0.01f)
            val content = chrome.contentRect(browser)
            assertTrue(content.top >= tabs.bottom - 0.01f, "${chrome.id}: tabs do not overlap the page")
            val bar = chrome.bottomSlotRect(clip)
            assertNotNull(bar, "${chrome.id}: a clip window exposes a bottom slot")
            assertTrue(chrome.contentRect(clip).bottom <= bar.top + 0.01f)
            assertNull(chrome.topSlotRect(clip), "${chrome.id}: a window with no tabs has no top slot")
        }
    }

    @Test
    fun windowsFollowTheRoomWhenTheViewTurns() {
        val scene = Fixtures.desktopTwo
        val turned = scene.withYawDegrees(10f)
        val before = scene.desktop!!.byId("browser")!!.centerX
        val after = turned.desktop!!.byId("browser")!!.centerX
        assertEquals(before - 50f, after, 0.01f, "ten degrees moves the window fifty pixels")
    }
}
