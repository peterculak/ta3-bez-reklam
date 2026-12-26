package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sound-only copies get their video on Wi-Fi: which ones, how a recovered file is matched, what the video replaces. */
class SoundUpgradeTest {
    private val today = "2026-12-26"
    private val since = "2026-12-23"
    private val url = "https://www.ta3.com/relacie/x/1"

    private fun file(path: String, episodeUrl: String = url, date: String = "2026-12-25", show: String = "Hlavné správy", source: String? = "auto", wants: Boolean? = null) =
        DownloadedFile(episodeUrl, "Spravy", date, show, path, 1L, source = source, wantsVideo = wants)

    private fun episode(e: DownloadedFile = file("/a/Spravy.m4a")) = DownloadManager.episodeOf(e)

    private fun should(
        sound: DownloadedFile = file("/a/Spravy.m4a"), registry: List<DownloadedFile> = listOf(sound), picture: Boolean = true,
        noVideo: Set<String> = emptySet(), deleted: Set<String> = emptySet(), episode: Episode = episode(sound)
    ) = DownloadManager.shouldUpgrade(sound, episode, registry, since, today, picture, noVideo, deleted)

    @Test fun anAutomaticSoundCopyInTheWindowIsUpgraded() {
        assertTrue(should())
        assertTrue(should(file("/a/Spravy.mp3")))
    }

    @Test fun aVideoIsNotUpgraded() {
        assertFalse(should(file("/a/Spravy.mp4")))
    }

    @Test fun anEpisodeThatHasItsVideoIsNot() {
        val sound = file("/a/Spravy.m4a")
        assertFalse(should(sound, listOf(sound, file("/a/Spravy.mp4", url))))
        // the video recovered from disk, known by show and file name only
        assertFalse(should(sound, listOf(sound, file("/a/Spravy.mp4", "file:///a/Spravy.mp4", source = null))))
        // another episode's video is not it
        assertTrue(should(sound, listOf(sound, file("/a/Other.mp4", "https://www.ta3.com/relacie/x/2"))))
    }

    @Test fun oneOfUnknownOriginIsUpgraded() {
        assertTrue(should(file("/a/Spravy.m4a", source = null)))
    }

    @Test fun aSoundDownloadByHandIsLeftUnlessItWantedItsVideo() {
        assertFalse(should(file("/a/Spravy.m4a", source = "manual")))
        assertFalse(should(file("/a/Spravy.m4a", source = "manual", wants = false)))
        assertTrue(should(file("/a/Spravy.m4a", source = "manual", wants = true)))
    }

    @Test fun onlyTheDaysVideosAreKeptCount() {
        assertTrue(should(file("/a/Spravy.m4a", date = since)))
        assertTrue(should(file("/a/Spravy.m4a", date = today)))
        assertFalse(should(file("/a/Spravy.m4a", date = "2026-12-22")))
        assertFalse(should(file("/a/Spravy.m4a", date = "2026-12-27")))
        assertFalse(should(file("/a/Spravy.m4a", date = "")))
    }

    @Test fun theWindowFollowsAutoDelete() {
        assertEquals("2026-12-23", DownloadManager.upgradeSince(today, true, 3))
        assertEquals("2026-12-19", DownloadManager.upgradeSince(today, false, 3))
        // never further back than a run looks
        assertEquals("2026-12-19", DownloadManager.upgradeSince(today, true, 30))
        assertEquals("2026-12-19", DownloadManager.upgradeSince(today, false, 30))
    }

    @Test fun oneWithoutAPictureIsNot() {
        assertFalse(should(picture = false))
    }

    @Test fun anEpisodeWithNoVideoOrRemovedIsNot() {
        assertFalse(should(noVideo = setOf(url)))
        assertFalse(should(deleted = setOf(url)))
        assertTrue(should(noVideo = setOf("other"), deleted = setOf("other")))
    }

    @Test fun markizaKeepsOneKeyForBothAddresses() {
        val a = "https://www.markiza.sk/relacie/a/video-epizoda/123-x"
        val b = "https://www.markiza.sk/relacie/b/video-epizoda/123-y"
        assertEquals(DownloadManager.recordingKey(a), DownloadManager.recordingKey(b))
        assertFalse(should(noVideo = setOf(DownloadManager.recordingKey(b)), sound = file("/a/Spravy.m4a", a)))
    }

    // ── the feed's episode against a file recovered from disk ──

    private val feed = Episode(title = "Spravy", date = "2026-12-25", url = url, showName = "Hlavné správy")
    private val recovered = file("/a/Spravy.m4a", "file:///a/Spravy.m4a", source = null)

    @Test fun aRecoveredFileIsMatchedByShowAndName() {
        assertEquals(recovered, DownloadManager.recoveredCopyOf(listOf(recovered), feed))
        assertNull(DownloadManager.recoveredCopyOf(listOf(recovered), feed.copy(showName = "Iná")))
        assertNull(DownloadManager.recoveredCopyOf(listOf(recovered), feed.copy(title = "Iné")))
        // a copy with its address is not a recovered one
        assertNull(DownloadManager.recoveredCopyOf(listOf(file("/a/Spravy.m4a")), feed))
    }

    @Test fun aRecoveredMp3IsAnotherThing() {
        assertNull(DownloadManager.recoveredCopyOf(listOf(file("/a/Spravy.mp3", "file:///a/Spravy.mp3", source = null)), feed))
    }

