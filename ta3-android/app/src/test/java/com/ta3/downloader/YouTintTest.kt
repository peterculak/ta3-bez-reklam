package com.ta3.downloader

import androidx.compose.ui.graphics.Color
import com.ta3.downloader.ui.Yt
import com.ta3.downloader.ui.channelPillGround
import com.ta3.downloader.ui.handleInk
import org.junit.Assert.assertEquals
import org.junit.Test

class YouTintTest {
    /** The warm tint of the measured account: its hue is 38 degrees. */
    private val warm = Color.hsv(38f, 0.4f, 0.3f)

    /** Each channel within one step: the hue went through a colour kept in floats. */
    private fun near(expected: Int, c: Color) {
        for ((shift, got) in listOf(16 to c.red, 8 to c.green, 0 to c.blue))
            assertEquals(shift.toString(), (expected shr shift and 255).toDouble(), Math.round(got * 255f).toDouble(), 1.0)
    }

    @Test fun handleIsTheTintsHueQuiet() = near(0xDECAAB.toInt(), handleInk(warm))

    @Test fun pillIsTheTintsHueLight() = near(0xF4E6CE.toInt(), channelPillGround(warm))

    @Test fun withoutATintOrWithAGreyOneTheUsualColours() {
        assertEquals(Yt.Grey, handleInk(null)); assertEquals(Yt.Light, channelPillGround(null))
        val grey = Color(0xFF303030)
        assertEquals(Yt.Grey, handleInk(grey)); assertEquals(Yt.Light, channelPillGround(grey))
    }
}
