package com.ta3.downloader

import com.ta3.downloader.ui.sortByBroadcast
import org.junit.Assert.assertEquals
import org.junit.Test

class SortByBroadcastTest {
    private fun f(title: String, date: String, at: Long) =
        DownloadedFile(episodeUrl = "u-$title", title = title, date = date, showName = "s", localPath = "/$title", fileSizeBytes = 1, downloadedAt = at)

    @Test fun newestBroadcastFirstEvenIfDownloadedEarlier() {
        val list = listOf(f("old-but-fresh-download", "2026-11-01", 9000), f("new", "2026-12-05", 1000), f("mid", "2026-12-01", 5000))
        assertEquals(listOf("new", "mid", "old-but-fresh-download"), sortByBroadcast(list).map { it.title })
    }

    @Test fun sameDayGoesByDownloadTime() {
        val list = listOf(f("a", "2026-12-05", 100), f("b", "2026-12-05", 300), f("c", "2026-12-05", 200))
        assertEquals(listOf("b", "c", "a"), sortByBroadcast(list).map { it.title })
    }

    @Test fun missingDateFallsBackToDownloadDay() {
        val dec6 = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2026-12-06 12:00")!!.time
        val list = listOf(f("film", "", dec6), f("tv", "2026-12-05", dec6 + 1))
        assertEquals(listOf("film", "tv"), sortByBroadcast(list).map { it.title })
    }
}
