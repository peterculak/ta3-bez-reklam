package com.ta3.downloader

import com.ta3.downloader.ui.feedTitle
import com.ta3.downloader.ui.isDayNumber
import com.ta3.downloader.ui.homeFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedTest {
    private fun ep(id: String, date: String, time: String = "") = Episode(title = id, url = id, date = date, showName = "s", time = time)

    @Test fun `channels mix by day and time, newest first`() {
        val a = listOf(ep("a1", "2020-05-02", "18:00"), ep("a2", "2020-05-01", "20:00"))
        val b = listOf(ep("b1", "2020-05-02", "19:00"), ep("b2", "2020-05-01", "21:00"))
        assertEquals(listOf("b1", "a1", "b2", "a2"), homeFeed(listOf(a, b)).map { it.url })
    }

    @Test fun `a video that was on two channels is there once`() {
        assertEquals(1, homeFeed(listOf(listOf(ep("x", "2020-05-02")), listOf(ep("x", "2020-05-02")))).size)
    }

    @Test fun `title says the show and only what is new about the episode`() {
        assertEquals("Televízne noviny", feedTitle("Televízne noviny", "Televízne noviny 12. 12. 2026"))
        assertEquals("Farma: 22. epizóda", feedTitle("Farma", "22. epizóda"))
        assertEquals("Štúdio 24: Srbsko si volí prezidenta", feedTitle("Štúdio 24", "Štúdio 24: Srbsko si volí prezidenta"))
        assertEquals("Niečo", feedTitle("", "Niečo"))
        assertTrue(isDayNumber("Epizóda 1226", "2026-12-26"))
        assertTrue(isDayNumber("Epizóda 105", "2027-01-05"))
        assertFalse("a real number", isDayNumber("Epizóda 1226", "2026-12-20"))
        assertFalse(isDayNumber("Epizóda 12", "2026-12-12"))
    }
}
