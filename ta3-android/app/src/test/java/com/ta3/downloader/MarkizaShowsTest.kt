package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkizaShowsTest {

    @Test fun subscriptionsRoundTripThroughTheirStoredText() {
        val shows = listOf(
            Show("markiza:Televízne noviny", "Televízne noviny", "https://www.markiza.sk/relacie"),
            Show("krimi:Kriminálka Anděl", "Kriminálka Anděl", "https://www.markiza.sk/relacie")
        )
        assertEquals(shows, MarkizaShows.parseShows(MarkizaShows.serializeShows(shows)))
        assertEquals(emptyList<Show>(), MarkizaShows.parseShows(""))
        // a name stored without a title still parses, under the title it carries; lines without a channel are dropped
        assertEquals(
            listOf(Show("dajto:Góóól!", "Góóól!", "https://www.markiza.sk/relacie")),
            MarkizaShows.parseShows("dajto:Góóól!\nbez-dvojbodky")
        )
    }

    @Test fun aSubscribedShowJoinsItsChannelsAutoShowsOnly() {
        val show = Show("dajto:Test relácia", "Test relácia", "https://www.markiza.sk/relacie")
        try {
            MarkizaShows.setSubscribed(show, true)
            assertTrue(MarkizaShows.isSubscribed(show.name))
            assertTrue((channelOf("dajto:Test relácia") as MarkizaChannel).autoShows.map { it.name }.contains(show.name))
            assertTrue((channelOf("markiza:X") as MarkizaChannel).autoShows.none { it.name == show.name })
            MarkizaShows.setSubscribed(show, false)
            assertTrue(!MarkizaShows.isSubscribed(show.name))
        } finally {
            MarkizaShows.setSubscribed(show, false)
        }
    }
}
