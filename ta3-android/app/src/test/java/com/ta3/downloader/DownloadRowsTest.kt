package com.ta3.downloader

import com.ta3.downloader.ui.DownloadRows
import com.ta3.downloader.ui.OverallProgress
import com.ta3.downloader.ui.noticeText
import com.ta3.downloader.ui.progressText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadRowsTest {
    private fun active(url: String, date: String = "", status: DownloadStatus = DownloadStatus.DOWNLOADING, progress: Float = 0.5f, listed: Boolean = true) =
        ActiveDownload(Episode(title = url, date = date, url = url, showName = "s"), "auto", null, false, progress, status, listed = listed)
    private fun file(url: String, date: String) = DownloadedFile(url, url, date, "s", "/$url", 1)
    private fun map(vararg a: ActiveDownload) = a.associateBy { it.episode.url }
    private fun DownloadRows.urls(f: List<DownloadedFile>, a: Map<String, ActiveDownload>) = of(f, a).map { it.file.episodeUrl }

    private val files = listOf(file("new", "2026-12-12"), file("old", "2026-12-01"))

    @Test fun anOldVideoStaysOnTopWhenDoneAndGoesToItsDateOnTheNextLook() {
        val look = DownloadRows()
        assertEquals(listOf("v", "new", "old"), look.urls(files, map(active("v"))))
        val done = files + file("v", "2014-11-10")
        assertEquals(listOf("v", "new", "old"), look.urls(done, map(active("v", status = DownloadStatus.DONE))))
        assertNull(look.of(done, map(active("v", status = DownloadStatus.DONE))).first().active)
        assertEquals(listOf("v", "new", "old"), look.urls(done, emptyMap()))
        assertEquals(listOf("new", "old", "v"), DownloadRows().urls(done, emptyMap()))
    }

    @Test fun finishingDoesNotReorderTheOnesOnTop() {
        val look = DownloadRows()
        val both = map(active("a"), active("b", "2026-12-11"))
        assertEquals(listOf("a", "b", "new", "old"), look.urls(files, both))
        assertEquals(listOf("a", "b", "new", "old"), look.urls(files + file("a", "2014-11-10"), both - "a"))
    }

    @Test fun cancelledAndUnlistedOnesHaveNoRow() {
        val look = DownloadRows()
        look.of(files, map(active("v")))
        assertEquals(listOf("new", "old"), look.urls(files, emptyMap()))
        assertEquals(listOf("new", "old"), look.urls(files, map(active("w", listed = false))))
    }

    @Test fun theRingCountsFinishedOnesUntilAllAreDone() {
        val p = OverallProgress()
        assertEquals(0.5f, p.of(listOf(active("a"), active("b")))!!, 0.001f)
        p.of(listOf(active("a", status = DownloadStatus.DONE, progress = 1f), active("b")))
        assertEquals(0.75f, p.of(listOf(active("b")))!!, 0.001f)
        p.of(listOf(active("b"), active("x", progress = 0.9f)))
        assertEquals("a cancelled one no longer counts", 0.75f, p.of(listOf(active("b")))!!, 0.001f)
        assertNull(p.of(listOf(active("b", status = DownloadStatus.FAILED))))
        assertEquals(0.1f, p.of(listOf(active("c", progress = 0.1f)))!!, 0.001f)
    }

    @Test fun texts() {
        assertEquals("Sťahuje sa 50 %", progressText(active("a")))
        assertEquals("Nepodarilo sa stiahnuť", progressText(active("a", status = DownloadStatus.FAILED)))
        assertEquals("Čaká na Wi-Fi · 50 %", progressText(active("a", status = DownloadStatus.WAITING)))
        assertEquals("Sťahuje sa: a", noticeText(listOf(active("a")), running = true))
        assertEquals("Stiahnuté: 2 epizódy", noticeText(listOf(active("a"), active("b")), running = false))
        assertEquals("Sťahuje sa 3 epizódy", noticeText(listOf(active("a"), active("b"), active("c")), running = true))
    }

    @Test fun trackerShowsAutomaticOnesOnlyOnceTheyDownload() {
        val e = Episode(title = "t", date = "", url = "tracker-test", showName = "s")
        fun now() = DownloadStateTracker.activeDownloads.value.getValue(e.url)
        DownloadStateTracker.addDownload(e, "auto")
        DownloadStateTracker.updateProgress(e.url, 0f)
        assertEquals(false, now().listed)
        DownloadStateTracker.updateProgress(e.url, 0.4f)
        DownloadStateTracker.updateProgress(e.url, 0.3f)
        assertEquals(0.4f, now().progress, 0f); assertEquals(true, now().listed)
        DownloadStateTracker.updateError(e.url, null)
        // trying again starts over in the same row
        DownloadStateTracker.addDownload(e, "auto")
        assertEquals(DownloadStatus.RESOLVING, now().status); assertEquals(0f, now().progress, 0f); assertEquals(true, now().listed)
        DownloadStateTracker.removeDownload(e.url)
    }
}
