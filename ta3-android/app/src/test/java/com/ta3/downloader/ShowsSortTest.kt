package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class ShowsSortTest {
    private fun ref(title: String) = ShowRef(Tab.KLASIK, title, title)
    private val shows = listOf(ref("Walker, texaský ranger"), ref("Čarodejnice"), ref("Zmija"), ref("Pobrežná hliadka"))

    @Test fun newestKeepsTheOrderItArrivedIn() {
        assertEquals(shows, shows.sortedFor(ShowsSort.NEWEST))
    }

    @Test fun alphabeticalBothWays() {
        assertEquals(
            listOf("Čarodejnice", "Pobrežná hliadka", "Walker, texaský ranger", "Zmija"),
            shows.sortedFor(ShowsSort.NAME_ASC).map { it.title }
        )
        assertEquals(
            listOf("Zmija", "Walker, texaský ranger", "Pobrežná hliadka", "Čarodejnice"),
            shows.sortedFor(ShowsSort.NAME_DESC).map { it.title }
        )
    }
}
