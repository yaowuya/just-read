package app.justread.reader

import app.justread.domain.ReaderSettings
import app.justread.domain.TapAction
import app.justread.domain.tapAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderControlsTest {
    @Test fun unchangedTouchDefaultsAndInvalidBackupsKeepTheMenuReachable() {
        val saved = ReaderSettings()
        assertEquals(TapAction.PREVIOUS, saved.tapAction(.21f, .8f))
        assertEquals(TapAction.MENU, saved.tapAction(.22f, .2f))
        assertEquals(TapAction.MENU, saved.tapAction(.78f, .9f))
        assertEquals(TapAction.NEXT, saved.tapAction(.79f, .4f))
        listOf("NNNNNNNNN", "NTX", "PPPPM??PP").forEach { zones ->
            assertEquals("", saved.copy(tapZones = zones).clamped().tapZones)
        }
    }

    @Test fun customZonesApplyToTopAndBottomAndClampTouchesOnEdges() {
        val settings = ReaderSettings(tapZones = "PTSPMNNNN").clamped()
        assertEquals(TapAction.CONTENTS, settings.tapAction(.6f, .1f))
        assertEquals(TapAction.SEARCH, settings.tapAction(1f, 0f))
        assertEquals(TapAction.NEXT, settings.tapAction(0f, 1f))
        assertEquals(TapAction.MENU, settings.tapAction(.5f, .5f))
    }

    @Test fun toolbarPreservesOrderAndRejectsUnknownDuplicatesAndEmptyBackups() {
        val settings = ReaderSettings()
        assertEquals("TBXF", settings.quickTools)
        assertEquals("SV", settings.copy(quickTools = "SV").clamped().quickTools)
        assertEquals("VXFS", settings.copy(quickTools = "VXFS").clamped().quickTools)
        for (invalid in listOf("", "?", "XX", "TBXFS")) {
            assertEquals(settings.quickTools, settings.copy(quickTools = invalid).clamped().quickTools)
        }
    }

    @Test fun hardwareSwitchesAreOptInAndIndependent() {
        val saved = ReaderSettings()
        assertNull(saved.hardwareTurn(isVolume = true, down = true))
        assertNull(saved.hardwareTurn(isVolume = false, down = false))
        val volume = saved.copy(volumePageTurn = true)
        assertEquals(1, volume.hardwareTurn(isVolume = true, down = true))
        assertEquals(-1, volume.copy(reverseVolume = true).hardwareTurn(isVolume = true, down = true))
        assertNull(volume.hardwareTurn(isVolume = false, down = true))
        val gamepad = saved.copy(verticalPageTurn = true, reverseVolume = true)
        assertEquals(-1, gamepad.hardwareTurn(isVolume = false, down = false))
        assertNull(gamepad.hardwareTurn(isVolume = true, down = true))
    }

    @Test fun repeatSearchInSameParagraphRetainsExactDisplayedOffset() {
        val lines = listOf("甲🌿乙🌿丙")
        val jump = ChapterJump(0, Anchor(0, 4), query = "🌿")
        assertEquals(Anchor(0, 4), jump.resolve(lines))
        assertEquals(Anchor(0, 1), jump.resolve(listOf("丁🌿戊")))
    }
}
