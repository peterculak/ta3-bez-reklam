package com.ta3.downloader

import com.ta3.downloader.ui.sortNewestFirst
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class YouTubeTimeTest {
    private fun page(vararg metas: Pair<String, String>) =
        "<html><body>" + metas.joinToString("") { (name, value) -> """<meta itemprop="$name" content="$value">""" } + "</body></html>"

    @Test fun readsTheTimeOfUploadInSlovakTime() {
        // youtube.com/watch?v=Z9HGlxnjr-U and, in summer time, KRpBAB7HG30
        assertEquals("2026-12-09 16:00", YouTubeScraper.parseUploaded(page("datePublished" to "2026-12-09T07:00:21-08:00", "uploadDate" to "2026-12-09T07:00:21-08:00", "genre" to "News")))
        assertEquals("2026-09-11 14:38", YouTubeScraper.parseUploaded(page("uploadDate" to "2026-09-11T05:38:21-07:00")))
        // VAxYFnMhJGI: already the next day in Slovakia
        assertEquals("2026-11-21 08:00", YouTubeScraper.parseUploaded(page("uploadDate" to "2026-11-20T23:00:14-08:00")))
    }

    @Test fun aBroadcastCountsFromItsRecording() {
        // YSpevQNOLDM, over
        assertEquals("2026-12-11 12:54", YouTubeScraper.parseUploaded(page(
            "uploadDate" to "2026-12-11T03:54:32-08:00", "isLiveBroadcast" to "True",
            "startDate" to "2026-12-11T11:11:20+00:00", "endDate" to "2026-12-11T11:51:11+00:00")))
        // EDbWwVR7i9Q, on air: the moment it was set up
        assertEquals("", YouTubeScraper.parseUploaded(page(
            "uploadDate" to "2026-10-12T04:01:28-07:00", "isLiveBroadcast" to "True", "startDate" to "2026-10-12T11:02:06+00:00")))
        // jfKfPfyJRdk, over but without a recording
        assertEquals("", YouTubeScraper.parseUploaded(page(
            "uploadDate" to "2022-07-12T05:12:29-07:00", "isLiveBroadcast" to "True",
            "startDate" to "2022-07-12T15:59:30+00:00", "endDate" to "2026-05-20T02:11:23+00:00")))
    }

    @Test fun aMissingTimeIsNeverGuessed() {
        assertEquals("", YouTubeScraper.parseUploaded(page()))
        assertEquals("", YouTubeScraper.parseUploaded(page("uploadDate" to "2026-12-09")))
    }

    @Test fun anotherDaysTimeIsNotUsed() {
        assertEquals("12:54", BroadcastTimes.timeOn("2026-12-11 12:54", "2026-12-11"))
        assertEquals("", BroadcastTimes.timeOn("2026-12-11 12:54", "2026-12-12"))
        assertEquals("", BroadcastTimes.timeOn("2026-12-11 12:54", ""))
        // STVR and .týždeň keep the time alone, checked when it was read
        assertEquals("21:00", BroadcastTimes.timeOn("21:00", "2026-12-02"))
    }

    @Test fun onlyVideosAreAsked() {
        assertTrue(YouTubeScraper.isVideoUrl("https://www.youtube.com/watch?v=YSpevQNOLDM"))
        assertTrue(YouTubeScraper.isVideoUrl("https://youtu.be/Z9HGlxnjr-U?si=abc"))
        assertFalse(YouTubeScraper.isVideoUrl("https://www.youtube.com/@PortalMarker/videos"))
        assertFalse(YouTubeScraper.isVideoUrl("https://joj24.noviny.sk/politika-24/1-x"))
        assertFalse(YouTubeScraper.isVideoUrl("file:///storage/emulated/0/Download/YouTube/x.m4a"))
    }

    @Test fun aDayWithAMissingTimeKeepsTheSourcesOrder() {
        fun e(title: String, date: String, time: String) = Episode(title = title, date = date, time = time, url = title, showName = "x")
        val list = listOf(e("a", "2026-12-11", ""), e("b", "2026-12-11", "10:00"), e("c", "2026-12-12", "08:00"), e("d", "2026-12-12", "20:00"))
        assertEquals(listOf("d", "c", "a", "b"), sortNewestFirst(list).map { it.title })
    }

    /** Live: LIVE_TESTS=1 ./gradlew testDebugUnitTest --tests '*YouTubeTimeTest*' */
    @Test fun thePageAndTheStreamLookupAgree() = runBlocking {
        assumeTrue("set LIVE_TESTS=1 to run", System.getenv("LIVE_TESTS") == "1")
        YouTubeScraper.ensureInitialized()
        for ((id, at) in listOf("YSpevQNOLDM" to "2026-12-11 12:54", "Z9HGlxnjr-U" to "2026-12-09 16:00")) {
            val url = "https://www.youtube.com/watch?v=$id"
            assertEquals(at, YouTubeScraper.fetchUploaded(Episode(title = "", date = "", url = url, showName = "")))
            val info = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(org.schabi.newpipe.extractor.ServiceList.YouTube, url)
            assertEquals(at, info.uploadDate!!.offsetDateTime().atZoneSameInstant(java.time.ZoneId.of("Europe/Bratislava")).toLocalDateTime().toString().replace('T', ' ').take(16))
            assertEquals(org.schabi.newpipe.extractor.stream.StreamType.VIDEO_STREAM, info.streamType)
        }
    }
}
