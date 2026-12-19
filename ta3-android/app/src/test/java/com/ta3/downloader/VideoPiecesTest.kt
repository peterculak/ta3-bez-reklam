package com.ta3.downloader

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class VideoPiecesTest {
    private val base = "https://x.sk/a==,17/master.m3u8"
    private val markiza = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="S",DEFAULT=YES,URI="aud=128000.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=1172000,CODECS="mp4a.40.2,avc1.4D401E",RESOLUTION=768x432,AUDIO="aac"
        vid=983000.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=190000,CODECS="mp4a.40.2,avc1.4D400B",RESOLUTION=160x90,AUDIO="aac"
        vid=57000.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=9000000,RESOLUTION=1920x1080,AUDIO="aac"
        vid=9.m3u8
    """.trimIndent()

    @Test fun picksTheLargestPictureUpToTheLimitWithItsSound() {
        val v = Hls.pick(Hls.variants(markiza, base), 480)!!
        assertEquals(432, v.height)
        assertEquals("https://x.sk/a==,17/vid=983000.m3u8", v.url)
        assertEquals("https://x.sk/a==,17/aud=128000.m3u8", v.audioUrl)
    }

    @Test fun aShowWithOnlyALargerPictureGivesThatOne() {
        val one = "#EXTM3U\n#EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=2691072\nhttps://n.sk/v.m3u8"
        assertEquals("https://n.sk/v.m3u8", Hls.pick(Hls.variants(one, base), 480)!!.url)
        assertEquals(90, Hls.pick(Hls.variants(markiza, base), 50)!!.height)
    }

    @Test fun readsThePiecesAndTheLength() {
        val t = Hls.track("#EXTM3U\n#EXTINF:6.000,\n/vod//seg-1.ts\n#EXTINF:3, no desc\nseg-2.ts\n#EXT-X-ENDLIST\n", base)!!
        assertEquals(listOf("https://x.sk/vod//seg-1.ts", "https://x.sk/a==,17/seg-2.ts"), t.pieces.map { it.url })
        assertEquals(9.0, t.seconds, 0.001)
    }

    @Test fun leavesLiveAndEncryptedStreamsAlone() {
        assertNull(Hls.track("#EXTM3U\n#EXTINF:6,\na.ts\n", base))
        assertNull(Hls.track("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST", base))
    }

    /** Serves byte ranges of [all]; a range starting at [failAt] gives an error. */
    private class Site(val all: ByteArray) : Interceptor {
        val asked = CopyOnWriteArrayList<Int>()
        @Volatile var failAt = -1
        override fun intercept(chain: Interceptor.Chain): Response {
            val (from, to) = chain.request().header("Range")!!.removePrefix("bytes=").split('-').map { it.toInt() }
            asked += from
            val ok = from != failAt
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (ok) 206 else 403).message("")
                .header("Content-Range", "bytes $from-$to/${all.size}")
                .body((if (ok) all.copyOfRange(from, to + 1) else ByteArray(0)).toResponseBody()).build()
        }
    }

    private fun temp() = File(Files.createTempDirectory("pieces").toFile(), "x.v")

    @Test fun carriesOnWhereItStopped() = runBlocking {
        val all = ByteArray(1050) { (it % 251).toByte() }
        val site = Site(all).apply { failAt = 500 }
        val http = OkHttpClient.Builder().addInterceptor(site).build()
        val file = temp()
        fun pieces(address: String) = Pieces.ofBytes(address, all.size.toLong(), 100)
        assertTrue(runCatching { Pieces.fetch(pieces("https://a.sk/1"), file, "k", http, parallel = 1) {} }.isFailure)
        assertEquals(500L, file.length())
        site.failAt = -1; site.asked.clear()
        val told = mutableListOf<Float>()
        // looked up again: another address of the same file
        Pieces.fetch(pieces("https://a.sk/2"), file, "k", http, parallel = 3) { told += it }
        assertEquals(500, site.asked.min())
        assertEquals(5f / 11, told.first(), 0.001f)
        assertEquals(1f, told.last(), 0f)
        assertArrayEquals(all, file.readBytes())
    }

    @Test fun startsOverWhenTheStreamIsAnotherOne() = runBlocking {
        val all = ByteArray(300) { it.toByte() }
        val site = Site(all)
        val http = OkHttpClient.Builder().addInterceptor(site).build()
        val file = temp().apply { writeText("old") }
        Pieces.noteOf(file).writeText("1 3 3 another")
        Pieces.fetch(Pieces.ofBytes("https://a.sk/1", 300, 100), file, "k", http) {}
        assertArrayEquals(all, file.readBytes())
    }

    @Test fun stopsWithoutWifiAndKeepsWhatItHas() = runBlocking {
        val all = ByteArray(1000) { it.toByte() }
        val site = Site(all)
        val http = OkHttpClient.Builder().addInterceptor(site).build()
        val file = temp()
        var left = 4
        val e = runCatching {
            Pieces.fetch(Pieces.ofBytes("https://a.sk/1", 1000, 100), file, "k", http, parallel = 1, check = { if (left-- == 0) throw NoWifiException() }) {}
        }.exceptionOrNull()
        assertTrue(e.toString(), e is NoWifiException)
        assertEquals(400L, file.length())
        assertEquals(4, site.asked.size)
    }

    @Test fun videoOnlyOnWifi() {
        fun auto(video: Boolean = false, wanted: Boolean = true, wifi: Boolean = true, roomy: Boolean = true) = Take.of(false, video, wanted, wifi, roomy)
        assertEquals(Take.VIDEO, auto())
        assertEquals(Take.SOUND, auto(wifi = false))
        assertEquals(Take.WAIT, auto(video = true, wifi = false))
        assertEquals(Take.SOUND, auto(roomy = false))
        assertEquals(Take.SOUND, auto(wanted = false, video = true))
        for (wanted in listOf(true, false)) for (roomy in listOf(true, false)) {
            assertEquals(Take.WAIT, Take.of(true, true, wanted, false, roomy))
            assertEquals(Take.VIDEO, Take.of(true, true, wanted, true, roomy))
            assertEquals(Take.SOUND, Take.of(true, false, wanted, true, roomy))
        }
    }

    @Test fun markizasTwoAddressesAreOneEpisode() {
        val a = "https://www.markiza.sk/relacie/tn-live-12/video-epizoda/382873-spravy-o-12-00-hod-18-12-2026"
        val b = "https://www.markiza.sk/relacie/tn-live-12/video-epizoda/382873-tn-live-12"
        assertEquals(DownloadManager.recordingKey(a), DownloadManager.recordingKey(b))
        assertNotEquals(DownloadManager.recordingKey(a), DownloadManager.recordingKey(a.replace("382873", "382709")))
        assertEquals("https://www.ta3.com/x/1", DownloadManager.recordingKey("https://www.ta3.com/x/1"))
    }

    @Test fun waitingVideosOutliveTheCatchUpDays() {
        fun p(video: Boolean, date: String) = PendingDownload(episodeUrl = "u", title = "t", date = date, showName = "s", source = "auto", video = video)
        val since = AutoDownloadWorker.videosSince("2026-12-19")
        assertTrue(DownloadManager.shouldRetryPending(p(true, "2026-12-14"), setOf("2026-12-19"), since))
        assertFalse(DownloadManager.shouldRetryPending(p(false, "2026-12-14"), setOf("2026-12-19"), since))
        assertFalse(DownloadManager.shouldRetryPending(p(true, "2026-12-01"), setOf("2026-12-19"), since))
    }

    @Test fun videosAreKeptForTheirOwnTime() {
        fun f(path: String) = DownloadedFile("u", "t", "2026-12-01", "s", path, 1, source = "auto")
        assertEquals(3, DownloadManager.daysToKeep(f("/d/x.mp4"), 7, 3))
        assertEquals(7, DownloadManager.daysToKeep(f("/d/x.m4a"), 7, 3))
    }
}
