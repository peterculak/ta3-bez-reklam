package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trimmed real answers of the live address sources, read on 2026-12-20 (resources/live). */
class LiveTvTest {
    private fun res(name: String) = javaClass.getResource("/live/$name")!!.readText()

    @Test fun everyChannelHasItsAddressSource() {
        val by = LIVE_CHANNELS.associate { it.key to it.stream }
        assertEquals(Ta3Live, by["ta3"])
        listOf("jednotka", "dvojka", "stvr24", "sport").forEach { assertEquals(it, StvrLive, by[it]) }
        listOf("markiza", "doma", "dajto", "krimi", "klasik").forEach { assertEquals(it, MarkizaLive, by[it]) }
        assertEquals(JojLive, by["joj"]); assertEquals(JojLive, by["joj24"])
        assertEquals("Markíza's embed is named by the channel's key", listOf("markiza", "doma", "dajto", "krimi", "klasik"),
            LIVE_CHANNELS.filter { it.stream === MarkizaLive }.map { it.guideId })
    }

    @Test fun playerIdsLeadBackToTheChannel() {
        LIVE_CHANNELS.forEach { assertEquals(it, LiveTv.channelOf(LiveTv.idOf(it))) }
        assertNull(LiveTv.channelOf("https://www.ta3.com/clanok/1"))
        assertNull(LiveTv.channelOf("live:nothing"))
        assertNull(LiveTv.channelOf(null))
    }

    @Test fun ta3TakesTheFirstSourceWithAScheme() {
        assertEquals("https://n15.stv.livebox.sk/ta3/1.smil/playlist.m3u8?auth=_any_|1800395764|a76dad0b2edd226d3b6d263ac87c3a447ab5e43c",
            Ta3Live.parse(res("ta3_live_source.js")))
        assertNull(Ta3Live.parse("var x = {};"))
    }

    @Test fun stvrTakesTheHlsSourceNotTheDash() {
        val url = StvrLive.parse(res("stvr_live5f.json"))!!
        assertTrue(url, url.startsWith("https://n15.stv.livebox.sk/stv-tv/_definst_/stv1-mob.smil/playlist.m3u8?auth=b64:"))
        // DASH listed first: the HLS one still wins
        val swapped = """{"clip":{"sources":[{"src":"https://x/manifest.mpd","type":"application/dash+xml"},{"src":"https://x/playlist.m3u8","type":"application/x-mpegurl"}]}}"""
        assertEquals("https://x/playlist.m3u8", StvrLive.parse(swapped))
        assertNull(StvrLive.parse("""{"clip":{"sources":[]}}"""))
        assertNull(StvrLive.parse("not json"))
    }

    @Test fun markizaTakesTheFirstM3u8BeforeTheAds() {
        assertEquals("https://cmesk-ott-live-avod-sec.ssl.cdn.cra.cz/w14RcDfkXLsK69vga_g_HA==,1797821765/channels/cme-sk-doma_avod/playlist/slo.m3u8",
            MarkizaLive.parse(res("markiza_embed.html")))
        // the page has also given it with escaped slashes
        assertEquals("https://h.cdn.cra.cz/Ab-_==,1797821765/channels/c/playlist/slo.m3u8",
            MarkizaLive.parse("""{"src":"https:\/\/h.cdn.cra.cz\/Ab-_==,1797821765\/channels\/c\/playlist\/slo.m3u8"}"""))
        assertNull(MarkizaLive.parse("<html></html>"))
    }

    @Test fun expiryIsReadFromEachAddress() {
        assertEquals("TA3: 30 days", 1800395764_000L, LiveTv.expiryOf(Ta3Live.parse(res("ta3_live_source.js"))!!))
        assertEquals("STVR: inside b64, 2 hours", 1797810964_000L, LiveTv.expiryOf(StvrLive.parse(res("stvr_live5f.json"))!!))
        assertEquals("Markíza: in the path, about 5 hours", 1797821765_000L, LiveTv.expiryOf(MarkizaLive.parse(res("markiza_embed.html"))!!))
        assertNull("Tivio says nothing",
            LiveTv.expiryOf("https://channels.streaming.tivio.studio/channels/7tl6We5FhLyCfZcmSG6F/dfae5f4a-a5c1-4c5a-9c9b-8a2bba94934e/index.hls7.m3u8"))
        assertNull(LiveTv.expiryOf("https://x/playlist.m3u8?auth=b64:!!!"))
    }

    @Test fun anAddressIsReusedUntilShortlyBeforeItExpires() {
        val stvr = StvrLive.parse(res("stvr_live5f.json"))!!
        assertEquals(1797810964_000L - LiveTv.MARGIN_MS, LiveTv.goodUntil(stvr, 1797803764_000L))
        val tivio = "https://channels.streaming.tivio.studio/channels/a/b/index.hls7.m3u8"
        assertEquals(1_000L + LiveTv.UNKNOWN_MS, LiveTv.goodUntil(tivio, 1_000L))
    }

    @Test fun triesComeLessOftenAndStopGrowingAt30s() {
        assertEquals(0L, LiveTv.retryDelay(0))
        val delays = (0..10).map { LiveTv.retryDelay(it) }
        assertEquals(delays, delays.sorted())
        assertEquals(30_000L, LiveTv.retryDelay(6))
        assertEquals(30_000L, LiveTv.retryDelay(100))
    }

    @Test fun restartWhenNoPictureComesOrItStalls() {
        assertFalse(LiveTv.needsRestart(sinceStart = 4_000, shown = false, waitingFor = 4_000))
        assertTrue("black after 5 s", LiveTv.needsRestart(sinceStart = 5_000, shown = false, waitingFor = 0))
        assertFalse("a second try waits longer", LiveTv.needsRestart(sinceStart = 6_000, shown = false, waitingFor = 0, attempt = 1))
        assertTrue(LiveTv.needsRestart(sinceStart = 10_000, shown = false, waitingFor = 0, attempt = 1))
        assertTrue("at most 20 s", LiveTv.needsRestart(sinceStart = 20_000, shown = false, waitingFor = 0, attempt = 9))
        assertFalse("playing long, no wait", LiveTv.needsRestart(sinceStart = 3_600_000, shown = true, waitingFor = 0))
        assertFalse(LiveTv.needsRestart(sinceStart = 60_000, shown = true, waitingFor = 9_000))
        assertTrue("stalled 10 s", LiveTv.needsRestart(sinceStart = 60_000, shown = true, waitingFor = 10_000))
    }
}
