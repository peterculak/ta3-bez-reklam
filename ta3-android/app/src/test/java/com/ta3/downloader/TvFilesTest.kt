package com.ta3.downloader

import com.ta3.downloader.player.LanHttp
import com.ta3.downloader.player.TvFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvFilesTest {
    @Test fun rangesATvAsksFor() {
        assertEquals(0L..99L, LanHttp.rangeOf(null, 100))
        assertEquals(0L..99L, LanHttp.rangeOf("bytes=0-", 100))
        assertEquals(10L..19L, LanHttp.rangeOf("bytes=10-19", 100))
        assertEquals(90L..99L, LanHttp.rangeOf("bytes=90-500", 100))
        assertEquals(95L..99L, LanHttp.rangeOf("bytes=-5", 100))
        assertNull(LanHttp.rangeOf("bytes=100-", 100))
        assertNull(LanHttp.rangeOf("bytes=-", 100))
    }

    @Test fun playlistNamesEveryTrack() {
        val t = { h: Int -> YouTubeScraper.TvTrack("https://x/?a=1&b=2", "avc1.640028", 1000, "0-700", "701-900", h * 16 / 9, h, 25) }
        val xml = TvFiles.playlistOf(YouTubeScraper.TvTracks(listOf(t(1080), t(720)), t(0), 61), listOf("a.mp4", "b.mp4", "c.mp4"))
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val names = doc.getElementsByTagName("BaseURL")
        assertEquals(listOf("a.mp4", "b.mp4", "c.mp4"), (0 until names.length).map { names.item(it).textContent })
        assertEquals("PT61S", doc.documentElement.getAttribute("mediaPresentationDuration"))
    }
}

class LanSharePicturesTest {
    @Test fun largerPicturesBySiteAddress() {
        assertEquals(listOf("https://i.ytimg.com/vi/ab/maxresdefault.jpg", "https://i.ytimg.com/vi/ab/hq720.jpg"), LanShare.sharper("https://i.ytimg.com/vi/ab/hqdefault.jpg"))
        assertEquals(listOf("https://img.joj.sk/r1280x720n/x"), LanShare.sharper("https://img.joj.sk/r400x225/x"))
        assertEquals(listOf("https://cmesk-ott-images-avod.ssl.cdn.cra.cz/r1280x720n/q80/y.jpg"), LanShare.sharper("https://cmesk-ott-images-avod.ssl.cdn.cra.cz/r959x532n/q80/y.jpg"))
        assertEquals(listOf("https://www.ta3.com/cdn/a/16x9-big/b.jpg?v=1"), LanShare.sharper("https://www.ta3.com/cdn/a/16x9-medium/b.jpg?v=1"))
        assertEquals(emptyList<String>(), LanShare.sharper("https://www.stvr.sk/media/a501/image/file/2/1609/k.jpg"))
    }
}
