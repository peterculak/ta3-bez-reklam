package com.ta3.downloader

import com.ta3.downloader.ui.isNewDay
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewDayTest {
    private val today = LocalDate.of(2026, 12, 20)

    @Test fun todayAndYesterdayAreNew() {
        assertTrue(isNewDay("2026-12-20", today))
        assertTrue(isNewDay("2026-12-19", today))
    }

    @Test fun olderOrLaterIsNot() {
        assertFalse(isNewDay("2026-12-18", today))
        assertFalse(isNewDay("2026-12-21", today))
    }

    @Test fun blankOrUnreadableIsNot() {
        assertFalse(isNewDay("", today))
        assertFalse(isNewDay("včera", today))
        assertFalse(isNewDay("2026-13-40", today))
    }

    @Test fun overTheTurnOfTheYear() {
        assertTrue(isNewDay("2025-12-31", LocalDate.of(2026, 1, 1)))
    }
}
