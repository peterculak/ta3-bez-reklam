package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StvTimeTest {
    private fun page(aired: String) = """
        <article class="episode__info ">
          <div class="episode__meta"><p class="mb-2 h4">$aired
            <span class="bcast_badges"><i title="HD"><span>HD</span></i></span></p></div>
          <p class="subtitle-1">Téma</p>
        </article>
        <section class="last-aired-episode"><h2>Naposledy odvysielané:</h2>
          <p class="episode-info__end-time mb-0">Odvysielané: 12. 12. 2026, 13:30</p></section>"""

    private val own = "<strong>Odvysielané:</strong>\n\t\t09. 12. 2026, 21:00"

    @Test fun readsTheEpisodesOwnTimeNotTheRepeats() {
        assertEquals("21:00", StvScraper.parseTime(page(own), "2026-12-09"))
    }

    @Test fun anotherDaysTimeIsNotUsed() {
        assertEquals("", StvScraper.parseTime(page(own), "2026-12-12"))
    }

    @Test fun theRepeatNeverStandsInForAMissingTime() {
        assertEquals("", StvScraper.parseTime(page(""), "2026-12-12"))
        assertEquals("", StvScraper.parseTime(page("<strong>Odvysielané:</strong> 12. 12. 2026"), "2026-12-12"))
        assertEquals("", StvScraper.parseTime("<html>nothing here</html>", "2026-12-12"))
    }

    @Test fun shortHoursAndDaysArePadded() {
        assertEquals("09:10", StvScraper.parseTime(page("<strong>Odvysielané:</strong> 9. 2. 2026, 9:10"), "2026-02-09"))
    }

    @Test fun onlyEpisodePagesAreAsked() {
        assertTrue(StvScraper.isEpisodeUrl("https://www.stvr.sk/televizia/archiv/22386/634847"))
        assertFalse(StvScraper.isEpisodeUrl("https://www.stvr.sk/televizia/archiv/22386"))
        assertFalse(StvScraper.isEpisodeUrl("file:///storage/emulated/0/Download/STVR/x.m4a"))
    }
}
