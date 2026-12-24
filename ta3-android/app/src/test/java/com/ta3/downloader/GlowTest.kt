package com.ta3.downloader

import com.ta3.downloader.player.Glow
import com.ta3.downloader.player.Glow.Piece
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
        val g = Glow.of(picture, Piece.CINEMA_UNDER)
        val left = g[0]; val right = g[Glow.COLS - 1]
        assertTrue(blue(left) > 4 * red(left)); assertTrue(red(right) > 4 * blue(right))
    }

    @Test fun overThePictureIsItsUpperEdge() {
        val g = Glow.of(picture, Piece.CINEMA_OVER)
        val near = g[(Glow.ROWS - 1) * Glow.COLS + 3]
        assertTrue(green(near) > 4 * blue(near))
        assertEquals(0xFF000000.toInt(), g[3])   // the far end, drawn first
    }

    @Test fun cinemaLightIsSixtyTwoPercentAndFallsToNothing() {
        val white = IntArray(Glow.W * Glow.H) { -1 }
        for (piece in listOf(Piece.CINEMA_OVER, Piece.CINEMA_UNDER)) {
            val g = Glow.of(white, piece)
            fun at(far: Float) = red(g[(if (piece.up) Glow.ROWS - 1 - Math.round(far * (Glow.ROWS - 1)) else Math.round(far * (Glow.ROWS - 1))) * Glow.COLS + 5])
            assertEquals(158, at(0f), 2)
            // measured: left on the way out at 8 36 64 92 120 147 175 203 231 259 278 dp of 278
            assertEquals(Math.round(255 * 0.62f * 0.815f), at(92f / 278), 6)
            assertEquals(Math.round(255 * 0.62f * 0.34f), at(175f / 278), 6)
            assertEquals(0, at(1f), 0)
            for (r in 1 until Glow.ROWS) assertTrue(at(r / (Glow.ROWS - 1f)) <= at((r - 1) / (Glow.ROWS - 1f)))
        }
    }

    @Test fun theClocksLightStaysAsItWas() {
        val white = IntArray(Glow.W * Glow.H) { -1 }
        val g = Glow.of(white, Piece.CLOCK)
        fun at(far: Int) = red(g[(Glow.ROWS - 1 - far) * Glow.COLS + 5])
        assertEquals(87, at(0), 2)          // 0.34 of 255
        assertEquals(0, at(Glow.ROWS - 1), 0)
        // as before: it holds to a quarter of the way, then falls
        assertEquals(87, at(5), 3)
        assertTrue(at(12) < at(8))
    }

    @Test fun cinemaLightKeepsMoreColourThanTheSheetButNotAllOfIt() {
        val blue = IntArray(Glow.W * Glow.H) { 0xFF021A87.toInt() }
        val p = Glow.of(blue, Piece.CINEMA_UNDER)[5]
        // 0.95 of the way from grey: a little less saturated than the picture
        val grey = 0.3f * 2 + 0.59f * 0x1A + 0.11f * 0x87
        assertEquals(Math.round((grey + (0x87 - grey) * 0.95f) * 0.62f), blue(p), 3)
    }

    /** YouTube's blue studio: 021A87 at the picture's lower edge gave 00145B on the sheet (strength 0.42 then; now 0.65). */
    @Test fun blueStaysBlueOnTheSheet() {
        val p = Glow.of(IntArray(Glow.W * Glow.H) { 0xFF021A87.toInt() }, Piece.SHEET)[5]
        assertEquals(0, red(p), 5); assertEquals(0x14, green(p), 6); assertEquals(0x5B, blue(p), 12)
    }

    @Test fun onTheSheetItFallsEvenlyToNothing() {
        val g = Glow.of(IntArray(Glow.W * Glow.H) { -1 }, Piece.SHEET)
        fun at(row: Int) = red(g[row * Glow.COLS + 5])
        assertEquals(at(0) / 2, (at(11) + at(12)) / 2, 2)
        assertEquals(0, at(Glow.ROWS - 1), 0)
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) = assertTrue("$actual is not $expected", kotlin.math.abs(expected - actual) <= within)
}
