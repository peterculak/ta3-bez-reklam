package com.ta3.downloader

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharePageTest {
    private fun page(url: String, direct: String? = null) =
        runBlocking { PlayResolver.pageOf(Episode("t", "", url = url, showName = "s", directUrl = direct)) }

    @Test fun thePageIsSharedNotTheStream() {
        for (url in listOf("https://www.youtube.com/watch?v=LXb3EKWsInQ", "https://joj24.noviny.sk/a/1-x", "https://www.stvr.sk/televizia/archiv/1/2", "https://prehraj.to/film/abc123"))
            assertEquals(url, page(url, "https://cdn.example/stream.mp4?expires=1"))
    }

    @Test fun aRecordingHasNoPage() = assertNull(page("rec:doma:1"))
}
