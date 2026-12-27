package com.ta3.downloader

import com.ta3.downloader.ui.HomeSections
import com.ta3.downloader.ui.homeVideos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What is taken off Home in Nastavenia. */
class HomeSectionsTest {
    private fun ep(id: String, show: String, minutes: Int, day: String = "2026-12-20") =
        Episode(title = id, date = day, url = "https://www.joj.sk/relacia/$id", showName = show, durationSeconds = minutes * 60)
    private fun file(url: String, show: String) = DownloadedFile(episodeUrl = url, title = "stiahnuté", showName = show, date = "2026-12-19", localPath = "/x/$url", fileSizeBytes = 1L, downloadedAt = 0L)

    private val news = ep("noviny", "markiza:Televízne noviny", 45)
    private val sport = ep("sport", "doma:Šport", 7)
    private val unknown = ep("bez-dlzky", "doma:Film", 0)
    private val state = UiState(newest = mapOf(Tab.MARKIZA to listOf(news), Tab.DOMA to listOf(sport, unknown)), downloadedFiles = listOf(file("stare", "doma:Staré")))
    private val all = listOf(Tab.MARKIZA, Tab.DOMA)
    private fun titles(channels: List<Tab>, tab: Tab?, vararg hidden: String) = homeVideos(state, channels, tab, hidden.toSet())?.map { it.title }

    @Test fun everythingIsThereUntilTakenOff() = assertEquals(listOf("noviny", "sport", "bez-dlzky", "stiahnuté"), titles(all, null))

    @Test fun youTubeAloneIsItsOwnHomePage() {
        org.junit.Assert.assertTrue(com.ta3.downloader.ui.onlyYouTube(listOf(Tab.YOUTUBE), signedIn = true))
        org.junit.Assert.assertFalse("nothing to show without a sign-in", com.ta3.downloader.ui.onlyYouTube(listOf(Tab.YOUTUBE), signedIn = false))
        org.junit.Assert.assertFalse(com.ta3.downloader.ui.onlyYouTube(listOf(Tab.YOUTUBE, Tab.MARKIZA), signedIn = true))
        org.junit.Assert.assertFalse(com.ta3.downloader.ui.onlyYouTube(emptyList(), signedIn = true))
    }

    @Test fun televisionHasNoYouTube() {
        val video = Episode(title = "video", date = "2026-12-20", url = "https://www.youtube.com/watch?v=abc", showName = "Kanál")
        val mixed = state.copy(newest = state.newest + (Tab.YOUTUBE to listOf(video)))
        val channels = listOf(Tab.YOUTUBE) + all
        assertEquals(true, homeVideos(mixed, channels, null, emptySet())!!.any { it.title == "video" })
        assertEquals(listOf("noviny", "sport", "bez-dlzky", "stiahnuté"), homeVideos(mixed, channels, null, emptySet(), onlyTv = true)?.map { it.title })
        assertEquals(true, com.ta3.downloader.ui.hasTvPill(channels))
        assertEquals("the same as Všetko", false, com.ta3.downloader.ui.hasTvPill(all))
        assertEquals("the same as Markíza", false, com.ta3.downloader.ui.hasTvPill(listOf(Tab.YOUTUBE, Tab.MARKIZA)))
    }

    @Test fun shortShowsGoOnlyFromTheWholeList() {
        assertEquals("a length not known counts as long", listOf("noviny", "bez-dlzky", "stiahnuté"), titles(all, null, HomeSections.SHORT))
        assertEquals("the channel's own list is whole", listOf("sport", "bez-dlzky", "stiahnuté"), titles(all, Tab.DOMA, HomeSections.SHORT))
    }

    @Test fun aShortShowDoesNotComeBackAsItsDownload() {
        val saved = state.copy(downloadedFiles = listOf(file(sport.url, sport.showName)))
        assertEquals(listOf("noviny", "bez-dlzky"), homeVideos(saved, all, null, setOf(HomeSections.SHORT))?.map { it.title })
    }

    @Test fun downloadsGoAndAChannelTakesItsOwnAlong() {
        assertEquals(listOf("noviny", "sport", "bez-dlzky"), titles(all, null, HomeSections.DOWNLOADS))
        assertEquals(listOf("noviny"), titles(listOf(Tab.MARKIZA), null, Tab.DOMA.name))
        assertNull(titles(emptyList(), null, Tab.MARKIZA.name, Tab.DOMA.name, HomeSections.DOWNLOADS))
    }

    @Test fun youTubeSaysTheDayRoughly() {
        val now = java.time.LocalDateTime.of(2026, 12, 27, 2, 30)
        assertEquals("2026-12-27", YtSubsFeed.dayOf("2 hours ago", now))
        assertEquals("over midnight", "2026-12-26", YtSubsFeed.dayOf("3 hours ago", now))
        assertEquals("2026-12-25", YtSubsFeed.dayOf("Streamed 2 days ago", now))
        assertEquals("2026-12-20", YtSubsFeed.dayOf("1 week ago", now))
        assertEquals("2026-12-27", YtSubsFeed.dayOf(null, now))
    }

    @Test fun followedVideosHaveTheirPlaceAndNoShortRule() {
        val video = Episode("video", "2026-12-20", url = "https://www.youtube.com/watch?v=abcdefghijk", showName = "Krimi", durationSeconds = 120)
        assertEquals("also from a channel called as a show on TV", Tab.YOUTUBE, YtSubsFeed.tabOf(video))
        assertEquals(YtSubsFeed, feedAt(Tab.YOUTUBE))
        assertEquals(listOf("video"), homeVideos(UiState(newest = mapOf(Tab.YOUTUBE to listOf(video))), listOf(Tab.YOUTUBE), null, setOf(HomeSections.SHORT))?.map { it.title })
    }
}
