package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrehrajLoginTest {
    private val min = 60_000L

    @Test fun `without internet it may try again soon`() {
        val w = RetryWait()
        assertTrue(w.mayTry(0))
        repeat(5) { w.failed(java.net.UnknownHostException("prehraj.to"), 1000L) }
        assertFalse(w.mayTry(2000)); assertTrue(w.mayTry(6000))
    }

    @Test fun `a refusal waits longer each time, at most half an hour`() {
        val w = RetryWait()
        val refused = PrehrajScraper.HttpError(429, "x")
        w.failed(refused, 0); assertFalse(w.mayTry(min - 1)); assertTrue(w.mayTry(min))
        w.failed(refused, 0); assertFalse(w.mayTry(2 * min - 1)); assertTrue(w.mayTry(2 * min))
        repeat(80) { w.failed(refused, 0) }
        assertFalse(w.mayTry(30 * min - 1)); assertTrue(w.mayTry(30 * min))
        w.reset(); assertTrue(w.mayTry(0))
    }

    @Test fun `wrong details are not tried again by themselves`() {
        val w = RetryWait()
        w.failed(PrehrajScraper.WrongLogin(), 0)
        assertFalse(w.mayTry(Long.MAX_VALUE - 1))
        w.reset(); assertTrue(w.mayTry(0))
    }

    @Test fun `a film is found by its own file, not by a remake or a trailer`() {
        fun file(name: String, seconds: Int = 9000) = PrehrajMovie(title = name, pageUrl = name, thumbnailUrl = "", seconds = seconds, bytes = 0, hd = true)
        val w = PrehrajPick.Wanted(listOf("Duna"), year = "2021", minutes = 155)
        assertTrue(PrehrajPick.hasFilm(listOf(file("Duna 2021 CZ dabing")), w))
        assertTrue(PrehrajPick.hasFilm(listOf(file("Duna CZ")), w))
        assertFalse(PrehrajPick.hasFilm(listOf(file("Duna 1984 CZ")), w))
        assertFalse(PrehrajPick.hasFilm(listOf(file("Duna 2021 trailer", 120)), w))
        assertFalse(PrehrajPick.hasFilm(emptyList(), w))
    }

    @Test fun `an emptied token means the session is over, a new one renews it`() {
        val gone = listOf("_nss=1; path=/", "access_token=; expires=Sun; Max-Age=0; path=/")
        assertEquals("", PrehrajScraper.tokenAfter(gone))
        assertEquals(null, PrehrajScraper.tokenAfter(listOf("_nss=1; path=/")))
        val cookie = "_nss=1; access_token=old; refresh_token=r1"
        assertEquals(cookie, PrehrajScraper.renewed(cookie, gone))
        assertEquals("_nss=1; access_token=a=b; refresh_token=r2",
            PrehrajScraper.renewed(cookie, listOf("access_token=a=b; path=/", "refresh_token=r2; path=/", "u_uid=x; path=/")))
    }
}
