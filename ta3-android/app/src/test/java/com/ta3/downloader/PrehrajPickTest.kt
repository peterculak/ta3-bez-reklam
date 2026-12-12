package com.ta3.downloader

import org.junit.Assert.*
import org.junit.Test

class PrehrajPickTest {

    @Test
    fun listingGivesLengthSizeAndHd() {
        // three results from a real prehraj.to search page ("Inception 2010"); the 2nd has its size tag "alone"
        val html = javaClass.classLoader!!.getResource("prehraj_search.html").readText()
        val r = PrehrajScraper.parseListing(html)
        assertEquals(3, r.size)
        assertEquals("Inception.2010.1080p.BluRay", r[0].title)
        assertEquals("https://prehraj.to/inception-2010-1080p-bluray/659d761a1de8a", r[0].pageUrl)
        assertEquals(2 * 3600 + 28 * 60 + 8, r[0].seconds)
        assertEquals(3_280_000_000L, r[0].bytes)
        assertTrue(r[0].hd)
        assertTrue(r.all { it.seconds > 0 && it.bytes > 0 })
    }

    @Test
    fun parsesLengthAndSize() {
        assertEquals(21 * 60 + 57, PrehrajPick.parseLength("21:57"))
        assertEquals(0, PrehrajPick.parseLength(""))
        assertEquals(850_000_000L, PrehrajPick.parseSize("850 MB"))
        assertEquals(1_060_000_000L, PrehrajPick.parseSize(" 1,06 GB "))
    }

    private fun m(title: String, len: String = "02:28:08", size: String = "2 GB", hd: Boolean = true) =
        PrehrajMovie(title = title, pageUrl = "https://prehraj.to/x/" + title.hashCode(), seconds = PrehrajPick.parseLength(len),
            bytes = PrehrajPick.parseSize(size), hd = hd)

    private val inception = PrehrajPick.Wanted(listOf("Počátek", "Inception"), year = "2010", minutes = 148)

    @Test
    fun filmPrefersSkThenCzDubbing() {
        val files = listOf(
            m("Inception.2010.1080p.BluRay", size = "3.28 GB"),
            m("Pocatek - Inception (2010) - FullHD 1080p (H264) - CZ dabing (AAC audio) - TW1NKY", size = "3.64 GB"),
            m("Počátek (2010) EN, CZ titulky 1080p"),
        )
        assertEquals(files[1], PrehrajPick.rank(files, inception, log = false).first())
        val withSk = files + m("Pocatek (2010) SK dabing 720p", size = "1.5 GB")
        assertEquals("Pocatek (2010) SK dabing 720p", PrehrajPick.rank(withSk, inception, log = false).first().title)
    }

    @Test
    fun filmDropsTrailersAndOtherTitles() {
        val files = listOf(
            m("Počátek (2010) CZ dabing trailer", len = "02:31"),
            m("Já Zloduch 1, CZ dabing, 2010", len = "01:31:53"),
            m("Počátek (2010) CZ dabing", len = "02:22:00"),
        )
        assertEquals(listOf(files[2]), PrehrajPick.rank(files, inception, log = false))
    }

    @Test
    fun lengthNearRuntimeWins() {
        val cut = m("Počátek 2010 CZ Dabing 1080p", len = "01:40:00")
        val full = m("Počátek 2010 CZ Dabing 1080p ", len = "02:28:07")
        assertEquals(full, PrehrajPick.rank(listOf(cut, full), inception, log = false).first())
    }

    @Test
    fun episodeMustBeTheRightCode() {
        val w = PrehrajPick.Wanted(listOf("Simpsonovi", "The Simpsons"), season = 5, episode = 3, minutes = 22)
        val files = listOf(
            m("Simpsonovi S05E30 CZ", len = "21:57"),
            m("Simpsonovi 05x03 Homer jde studovat", len = "21:58", hd = false),
            m("Simpsonovi S05E03 CZ DABING.mkv", len = "21:57"),
            m("Simpsonovi S15E03 CZ", len = "21:57"),
        )
        assertEquals(listOf(files[2], files[1]), PrehrajPick.rank(files, w, log = false))
    }

    @Test
    fun hugeFilesLoseToLighterOnes() {
        val remux = m("Počátek (2010) 2160p CZ EN.mkv", size = "38.0 GB")
        val normal = m("Pocatek.2010.1080p.CZ", size = "13.8 GB")
        assertEquals(normal, PrehrajPick.rank(listOf(remux, normal), inception, log = false).first())
    }

    @Test
    fun tagsReadTheName() {
        assertEquals(PrehrajPick.Lang.SK, PrehrajPick.tags(m("Ja, zloduch 1 (2010)_SK.1080p.mkv")).lang)
        assertEquals(1080, PrehrajPick.tags(m("Ja, zloduch 1 (2010)_SK.1080p.mkv")).height)
        assertEquals(PrehrajPick.Lang.CZ, PrehrajPick.tags(m("Počátek-2010-CZ-dab [OK]")).lang)
        assertEquals(PrehrajPick.Lang.SUBS, PrehrajPick.tags(m("Inception 2010 CZ tit")).lang)
        assertEquals(PrehrajPick.Lang.NONE, PrehrajPick.tags(m("Inception.2010.BluRay")).lang)
        assertEquals(2160, PrehrajPick.tags(m("Počátek 2010 CZ Dabing 2160 Ultra HD 4k")).height)
        // a Czech dub with a list of keywords after it (real name from prehraj.to)
        val keywords = PrehrajPick.tags(m("Pocatek-Inception (2010) CZ Dabing 1080p 4K,HD,CZ,SK"))
        assertEquals(PrehrajPick.Lang.CZ, keywords.lang)
        assertEquals(1080, keywords.height)
        assertEquals(PrehrajPick.Lang.SK, PrehrajPick.tags(m("Ja Zloduch 1 (2010) SK DABING")).lang)
        assertEquals(PrehrajPick.Lang.SK, PrehrajPick.tags(m("Pocatek 2010 dabing SK CZ")).lang)
    }
}
