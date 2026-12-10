package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoverArtTest {
    @Test
    fun dateLabelDropsLeadingZerosAndKeepsOddInputs() {
        assertEquals("9. 12. 2026", CoverArt.dateLabel("2026-12-09"))
        assertEquals("30. 11. 2026", CoverArt.dateLabel("2026-11-30T19:00:00"))
        assertEquals("nedeľa", CoverArt.dateLabel("nedeľa"))
    }

    @Test
    fun youtubeThumbnailsTryTheBigPictureFirstThenTheOriginal() {
        val hq = "https://i.ytimg.com/vi/Vxyiu-pJ2rA/hqdefault.jpg"
        assertEquals(listOf("https://i.ytimg.com/vi/Vxyiu-pJ2rA/maxresdefault.jpg", hq), CoverArt.candidateUrls(hq))
        val max = "https://i.ytimg.com/vi/Vxyiu-pJ2rA/maxresdefault.jpg"
        assertEquals(listOf(max), CoverArt.candidateUrls(max))
        val other = "https://img.ta3.com/x/episode.jpg"
        assertEquals(listOf(other), CoverArt.candidateUrls(other))
    }

    @Test
    fun onlyAudioFilesGetCovers() {
        assertTrue(CoverArt.isEmbeddable(File("/x/a.m4a")))
        assertTrue(CoverArt.isEmbeddable(File("/x/a.MP3")))
        assertFalse(CoverArt.isEmbeddable(File("/x/a.mp4")))
    }
}
