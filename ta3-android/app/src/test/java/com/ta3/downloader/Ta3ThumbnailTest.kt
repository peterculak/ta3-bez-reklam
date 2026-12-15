package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Ta3ThumbnailTest {
    @Test fun usesTheSixteenByNineVariantOfTheListPicture() {
        val html = """<a href="/relacia/1"><img src="https://www.ta3.com/cdn/2026/12/03/1419989/4x3-medium/tema-dna-3-12.jpg?v=39194" alt="x" loading="lazy"></a>"""
        assertEquals("https://www.ta3.com/cdn/2026/12/03/1419989/16x9-medium/tema-dna-3-12.jpg?v=39194", Scraper.thumbnailFrom(html))
    }

    @Test fun relativeAndOtherPicturesAreKeptAsAbsoluteAddresses() {
        assertEquals("https://www.ta3.com/ta3static/a.jpg", Scraper.thumbnailFrom("""<img class="c" src="/ta3static/a.jpg">"""))
        assertEquals("https://x.sk/a.png", Scraper.thumbnailFrom("""<img src='//x.sk/a.png'>"""))
    }

    @Test fun theSpanTimeCountsOnlyForItsOwnDay() {
        assertEquals("17:09", Scraper.parseSpanTime("11.12.2026 17:09", "2026-12-11"))
        assertEquals("", Scraper.parseSpanTime("11.12.2026 17:09", "2026-12-12"))
        assertEquals("20:31", Scraper.parseSpanTime("dnes 20:31", java.time.LocalDate.now().toString()))
        assertEquals("", Scraper.parseSpanTime("včera 20:34", java.time.LocalDate.now().toString()))
        assertEquals("", Scraper.parseSpanTime("11.12.2026", "2026-12-11"))
    }

    @Test fun noPictureMeansNull() {
        assertNull(Scraper.thumbnailFrom("<div>no image</div>"))
        assertNull(Scraper.thumbnailFrom("""<img src="data-uri-or-relative.jpg">"""))
    }
}