    @Test fun aRecoveredCopyIsUpgradedByTheFeedsDay() {
        assertTrue(should(recovered, episode = feed))
        // the file's own date says nothing: the feed's does
        assertFalse(should(recovered.copy(date = today), episode = feed.copy(date = "2026-12-01")))
        assertTrue(should(recovered.copy(date = "2026-01-01"), episode = feed))
        // its video is there already
        assertFalse(should(recovered, listOf(recovered, file("/a/Spravy.mp4", "file:///a/Spravy.mp4", source = null)), episode = feed))
    }

    @Test fun aYouTubeFileNameIsFoundToo() {
        val yt = Episode(title = "Veľký rozhovor: 2026!", date = "2026-12-25", url = "https://www.youtube.com/watch?v=abc", showName = "kanal")
        val name = DownloadManager.youtubeFileName(yt.title, yt.url)
        val copy = file("/a/$name.m4a", "file:///a/$name.m4a", show = "kanal", source = null)
        assertEquals(copy, DownloadManager.recoveredCopyOf(listOf(copy), yt))
    }

    // ── what a video replaces ──

    @Test fun aVideoReplacesTheSoundOfTheSameAddress() {
        val sound = file("/a/Spravy.m4a")
        val video = file("/a/Spravy.mp4")
        assertEquals(listOf(sound), DownloadManager.soundCopiesOf(listOf(sound, video), video))
    }

    @Test fun aVideoReplacesTheRecoveredSoundOfTheSameShowAndName() {
        val video = file("/a/Spravy.mp4")
        assertEquals(listOf(recovered), DownloadManager.soundCopiesOf(listOf(recovered, video), video))
        // other shows and names stay
        assertTrue(DownloadManager.soundCopiesOf(listOf(recovered.copy(showName = "Iná"), video), video).isEmpty())
        assertTrue(DownloadManager.soundCopiesOf(listOf(file("/a/Iné.m4a", "file:///a/Iné.m4a", source = null), video), video).isEmpty())
    }

    @Test fun aRecoveredVideoReplacesTheSoundCopyOfItsEpisode() {
        val sound = file("/a/Spravy.m4a")
        val video = file("/a/Spravy.mp4", "file:///a/Spravy.mp4", source = null)
        assertEquals(listOf(sound), DownloadManager.soundCopiesOf(listOf(sound, video), video))
    }

    @Test fun twoAddressesWithTheSameNameAreTwoEpisodes() {
        val sound = file("/a/Spravy.m4a", "https://www.ta3.com/relacie/x/1")
        val video = file("/a/Spravy.mp4", "https://www.ta3.com/relacie/x/2")
        assertTrue(DownloadManager.soundCopiesOf(listOf(sound, video), video).isEmpty())
    }

    @Test fun tyzdensMp3PodcastStaysWhenItsYouTubeVideoComes() {
        val podcast = DownloadedFile("https://tyzden.sk/podcast/x", "Bezpečnostný radar", "2026-12-20", ".týždeň", "/a/Bezpečnostný_radar.mp3", 1L)
        val video = DownloadedFile("https://www.youtube.com/watch?v=abc", "Bezpečnostný radar", "2026-12-20", ".týždeň", "/a/Bezpečnostný_radar.mp4", 1L)
        assertTrue(DownloadManager.soundCopiesOf(listOf(podcast, video), video).isEmpty())
        assertTrue(DownloadManager.supersededSound(listOf(podcast, video)).isEmpty())
        // also when the podcast was recovered from disk
        val back = podcast.copy(episodeUrl = "file:///a/Bezpečnostný_radar.mp3")
        assertTrue(DownloadManager.soundCopiesOf(listOf(back, video), video).isEmpty())
        assertTrue(DownloadManager.supersededSound(listOf(back, video)).isEmpty())
    }

    @Test fun soundThatHasItsVideoIsFoundForTheEndOfARun() {
        val a = file("/a/A.m4a", "https://x/1"); val av = file("/a/A.mp4", "https://x/1")
        val b = file("/a/B.m4a", "https://x/2")
        assertEquals(listOf(a), DownloadManager.supersededSound(listOf(a, av, b)))
        val c = file("/a/C.m4a", "file:///a/C.m4a", source = null); val cv = file("/a/C.mp4", "https://x/3")
        assertEquals(listOf(c), DownloadManager.supersededSound(listOf(c, cv)))
    }

    @Test fun theVideoKeepsWhatWasMadeByHandOrUnknown() {
        val manual = file("/a/s.m4a", source = "manual")
        val auto = file("/a/s.m4a", source = "auto")
        val unknown = file("/a/s.m4a", source = null)
        assertEquals("manual", DownloadManager.inheritedSource(listOf(auto, manual), "auto"))
        assertNull(DownloadManager.inheritedSource(listOf(unknown), "auto"))
        assertEquals("auto", DownloadManager.inheritedSource(listOf(auto), "auto"))
        assertEquals("manual", DownloadManager.inheritedSource(emptyList(), "manual"))
    }

    @Test fun anInterruptedUpgradeFindsItsSoundCopy() {
        val sound = file("/a/Spravy.m4a")
        assertEquals(sound, DownloadManager.soundCopyOf(listOf(sound), feed))
        assertNull(DownloadManager.soundCopyOf(listOf(file("/a/Spravy.mp4")), feed))
        assertEquals(recovered, DownloadManager.soundCopyOf(listOf(recovered), feed))
        assertNull(DownloadManager.soundCopyOf(emptyList(), feed))
    }
}
