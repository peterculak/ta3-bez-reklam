package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollDownloadTest {
    @Test fun countsUpAndSaysOnceAtTheLimit() {
        val t = WatchTally(30_000)
        repeat(29) { assertFalse(t.add("a", 1000)) }
        assertTrue(t.add("a", 1000))
        assertFalse(t.add("a", 1000))
    }

    @Test fun episodesAreCountedApart() {
        val t = WatchTally(30_000)
        assertFalse(t.add("a", 20_000))
        assertFalse(t.add("b", 20_000))
        assertTrue(t.add("a", 10_000))
        assertEquals(20_000, t.of("b"))
    }

    @Test fun timeWatchedInPiecesAddsUp() {
        val t = WatchTally(30_000)
        assertFalse(t.add("a", 11_000))   // in the card, then scrolled away
        assertFalse(t.add("a", 10_000))   // back again
        assertTrue(t.add("a", 9_000))     // and in the large card
    }

    @Test fun forgottenIsCountedFromNothing() {
        val t = WatchTally(30_000)
        assertTrue(t.add("a", 30_000))
        t.forget("a")
        assertFalse(t.add("a", 29_000))
        assertTrue(t.add("a", 1_000))
    }

    private fun skip(
        wanted: Boolean = true, unmetered: Boolean = true, roomy: Boolean = true, have: Boolean = false, running: Boolean = false,
        forgotten: Boolean = false, live: Boolean = false, weekly: Boolean = false, today: Int = 0
    ) = scrollSkip(wanted, unmetered, roomy, have, running, forgotten, live, weekly, today)

    @Test fun downloadsWhenNothingSaysNo() = assertEquals(ScrollSkip.NONE, skip())
    @Test fun doesNothingWhenSwitchedOff() = assertEquals(ScrollSkip.OFF, skip(wanted = false))
    @Test fun doesNothingOnMobileDataOrMeteredNetwork() = assertEquals(ScrollSkip.NOT_WIFI, skip(unmetered = false))
    @Test fun doesNothingUnderTheFreeSpace() = assertEquals(ScrollSkip.LOW_SPACE, skip(roomy = false))
    @Test fun skipsWhatIsThere() = assertEquals(ScrollSkip.HAVE, skip(have = true))
    @Test fun skipsWhatIsRunning() = assertEquals(ScrollSkip.RUNNING, skip(running = true))
    @Test fun skipsWhatWasDeleted() = assertEquals(ScrollSkip.FORGOTTEN, skip(forgotten = true))
    @Test fun skipsLiveAndWeekly() {
        assertEquals(ScrollSkip.LIVE, skip(live = true))
        assertEquals(ScrollSkip.WEEKLY, skip(weekly = true))
    }
    @Test fun stopsAtTheDaysLimit() {
        assertEquals(ScrollSkip.NONE, skip(today = SCROLL_PER_DAY - 1))
        assertEquals(ScrollSkip.DAY_LIMIT, skip(today = SCROLL_PER_DAY))
    }

    @Test fun watchingDownloadsAreDeletedLikeAutomaticOnesAndKeptWhenByHand() {
        fun file(source: String?) = DownloadedFile("u", "t", "2026-12-01", "s", "/d/x.mp4", 1, source = source)
        assertFalse(DownloadManager.isProtectedFromAutoDelete(file(SCROLL_SOURCE), keepYoutube = false))
        assertTrue(DownloadManager.isProtectedFromAutoDelete(file("manual"), keepYoutube = false))
        assertTrue(isAutomatic("auto") && isAutomatic(SCROLL_SOURCE) && !isAutomatic("manual") && !isAutomatic(null))
    }

    @Test fun anInterruptedWatchingDownloadOfAnOldEpisodeIsRetried() {
        fun pending(source: String, date: String, attempts: Int = 0) =
            PendingDownload(episodeUrl = "u", title = "t", date = date, showName = "s", attemptCount = attempts, source = source)
        val today = setOf("2026-12-19")
        assertFalse(DownloadManager.shouldRetryPending(pending("auto", "2019-01-01"), today))
        assertTrue(DownloadManager.shouldRetryPending(pending(SCROLL_SOURCE, "2019-01-01"), today))
        assertFalse(DownloadManager.shouldRetryPending(pending(SCROLL_SOURCE, "2019-01-01", attempts = DownloadManager.MAX_MANUAL_ATTEMPTS), today))
    }

    @Test fun onlyWhatWatchingSavedIsCached() {
        fun file(source: String?) = DownloadedFile("u", "t", "2026-12-01", "s", "/d/x.mp4", 1, source = source)
        assertTrue(file(SCROLL_SOURCE).isCached())
        assertFalse(file("manual").isCached())
        assertFalse(file("auto").isCached())
        assertFalse(file(null).isCached())
        assertFalse((null as DownloadedFile?).isCached())
    }
}
