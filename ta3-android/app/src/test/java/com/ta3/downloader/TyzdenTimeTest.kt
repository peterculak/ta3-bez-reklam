package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TyzdenTimeTest {
    private fun page(published: String) = """
        <html><head>
          <meta property="og:type" content="article">
          $published
          <meta property="article:section" content="Spoločnosť">
        </head><body></body></html>"""

    private fun at(time: String) = page("""<meta property="article:published_time" content="$time">""")

    @Test fun readsTheTimeOfPublishing() {
        assertEquals("12:54", TyzdenScraper.parseTime(at("2026-12-11T12:54:00+01:00"), "2026-12-11"))
        assertEquals("12:47", TyzdenScraper.parseTime(at("2026-10-23T12:47:03+02:00"), "2026-10-23"))
        assertEquals("09:00", TyzdenScraper.parseTime(at("2026-05-22T09:00:00+02:00"), "2026-05-22"))
    }

    @Test fun anotherOffsetIsTurnedIntoSlovakTime() {
        assertEquals("00:30", TyzdenScraper.parseTime(at("2026-12-10T23:30:00Z"), "2026-12-11"))
        assertEquals("", TyzdenScraper.parseTime(at("2026-12-10T23:30:00Z"), "2026-12-10"))
    }

    @Test fun anotherDaysTimeIsNotUsed() {
        assertEquals("", TyzdenScraper.parseTime(at("2026-12-11T12:54:00+01:00"), "2026-12-12"))
    }

    @Test fun aMissingTimeIsNeverGuessed() {
        assertEquals("", TyzdenScraper.parseTime(page(""), "2026-12-11"))
        assertEquals("", TyzdenScraper.parseTime(at(""), "2026-12-11"))
        assertEquals("", TyzdenScraper.parseTime(at("2026-12-11"), "2026-12-11"))
    }

    @Test fun onlyArticlePagesAreAsked() {
        assertTrue(TyzdenScraper.isEpisodeUrl("https://www.tyzden.sk/spolocnost/141931/bezpecnostny-radar-ukrajinska-velryba/?ref=kat"))
        assertFalse(TyzdenScraper.isEpisodeUrl("https://www.tyzden.sk/podcasty/bezpecnostny-radar-generala-pavla-macka/2/"))
        assertFalse(TyzdenScraper.isEpisodeUrl("file:///storage/emulated/0/Download/Tyzden/x.mp3"))
    }
}
