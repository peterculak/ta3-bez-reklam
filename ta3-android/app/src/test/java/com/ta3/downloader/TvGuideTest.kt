package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Trimmed real answers of the five sources, read on 2026-12-20 (resources/tvguide). */
class TvGuideTest {
    private fun res(name: String) = javaClass.getResource("/tvguide/$name")!!.readText()
    private val zone = ZoneId.of("Europe/Bratislava")
    private fun at(s: String) = LocalDateTime.parse("2026-12-$s").atZone(zone).toInstant().toEpochMilli()
    private fun key(k: String) = LIVE_CHANNELS.first { it.key == k }

    @Test fun theChannelsComeInTheNazivoOrder() {
        assertEquals(listOf("ta3", "jednotka", "dvojka", "stvr24", "sport", "markiza", "doma", "dajto", "krimi", "klasik", "joj", "joj24"),
            LIVE_CHANNELS.map { it.key })
        assertEquals("STVR asks by the channel's own number", listOf("1", "2", "3", "15"), LIVE_CHANNELS.filter { it.guide === StvrGuide }.map { it.guideId })
    }

    // ─── STVR ───

    @Test fun stvrLiveGivesTheProgrammeOnNowAndItsBlackout() {
        val p = StvrGuide.parseLive(res("stvr_live_jednotka.json"))!!
        assertEquals("the ' - od 22:01' of the title is cut off", "Srdcia III", p.title)
        assertEquals(at("20T22:00:00"), p.start)
        assertEquals(at("20T22:56:07"), p.end)
        assertTrue("internet N", p.internetOff)
        assertEquals("https://www.stvr.sk/media/a501/image/file/2/1570/srdcia2-1920x1080.jpg", p.picture)
    }

    @Test fun aProgrammeWithInternetRightsIsNotBlackedOut() {
        val p = StvrGuide.parseLive(res("stvr_live_sport.json"))!!
        assertEquals("HC Záhoráci - ŠKP Bratislava (16. kolo)", p.title)
        assertFalse(p.internetOff)
    }

    @Test fun stvrDayListStartsWithTheEveningBefore() {
        val day = StvrGuide.parseDay(res("stvr_day.html"), LocalDate.of(2026, 12, 20))
        assertEquals(setOf("jednotka", "sport"), day.keys)
        val j = day.getValue("jednotka")
        assertEquals(listOf("V Bruggách", "Správy \"N\"", "Počasie", "Srdcia III", "Opri sa o mňa", "Agatha Christi: Poirot").size, j.size)
        assertEquals("V Bruggách", j[0].title)
        assertEquals("the 23:56 is the day before", at("19T23:56:00"), j[0].start)
        assertEquals(at("20T01:39:00"), j[0].end)
        assertEquals(at("20T22:00:00"), j.first { it.title == "Srdcia III" }.start)
        assertEquals("a programme ends where the next starts", at("20T23:00:00"), j.first { it.title == "Srdcia III" }.end)
        assertEquals("the day's last programme has no end of its own", j.last().start, j.last().end)
        assertTrue(j.first { it.title == "Srdcia III" }.picture!!.endsWith("srdcia2-1920x1080.jpg"))
    }

    @Test fun theProgrammeOnNowFromTheStreamReplacesTheListsAndIsTheOneMarked() {
        val list = StvrGuide.parseDay(res("stvr_day.html"), LocalDate.of(2026, 12, 20)).getValue("jednotka")
        val live = StvrGuide.parseLive(res("stvr_live_jednotka.json"))!!
        val book = StvrGuide.overlay(list, live)
        val (cur, next) = TvGuide.pick(book, at("20T22:30:00"))
        assertEquals("Srdcia III", cur!!.title)
        assertTrue(cur.internetOff)
        assertEquals("its own end, not the list's 23:00", at("20T22:56:07"), cur.end)
        assertEquals("Opri sa o mňa", next!!.title)
        assertFalse("the list does not say, so a next one is never marked", next.internetOff)
        // the minutes between the end and the next start are no programme
        val (gap, after) = TvGuide.pick(book, at("20T22:58:00"))
        assertNull(gap)
        assertEquals("Opri sa o mňa", after!!.title)
    }

    @Test fun aStreamProgrammeThatStartsElsewhereCutsTheListShort() {
        val a = Programme("A", 0, 100); val b = Programme("B", 100, 200); val c = Programme("C", 200, 300)
        val live = Programme("L", 150, 250)
        val book = StvrGuide.overlay(listOf(a, b, c), live)
        assertEquals("C starts inside L, so it goes", listOf("A", "B", "L"), book.map { it.title })
        assertEquals("B is cut where L starts", 150L, book[1].end)
    }

