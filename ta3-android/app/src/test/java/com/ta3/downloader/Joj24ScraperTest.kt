package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Joj24ScraperTest {
    private val base = "https://joj24.noviny.sk/politika-24"

    // Trimmed copy of the structure of a real article page (JSON-LD blocks as served by joj24.noviny.sk)
    private fun article(duration: String = "PT51M20S", headline: String = "Politika 24: Fico predvádza vysokú politiku &amp; ďalšie") = """
        <html><head><title>Politika 24: Fico predvádza | joj24.sk</title>
        <script type="application/ld+json">{"@context":"https://schema.org","@type":"NewsArticle",
          "headline":"$headline","datePublished":"2026-11-29T13:18:00+01:00",
          "url":"https://joj24.noviny.sk/politika-24/1293567-x"}</script>
        <script type="application/ld+json">{"@context":"https://schema.org","@type":"VideoObject","name":"Politika24_291126",
          "thumbnailUrl":"['https://img.joj.sk/r400x225/e1173f60-81b7-4814-aabd-3bb0905cef42']",
          "uploadDate":"2026-11-29T12:00:00+01:00","duration":"$duration",
          "embedUrl":"https://media.noviny.sk/embed/abc",
          "contentUrl":"https://nn.geo.joj.sk/storage/media-new/vod/2026/11/29/80-d1aa-1080p.mp4"}</script>
        </head><body></body></html>"""

    @Test fun parsesEpisodeFromArticleJsonLd() {
        val e = Joj24Scraper.parseArticle("$base/1293567-x", article(), "joj24-politika-24")!!
        assertEquals("Politika 24: Fico predvádza vysokú politiku & ďalšie", e.title) // entities decoded
        assertEquals("2026-11-29", e.date)
        assertEquals("13:18", e.time)
        assertEquals(51 * 60 + 20, e.durationSeconds)
        assertEquals("https://nn.geo.joj.sk/storage/media-new/vod/2026/11/29/80-d1aa-1080p.mp4", e.directUrl)
        assertEquals("https://img.joj.sk/r400x225/e1173f60-81b7-4814-aabd-3bb0905cef42", e.thumbnailUrl)
        assertEquals("joj24-politika-24", e.showName)
        assertEquals("$base/1293567-x", e.url)
    }

    @Test fun articleWithoutVideoIsSkipped() {
        val noVideo = """<html><script type="application/ld+json">{"@type":"NewsArticle","headline":"x","datePublished":"2026-11-29T13:18:00+01:00"}</script></html>"""
        assertNull(Joj24Scraper.parseArticle("$base/1-x", noVideo, "s"))
    }

    @Test fun sameConferenceListedTwiceWithDateSuffixIsKeptOnce() {
        fun ep(title: String, date: String, file: String) = Episode(title = title, date = date, time = "", url = "u/$title", showName = "s", directUrl = file)
        val list = listOf(
            ep("Tlačová beseda: Snem po vyhlásení koalície s PS", "2026-12-05", "a.mp4"),
            ep("Tlačová beseda: Snem po vyhlásení koalície s PS (5.12.2026)", "2026-12-05", "b.mp4"),
            ep("Tlačová beseda: Snem po vyhlásení koalície s PS", "2026-12-04", "c.mp4"), // same title, other day: different episode
            ep("Iná beseda", "2026-12-05", "a.mp4"), // same file as the first: dropped
        )
        assertEquals(listOf("a.mp4", "c.mp4"), Joj24Scraper.dedupe(list).map { it.directUrl })
        assertEquals("x", Joj24Scraper.titleKey("X (4.12.2026)"))
        assertEquals("x (live)", Joj24Scraper.titleKey("X (live)"))
    }

    @Test fun parsesIsoDurations() {
        assertEquals(23, Joj24Scraper.parseIsoDuration("PT0M23S"))
        assertEquals(51 * 60 + 52, Joj24Scraper.parseIsoDuration("PT51M52S"))
        assertEquals(3600 + 2 * 60 + 3, Joj24Scraper.parseIsoDuration("PT1H2M3S"))
        assertEquals(0, Joj24Scraper.parseIsoDuration(null))
        assertEquals(0, Joj24Scraper.parseIsoDuration("garbage"))
    }

    @Test fun listingKeepsOnlyArticleLinksOfThisShowWithoutDuplicates() {
        val html = """
            <a href="$base/1296247-pozvanie-do-relacie">a</a> <a href="$base/1296247-pozvanie-do-relacie">dup</a>
            <a href="$base/1290271-politika-24-pellegrini">b</a>
            <a href="$base/strana-2">next</a> <a href="https://joj24.noviny.sk/ine-relacie/123-niečo">other show</a>
            <a href="https://www.noviny.sk/zahranicie/1287951-video-papeza">other site</a>"""
        assertEquals(listOf("$base/1296247-pozvanie-do-relacie", "$base/1290271-politika-24-pellegrini"), Joj24Scraper.parseListing(html, base))
    }

    @Test fun prefersSmallerRenditionsThenFallsBackToTheOriginal() {
        val orig = "https://nn.geo.joj.sk/storage/media-new/vod/2026/12/03/f0b20e9c-1080p.mp4"
        assertEquals(
            listOf(orig.replace("1080p", "360p"), orig.replace("1080p", "720p"), orig),
            Joj24Scraper.renditionCandidates(orig)
        )
        // already small: no duplicate / upgrade attempts
        val small = orig.replace("1080p", "360p")
        assertEquals(listOf(orig.replace("1080p", "720p"), small), Joj24Scraper.renditionCandidates(small))
        assertEquals(listOf("https://x/y/file.mp4"), Joj24Scraper.renditionCandidates("https://x/y/file.mp4"))
    }

    @Test fun allJoj24ShowsAreBuiltInAndRecognised() {
        val slugs = listOf("politika-24", "analyzy-24", "politicky-suhrn-24", "europa-od-a-po-z", "studio-24", "geopolitika-24", "tlacove-besedy")
        for (slug in slugs) {
            val c = YOUTUBE_CHANNELS.first { it.name == "joj24-$slug" }
            assertTrue(c.channelUrl.startsWith("https://joj24.noviny.sk/"))
            assertTrue(Joj24Scraper.handles(c))
            assertEquals(10, AppSettings.defaultMinDurationMinutes(c.name))
        }
        assertEquals(YOUTUBE_CHANNELS.size, YOUTUBE_CHANNELS.map { it.name }.toSet().size)
    }

    @Test fun podcastChannelKeepsOnlySmeVKaviarniAndPaginatesViaArchive() {
        val c = YOUTUBE_CHANNELS.first { it.name == "joj24-sme-v-kaviarni" }
        assertTrue(Joj24Scraper.handles(c))
        assertEquals("Sme v kaviarni", c.titleFilter)
        assertEquals("https://plus.noviny.sk/24podcast/archiv/strana-2", Joj24Scraper.listingPageUrl(c.channelUrl, 2))
        assertEquals("https://joj24.noviny.sk/politika-24/strana-2", Joj24Scraper.listingPageUrl("https://joj24.noviny.sk/politika-24", 2))
        assertTrue(Joj24Scraper.isJoj24Url("https://plus.noviny.sk/24podcast/1296165-sme-v-kaviarni-bieli-socialisti"))
        assertTrue(!Joj24Scraper.isJoj24Url("https://www.youtube.com/watch?v=x"))
    }

    @Test fun generalJojYoutubeChannelAndYoutubeKaviarniSearchAreGone() {
        assertTrue(YOUTUBE_CHANNELS.none { it.name == "tvjojofficial" || it.name == "sme-v-kaviarni" })
    }

    @Test fun channelIsBuiltInWithTenMinuteMinimumAndRecognisedAsJoj24() {
        val c = YOUTUBE_CHANNELS.first { it.name == "joj24-politika-24" }
        assertTrue(Joj24Scraper.handles(c))
        assertEquals(10, AppSettings.defaultMinDurationMinutes("joj24-politika-24"))
            }
}

