package com.ta3.downloader

import com.ta3.downloader.Subtitles.Cue
import com.ta3.downloader.Subtitles.Offer
import com.ta3.downloader.player.CaptionSwitch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SubtitlesTest {
    @Test fun onlyYouTubeAndStvrHaveThem() {
        assertEquals("yt-odfYHLgabaA", Subtitles.keyOf("https://www.youtube.com/watch?v=odfYHLgabaA"))
        assertEquals("stvr-636580", Subtitles.keyOf("https://www.stvr.sk/televizia/archiv/14049/636580"))
        assertNull(Subtitles.keyOf("https://www.ta3.com/relacia/12/tema-dna"))
        assertNull(Subtitles.keyOf("https://media.cms.markiza.sk/embed/abcdefghijk"))
        assertNull(Subtitles.keyOf("/storage/emulated/0/Download/TA3/a.mp4"))
    }

    @Test fun picksWhatASlovakReads() {
        fun o(lang: String, auto: Boolean = false) = Offer(lang, auto, "")
        assertEquals(o("sk"), Subtitles.pick(listOf(o("en"), o("en", true), o("cs"), o("sk"))))
        assertEquals(o("sk", true), Subtitles.pick(listOf(o("cs"), o("sk", true))))
        assertEquals(o("en"), Subtitles.pick(listOf(o("cs"), o("en", true), o("en"))))
        assertEquals(o("sk", true), Subtitles.pick(listOf(o("en"), o("sk", true))))
        assertEquals(o("en-GB"), Subtitles.pick(listOf(o("ar"), o("en-GB"), o("en", true))))
        assertEquals(o("en", true), Subtitles.pick(listOf(o("ar"), o("en", true))))
        assertNull(Subtitles.pick(listOf(o("cs"), o("cs", true), o("de", true))))   // neither: none
        assertNull(Subtitles.pick(emptyList()))
    }

    /** Rolling lines become still pairs; music in the middle of a sentence goes, on its own it stays. */
    @Test fun speechIsPutInPairsOfLines() {
        val json = """{"events":[{"tStartMs":0,"dDurationMs":99999,"id":1},
            {"tStartMs":6440,"dDurationMs":3560,"segs":[{"utf8":"Pekný"},{"utf8":" deň, dnes s","tOffsetMs":240}]},
            {"tStartMs":8430,"dDurationMs":1570,"aAppend":1,"segs":[{"utf8":"\n"}]},
            {"tStartMs":8440,"dDurationMs":5880,"segs":[{"utf8":"Eduardom."},{"utf8":" [hudba]"},{"utf8":" pri"}]},
            {"tStartMs":10000,"dDurationMs":5000,"segs":[{"utf8":">> sledovaní."}]},
            {"tStartMs":40000,"dDurationMs":2000,"segs":[{"utf8":"[hudba]"}]}]}"""
        assertEquals(
            listOf(Cue(6440, 10000, "Pekný deň, dnes s\nEduardom. pri"), Cue(10000, 15000, "– sledovaní."), Cue(40000, 42000, "[hudba]")),
            Subtitles.parseYouTube(json, auto = true)
        )
    }

    @Test fun stvrsAreReadAndKept() {
        val cues = Subtitles.parseVtt("WEBVTT\r\n\r\n00:00:15.200 --> 00:00:17.600 line:-1 align:center\r\n-Vitajte.\r\n\r\n7\r\n01:00:17.600 --> 01:00:21.440\r\nŠtartujeme <i>posledný</i> Duel\r\nv &amp; roku.\r\n")
        assertEquals(listOf(Cue(15200, 17600, "-Vitajte."), Cue(3617600, 3621440, "Štartujeme posledný Duel\nv & roku.")), cues)
        for (auto in listOf(true, false)) assertEquals(Subtitles.Track(auto, cues), Subtitles.parseKept(Subtitles.write(Subtitles.Track(auto, cues))))
        assertNull(Subtitles.parseKept("15200 17600 bez hlavičky"))
        assertEquals("a", Subtitles.stvrAddress("""{"clip":{"subtitles":{"tracks":[{"lang":"sk","src":"a"}]}}}"""))
        assertEquals("b", Subtitles.stvrAddress("""{"clip":{"subtitles":{"tracks":[{"lang":"hu","src":"a"},{"lang":"en","src":"b"}]}}}"""))
        assertNull(Subtitles.stvrAddress("""{"clip":{"subtitles":{"tracks":[{"lang":"hu","src":"a"}]}}}"""))
        assertTrue(Subtitles.isChosen(Subtitles.write(Subtitles.Track(true, cues))))
        assertFalse(Subtitles.isChosen("speech\n15200 17600 Vítejte"))   // kept before the languages were limited
        assertEquals(true, Subtitles.parseKept("speech\n15200 17600 Vitajte")?.auto)
        assertNull(Subtitles.stvrAddress("""{"clip":{"title":"Správy"}}"""))
    }

    @Test fun findsTheOneThatIsOn() {
        val cues = listOf(Cue(100, 200, "a"), Cue(200, 300, "b"), Cue(500, 600, "c"))
        assertEquals(listOf(null, "a", "b", null, "c", null), listOf(99L, 100, 200, 300, 599, 600).map { Subtitles.at(cues, it)?.text })
    }

    @Test fun showWhenTurnedOnOrSilent() {
        var kept: Boolean? = null
        val s = CaptionSwitch(false) { kept = it }
        assertFalse(s.on)
        s.hear(true); assertTrue(s.on)                      // muted: by themselves
        s.toggle(); assertFalse(s.on); s.hear(true); assertFalse(s.on)
        s.hear(false); s.hear(true); assertTrue(s.on)       // muted again
        s.hear(false); assertFalse(s.on); assertNull(kept)  // sound back: gone, nothing remembered
        s.toggle(); assertTrue(s.on); assertEquals(true, kept)
        s.hear(true); s.toggle(); assertFalse(s.on); assertEquals(false, kept)
    }

    @Test fun cardsShareWhatWasTurnedOnNotTheirSilence() {
        val choice = androidx.compose.runtime.mutableStateOf(false)
        val player = CaptionSwitch(choice) {}; val cards = CaptionSwitch(choice) {}
        cards.hear(true); assertTrue(cards.on); assertFalse(player.on)   // a silent card says nothing about the player
        player.toggle(); assertTrue(player.on); cards.hear(false); assertTrue(cards.on)
        cards.toggle(); assertFalse(player.on)
    }

    /** LIVE_TESTS=1: a video and an episode of today. */
    @Test fun liveSources() {
        assumeTrue(System.getenv("LIVE_TESTS") == "1")
        val offer = runBlocking { Subtitles.pick(YouTubeScraper.subtitlesOf("https://www.youtube.com/watch?v=odfYHLgabaA")) }!!
        val cues = Subtitles.parseYouTube(java.net.URL(offer.address).readText(), offer.auto)
        println("LIVE ${cues.size}"); cues.take(12).forEach { println("LIVE $it") }
        assertTrue(cues.size > 100)
        assertTrue(cues.zipWithNext().all { (a, b) -> a.end <= b.start })
        println("LIVE shown ms avg ${cues.map { it.end - it.start }.average()} longest line ${cues.maxOf { c -> c.text.lines().maxOf { it.length } }} under 1s ${cues.count { it.end - it.start < 1000 }}")
    }
}
