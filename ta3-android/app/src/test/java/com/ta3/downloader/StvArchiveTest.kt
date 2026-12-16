package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StvArchiveTest {

    private val filtersHtml = """
        <div data-archive-filter="ch">
          <button aria-label="Zobraziť: Jednotka" data-filter-value="1" data-datalayer-item="Jednotka"></button>
          <button aria-label="Zobraziť: Dvojka" data-filter-value="2" data-datalayer-item="Dvojka"></button>
          <button aria-label="Zobraziť: :24" data-filter-value="3" data-datalayer-item=":24"></button>
          <button aria-label="Zobraziť: Šport" data-filter-value="15" data-datalayer-item="Šport"></button>
        </div>
        <ul data-archive-filter="l">
          <button data-filter-value="9"></button>
          <button data-filter-value="a"></button>
          <button class="active" data-filter-value="o"></button>
        </ul>
        <ul data-archive-filter="l">
          <button data-filter-value="9"></button>
          <button data-filter-value="a"></button>
        </ul>
        <div id="tv-archiv-results" data-chunk-url="/chunk/tv-archiv"
             data-chunk-base-params="charindex=001:008&amp;path_url=televizia/archiv"></div>
    """.trimIndent()

    @Test fun archivePageSaysItsChannelsLettersAndChunkList() {
        val f = StvScraper.parseArchiveFilters(filtersHtml)
        assertEquals("/chunk/tv-archiv", f?.chunkUrl)
        assertEquals("charindex=001:008&path_url=televizia/archiv", f?.baseParams)
        assertEquals(listOf("1" to "Jednotka", "2" to "Dvojka", "3" to ":24", "15" to "Šport"), f?.channels)
        assertEquals(listOf("9", "a", "o"), f?.letters)
    }

    private val chunkHtml = """
        <div class="tv-archiv__item" data-list-item data-series-id="14036">
          <a href="/televizia/archiv/14036/634396" data-item-name="O 5 minút 12">
            <picture><img src="https://www.stvr.sk/media/a501/image/file/22/1607/o5.jpg" alt="O 5 minút 12"></picture>
            <h3>O 5 minút 12</h3>
          </a>
        </div>
        <div class="tv-archiv__item" data-list-item data-series-id="99999">
          <a href="/televizia/archiv/99999/111" data-item-name="Nič">
            <picture><img src="https://www.stvr.sk/media/a501/image/file/22/1607/x.jpg"></picture>
          </a>
        </div>
    """.trimIndent()

    @Test fun chunkTileIsItsShowsNewestEpisodeOnItsChannel() {
        val jednotka = STVR_CHANNELS.first { it.key == "jednotka" }
        val episodes = StvScraper.parseChunkItems(chunkHtml, jednotka)
        assertEquals(2, episodes.size)
        val o5 = episodes.first()
        assertEquals("O 5 minút 12", o5.title)
        assertEquals("", o5.date)
        assertEquals("https://www.stvr.sk/televizia/archiv/14036/634396", o5.url)
        assertEquals("jednotka:O 5 minút 12", o5.showName)
        assertEquals("https://www.stvr.sk/media/a501/image/file/22/1607/o5.jpg", o5.thumbnailUrl)
        assertEquals("14036", StvScraper.seriesIdFor(o5.showName))
    }

    @Test fun calendarMonthGivesEpisodeDates() {
        val cal = """<a href='/televizia/archiv/14036/634396' class="x">13</a> <a href="/televizia/archiv/14036/633698">2</a>"""
        assertEquals(
            mapOf("634396" to "2026-12-13", "633698" to "2026-12-02"),
            StvScraper.parseCalendarLinks(cal, "14036", 2026, 12)
        )
        assertTrue(StvScraper.parseCalendarLinks(cal, "9999", 2026, 12).isEmpty())
    }

    @Test fun episodePageNamesItsBroadcastDate() {
        val html = """
            <article class="episode__info"><div class="episode__meta">
              <p><strong>Odvysielané:</strong> 9. 6. 2026, 20:10</p>
            </div></article>
        """.trimIndent()
        assertEquals("2026-06-09", StvScraper.parseAiredDate(html))
        assertNull(StvScraper.parseAiredDate("<p>nothing here</p>"))
    }

    @Test fun takenAwayVideoHasNoClipSources() {
        // the site's answer for an episode whose licence ran out: only our address comes back
        assertEquals(emptyList<String>(), StvScraper.parseClipSources("""{"IP" : "149.102.232.206"}"""))
        assertEquals(emptyList<String>(), StvScraper.parseClipSources("""{"clip":{"sources":[]}}"""))
        assertEquals(
            listOf("https://x/y.m3u8", "https://z/w.m3u8"),
            StvScraper.parseClipSources("""{"clip":{"sources":[{"src":"https://x/y.m3u8"},{"src":"https://z/w.m3u8"}]}}""")
        )
    }

    @Test fun aShowKeepsItsNameForDownloads() {
        val show = channelOf("jednotka:O 5 minút 12")?.show("jednotka:O 5 minút 12")
        assertEquals("O 5 minút 12", show?.displayName)
        assertNotNull(ChannelLogos.fixedLogo("jednotka:O 5 minút 12"))
        assertNull(channelOf("dvojka:O 5 minút 12")?.show("jednotka:O 5 minút 12"))
    }

    @Test fun legacyPickedShowsStillAutoDownloadUnderTheirOldNames() {
        // downloaded before the full archive: the name still resolves, to the channel that carries it now
        val legacy = channelOf("o-5-minut-12")
        assertEquals("jednotka", legacy?.key)
        assertEquals("STVR/o-5-minut-12", legacy?.folderOf(legacy.show("o-5-minut-12")!!))
        assertTrue(STVR_CHANNELS.flatMap { it.autoShows }.map { it.name }.containsAll(STVR_SHOWS.map { it.name }))
        assertTrue(STVR_CHANNELS.flatMap { it.autoShows }.map { it.name }.toSet().size == STVR_SHOWS.size)
        assertTrue(STVR_CHANNELS.all { !it.picked })
    }

    @Test fun subscriptionsRoundTripThroughTheirStoredText() {
        val shows = listOf(
            Show("jednotka:5 proti 5", "5 proti 5", "https://www.stvr.sk/televizia/archiv"),
            Show("stvr24:Odpovede s Ankou Žitnou", "Odpovede s Ankou Žitnou", "https://www.stvr.sk/televizia/archiv")
        )
        assertEquals(shows, StvrShows.parseShows(StvrShows.serializeShows(shows)))
        assertEquals(emptyList<Show>(), StvrShows.parseShows(""))
        // a name stored without a title still parses, under the title it carries; lines without a channel are dropped
        assertEquals(
            listOf(Show("dvojka:Duel", "Duel", "https://www.stvr.sk/televizia/archiv")),
            StvrShows.parseShows("dvojka:Duel\nbez-dvojbodky")
        )
    }

    @Test fun aLegacyPickIsFoundByItsArchiveTitle() {
        val jednotka = channelOf("jednotka:O 5 minút 12") as StvrChannel
        assertEquals("o-5-minut-12", jednotka.legacyFor("O 5 minút 12")?.name)
        assertNull(jednotka.legacyFor("5 proti 5"))
        val stvr24 = channelOf("stvr24:Odpovede s Ankou Žitnou") as StvrChannel
        assertEquals("odpovede-s-ankou-zitnou", stvr24.legacyFor("Odpovede s Ankou Žitnou")?.name)
        assertNull(jednotka.legacyFor("Odpovede s Ankou Žitnou"))
        // and is not on the other channel's page as a legacy pick
        assertNull((channelOf("stvr24:X") as StvrChannel).legacyFor("O 5 minút 12"))
    }

    @Test fun aSubscribedShowJoinsItsChannelsAutoShowsOnly() {
        val show = Show("dvojka:Test relácia", "Test relácia", "https://www.stvr.sk/televizia/archiv")
        try {
            StvrShows.setSubscribed(show, true)
            assertTrue(StvrShows.isSubscribed(show.name))
            assertTrue((channelOf("dvojka:Test relácia") as StvrChannel).autoShows.map { it.name }.contains(show.name))
            assertTrue((channelOf("jednotka:X") as StvrChannel).autoShows.none { it.name == show.name })
            StvrShows.setSubscribed(show, false)
            assertTrue(!StvrShows.isSubscribed(show.name))
        } finally {
            StvrShows.setSubscribed(show, false)
        }
    }

    @Test fun theQuickCheckTakesOnlyShowsWhoseNewestEpisodeChanged() {
        fun e(show: String, id: String) = Episode(show, "", "", "https://www.stvr.sk/televizia/archiv/1/$id", show)
        val snapshot = listOf(e("jednotka:Duel", "2"), e("jednotka:5 proti 5", "1"), e("dvojka:Nová relácia", "1"))
        val known = mapOf("jednotka:Duel" to "https://www.stvr.sk/televizia/archiv/1/1", "jednotka:5 proti 5" to "https://www.stvr.sk/televizia/archiv/1/1")
        // Duel's newest is a different address, the new show is unknown yet; 5 proti 5's is the known one
        assertEquals(listOf("jednotka:Duel", "dvojka:Nová relácia"), StvScraper.changedSince(snapshot, known).map { it.showName })
        assertEquals(emptyList<Episode>(), StvScraper.changedSince(snapshot, snapshot.associateBy({ it.showName }, { it.url })))
    }

    @Test fun aQuickCheckReplacesAStvrShowsEpisodeAndAppendsAMarkizas() {
        fun e(show: String, id: String, date: String) = Episode(show, date, "", "https://x/$id", show)
        val stvrKnown = listOf(e("jednotka:Duel", "old", "2026-12-14"), e("jednotka:5 proti 5", "b", "2026-12-13"))
        val replaced = mergeQuick(StvrFeed, stvrKnown, listOf(e("jednotka:Duel", "new", "2026-12-15")))
        assertEquals(listOf("https://x/new", "https://x/b"), replaced.map { it.url })
        val markizaKnown = listOf(e("markiza:Noviny", "old", "2026-12-14"))
        val appended = mergeQuick(MarkizaFeed, markizaKnown, listOf(e("markiza:Noviny", "newer", "2026-12-15"), e("doma:Domov", "d", "2026-12-15")))
        assertEquals(setOf("https://x/old", "https://x/newer", "https://x/d"), appended.map { it.url }.toSet())
    }

    @Test fun quickEstimatesLearnFromTheLastChecks() {
        assertEquals(800, nextQuickEstimateMs(0, 100))
        assertEquals(5000, nextQuickEstimateMs(0, 5000))
        assertEquals(7000, nextQuickEstimateMs(6000, 8000))
        assertEquals(800, nextQuickEstimateMs(900, 100))
    }

    @Test fun theLengthComesFromTheEpisodePagesVideoObject() {
        assertEquals(3060, StvScraper.parseDuration("""{"duration":"PT51M0S","videoQuality":"HD"}"""))
        assertEquals(3723, StvScraper.parseDuration("""{"duration":"PT1H2M3S"}"""))
        assertEquals(0, StvScraper.parseDuration("<html>no length here</html>"))
    }

    @Test fun archiveTextRoundTrips() {
        val episodes = listOf(
            Episode("O 5 minút 12 – 2026-12-13", "2026-12-13", "", "https://www.stvr.sk/televizia/archiv/14036/634396", "jednotka:O 5 minút 12", thumbnailUrl = "https://x/y.jpg"),
            Episode("Bez dátumu", "", "", "https://www.stvr.sk/televizia/archiv/1/2", "sport:Športovec roka")
        )
        assertEquals(episodes, StvScraper.archiveFromText(StvScraper.archiveToText(episodes)))
    }
}
