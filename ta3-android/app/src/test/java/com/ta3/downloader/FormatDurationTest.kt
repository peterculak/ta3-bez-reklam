package com.ta3.downloader

import com.ta3.downloader.ui.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatDurationTest {
    @Test
    fun formatsCompactLengths() {
        assertEquals("45 s", formatDuration(45))
        assertEquals("36 min", formatDuration(36 * 60 + 20))
        assertEquals("1 h 05 min", formatDuration(3600 + 5 * 60))
        assertEquals("2 h 00 min", formatDuration(7200))
    }
}
