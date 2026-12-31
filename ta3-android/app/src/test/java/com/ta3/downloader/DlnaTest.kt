package com.ta3.downloader

import com.ta3.downloader.player.Dlna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DlnaTest {
    @Test fun onlyRenderersAnswerCounts() {
        val st = "urn:schemas-upnp-org:device:MediaRenderer:1"
        assertEquals("http://192.168.1.20:9197/dmr", Dlna.locationOf("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.20:9197/dmr\r\nST: $st\r\n\r\n"))
        assertNull(Dlna.locationOf("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.21:80/description.xml\r\nST: upnp:rootdevice\r\n\r\n"))
    }

    @Test fun samsungsDescription() {
        val xml = """<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>Samsung &amp; co</friendlyName><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/upnp/control/RenderingControl1</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/upnp/control/AVTransport1</controlURL></service></serviceList></device></root>"""
        val r = Dlna.rendererOf(xml, "http://192.168.1.20:9197/dmr")!!
        assertEquals("Samsung & co", r.name)
        assertEquals("192.168.1.20", r.host)
        assertEquals("http://192.168.1.20:9197/upnp/control/AVTransport1", r.transport)
        assertEquals("http://192.168.1.20:9197/upnp/control/RenderingControl1", r.rendering)
        assertNull(Dlna.rendererOf("<root><device><deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType></device></root>", "http://192.168.1.21/d.xml"))
    }

    @Test fun times() {
        assertEquals(84_066L, Dlna.msOf("0:01:24.066"))
        assertEquals(127_000L, Dlna.msOf("0:02:07"))
        assertNull(Dlna.msOf("NOT_IMPLEMENTED"))
        assertNull(Dlna.msOf(null))
        assertEquals("1:01:20", Dlna.timeOf(3_680_500))
    }

    @Test fun largestPictureFirst() {
        val list = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1667072,RESOLUTION=854x480\nb1.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2691072,RESOLUTION=1280x720\nb2.m3u8\n"
        assertEquals(listOf("https://a.sk/x/b2.m3u8", "https://a.sk/x/p.m3u8"), Dlna.bestFirst("https://a.sk/x/p.m3u8", list, "https://a.sk/x/p.m3u8"))
        // its sound is apart, or it is no list of sizes: the playlist itself
        val apart = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"s.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1280x720,AUDIO=\"a\"\nb.m3u8\n"
        assertEquals(listOf("https://a.sk/p.m3u8"), Dlna.bestFirst("https://a.sk/p.m3u8", apart, "https://a.sk/p.m3u8"))
        assertEquals(listOf("https://a.sk/p.m3u8"), Dlna.bestFirst("https://a.sk/p.m3u8", "#EXTM3U\n#EXTINF:4,\n1.ts\n", "https://a.sk/p.m3u8"))
    }
}
