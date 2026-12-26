package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which networks videos may use: Wi-Fi always, mobile data outside roaming only when the user allowed it. */
class VideoNetworkTest {
    @Test fun wifiIsAlwaysGoodEnough() {
        assertTrue(goodForVideo(notMetered = true, notRoaming = true, mobileAllowed = false))
        assertTrue(goodForVideo(notMetered = true, notRoaming = true, mobileAllowed = true))
        assertTrue(goodForVideo(notMetered = true, notRoaming = false, mobileAllowed = false))
    }

    @Test fun mobileDataNeedsTheSwitch() {
        assertFalse(goodForVideo(notMetered = false, notRoaming = true, mobileAllowed = false))
        assertTrue(goodForVideo(notMetered = false, notRoaming = true, mobileAllowed = true))
    }

    @Test fun roamingNeverIs() {
        assertFalse(goodForVideo(notMetered = false, notRoaming = false, mobileAllowed = true))
        assertFalse(goodForVideo(notMetered = false, notRoaming = false, mobileAllowed = false))
    }

    @Test fun noNetworkIsNoneOfThem() {
        assertEquals(false, goodForVideo(false, false, false))
    }
}
