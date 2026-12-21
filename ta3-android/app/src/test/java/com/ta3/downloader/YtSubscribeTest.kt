package com.ta3.downloader

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YtSubscribeTest {
    /** YouTube's answer to subscription/subscribe or /unsubscribe, trimmed: the button's new state among its actions. */
    private fun answer(subscribed: Boolean?) = JsonParser.parseString(
        """{"responseContext":{"visitorData":"x","serviceTrackingParams":[]},"actions":[""" +
            (if (subscribed == null) "" else """{"clickTrackingParams":"CA","updateSubscribeButtonAction":{"subscribed":$subscribed,"channelId":"UCabc"}},""") +
            """{"clickTrackingParams":"CB","openPopupAction":{"popup":{"notificationActionRenderer":{"responseText":{"runs":[{"text":"Subscription added"}]}}},"popupType":"TOAST"}}]}"""
    )

    @Test fun answerSaysWhetherTheChannelIsFollowed() {
        assertEquals(true, YouTubeLists.subscribedIn(answer(true)))
        assertEquals(false, YouTubeLists.subscribedIn(answer(false)))
        assertNull(YouTubeLists.subscribedIn(answer(null)))
    }

    private val a = YtChannelRef("UCa", "A")
    private val b = YtChannelRef("UCb", "B")
    private val c = YtChannelRef("UCc", "C")

    @Test fun followedComesFirst() {
        assertEquals(listOf(c, a, b), followedAfter(listOf(a, b), c, true))
        // once, even when it was there
        assertEquals(listOf(b, a), followedAfter(listOf(a, b), b, true))
    }

    @Test fun unfollowedLeaves() {
        assertEquals(listOf(a), followedAfter(listOf(a, b), b, false))
        assertEquals(listOf(a, b), followedAfter(listOf(a, b), c, false))
    }

    @Test fun refusedGoesBackAsItWas() {
        val before = listOf(a, b)
        assertEquals(before, followedAfter(followedAfter(before, c, true), c, false))
        assertEquals(emptyList<YtChannelRef>(), followedAfter(followedAfter(emptyList(), c, true), c, false))
    }
}
