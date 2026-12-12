package com.ta3.downloader

import com.ta3.downloader.player.TvFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvFilesTest {
    @Test fun rangesATvAsksFor() {
        assertEquals(0L..99L, TvFiles.rangeOf(null, 100))
        assertEquals(0L..99L, TvFiles.rangeOf("bytes=0-", 100))
        assertEquals(10L..19L, TvFiles.rangeOf("bytes=10-19", 100))
        assertEquals(90L..99L, TvFiles.rangeOf("bytes=90-500", 100))
        assertEquals(95L..99L, TvFiles.rangeOf("bytes=-5", 100))
        assertNull(TvFiles.rangeOf("bytes=100-", 100))
        assertNull(TvFiles.rangeOf("bytes=-", 100))
    }
}
