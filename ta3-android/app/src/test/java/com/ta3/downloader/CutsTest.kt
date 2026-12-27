package com.ta3.downloader

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CutsTest {
    private val cut = Cut("rec:markiza:1798350780000", "markiza", "Sľub", 120.0, 3720.0, 4320.0, start = 270.0, end = 3800.0, by = CutBy.LEARNED, sure = true, looked = true)

    @Test fun twoRightSuggestionsInARowMakeAShowTrusted() {
        var show = CutShow(cut.key)
        show = Cuts.learned(show, cut, 270.0, 3801.0, listOf(1), listOf(2))
        assertFalse(Cuts.trusted(cut, show, allowed = true))
        show = Cuts.learned(show, cut, 271.0, 3800.0, listOf(1), listOf(2))
        assertTrue(Cuts.trusted(cut, show, allowed = true))
        // switched off, not sure, kept whole, or cut already: never
        assertFalse(Cuts.trusted(cut, show, allowed = false))
        assertFalse(Cuts.trusted(cut.copy(sure = false), show, true))
        assertFalse(Cuts.trusted(cut.copy(kept = true), show, true))
        assertFalse(Cuts.trusted(cut.copy(doneAt = 1), show, true))
        // a corrected one starts it over, and what the sound couldn't be read of stays known
        show = Cuts.learned(show, cut, 300.0, 3800.0, emptyList(), listOf(3))
        assertEquals(CutShow(cut.key, listOf(1), listOf(3), 0), show)
    }

    @Test fun theSuggestionStaysToBeComparedWithTheUsersCut() {
        val done = cut.copy(guess = Cut.Guess(270.0, 3800.0, CutBy.GUESS)).copy(start = 280.0, end = 3795.0, by = CutBy.AI, doneAt = 1)
        assertEquals(-10.0, CutLog.off(done.guess?.start, done.start)!!, 0.01)
        assertEquals(5.0, CutLog.off(done.guess?.end, done.end)!!, 0.01)
        assertNull(CutLog.off(null, 280.0)); assertNull(CutLog.off(270.0, null))
        // one kept before there was a guess
        assertNull(com.google.gson.Gson().fromJson("{\"id\":\"x\"}", Cut::class.java).guess)
    }

    @Test fun aHandCutWithoutASuggestionIsNoRightSuggestion() {
        assertEquals(0, Cuts.learned(CutShow("x", right = 1), cut.copy(by = null), 270.0, 3800.0, listOf(1), listOf(2)).right)
    }

    @Test fun theWholeRecordingIsKeptBesideAndFindsItsWayBack() {
        val place = File("/d/Nahrávky/Markíza/Slub_2026-12-27_2030.mp4")
        val aside = Cuts.asideOf(place)
        assertEquals("/d/Nahrávky/.cele/Markíza/Slub_2026-12-27_2030.mp4", aside.path)
        assertEquals(place, Cuts.placeOf(aside))
    }

    @Test fun theGuidesTimesInARecording() {
        val start = 1_798_350_780_000L
        val r = Recording("rec:x", "markiza", "Sľub", null, start, start + 120_000 + 3_600_000 + Recordings.LATE_MS, aired = start + 120_000)
        val c = Cuts.cutOf(r, 4320.0)
        assertEquals(120.0, c.guideStart, 0.1); assertEquals(3720.0, c.guideEnd, 0.1)
        // stopped by hand before its end
        assertEquals(1000.0, Cuts.cutOf(r, 1000.0).guideEnd, 0.1)
        val w = CutWork.window(c, start = true)
        assertEquals(0.0, w.from, 0.1); assertEquals(1020.0, w.to, 0.1)
    }
}
