package com.ta3.downloader

import com.ta3.downloader.ui.agoInSlovak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FoundVideoTest {
    private val url = "https://www.youtube.com/watch?v=JA-oD3a1PRU"

    @Test
    fun saysInSlovakHowLongAgo() {
        assertEquals("pred 3 mesiacmi", agoInSlovak("3 months ago"))
        assertEquals("pred rokom", agoInSlovak("Streamed 1 year ago"))
        assertEquals("včera", agoInSlovak("1 day ago"))
        assertEquals("pred 22 hodinami", agoInSlovak("22 hours ago"))
        assertNull(agoInSlovak(null))
        assertNull(agoInSlovak("LIVE"))
    }

    @Test
    fun namesFilesAndFoldersFromAnyTitle() {
        assertEquals("Nemám_WC__Spím_na_Lomničáku", DownloadManager.youtubeFileName("Nemám WC 😱| Spím na Lomničáku", url))
        assertEquals("Привет_мир", DownloadManager.youtubeFileName("Привет, мир!", url))
        assertEquals("JA-oD3a1PRU", DownloadManager.youtubeFileName("😱😱!!", url))
        assertEquals("Neskoro večer Talkshow", DownloadManager.folderName("Neskoro večer: Talkshow"))
        assertEquals("AC DC", DownloadManager.folderName("AC/DC"))
        assertEquals("YouTube", DownloadManager.folderName(".."))
        (STARTING_CHANNELS + JOJ24_SHOWS).forEach { assertEquals(it.name, DownloadManager.folderName(it.name)) }
    }

    /** Live, like [NewPipeTest]: LIVE_TESTS=1 ./gradlew testDebugUnitTest --tests '*FoundVideoTest*' */
    @Test
    fun findsVideosOnYouTube() = kotlinx.coroutines.runBlocking {
        assumeTrue("set LIVE_TESTS=1 to run", System.getenv("LIVE_TESTS") == "1")
        val first = YouTubeScraper.search("lomnický štít")
        assertTrue(first.videos.size > 10 && first.videos.all { it.episode.title.isNotBlank() && it.channel.isNotBlank() })
        assertTrue(first.more!!().videos.isNotEmpty())
        assertTrue(YouTubeScraper.search("xqzvkjwqpfhh žžťďň").videos.isEmpty())
    }
}
