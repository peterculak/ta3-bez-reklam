package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeWatchTest {
    @Test fun cpnIs16CharactersFromTheAlphabet() {
        val cpn = YouTubeWatch.newCpn()
        assertEquals(16, cpn.length)
        assertTrue(cpn.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertTrue(YouTubeWatch.newCpn() != cpn)
    }

    @Test fun playbackUrlKeepsTheBaseAndAddsParams() {
        val t = YouTubeWatch.Tracking("https://s.youtube.com/api/stats/playback?cl=1&docid=abc&ei=x%3D", "https://s.youtube.com/api/stats/watchtime?cl=1&docid=abc")
        assertEquals("https://s.youtube.com/api/stats/playback?cl=1&docid=abc&ei=x%3D&ver=2&cpn=C&cmt=12.500", YouTubeWatch.playbackUrl(t, "C", 12_500))
    }

    @Test fun watchtimeUrlHasSegment() {
        val t = YouTubeWatch.Tracking("https://s.youtube.com/p?a=1", "https://s.youtube.com/w?a=1")
        assertEquals("https://s.youtube.com/w?a=1&ver=2&cpn=C&cmt=40.000&st=10.000&et=40.000", YouTubeWatch.watchtimeUrl(t, "C", 40_000, 10_000))
    }
}
