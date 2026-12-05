package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.jsoup.Jsoup

class TyzdenThumbnailTest {
    private fun teaser(inner: String) = Jsoup.parse("<div class=\"teaser--list\">$inner</div>").selectFirst("div.teaser--list")!!

    @Test fun usesTheLazyLoadedPictureAndMakesItAbsolute() {
        val t = teaser("""<img data-original="/data/tmp/2b005a5-600x400xcropped/cb/60/x.jpg" alt="t" class="teaser__image lazy-load">
            <noscript><img src="/data/tmp/2b005a5-600x400xcropped/cb/60/x.jpg" class="teaser__image teaser__image--no-script"></noscript>""")
        assertEquals("https://www.tyzden.sk/data/tmp/2b005a5-600x400xcropped/cb/60/x.jpg", TyzdenScraper.thumbnailFrom(t))
    }

    @Test fun fallsBackToSrcAndKeepsAbsoluteAddresses() {
        assertEquals("https://cdn.example/a.jpg", TyzdenScraper.thumbnailFrom(teaser("""<img src="https://cdn.example/a.jpg" class="teaser__image">""")))
    }

    @Test fun noPictureOrPlaceholderMeansNull() {
        assertNull(TyzdenScraper.thumbnailFrom(teaser("<h1>no image</h1>")))
        assertNull(TyzdenScraper.thumbnailFrom(teaser("""<img src="data:image/gif;base64,AAAA" class="teaser__image">""")))
    }
}
