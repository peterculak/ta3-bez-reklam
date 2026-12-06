package com.ta3.downloader

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelLogosTest {
    @Test fun everyBuiltInSourceHasALogo() {
        assertNotNull(ChannelLogos.fixedLogo(TA3_SHOWS.first().name))
        assertNotNull(ChannelLogos.fixedLogo(STVR_SHOWS.first().name))
        assertNotNull(ChannelLogos.fixedLogo(TYZDEN_SHOWS.first().name))
        assertNotNull(ChannelLogos.fixedLogo("joj24-analyzy-24"))
        assertNotNull(ChannelLogos.fixedLogo("prehraj"))
    }

    @Test fun channelsWithTheirLogoInThePictureGetNoBadge() {
        assertNull(ChannelLogos.fixedLogo("na-telo-plus"))
        assertNull(ChannelLogos.fixedLogo("tn-live-politika"))
    }

    @Test fun unknownShowsHaveNone() {
        assertNull(ChannelLogos.fixedLogo("something-else"))
    }
}
