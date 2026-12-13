package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class TabOrderTest {
    @Test fun markizaJoj24AndJojArchivFollowTa3ThenTheSavedOrderThenDownloadsAndSettings() {
        assertEquals(
            listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JOJ24, Tab.JOJ, Tab.STVR, Tab.YOUTUBE, Tab.TYZDEN, Tab.PREHRAJ, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("ta3", "stvr", "yt", "tyzden", "prehraj"))
        )
    }

    @Test fun followsTa3EvenWhenTheUserMovedItElsewhere() {
        assertEquals(
            listOf(Tab.STVR, Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JOJ24, Tab.JOJ, Tab.YOUTUBE, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("stvr", "ta3", "yt"))
        )
    }

    @Test fun withoutTa3TheyComeFirst() {
        assertEquals(listOf(Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JOJ24, Tab.JOJ, Tab.STVR, Tab.DOWNLOADS, Tab.SETTINGS), MainViewModel.orderTabs(listOf("stvr")))
    }

    @Test fun defaultOrderIsTa3MarkizaJoj24JojArchivStvrThenTheRest() {
        assertEquals(
            listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JOJ24, Tab.JOJ, Tab.STVR, Tab.TYZDEN, Tab.YOUTUBE, Tab.PREHRAJ, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("ta3", "stvr", "tyzden", "yt", "prehraj"))
        )
    }
}
