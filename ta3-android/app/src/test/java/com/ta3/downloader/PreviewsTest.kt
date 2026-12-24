package com.ta3.downloader

import com.ta3.downloader.player.blendAt
import com.ta3.downloader.player.blendShare
import com.ta3.downloader.player.frameBounds
import com.ta3.downloader.player.pickFrameset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.stream.Frameset

class PreviewsTest {
    // (pages, frame width, frame height, how many pictures, ms per picture, across, down)
    private fun set(width: Int, every: Int, total: Int = 100) = Frameset(listOf("a", "b", "c", "d"), width, width * 9 / 16, total, every, 5, 5)

    @Test fun picksTheSmallestOfAtLeastEighty() {
        val tiny = set(48, 1000); val small = set(80, 5000); val big = set(160, 5000); val none = set(80, 0)
        assertSame(small, pickFrameset(listOf(big, tiny, none, small)))
        assertNull(pickFrameset(listOf(tiny, none)))
        assertNull(pickFrameset(emptyList()))
    }

    @Test fun findsAPictureInItsPage() {
        val s = set(80, 5000)
        // 25 to a page: picture 27 is the third of the second page
        val b = frameBounds(s, 27)
        assertEquals(listOf(1, 160, 0, 240, 45), b.toList())
        assertEquals(0, frameBounds(s, 0)[0])
    }

    @Test fun anIndexPastTheEndGivesTheLast() {
        val s = set(80, 5000)
        assertEquals(frameBounds(s, 99).toList(), frameBounds(s, 150).toList())
        assertEquals(frameBounds(s, 0).toList(), frameBounds(s, -3).toList())
        assertNotNull(frameBounds(s, 150))
    }

    @Test fun theBlendTakesTheWholeInterval() {
        val at0 = blendAt(0, 5000); assertEquals(0, at0.index); assertEquals(0f, at0.share, 0f)
        val end = blendAt(4999, 5000); assertEquals(0, end.index); assertEquals(1f, end.share, 0.01f)
        val next = blendAt(5000, 5000); assertEquals(1, next.index); assertEquals(0f, next.share, 0f)
        // far past the end of the video the index goes on; the pictures give the last
        assertEquals(40, blendAt(200_000, 5000).index)
    }

    @Test fun theBlendFollowsYouTubesCurve() {
        // CubicBezier(0.25, 0.1, 0.6, 1): ahead of linear at first, and steadily slower towards the end
        assertTrue(blendShare(0.25f) > 0.25f)
        assertEquals(0.5f, blendShare(0.5f), 0.4f)
        assertEquals(1f, blendShare(1f), 0.001f)
        assertTrue(blendShare(0.9f) < 1f)
    }
}
