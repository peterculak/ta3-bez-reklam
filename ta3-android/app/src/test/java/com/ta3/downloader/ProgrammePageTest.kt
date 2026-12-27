package com.ta3.downloader

import com.google.gson.Gson
import com.ta3.downloader.ui.againOf
import com.ta3.downloader.ui.recordingOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page of a programme of the TV programme: its picture, its text, when it is on again. */
class ProgrammePageTest {
    private fun res(name: String) = javaClass.getResource("/tvguide/$name")!!.readText()
    private val dajto = LIVE_CHANNELS.first { it.key == "dajto" }
    private val min = 60_000L
    private fun item(title: String, type: String, original: String = title, backdrop: String? = "/b.jpg") = TmdbItem(1, type, title, original, backdropPath = backdrop)

    @Test fun everySourceSaysWhatAProgrammeIsAbout() {
        assertTrue(StvrGuide.parseDay(res("stvr_day.html"), java.time.LocalDate.of(2026, 12, 20)).values.flatten().any { !it.about.isNullOrBlank() })
        assertTrue(Ta3Guide.parse(res("ta3_program.html")).any { !it.about.isNullOrBlank() })
        assertTrue(JojGuide.parseDetails(res("joj_details.json")).values.flatten().any { !it.about.isNullOrBlank() })
        assertTrue(MarkizaProgramme.parseSlots(res("markiza_program.html")).any { !it.about.isNullOrBlank() })
        assertNull("an empty one is none", aboutOf(" "))
        assertEquals("without the word of STVR's link", "objavil v ich zbierke…", aboutOf("objavil v ich zbierke…viac"))
    }

    @Test fun whatAnOlderVersionKeptIsStillRead() {
        val old = """{"a":{"dajto":[{"a":"Joey I.","b":10,"c":20,"d":"https://x/rx200/q80/1","e":true}]},"b":{"JOJ":"1"}}"""
        val g = Gson().fromJson(old, Guide::class.java)
        assertEquals(Programme("Joey I.", 10, 20, "https://x/rx200/q80/1", true), g.programmes.getValue("dajto").single())
        assertEquals("1", g.ids["JOJ"])
    }

    @Test fun markizasSmallPictureIsAskedForLarge() =
        assertEquals("https://c.cz/rx720/q80/ab", ProgrammePictures.large("https://c.cz/rx200/q80/ab"))

    @Test fun aSeriesIsLookedForWithoutItsNumber() {
        assertEquals("Dva a pol chlapa", ProgrammePictures.queryOf("Dva a pol chlapa X."))
        assertEquals("Jedna rodina", ProgrammePictures.queryOf("Jedna rodina (115)"))
        assertEquals("Tenet", ProgrammePictures.queryOf("Tenet"))
        assertEquals("Pozri, kto to hovorí 2", ProgrammePictures.queryOf("Pozri, kto to hovorí 2"))
    }

    @Test fun onlyTheVeryNameIsTaken() {
        val film = Programme("Joey", 0, 100 * min); val part = Programme("Joey II.", 0, 20 * min)
        val both = listOf(item("Joey", "movie"), item("Joey", "tv"))
        assertEquals("movie", ProgrammePictures.best(both, film)!!.mediaType)
        assertEquals("tv", ProgrammePictures.best(both, part)!!.mediaType)
        assertNull("a near miss", ProgrammePictures.best(listOf(item("Joey a Ross", "tv")), part))
        assertNull("no picture", ProgrammePictures.best(listOf(item("Joey", "tv", backdrop = null)), part))
        assertEquals("by its own name", "Tenet", ProgrammePictures.best(listOf(item("Tenet: film", "movie", "Tenet")), Programme("Tenet", 0, 150 * min))!!.originalTitle)
    }

    @Test fun theArchivesPictureIsOfTheSameChannelAndShow() {
        val pics = mapOf("markiza:Joey" to "m", "dajto:Joey" to "d", "dajto:Alf" to "a")
        assertEquals("d", ProgrammePictures.ofShow(dajto, "Joey II.", pics))
        assertNull(ProgrammePictures.ofShow(dajto, "Priatelia", pics))
    }

    @Test fun whatTheArchiveGetsIsNotRecorded() {
        val today = java.time.LocalDate.of(2026, 12, 27)
        fun e(show: String, date: String) = Episode("x", date, url = "$show$date", showName = show)
        val newest = listOf(e("dajto:Stalo sa v NHL", "2026-12-20"), e("dajto:Stalo sa v NHL", "2026-10-01"), e("dajto:Stará", "2026-10-01"), e("markiza:Reflex", "2026-12-26"))
        assertEquals("not one that ended, nor another channel's", mapOf(TvSubscriptions.bare("Stalo sa v NHL") to "dajto:Stalo sa v NHL"), TvSubscriptions.archived(dajto, newest, emptyList(), today))
        val ta3 = listOf(Ta3ArchiveShow("studio-ta3", "Štúdio TA3"), Ta3ArchiveShow("stare", "Staré", current = false))
        assertEquals(mapOf("studio ta3" to "studio-ta3"), TvSubscriptions.archived(LIVE_CHANNELS.first(), emptyList(), ta3, today))
    }

    @Test fun whenItIsOnAgain() {
        val days = listOf(Programme("Joey II.", 0, 10), Programme("Alf", 20, 30), Programme("Joey I.", 60, 70), Programme("Joey II.", 40, 50), Programme("Joey II.", 40, 50))
        assertEquals("not over, not itself, by time, once", listOf(40L), againOf(days, "Joey II.", but = 60, now = 15).map { it.start })
    }

    @Test fun theRecordingOfAProgramme() {
        val p = Programme("Alf", 100, 200)
        val timer = Recording("rec:dajto:90", "dajto", "Alf", start = 90, end = 210, aired = 100)
        val byHand = Recording("rec:dajto:150", "dajto", "Alf", start = 150, end = 210)
        assertEquals(timer, recordingOf(listOf(timer), dajto, p, 95))
        assertEquals(byHand, recordingOf(listOf(byHand), dajto, p, 150))
        assertNull("another time it is on", recordingOf(listOf(byHand), dajto, Programme("Alf", 300, 400), 150))
        assertNull("over", recordingOf(listOf(timer.copy(over = true)), dajto, p, 150))
    }
}
