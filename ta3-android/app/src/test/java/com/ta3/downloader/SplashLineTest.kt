package com.ta3.downloader

import com.ta3.downloader.ui.splashAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashLineTest {
    @Test fun startsAsTheFadedBox() {
        val f = splashAt(0f)
        assertEquals(402f, f.begin, .01f); assertEquals(679f, f.right, .01f); assertEquals(189f, f.height, .01f)
        assertEquals(.36f, f.alpha, .001f); assertEquals(0xFF3B82F6.toInt(), f.color)
        assertEquals(494f, f.triLeft, .01f)
    }

    @Test fun boxIsStillTallAt67AndPaleBlue() {
        val f = splashAt(67f)
        assertEquals(100f, f.height, .01f); assertEquals(689f, f.right, .01f)
        assertEquals(0xFF3B82F6.toInt() shr 16 and 255, 59)
        assertTrue((f.color shr 16 and 255) > 59 + 100)
    }

    @Test fun isTheGreyLineAt100() {
        val f = splashAt(100f)
        assertEquals(11f, f.height, .01f); assertEquals(0xFFCACACA.toInt(), f.color); assertEquals(.71f, f.alpha, .001f)
        // joined: it begins at the triangle's right tip
        assertEquals(f.triLeft + f.triWidth, f.begin, .01f)
    }

    @Test fun opensAGapAt167() {
        val f = splashAt(167f)
        assertEquals(344f, f.begin, .01f); assertEquals(345f, f.fillEnd, .01f); assertEquals(.9f, f.alpha, .001f)
        assertTrue(f.begin > f.triLeft + f.triWidth - 1f)
    }

    @Test fun settlesAt433() {
        val f = splashAt(433f)
        assertEquals(234f, f.triLeft, .01f); assertEquals(849f, f.right, .01f); assertEquals(447f, f.fillEnd, .01f)
    }

    @Test fun fillsTheWholeLineAt700AndStaysThere() {
        assertEquals(849f, splashAt(700f).fillEnd, .01f)
        assertEquals(849f, splashAt(900f).fillEnd, .01f)
    }

    @Test fun goesStraightBetweenTwoRows() {
        val f = splashAt(150f)
        assertEquals((367f + 344f) / 2f, f.begin, .6f)
        assertEquals((.80f + .90f) / 2f, f.alpha, .02f)
        assertEquals((776f + 798f) / 2f, f.right, .6f)
    }
}
