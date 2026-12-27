package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Subscribing to JOJ's shows: how they are kept, found and dated. */
class JojShowsTest {
    private val now = LocalDateTime.of(2026, 12, 27, 1, 30)

    @Test fun theNewestEpisodesDaysAreWordsOnTheSite() {
        fun day(s: String) = JojScraper.parseJojDate(s, now)
        assertEquals("2026-12-27", day("dnes"))
        assertEquals("2026-12-26", day("včera"))
        assertEquals("2026-12-25", day("predvčerom"))
        assertEquals("2026-12-26", day("pred 3 hodinami"))
        assertEquals("2026-12-27", day("pred 20 minútami"))
        assertEquals("2026-12-23", day("pred 4 dňami"))
        assertEquals("2026-12-23", day("23. dec 2026"))
        assertEquals("2014-08-20", day("20. aug 2014"))
        assertNull(day("Séria 9"))
    }

    @Test fun subscriptionsRoundTripThroughTheirStoredText() {
        val shows = listOf(Show("Bez servítky", "Bez servítky", "https://www.joj.sk/relacie/2415-bez-servitky"), Show("Krimi", "Krimi", "https://www.joj.sk/relacie/7-krimi"))
        assertEquals(shows, JojShows.parseShows(JojShows.serializeShows(shows)))
        assertEquals(emptyList<Show>(), JojShows.parseShows(""))
        assertEquals("the page its episodes are read from", "2415-bez-servitky", JojShows.pageOf(shows[0]).id)
    }

    @Test fun aSubscribedShowIsAmongThoseDownloadedByThemselves() {
        val page = JojShow("2415-bez-servitky", "Bez servítky", "https://www.joj.sk/relacie/2415-bez-servitky")
        JojShows.remember(listOf(page))
        try {
            val sub = Subscriptions.of("Bez servítky")!!
            assertEquals(JojChannel, sub.channel)
            assertNull("not a show of it", Subscriptions.of("Niečo iné"))
            JojShows.setSubscribed(sub.show, true)
            assertTrue(AUTO_CHANNELS.flatMap { it.autoShows }.any { it.name == "Bez servítky" })
        } finally { JojShows.setSubscribed(JojShows.showOf(page), false); JojShows.remember(emptyList()) }
    }

    @Test fun inTheProgrammeJojAndJoj24HaveTheirArchives() {
        val joj = LIVE_CHANNELS.first { it.key == "joj" }; val joj24 = LIVE_CHANNELS.first { it.key == "joj24" }
        val current = mapOf("krimi" to "Krimi")
        val day = LocalDate.of(2026, 12, 27)
        assertEquals(current, TvSubscriptions.archived(joj, emptyList(), emptyList(), day, current, JOJ24_SHOWS))
        val both = TvSubscriptions.archived(joj24, emptyList(), emptyList(), day, current, JOJ24_SHOWS)
        assertEquals("JOJ's news are repeated there", "Krimi", both["krimi"])
        assertEquals("joj24-politika-24", both["politika 24"])
        assertNull("only interviews of it are on the site", both["studio 24"])
    }
}

/** JOJ's newest episodes among Home's. */
class JojFeedTest {
    @Test fun theProgrammeSaysWhenAnEpisodeWasOn() {
        fun p(title: String, at: String, first: Boolean) = """{"title":"$title","start_at":"$at","end_at":"$at","is_premiere":$first}"""
        val json = """{"1":[${p("Noviny TV JOJ", "2026-12-26T06:30:00+01:00", false)},${p("Krimi", "2026-12-26T19:00:00+01:00", true)},
            ${p("Noviny TV JOJ", "2026-12-26T19:30:00+01:00", true)},${p("Film", "2026-12-27T01:00:00+01:00", true)}],"16":[${p("Krimi", "2026-12-26T21:00:00+01:00", true)}]}"""
        val day = LocalDate.of(2026, 12, 26)
        assertEquals(mapOf("krimi" to "19:00", "noviny tv joj" to "19:30"), JojGuide.parseFirstRuns(json, listOf("1", "16"), day))
        assertEquals("a day the site no longer has", emptyMap<String, String>(), JojGuide.parseFirstRuns("[]", listOf("1"), day))
    }

    @Test fun aTileSaysHowLongItIs() {
        assertEquals(24 * 60, JojScraper.secondsIn("24 minút Epizóda 1226 Séria 2026 • včera"))
        assertEquals(80 * 60, JojScraper.secondsIn("1 hodina 20 minút Epizóda 3"))
        assertEquals(0, JojScraper.secondsIn("Zadarmo na Epizóda 150 Séria 9 • 11. dec 2026"))
    }

    @Test fun itsShowsAreRecognisedByTheirTitles() {
        JojShows.remember(listOf(JojShow("7-krimi", "Krimi", "https://www.joj.sk/relacie/7-krimi")))
        try {
            assertEquals(JojChannel, channelOf("Krimi"))
            assertEquals("JOJ/Krimi", JojChannel.folderOf(JojChannel.show("Krimi")!!))
            assertEquals("Markíza's channel of that name is another thing", "krimi", channelOf("krimi:Kriminálka")?.key)
            assertEquals(JojFeed, feedAt(Tab.JOJ))
        } finally { JojShows.remember(emptyList()) }
    }
}
