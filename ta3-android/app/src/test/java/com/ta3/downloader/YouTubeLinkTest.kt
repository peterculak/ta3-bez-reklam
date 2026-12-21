package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinkTest {
    @Test fun readsTheVideoOfEveryKindOfLink() {
        for (link in listOf(
            "https://www.youtube.com/watch?v=LXb3EKWsInQ", "https://m.youtube.com/watch?feature=share&v=LXb3EKWsInQ&t=10",
            "https://youtu.be/LXb3EKWsInQ?si=abc", "https://www.youtube.com/shorts/LXb3EKWsInQ", "https://youtube.com/live/LXb3EKWsInQ"
        )) assertEquals(link, "LXb3EKWsInQ", youTubeVideoId(link))
    }

    @Test fun otherLinksAreNotVideos() {
        assertNull(youTubeVideoId("https://www.youtube.com/@DenniknSk"))
        assertNull(youTubeVideoId("https://www.youtube.com/feed/subscriptions"))
    }
}
