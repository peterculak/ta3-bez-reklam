package com.ta3.downloader

import com.ta3.downloader.ui.dayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TimersTest {
    private val min = 60_000L
    private fun timer(start: Long, end: Long) = Timer("ta3", "Správy", null, start, end)

    @Test fun startsEarlyAndLateButNotWhatIsOver() {
        val soon = timer(102 * min, 130 * min); val on = timer(90 * min, 120 * min); val over = timer(50 * min, 100 * min); val later = timer(103 * min, 140 * min)
        assertEquals(listOf(soon, on) to listOf(over), Timers.due(listOf(soon, on, over, later), 100 * min))
    }

    @Test fun aProgrammeThatWasMovedIsRecordedToItsNewEnd() {
        val t = timer(100 * min, 130 * min)
        assertEquals(150 * min, Recordings.movedEnd(t, listOf(Programme("Iné", 100 * min, 120 * min), Programme("Správy", 120 * min, 150 * min), Programme("Správy", 270 * min, 300 * min))))
        assertEquals(130 * min, Recordings.movedEnd(t, listOf(Programme("Správy", 90 * min, 110 * min))))
        assertNull(Recordings.movedEnd(t, listOf(Programme("Iné", 100 * min, 130 * min))))
    }

    @Test fun theNightBelongsToTheEveningBefore() {
        fun at(s: String) = LocalDateTime.parse(s).atZone(TvGuide.zone).toInstant().toEpochMilli()
        val day = LocalDate.parse("2026-12-26")
        assertEquals(day, TvGuide.dayOf(at("2026-12-27T01:30")))
        val film = Programme("Film", at("2026-12-27T00:30"), at("2026-12-27T02:00")); val news = Programme("Ráno", at("2026-12-27T06:00"), at("2026-12-27T07:00"))
        assertEquals(listOf(film), TvGuide.within(listOf(news, film), day))
    }

    @Test fun daysHaveTheirNames() {
        val today = LocalDate.parse("2026-12-26")
        assertEquals(listOf("Dnes", "Zajtra", "Po 28. 12."), listOf(0L, 1, 2).map { dayName(today.plusDays(it), today) })
    }
}
