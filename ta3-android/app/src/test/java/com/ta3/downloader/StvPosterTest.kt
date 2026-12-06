package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StvPosterTest {
    @Test fun readsThePosterOfThePlayerConfig() {
        val html = """ playerConfs = { splash: false, share: false, poster: 'https://www.stvr.sk/media/a501/image/file/2/1604/o-5-minut-13.jpg', src: playlist.clip.sources[0].src, """
        assertEquals("https://www.stvr.sk/media/a501/image/file/2/1604/o-5-minut-13.jpg", StvScraper.parsePoster(html))
    }

    @Test fun noPosterMeansNull() {
        assertNull(StvScraper.parsePoster("<html>nothing here</html>"))
        assertNull(StvScraper.parsePoster("poster: ''"))
    }

    @Test fun embedPageAddressIsDerivedFromTheEpisodeAddress() {
        assertEquals("https://www.stvr.sk/embed/archive/14036/632024", StvScraper.embedUrlFor("https://www.stvr.sk/televizia/archiv/14036/632024"))
    }
}
