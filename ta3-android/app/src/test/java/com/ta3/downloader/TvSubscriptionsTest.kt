package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TvSubscriptionsTest {
    private fun at(s: String) = LocalDateTime.parse(s).atZone(TvGuide.zone).toInstant().toEpochMilli()
    private fun on(title: String, s: String) = Programme(title, at(s), at(s) + 30 * 60_000L)

    @Test fun oneShowUnderItsDifferentTitles() {
        assertEquals("kutyil s r o", TvSubscriptions.bare("Kutyil s.r.o. II. (12)"))
        assertEquals(TvSubscriptions.bare("Góly–body–sekundy"), TvSubscriptions.bare("Góly-body-sekundy"))
        assertEquals("cestomania", TvSubscriptions.bare("Cestománia III"))
        assertEquals("spravy n", TvSubscriptions.bare("Správy \"N\""))
        assertEquals("xxx", TvSubscriptions.bare("XXX"))
        assertFalse(TvSubscriptions.bare("Správy") == TvSubscriptions.bare("Správy 24"))
    }

    @Test fun onlyTheOneNearItsTimeUnlessAlways() {
        val day = listOf(on("Správy 24", "2026-12-27T09:00"), on("Správy 24", "2026-12-27T18:00"), on("Správy 24", "2026-12-27T19:10"), on("Šport", "2026-12-27T19:00"))
        val sub = TvSubscription("stvr24", "Správy 24", 19 * 60)
        assertEquals(listOf(day[2]), TvSubscriptions.airings(day, sub))
        assertEquals(3, TvSubscriptions.airings(day, sub.copy(always = true)).size)
        assertTrue(TvSubscriptions.airings(day, sub.copy(at = 13 * 60)).isEmpty())
    }

    @Test fun midnightIsNearToMidnight() =
        assertEquals(1, TvSubscriptions.airings(listOf(on("Film", "2026-12-28T00:10")), TvSubscription("joj", "Film", 23 * 60 + 50)).size)

    @Test fun aShowKnownOnlyByNameIsTakenOnceADayInTheEvening() {
        val day = listOf(on("Sľub IV (3)", "2027-01-11T09:30"), on("Sľub IV (4)", "2027-01-11T20:35"), on("Sľub IV (4)", "2027-01-12T01:00"))
        val sub = TvSubscription("markiza", "slub", TvSubscriptions.NO_TIME)
        assertEquals(listOf(day[1]), TvSubscriptions.airings(day, sub))
        assertEquals(listOf(day[0]), TvSubscriptions.airings(day.take(1), sub))
    }

    @Test fun plansKeepWhatWasSetByHandAndWhatIsNotKnown() {
        fun t(start: Long, show: String?) = Timer("joj", "Krimi", null, start, start + 10, show)
        val hand = t(100, null); val old = t(200, "k"); val far = t(900, "k"); val other = t(300, "x")
        val (all, gone) = Timers.planned(listOf(hand, old, far, other), "k", listOf(t(100, "k"), t(250, "k"))) { it.start < 500 }
        assertEquals(listOf(hand, t(250, "k"), other, far), all)
        assertEquals(listOf(old), gone)
        assertEquals(all, Timers.planned(all, "k", listOf(t(100, "k"), t(250, "k"))) { it.start < 500 }.first)
    }

    @Test fun anArchiveThatMissesTwiceIsLeft() {
        var m = TvSubscriptions.missesAfter(0, aired = true, there = false)
        m = TvSubscriptions.missesAfter(m, aired = false, there = false)
        assertEquals(1, m)
        assertEquals(0, TvSubscriptions.missesAfter(m, aired = true, there = true))
        assertEquals(TvSubscriptions.MISSES, TvSubscriptions.missesAfter(m, aired = true, there = false))
        assertTrue(TvSubscriptions.isOf("2026-12-26", LocalDate.parse("2026-12-25")))
        assertFalse(TvSubscriptions.isOf("", LocalDate.parse("2026-12-25")))
    }

    @Test fun keepsTheNewest() {
        assertEquals(listOf("a"), TvSubscriptions.tooMany(listOf("a", "b", "c"), 2))
        assertTrue(TvSubscriptions.tooMany(listOf("a", "b"), 0).isEmpty())
    }
}
