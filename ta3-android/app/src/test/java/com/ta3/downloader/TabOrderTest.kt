package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class TabOrderTest {
    @Test fun markizaStvrJoj24JojArchivAndTa3ArchivFollowTa3ThenTheSavedOrderThenDownloadsAndSettings() {
        assertEquals(
            listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JEDNOTKA, Tab.DVOJKA, Tab.STVR24, Tab.SPORT, Tab.JOJ24, Tab.JOJ, Tab.TA3_ARCHIVE, Tab.YOUTUBE, Tab.TYZDEN, Tab.PREHRAJ, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("ta3", "stvr", "yt", "tyzden", "prehraj"))
        )
    }

    @Test fun followsTa3EvenWhenTheUserMovedItElsewhere() {
        assertEquals(
            listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JEDNOTKA, Tab.DVOJKA, Tab.STVR24, Tab.SPORT, Tab.JOJ24, Tab.JOJ, Tab.TA3_ARCHIVE, Tab.YOUTUBE, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("stvr", "ta3", "yt"))
        )
    }

    @Test fun withoutTa3TheyComeFirst() {
        assertEquals(listOf(Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JEDNOTKA, Tab.DVOJKA, Tab.STVR24, Tab.SPORT, Tab.JOJ24, Tab.JOJ, Tab.TA3_ARCHIVE, Tab.DOWNLOADS, Tab.SETTINGS), MainViewModel.orderTabs(listOf("stvr")))
    }

    @Test fun defaultOrderIsTa3MarkizaStvrJoj24JojArchivTa3ArchivThenTheRest() {
        assertEquals(
            listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA, Tab.DAJTO, Tab.KRIMI, Tab.KLASIK, Tab.JEDNOTKA, Tab.DVOJKA, Tab.STVR24, Tab.SPORT, Tab.JOJ24, Tab.JOJ, Tab.TA3_ARCHIVE, Tab.TYZDEN, Tab.YOUTUBE, Tab.PREHRAJ, Tab.DOWNLOADS, Tab.SETTINGS),
            MainViewModel.orderTabs(listOf("ta3", "stvr", "tyzden", "yt", "prehraj"))
        )
    }

    @Test fun aChannelWithASectionInTheSettingsIsThereOnce() {
        val tabs = MainViewModel.orderTabs(listOf("ta3", "markiza", "stvr", "tyzden", "yt", "prehraj"))
        assertEquals(tabs.distinct(), tabs)
        assertEquals(listOf(Tab.EPISODES, Tab.MARKIZA, Tab.DOMA), tabs.take(3))
    }
}
