package com.ta3.downloader

import com.ta3.downloader.ui.downloadedThumbnail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadedThumbnailTest {
    private fun file(url: String, thumb: String? = null) =
        DownloadedFile(episodeUrl = url, title = "t", date = "2026-12-05", showName = "s", localPath = "/x.m4a", fileSizeBytes = 1, thumbnailUrl = thumb)

    @Test fun storedPictureWins() {
        assertEquals("https://x/a.jpg", downloadedThumbnail(file("https://www.youtube.com/watch?v=8aB3Jd4xSag", "https://x/a.jpg")))
    }

    @Test fun olderYoutubeDownloadsDeriveItFromTheVideoAddress() {
        assertEquals("https://i.ytimg.com/vi/8aB3Jd4xSag/hqdefault.jpg", downloadedThumbnail(file("https://www.youtube.com/watch?v=8aB3Jd4xSag")))
        assertEquals("https://i.ytimg.com/vi/8aB3Jd4xSag/hqdefault.jpg", downloadedThumbnail(file("https://youtu.be/8aB3Jd4xSag")))
    }

    @Test fun otherSourcesWithoutAStoredPictureHaveNone() {
        assertNull(downloadedThumbnail(file("https://www.ta3.com/relacie/hlavne-spravy/relacia/1/x")))
    }

    @Test fun thumbnailFieldSurvivesTheSavedFormatAndOldFilesStillLoad() {
        val gson = com.google.gson.Gson()
        val type = object : com.google.gson.reflect.TypeToken<List<DownloadedFile>>() {}.type
        val old = gson.fromJson<List<DownloadedFile>>("""[{"a":"u","b":"t","c":"2026-12-05","d":"s","e":"/x.m4a","f":5,"g":1,"h":"auto"}]""", type).single()
        assertNull(old.thumbnailUrl); assertEquals("auto", old.source)
        val round = gson.fromJson<List<DownloadedFile>>(gson.toJson(listOf(file("u", "https://x/a.jpg"))), type).single()
        assertEquals("https://x/a.jpg", round.thumbnailUrl)
    }
}
