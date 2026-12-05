package com.ta3.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDeleteProtectionTest {
    private fun file(source: String?, show: String = "any", url: String = "https://example.com/e/1", path: String = "/storage/emulated/0/Download/TA3/$show/x.mp4") =
        DownloadedFile(episodeUrl = url, title = "t", date = "2026-12-01", showName = show, localPath = path, fileSizeBytes = 1, source = source)

    private val yt = "https://www.youtube.com/watch?v=abc"
    private fun protectedFromDelete(e: DownloadedFile, keepYoutube: Boolean = false) = DownloadManager.isProtectedFromAutoDelete(e, keepYoutube)

    @Test fun manualDownloadsAreKeptWhateverTheirSourceOrChannel() {
        assertTrue(protectedFromDelete(file("manual", "ChinaskiVEVO", yt, "/storage/emulated/0/Download/YouTube/ChinaskiVEVO/x.m4a")))
        assertTrue(protectedFromDelete(file("manual", "tvjojofficial", yt, "/storage/emulated/0/Download/YouTube/tvjojofficial/x.mp4")))
        assertTrue(protectedFromDelete(file("manual", "hlavne-spravy"))) // a TA3 episode tapped by hand
    }

    @Test fun unlabelledEntriesAreKeptBecauseWeCannotTellWhoDownloadedThem() {
        assertTrue(protectedFromDelete(file(null, "tlacove-besedy")))
        assertTrue(protectedFromDelete(file(null, "MrBeast", yt, "/storage/emulated/0/Download/YouTube/MrBeast/x.mp4")))
    }

    @Test fun onlyAutoDownloadsExpire() {
        assertFalse(protectedFromDelete(file("auto", "hlavne-spravy")))
        assertFalse(protectedFromDelete(file("auto", "tvjojofficial", yt, "/storage/emulated/0/Download/YouTube/tvjojofficial/x.m4a")))
    }

    @Test fun keepYoutubeSettingAlsoKeepsAutoDownloadedYoutube() {
        assertTrue(protectedFromDelete(file("auto", "tvjojofficial", yt, "/storage/emulated/0/Download/YouTube/tvjojofficial/x.m4a"), keepYoutube = true))
        assertFalse(protectedFromDelete(file("auto", "hlavne-spravy"), keepYoutube = true))
    }
}
