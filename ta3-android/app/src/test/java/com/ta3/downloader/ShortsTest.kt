package com.ta3.downloader

import com.ta3.downloader.player.FoundHistory
import com.ta3.downloader.player.pageAfter
import com.ta3.downloader.player.shortsIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsTest {
    private fun v(id: String, shorts: List<FoundVideo> = emptyList(), channel: String = "", seconds: Int = 0) =
        FoundVideo(Episode(id, "", url = id, showName = channel.ifBlank { "YouTube" }, durationSeconds = seconds), channel = channel, shorts = shorts)

    @Test fun blocksFollowEachOther() =
        assertEquals(listOf("a", "b", "c"), shortsIn(listOf(v("1", listOf(v("a"), v("b"))), v("2"), v("3", listOf(v("b"), v("c"))))).map { it.episode.url })

    @Test fun thoseLookedThroughKeepTheirPlaces() =
        assertEquals(listOf("a", "b", "c"), shortsIn(listOf(v("1", listOf(v("c"), v("a")))), before = listOf(v("a"), v("b"))).map { it.episode.url })

    @Test fun aSwipeGoesOnePageHoweverShort() {
        assertEquals(4, pageAfter(3.1f, 400f, 144f, 9))
        assertEquals(4, pageAfter(3.9f, 9000f, 144f, 9))
        assertEquals(2, pageAfter(2.9f, -400f, 144f, 9))
        // turned back on the way
        assertEquals(3, pageAfter(3.3f, -400f, 144f, 9))
    }

    @Test fun letGoWithoutSpeedItGoesToTheNearer() {
        assertEquals(3, pageAfter(3.4f, 0f, 144f, 9))
        assertEquals(4, pageAfter(3.6f, 100f, 144f, 9))
    }

    @Test fun neverPastTheEnds() {
        assertEquals(9, pageAfter(9f, 5000f, 144f, 9))
        assertEquals(0, pageAfter(0f, -5000f, 144f, 9))
    }

    @Test fun onlyWhatMayBeAShortLeavesTheOldHistory() {
        val yt = "https://www.youtube.com/watch?v="
        assertTrue(FoundHistory.maybeShort(v(yt + "a")))
        assertTrue(FoundHistory.maybeShort(v(yt + "a", channel = "Mac DeMini Dachshund", seconds = 95)))
        assertFalse(FoundHistory.maybeShort(v(yt + "a", channel = "Marker", seconds = 600)))
        assertFalse(FoundHistory.maybeShort(v("https://prehraj.to/a", seconds = 100)))
    }
}
