package com.ta3.downloader

import com.ta3.downloader.ui.newestByDownload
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

    @Test fun sameDayGoesByBroadcastTimeBeforeDownloadTime() {
        val list = listOf(
            f("18:06", "2026-12-10", 900).copy(time = "18:06"),
            f("18:29", "2026-12-10", 100).copy(time = "18:29"),
            f("13:57", "2026-12-10", 999).copy(time = "13:57")
        )
        assertEquals(listOf("18:29", "18:06", "13:57"), sortByBroadcast(list).map { it.title })
    }

    @Test fun missingBroadcastTimeUsesDownloadTimeOfDay() {
        fun at(hm: String) = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2026-12-10 $hm")!!.time
        val list = listOf(
            f("aired 18:00", "2026-12-10", at("23:00")).copy(time = "18:00"),
            f("no time, got 20:00", "2026-12-10", at("20:00")),
            f("aired 21:00", "2026-12-10", at("23:30")).copy(time = "21:00")
        )
        assertEquals(listOf("aired 21:00", "no time, got 20:00", "aired 18:00"), sortByBroadcast(list).map { it.title })
    }

    @Test fun homeRowGoesByDownloadTimeNotBroadcast() {
        // a just-downloaded older broadcast (an archive episode) leads the row, ahead of a newer
        // broadcast downloaded earlier — in broadcast order it would sink out of the row entirely
        val list = listOf(f("newer-broadcast-old-download", "2026-12-05", 1000), f("older-broadcast-just-downloaded", "2026-12-04", 9000))
        assertEquals(listOf("older-broadcast-just-downloaded", "newer-broadcast-old-download"), newestByDownload(list).map { it.title })
        assertEquals(listOf("older-broadcast-just-downloaded"), newestByDownload(list, limit = 1).map { it.title })
        assertEquals(emptyList<String>(), newestByDownload(emptyList()).map { it.title })
    }

    @Test fun missingDateFallsBackToDownloadDay() {
        val dec6 = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2026-12-06 12:00")!!.time
        val list = listOf(f("film", "", dec6), f("tv", "2026-12-05", dec6 + 1))
        assertEquals(listOf("film", "tv"), sortByBroadcast(list).map { it.title })
    }
}
