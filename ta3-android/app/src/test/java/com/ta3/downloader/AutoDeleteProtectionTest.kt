package com.ta3.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDeleteProtectionTest {
    private val channels = setOf("tvjojofficial", "na-telo-plus")
    private fun file(url: String, show: String, source: String?, path: String = "/storage/emulated/0/Download/YouTube/$show/x.m4a") =
        DownloadedFile(episodeUrl = url, title = "t", date = "2026-12-01", showName = show, localPath = path, fileSizeBytes = 1, source = source)

    private fun protectedFromDelete(e: DownloadedFile, keepYoutube: Boolean = false) =
        DownloadManager.isProtectedFromAutoDelete(e, channels, keepYoutube)

    @Test fun manualDownloadsAreAlwaysKept() {
        assertTrue(protectedFromDelete(file("https://youtu.be/abc", "ChinaskiVEVO", "manual")))
        assertTrue(protectedFromDelete(file("https://www.youtube.com/watch?v=abc", "tvjojofficial", "manual")))
        assertTrue(protectedFromDelete(file("https://ta3.com/e/1", "hlavne-spravy", "manual", "/storage/emulated/0/Download/TA3/hlavne-spravy/a.mp4")))
    }

    @Test fun youtubeOneOffsFromUnconfiguredChannelsAreKeptEvenWithoutALabel() {
        // older entries (before the "source" field) and videos from channels the app does not auto-download from
        assertTrue(protectedFromDelete(file("https://www.youtube.com/watch?v=abc", "MrBeast", null)))
        assertTrue(protectedFromDelete(file("file:///storage/emulated/0/Download/YouTube/CNN/x.m4a", "CNN", null)))
    }

    @Test fun autoDownloadedItemsStillExpire() {
        assertFalse(protectedFromDelete(file("https://www.youtube.com/watch?v=abc", "tvjojofficial", "auto")))
        assertFalse(protectedFromDelete(file("https://www.youtube.com/watch?v=abc", "na-telo-plus", null)))
        assertFalse(protectedFromDelete(file("https://ta3.com/e/1", "hlavne-spravy", "auto", "/storage/emulated/0/Download/TA3/hlavne-spravy/a.mp4")))
    }

    @Test fun keepYoutubeSettingProtectsAllYoutube() {
        assertTrue(protectedFromDelete(file("https://www.youtube.com/watch?v=abc", "tvjojofficial", "auto"), keepYoutube = true))
        assertFalse(protectedFromDelete(file("https://ta3.com/e/1", "hlavne-spravy", "auto", "/storage/emulated/0/Download/TA3/a/a.mp4"), keepYoutube = true))
    }
}