    // ─── TA3 ───

    @Test fun ta3GivesStartAndEndOfEachProgramme() {
        val list = Ta3Guide.parse(res("ta3_program.html"))
        assertEquals(6, list.size)
        assertEquals(list.sortedBy { it.start }, list)
        assertTrue(list.all { it.end > it.start && it.title.isNotBlank() && it.picture == null })
        val (cur, next) = TvGuide.pick(list, list[2].start + 60_000)
        assertEquals(list[2], cur)
        assertEquals(list[3], next)
    }

    // ─── Markíza ───

    @Test fun markizaSlotsAreOnlyTheOwnChannelsWithTheirTimesAndPictures() {
        val slots = MarkizaProgramme.parseSlots(res("markiza_program.html"))
        assertEquals(setOf("markiza", "doma"), slots.map { it.channel }.toSet())
        val news = slots.first { it.title == "Televízne noviny" }
        assertEquals("markiza", news.channel)
        assertEquals(at("20T06:00:00"), news.start)
        assertEquals(at("20T06:50:00"), news.end)
        assertTrue(news.image!!.startsWith("https://"))
        assertNull("no picture given", slots.first { it.title == "Šťastné a veselé!" }.image)
        assertEquals(8, slots.size)
    }

    // ─── JOJ ───

    @Test fun jojChannelNumbersComeFromThePagesChannelList() {
        val ids = JojGuide.parseChannels(res("joj_program.html"))
        assertEquals("1", ids["JOJ"])
        assertEquals("16", ids["JOJ24"])
        assertEquals(setOf("JOJ", "PLUS", "JOJ24", "JOJSPORT"), ids.keys)
    }

    @Test fun jojLiveStreamIdsComeFromTheSameList() {
        val streams = JojGuide.parseStreams(res("joj_program.html"))
        assertEquals("LYyAwEjjqmj8kMY23Lqw", streams["JOJ"])
        assertEquals("7tl6We5FhLyCfZcmSG6F", streams["JOJ24"])
    }

    @Test fun jojDetailsAreByChannelNumber() {
        val d = JojGuide.parseDetails(res("joj_details.json"))
        assertEquals(setOf("1", "16"), d.keys)
        val joj = d.getValue("1")
        assertEquals("Ženská na vrchole", joj[0].title)
        assertEquals(at("20T14:10:00"), joj[0].start)
        assertEquals(at("20T16:45:00"), joj[0].end)
        assertTrue(joj[0].picture!!.startsWith("https://img.joj.sk/"))
        val (cur, next) = TvGuide.pick(joj, at("20T17:00:00"))
        assertEquals("Na chalupe", cur!!.title)
        assertEquals("Nové bývanie", next!!.title)
    }

    // ─── the lookup ───

    @Test fun nothingIsOnNowInAGapAndNothingNextAtTheEnd() {
        val l = listOf(Programme("A", 0, 100), Programme("B", 120, 200))
        assertEquals(null to l[1], TvGuide.pick(l, 110))
        assertEquals(l[1] to null, TvGuide.pick(l, 150))
        assertEquals(null to null, TvGuide.pick(l, 250))
        assertEquals(null to null, TvGuide.pick(emptyList(), 1))
        assertEquals("a programme with no length is never on now, but can be next", null to Programme("O", 5, 5), TvGuide.pick(listOf(Programme("O", 5, 5)), 1))
    }

    @Test fun anAnswerReadAgainKeepsTheEndOfAProgrammeTheNewOneLacks() {
        val old = listOf(Programme("A", 10, 20), Programme("B", 20, 30))
        val new = listOf(Programme("B", 20, 20), Programme("C", 30, 40))
        assertEquals(listOf(Programme("A", 10, 20), Programme("B", 20, 30), Programme("C", 30, 40)), TvGuide.merge(old, new))
        assertEquals("a new one with a length replaces", listOf(Programme("B2", 20, 25)), TvGuide.merge(old.drop(1), listOf(Programme("B2", 20, 25))))
    }

    @Test fun progressRunsFromZeroToOne() {
        val p = Programme("A", 1000, 3000)
        assertEquals(0f, p.progress(500), 0f)
        assertEquals(0.5f, p.progress(2000), 0f)
        assertEquals(1f, p.progress(9000), 0f)
        assertEquals(0f, Programme("O", 5, 5).progress(9), 0f)
    }
}
