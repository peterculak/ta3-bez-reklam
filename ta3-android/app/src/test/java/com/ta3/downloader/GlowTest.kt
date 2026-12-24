package com.ta3.downloader

import com.ta3.downloader.player.Glow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowTest {
    /** Blue on the left, red on the right, in the lower half; the upper half green. */
    private val picture = IntArray(Glow.W * Glow.H) { i ->
        val x = i % Glow.W; val y = i / Glow.W
        if (y < Glow.H / 2) 0xFF00FF00.toInt() else if (x < Glow.W / 2) 0xFF0000FF.toInt() else 0xFFFF0000.toInt()
    }
    private fun red(p: Int) = p shr 16 and 255
    private fun green(p: Int) = p shr 8 and 255
    private fun blue(p: Int) = p and 255

    @Test fun keepsTheColoursOfEachSide() {
        val g = Glow.of(picture, up = false)
        val left = g[0]; val right = g[Glow.COLS - 1]
        assertTrue(blue(left) > 4 * red(left)); assertTrue(red(right) > 4 * blue(right))
    }

    @Test fun overThePictureIsItsUpperEdge() {
        val g = Glow.of(picture, up = true)
        val near = g[(Glow.ROWS - 1) * Glow.COLS + 3]
        assertTrue(green(near) > 4 * blue(near))
        assertEquals(0xFF000000.toInt(), g[3])   // the far end, drawn first
    }

    @Test fun aQuarterAsBrightAndGoneAtTheEnd() {
        val white = IntArray(Glow.W * Glow.H) { -1 }
        val g = Glow.of(white, up = false)
        assertEquals(66, red(g[5]), 2)
        assertEquals(0, red(g[(Glow.ROWS - 1) * Glow.COLS + 5]), 0)
        for (r in 1 until Glow.ROWS) assertTrue(red(g[r * Glow.COLS]) <= red(g[(r - 1) * Glow.COLS]))
    }

    /** YouTube's blue studio: 021A87 at the picture's lower edge gave 00145B on the sheet (strength 0.42 then; now 0.65). */
    @Test fun blueStaysBlueOnTheSheet() {
        val p = Glow.of(IntArray(Glow.W * Glow.H) { 0xFF021A87.toInt() }, up = false, sheet = true)[5]
        assertEquals(0, red(p), 5); assertEquals(0x14, green(p), 6); assertEquals(0x5B, blue(p), 12)
    }

    @Test fun onTheSheetItFallsEvenlyToNothing() {
        val g = Glow.of(IntArray(Glow.W * Glow.H) { -1 }, up = false, sheet = true)
        fun at(row: Int) = red(g[row * Glow.COLS + 5])
        assertEquals(at(0) / 2, (at(11) + at(12)) / 2, 2)
        assertEquals(0, at(Glow.ROWS - 1), 0)
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) = assertTrue("$actual is not $expected", kotlin.math.abs(expected - actual) <= within)
}