/** Live check against the real site (needs network): LIVE_TESTS=1 ./gradlew testDebugUnitTest --tests '*Joj24LiveTest*' */
class Joj24LiveTest {
    @Test fun fetchesRealEpisodesWithDirectLinksAndDurations() {
        org.junit.Assume.assumeTrue("set LIVE_TESTS=1 to run", System.getenv("LIVE_TESTS") == "1")
        for (channel in YOUTUBE_CHANNELS.filter { Joj24Scraper.handles(it) }) {
            val episodes = kotlinx.coroutines.runBlocking { Joj24Scraper.fetchEpisodes(channel) }
            println("LIVE ${channel.name}: ${episodes.size} episodes, ${episodes.count { it.durationSeconds >= 600 }} of them >= 10 min, newest ${episodes.firstOrNull()?.date}")
            assertTrue("${channel.name}: expected episodes", episodes.isNotEmpty())
            assertTrue(episodes.all { it.directUrl!!.startsWith("http") && it.date.length == 10 && it.durationSeconds > 0 })
            assertEquals("${channel.name}: no duplicate videos", episodes.size, episodes.map { it.directUrl }.toSet().size)
            assertEquals(episodes.sortedByDescending { it.date }.map { it.url }, episodes.map { it.url })
            assertTrue("${channel.name}: expected a full episode (>= 10 min)", episodes.any { it.durationSeconds >= 600 })
            if (channel.titleFilter != null) assertTrue(episodes.all { it.title.contains(channel.titleFilter!!, ignoreCase = true) })
        }
        val sample = kotlinx.coroutines.runBlocking { Joj24Scraper.fetchEpisodes(YOUTUBE_CHANNELS.first { it.name == "joj24-analyzy-24" }) }.first()
        val resolved = Joj24Scraper.resolveDownloadUrl(sample.directUrl!!)
        println("LIVE rendition: ${sample.directUrl!!.takeLast(14)} -> ${resolved.takeLast(14)}")
        assertTrue("expected the small rendition", resolved.endsWith("-360p.mp4"))
    }
}
