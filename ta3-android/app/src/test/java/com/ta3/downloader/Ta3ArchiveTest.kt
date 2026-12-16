package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ta3ArchiveTest {

    private val archiv = """
        <h2>Aktuálne relácie</h2>
        <a href="/relacie/hlavne-spravy" class="tvshows_listing_item">
            <img src="/ta3static/images/tvshows/hlavne-spravy.jpg?56d11f"/>
            <h4>Hlavné správy</h4>
            <p>Prinášame vám hlavné večerné správy.</p>
        </a>
        <h2>Archívne relácie</h2>
        <a href="/relacie/debata" class="tvshows_listing_item">
            <img src="/ta3static/images/tvshows/default.jpg?07664b"/>
            <h4>Debata</h4>
            <p>Debata</p>
        </a>
        <a href="/relacie/hlavne-spravy" class="tvshows_listing_item">
            <img src="/ta3static/images/tvshows/hlavne-spravy.jpg?56d11f"/>
            <h4>Hlavné správy</h4>
            <p>Znova.</p>
        </a>
    """.trimIndent()

    @Test fun archiveTilesGiveSlugTitlePosterTextAndTheirSection() {
        val shows = Scraper.parseArchiveShows(archiv)
        assertEquals(listOf("hlavne-spravy", "debata"), shows.map { it.slug })
        assertEquals("Hlavné správy", shows[0].title)
        assertEquals("https://www.ta3.com/ta3static/images/tvshows/hlavne-spravy.jpg?56d11f", shows[0].posterUrl)
        assertEquals("Prinášame vám hlavné večerné správy.", shows[0].description)
        assertTrue(shows[0].current)
        assertTrue("https://www.ta3.com/relacie/hlavne-spravy" == shows[0].url)
        assertEquals(Show("hlavne-spravy", "Hlavné správy", "https://www.ta3.com/relacie/hlavne-spravy"), shows[0].toShow())
    }

    @Test fun theGenericPosterCountsAsNoPosterAndArchivedIsNotCurrent() {
        val shows = Scraper.parseArchiveShows(archiv)
        assertNull(shows[1].posterUrl)
        assertTrue(!shows[1].current)
    }

    @Test fun paginationNamesTheTotalAndPageTwoAsksForIt() {
        assertEquals(278, Scraper.parseTotalPages("""<span> <b>strana 1</b> / 278 </span>"""))
        assertEquals(1, Scraper.parseTotalPages("<p>no pagination here</p>"))
        assertEquals("https://www.ta3.com/relacie/debata", Scraper.episodePageUrl("https://www.ta3.com/relacie/debata", 1))
        assertEquals("https://www.ta3.com/relacie/debata?page=3", Scraper.episodePageUrl("https://www.ta3.com/relacie/debata", 3))
    }

    @Test fun theCapIsFivePagesOfTwenty() {
        assertEquals(20, Scraper.ARCHIVE_PAGE_SIZE)
        assertEquals(100, Scraper.ARCHIVE_PAGE_SIZE * Scraper.ARCHIVE_MAX_PAGES)
    }

    @Test fun aVariantPlaylistLengthIsItsExtinfSum() {
        val playlist = """
            #EXTM3U
            #EXTINF:6.006,
            seg1.ts
            #EXTINF:6.006,
            seg2.ts
            #EXTINF:3.988,
            seg3.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        assertEquals(16, Scraper.parseExtinfSeconds(playlist))
        assertEquals(0, Scraper.parseExtinfSeconds("#EXTM3U\n#EXT-X-ENDLIST"))
    }

    @Test fun subscriptionsRoundTripThroughTheirStoredText() {
        val shows = listOf(
            Show("hlavne-spravy", "Hlavné správy", "https://www.ta3.com/relacie/hlavne-spravy"),
            Show("debata", "Debata", "https://www.ta3.com/relacie/debata")
        )
        assertEquals(shows, Ta3Shows.parseShows(Ta3Shows.serializeShows(shows)))
        assertEquals(emptyList<Show>(), Ta3Shows.parseShows(""))
        // a slug stored without a title still parses, under its own name
        assertEquals(listOf(Show("debata", "debata", "https://www.ta3.com/relacie/debata")), Ta3Shows.parseShows("debata"))
    }
}
