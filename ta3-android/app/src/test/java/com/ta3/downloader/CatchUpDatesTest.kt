package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class CatchUpDatesTest {
    private fun d(today: String, last: String) = AutoDownloadWorker.catchUpDates(today, last).toList().sorted()

    @Test fun normalDailyRunLooksAtYesterdayAndToday() {
        assertEquals(listOf("2026-12-04", "2026-12-05"), d("2026-12-05", "2026-12-04"))
        assertEquals(listOf("2026-12-04", "2026-12-05"), d("2026-12-05", "2026-12-05")) // a second run the same day
    }

    @Test fun phoneOffForDaysCoversEveryMissedDay() {
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05"), d("2026-12-05", "2026-12-01"))
    }

    @Test fun neverGoesBackMoreThanTheCap() {
        val r = d("2026-12-05", "2026-01-01")
        assertEquals(AutoDownloadWorker.MAX_CATCH_UP_DAYS + 1, r.size)
        assertEquals("2026-11-28", r.first())
    }

    @Test fun firstStartOrGarbageOnlyLooksBackOneDay() {
        assertEquals(listOf("2026-12-04", "2026-12-05"), d("2026-12-05", ""))
        assertEquals(listOf("2026-12-04", "2026-12-05"), d("2026-12-05", "nonsense"))
        assertEquals(listOf("2026-12-04", "2026-12-05"), d("2026-12-05", "2027-01-01")) // clock went backwards
    }

    @Test fun crossesMonthAndYearBoundaries() {
        assertEquals(listOf("2026-12-30", "2026-12-31", "2027-01-01"), d("2027-01-01", "2026-12-30"))
    }
}
