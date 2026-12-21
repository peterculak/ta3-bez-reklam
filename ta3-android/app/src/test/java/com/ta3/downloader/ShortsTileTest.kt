package com.ta3.downloader

import com.ta3.downloader.player.shortsTileAt
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortsTileTest {
    private fun d(g: Int) = (g - 1295f) / 862f

    @Test fun measuredPositionsOnYouTube() {
        for (g in listOf(1536, 1406, 1276)) assertEquals("g $g", 0, shortsTileAt(d(g), null, 4))
        for (g in listOf(1146, 1014)) assertEquals("g $g", 1, shortsTileAt(d(g), null, 4))
        for (g in listOf(880, 752, 622, 492)) assertEquals("g $g", 2, shortsTileAt(d(g), null, 4))
        assertEquals(3, shortsTileAt(d(356), null, 4))
    }

    @Test fun holdsTurnPastABorderBothWays() {
        assertEquals(0, shortsTileAt(-0.12f, 0, 4))   // 0.02 past
        assertEquals(1, shortsTileAt(-0.14f, 0, 4))   // 0.04 past
        assertEquals(1, shortsTileAt(-0.08f, 1, 4))
        assertEquals(0, shortsTileAt(-0.06f, 1, 4))
        assertEquals(1, shortsTileAt(-0.42f, 1, 4))
        assertEquals(2, shortsTileAt(-0.44f, 1, 4))
    }

    @Test fun fewerTilesTakeTheNearestBefore() {
        assertEquals(2, shortsTileAt(-1.5f, null, 3))
        assertEquals(1, shortsTileAt(-0.8f, null, 2))
        assertEquals(0, shortsTileAt(-3f, null, 1))
        assertEquals(2, shortsTileAt(-1.12f, 2, 3))
    }
}
