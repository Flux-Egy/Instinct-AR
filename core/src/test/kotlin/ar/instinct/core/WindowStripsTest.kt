package ar.instinct.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The strips are geometry, so the geometry is testable without a screen: a tab that is drawn must be
 * the tab a tap returns, and a slot that has nothing in it must answer nothing.
 */
class WindowStripsTest {

    private fun browser(tabs: List<String> = listOf("جوجل", "الأخبار", "فيديو"), selected: Int = 0) =
        Window(
            id = "win-browser",
            kind = WindowKind.WEB,
            title = "المتصفح",
            centerX = Spec.REF_W / 2f,
            centerY = 430f,
            tabs = tabs,
            selectedTab = selected
        )

    private val chrome: WindowChrome = LightBarChrome

    @Test
    fun aTapOnATabReturnsThatTab() {
        val w = browser()
        val slot = chrome.topSlotRect(w)
        assertNotNull(slot)
        val boxes = WindowStrips.tabs(w, slot)
        assertEquals(3, boxes.size)
        boxes.forEach { box ->
            val x = box.frame.centerX
            val y = box.frame.centerY
            assertEquals(box.index, WindowStrips.hitTab(w, slot, x, y), "tab ${box.index}")
        }
    }

    @Test
    fun tabsNeverOverlapAndStayInsideTheSlot() {
        val w = browser()
        val slot = chrome.topSlotRect(w)!!
        val boxes = WindowStrips.tabs(w, slot)
        boxes.zipWithNext().forEach { (a, b) ->
            assertTrue(b.frame.left >= a.frame.right, "tab ${b.index} starts before tab ${a.index} ends")
        }
        boxes.forEach {
            assertTrue(it.frame.left >= slot.left, "tab ${it.index} leaves the slot on the left")
            assertTrue(it.frame.right <= slot.right, "tab ${it.index} leaves the slot on the right")
        }
    }

    @Test
    fun theNewTabControlIsOnlyThereWhenThereIsRoom() {
        val roomy = browser(tabs = listOf("واحد"))
        val slot = chrome.topSlotRect(roomy)!!
        assertNotNull(WindowStrips.newTabFrame(roomy, slot))

        // Fourteen tabs cannot fit at the minimum width, so the strip stops at the edge.
        val crowded = browser(tabs = (1..14).map { "تبويب $it" })
        val crowdedSlot = chrome.topSlotRect(crowded)!!
        val boxes = WindowStrips.tabs(crowded, crowdedSlot)
        assertTrue(boxes.size < 14, "crowded tabs must stop at the edge, not shrink to nothing")
        assertNull(WindowStrips.newTabFrame(crowded, crowdedSlot))
    }

    @Test
    fun theCloseCrossBelongsToTheSelectedTabOnly() {
        val w = browser(selected = 1)
        val slot = chrome.topSlotRect(w)!!
        val selected = WindowStrips.tabs(w, slot).first { it.selected }
        val crossX = selected.frame.right - 9f
        assertTrue(WindowStrips.hitTabClose(w, slot, crossX, selected.frame.centerY))
        val other = WindowStrips.tabs(w, slot).first { !it.selected }
        assertTrue(!WindowStrips.hitTabClose(w, slot, other.frame.right - 9f, other.frame.centerY))
    }

    @Test
    fun aPageWindowHasNoControlBarAndAClipDoes() {
        val page = browser()
        assertEquals(emptyList(), WindowStrips.controlGlyphs(page))
        assertNull(chrome.bottomSlotRect(page))

        val clip = Window(
            id = "win-clip", kind = WindowKind.VIDEO, title = "فيديو",
            centerX = Spec.REF_W / 2f, centerY = 430f, controlBar = true
        )
        val slot = chrome.bottomSlotRect(clip)
        assertNotNull(slot)
        assertEquals(4, WindowStrips.controlGlyphs(clip).size)
        val glyphs = WindowStrips.controlGlyphs(clip)
        val (gx, gy) = WindowStrips.controlGlyphCenter(slot, 1)
        assertEquals(glyphs[1], WindowStrips.hitControl(clip, slot, gx, gy))
    }

    @Test
    fun theTrackAnswersAFractionAndTheGlyphsAreNotTheTrack() {
        val clip = Window(
            id = "win-clip", kind = WindowKind.VIDEO, title = "فيديو",
            centerX = Spec.REF_W / 2f, centerY = 430f, controlBar = true
        )
        val slot = chrome.bottomSlotRect(clip)!!
        val track = WindowStrips.trackFrame(clip, slot)
        val middle = WindowStrips.hitTrack(clip, slot, track.centerX, track.centerY)
        assertNotNull(middle)
        assertTrue(middle > 0.3f && middle < 0.7f, "the middle of the track is about half the clip")

        val (gx, gy) = WindowStrips.controlGlyphCenter(slot, 0)
        assertNull(WindowStrips.hitTrack(clip, slot, gx, gy), "a transport glyph is not the track")
        assertNotNull(WindowStrips.hitControl(clip, slot, gx, gy))
    }

    @Test
    fun theSelectedTabIsTheOnlyOneOnASurface() {
        // The painter reads this: exactly one tab reports selected, whatever the index.
        (0..2).forEach { index ->
            val w = browser(selected = index)
            val slot = chrome.topSlotRect(w)!!
            assertEquals(1, WindowStrips.tabs(w, slot).count { it.selected }, "selected $index")
        }
    }
}
