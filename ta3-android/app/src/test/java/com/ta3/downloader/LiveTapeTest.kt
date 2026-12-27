package com.ta3.downloader

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class LiveTapeTest {
    /** Answers from [site], which may change as it is asked. */
    private fun http(site: (String) -> ByteArray?) = OkHttpClient.Builder().addInterceptor { c ->
        val b = site(c.request().url.toString())
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(if (b == null) 404 else 200).message("x").body((b ?: ByteArray(0)).toResponseBody()).build()
    }.build()
    private fun dir() = Files.createTempDirectory("tape").toFile()

    @Test fun piecesFollowOnWithoutRepeats() = runBlocking {
        var asked = 0; var got = 0
        val d = dir()
        LiveTape(d.resolve("v"), d.resolve("a"), 720).run("https://x.sk/live.m3u8", http { url ->
            when {
                url.endsWith("live.m3u8") -> { if (asked < 3) asked++; "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:$asked\n#EXTINF:2,\ns$asked.ts\n#EXTINF:2,\ns${asked + 1}.ts\n".toByteArray() }
                else -> url.substringAfterLast('/').substringBefore('.').toByteArray()
            }
        }, { got < 3 }) { got++ }
        assertEquals("s2s3s4", d.resolve("v").readText())
        assertFalse(d.resolve("a").exists())
    }

    @Test fun aTapeTakenUpAgainRepeatsNothing() = runBlocking {
        val d = dir(); var last = 2; var got = 0
        val site = http { url -> if (url.endsWith("m3u8")) (1..last).joinToString("\n", "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\n") { "#EXTINF:2,\ns$it.ts" }.toByteArray() else url.substringAfterLast('/').substringBefore('.').toByteArray() }
        LiveTape(d.resolve("v"), d.resolve("a"), 720).run("https://x.sk/l.m3u8", site, { got < 2 }) { got++ }
        last = 3
        LiveTape(d.resolve("v"), d.resolve("a"), 720).run("https://x.sk/l.m3u8", site, { got < 3 }) { got++ }
        assertEquals("s1s2s3", d.resolve("v").readText())
    }

    @Test fun lockedPiecesAreOpenedByTheirNumber() = runBlocking {
        val key = ByteArray(16) { it.toByte() }
        val locked = Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16).also { it[14] = 1; it[15] = 4 })); doFinal("picture".toByteArray())
        }
        val d = dir(); var got = 0
        LiveTape(d.resolve("v"), d.resolve("a"), 720).run("https://x.sk/live.m3u8", http { url ->
            when { url.endsWith("m3u8") -> "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:260\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:4,\np.ts\n".toByteArray(); url.endsWith("/k") -> key; else -> locked }
        }, { got < 1 }) { got++ }
        assertEquals("picture", d.resolve("v").readText())
    }

    @Test fun soundApartAndTheHeadOnce() = runBlocking {
        val d = dir(); var asked = 0
        LiveTape(d.resolve("v"), d.resolve("a"), 720).run("https://x.sk/m.m3u8", http { url ->
            val n = url.substringAfterLast('/')
            when (n) {
                "m.m3u8" -> "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",URI=\"a.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=9,RESOLUTION=1920x1080,AUDIO=\"a\"\nbig.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5,RESOLUTION=1280x720,AUDIO=\"a\"\nv.m3u8\n".toByteArray()
                "v.m3u8", "a.m3u8" -> { asked++; "#EXTM3U\n#EXT-X-MAP:URI=\"${n[0]}-head\"\n#EXTINF:2,\n${n[0]}1\n#EXTINF:2,\n${n[0]}2\n".toByteArray() }
                else -> "[$n]".toByteArray()
            }
        }, { asked < 2 }) { }
        assertEquals("[v-head][v1][v2]", d.resolve("v").readText())
        assertEquals("[a-head][a1][a2]", d.resolve("a").readText())
    }

    @Test fun readsAnIvOfItsOwn() {
        val p = LiveList.parse("#EXT-X-KEY:METHOD=AES-128,URI=\"https://k.sk/1\",IV=0x0102\n#EXTINF:4,\na.ts\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\nb.ts", "https://x.sk/l.m3u8").pieces
        assertArrayEquals(ByteArray(16).also { it[14] = 1; it[15] = 2 }, p[0].iv)
        assertEquals("https://k.sk/1", p[0].key)
        assertNull(p[1].key)
    }

    @Test fun aProgrammeIsRecordedPastItsEnd() {
        assertEquals(2_000L + Recordings.LATE_MS, Recordings.endOf(Programme("x", 0, 2_000), 1_000))
        assertNull(Recordings.endOf(Programme("x", 0, 2_000), 3_000))
        assertNull(Recordings.endOf(null, 0))
        assertTrue(Recordings.roomy(3_000_000_000, 1_000_000_000))
        assertFalse(Recordings.roomy(1_200_000_000, 1_000_000_000))
    }

    @Test fun aRecordingIsOfItsChannel() {
        assertEquals("ta3" to "Žurnál: večer", Recordings.showOf("ta3:Žurnál: večer")?.let { it.first.key to it.second })
        assertNull(Recordings.showOf("v-politike"))
        assertNull(Recordings.showOf("prehraj"))
    }
}
