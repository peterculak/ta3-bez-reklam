package com.ta3.downloader

import com.ta3.downloader.player.Playback
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundOnlyCopyTest {
    private val yt = Episode(title = "Bezpečnostný radar", date = "", url = "https://www.youtube.com/watch?v=abc", showName = ".týždeň")
    private fun file(path: String, url: String = "https://tyzden.sk/podcast/x") =
        DownloadedFile(url, "Bezpečnostný radar", "2026-12-20", ".týždeň", path, 1L)

    @Test fun aYouTubeVideoPlayedFromItsMp3KeepsItsVideo() {
        assertTrue(Playback.keepsOnline("/a/b.mp3", FoundVideo(yt, ".týždeň")))
        assertTrue(Playback.keepsOnline("/a/b.m4a", FoundVideo(yt, ".týždeň")))
    }

    @Test fun aVideoFileALiveOrAnotherSourceDoesNot() {
        assertFalse(Playback.keepsOnline("/a/b.mp4", FoundVideo(yt, ".týždeň")))
        assertFalse(Playback.keepsOnline("/a/b.mp3", FoundVideo(yt, ".týždeň", live = true)))
        assertFalse(Playback.keepsOnline("/a/b.mp3", FoundVideo(yt.copy(url = "https://tyzden.sk/podcast/x"), ".týždeň")))
    }

    @Test fun anMp3IsNotTheVideo() {
        assertFalse(DownloadManager.hasVideoIn(listOf(file("/a/Bezpečnostný_radar.mp3")), yt, "Bezpečnostný_radar"))
        assertFalse(DownloadManager.hasVideoIn(listOf(file("/a/x.mp3", yt.url)), yt, "x"))
    }

    @Test fun anMp4IsTheVideo() {
        assertTrue(DownloadManager.hasVideoIn(listOf(file("/a/x.mp4", yt.url)), yt, "x"))
        assertTrue(DownloadManager.hasVideoIn(listOf(file("/a/Bezpečnostný_radar.mp4")), yt, "Bezpečnostný_radar"))
    }
}
