package com.ta3.downloader

import com.ta3.downloader.widget.DownloadNews
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNewsTest {
    @Test fun `new episodes go before those already announced, each once`() {
        assertEquals(listOf("c", "a", "b"), DownloadNews.join(listOf("c", "a"), listOf("a", "b")))
    }

    @Test fun `no more than twenty`() {
        assertEquals((1..20).map { "$it" }, DownloadNews.join(listOf("1"), (2..40).map { "$it" }))
    }

    @Test fun `counts in Slovak`() {
        assertEquals(
            listOf("Nová epizóda", "2 nové epizódy", "4 nové epizódy", "5 nových epizód", "20 nových epizód"),
            listOf(1, 2, 4, 5, 20).map(DownloadNews::countText)
        )
    }
}
