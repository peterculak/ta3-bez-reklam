package com.ta3.downloader

import com.ta3.downloader.player.Repack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepackTest {
    private val base = "https://a.sk/v1080/index.m3u8"
    private fun live(first: Long, at: String, length: Double, count: Int) = Repack.partsOf(
        "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-MEDIA-SEQUENCE:$first\n" + (0 until count).joinToString("") {
            (if (it == 0) "#EXT-X-PROGRAM-DATE-TIME:$at\n" else "") + "#EXTINF:$length, \n${first + it}.m4s\n"
        }, base)!!

    @Test fun soundIsMatchedByTimeNotNumber() {
        val picture = live(100, "2026-12-31T13:31:52.000Z", 2.0, 4).parts
        val sound = live(7, "2026-12-31T13:31:52.160Z", 2.005, 4).parts
        assertEquals("https://a.sk/v1080/init.mp4", picture[0].head)
        assertEquals(listOf(listOf(7L), listOf(8L), listOf(9L), listOf(10L)), picture.map { p -> Repack.soundsFor(p, sound, false).map { it.number } })
    }

    @Test fun everyPieceOfSoundOnce() {
        val picture = live(0, "2026-12-31T13:00:00Z", 6.0, 10).parts
        val sound = live(0, "2026-12-31T13:00:00Z", 4.0, 16).parts
        assertEquals(sound.map { it.number }, picture.flatMap { p -> Repack.soundsFor(p, sound, p === picture.last()).map { it.number } })
    }

    @Test fun aPieceWaitsForItsSound() {
        val picture = live(100, "2026-12-31T13:31:52Z", 2.0, 3).parts
        val sound = live(7, "2026-12-31T13:31:52Z", 2.0, 2).parts
        val list = Repack.playlistOf(picture, sound, ended = false) { "$it.ts" }
        assertTrue("101.ts" in list && "102.ts" !in list && "#EXT-X-MEDIA-SEQUENCE:100" in list && "ENDLIST" !in list)
        assertTrue("102.ts" in Repack.playlistOf(picture, sound, ended = true) { "$it.ts" })
    }

    @Test fun encryptedIsLeftAlone() = assertNull(Repack.partsOf("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:2,\n1.ts\n", base))

    @Test fun joj24InFullSize() {
        assertEquals("https://nn.geo.joj.sk/vod/a-1080p.mp4", Joj24Scraper.largestOf("https://nn.geo.joj.sk/vod/a-720p.mp4"))
        assertNull(Joj24Scraper.largestOf("https://nn.geo.joj.sk/vod/a-1080p.mp4"))
        assertNull(Joj24Scraper.largestOf("https://prehraj.to/film-720p.mp4"))
    }

    @Test fun piecesOfAnMp4ByItsIndex() {
        val b = java.nio.ByteBuffer.allocate(32 + 2 * 12)
        b.putInt(b.capacity()).putInt(0x73696478).putInt(0).putInt(1).putInt(1000).putInt(0).putInt(0).putShort(0).putShort(2)
        b.putInt(500).putInt(5000).putInt(0).putInt(700).putInt(4000).putInt(0)
        val parts = Repack.partsOf(b.array(), 901, "picture", "0-700").parts
        assertEquals(listOf("901-1400", "1401-2100"), parts.map { it.range })
        assertEquals(listOf(0.0, 5.0), parts.map { it.start })
        assertEquals("0-700", parts[1].headRange)
    }
}
