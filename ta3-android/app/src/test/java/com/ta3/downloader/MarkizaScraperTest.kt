package com.ta3.downloader

import com.ta3.downloader.ui.channelLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkizaScraperTest {
    private val page = javaClass.getResource("/markiza_list.html")!!.readText()
    private val news = "https://www.markiza.sk/relacie/televizne-noviny/video-epizoda/382070-12-12-2026"

    @Test fun theListHasTheEpisodesTheSitePutsOnTopToo() {
        val all = MarkizaScraper.parseList(page, withPicks = true)
        assertEquals(all.map { it.date }.sortedDescending(), all.map { it.date })
        assertTrue(all.any { it.url.contains("/pocasie/video-epizoda/382101") })
        assertFalse("a page after the first", MarkizaScraper.parseList(page, withPicks = false).any { it.url.contains("382101") })
        assertEquals("only full episodes", all.size, all.count { it.url.contains("/video-epizoda/") })
    }

    @Test fun anEpisodeHasItsShowDayLengthAndPicture() {
        val all = MarkizaScraper.parseList(page, withPicks = true)
        val e = all.first { it.url == news }
        assertEquals("Televízne noviny 12. 12. 2026", e.title)   // the site calls it "12. 12. 2026"
        assertEquals("2026-12-12", e.date)
        assertEquals(51 * 60 + 26, e.durationSeconds)
        assertEquals("https://cmesk-ott-images-avod.ssl.cdn.cra.cz/r959x532n/q80/dd634839-6b54-4dc0-857e-7e930ce6ba48.jpg", e.thumbnailUrl)
        assertEquals("markiza:Televízne noviny", e.showName)
        assertEquals("22. epizóda", all.first { "policia-chicago" in it.url }.title)
    }

    @Test fun theSiteSaysHowManyPagesThereAre() {
        assertEquals(11, MarkizaScraper.parsePageCount(page))
        assertEquals(1, MarkizaScraper.parsePageCount("<html></html>"))
    }

    @Test fun lengths() {
        assertEquals(5572, MarkizaScraper.parseLength("PT 01H 32M 52S"))
        assertEquals(279, MarkizaScraper.parseLength("PT 04M 39S"))
        assertEquals(0, MarkizaScraper.parseLength(null))
    }

    @Test fun theTimeIsReadOnlyForTheEpisodesDay() {
        val html = """<script type="application/ld+json">{"uploadDate": "2026-12-12T19:00:00+01:00"}</script>"""
        assertEquals("19:00", MarkizaScraper.parseTime(html, "2026-12-12"))
        assertEquals("", MarkizaScraper.parseTime(html, "2026-12-11"))
        assertEquals("", MarkizaScraper.parseTime("", "2026-12-12"))
        // the "Odvysielané" element wins over the upload datetime, and only for its own day
        val aired = """<div class="date">Odvysielané <time datetime="2026-12-12 18:15:00">12. 12. 2026</time></div>""" + html
        assertEquals("18:15", MarkizaScraper.parseTime(aired, "2026-12-12"))
    }

    @Test fun aDayWithAllItsTimesIsPutInOrder() {
        fun e(name: String, date: String, time: String) = Episode(title = name, date = date, time = time, url = name, showName = "x")
        val list = listOf(e("a", "2026-12-12", "18:00"), e("b", "2026-12-12", "19:00"), e("c", "2026-12-11", "10:00"), e("d", "2026-12-11", ""), e("f", "2026-12-13", "20:00"))
        assertEquals("f b a c d", inOrder(list).joinToString(" ") { it.title })
    }

    @Test fun timedEpisodesSortAmongThemselvesWhenSomeHaveNoTime() {
        fun e(name: String, time: String) = Episode(title = name, date = "2026-12-12", time = time, url = name, showName = "x")
        // the timeless one keeps its place; the timed ones sort newest first around it
        val list = listOf(e("x", "10:00"), e("y", ""), e("z", "19:00"), e("w", "12:00"))
        assertEquals("z y w x", inOrder(list).joinToString(" ") { it.title })
    }

    @Test fun siteOrderKeepsTheOrderEpisodesArrivedIn() {
        fun e(name: String, time: String) = Episode(title = name, date = "2026-12-12", time = time, url = name, showName = "x")
        // Markíza's rows follow the site's list, not the clock: a 17:00 episode published last stays first
        val list = listOf(e("first", "17:00"), e("second", "20:00"), e("third", "19:00"))
        assertEquals("first second third", inOrder(list, byTime = false).joinToString(" ") { it.title })
        assertEquals("second third first", inOrder(list).joinToString(" ") { it.title })
    }

    @Test fun combinedOrderRestoresTheFeedOrderWithinADay() {
        fun e(name: String, rank: Int) = Episode(title = name, date = "2026-12-12", url = name, showName = "x", feedRank = rank)
        // per-channel lists flattened back together shuffle the day; the saved feed ranks put it right
        assertEquals("a b c", combinedOrder(listOf(e("c", 2), e("a", 0), e("b", 1))).joinToString(" ") { it.title })
    }

    @Test fun channelOrderLeadsWithTheChannelPageHeadlines() {
        fun e(name: String, date: String, crank: Int, frank: Int) = Episode(title = name, date = date, url = name, showName = "dajto:X", feedRank = frank, channelRank = crank)
        val list = listOf(e("central", "2026-12-15", Int.MAX_VALUE, 0), e("headline", "2026-12-15", 0, 5), e("older-headline", "2026-12-14", 0, 9))
        assertEquals("headline central older-headline", channelOrder(list).joinToString(" ") { it.title })
    }

    @Test fun episodesDatedInTheFutureAreNotNewestYet() {
        fun e(name: String, date: String) = Episode(title = name, date = date, time = "10:00", url = name, showName = "x")
        // tomorrow morning's show, already published tonight, must not head the row; undated ones stay (last)
        val list = listOf(e("tomorrow", "2099-01-01"), e("today", "2026-12-12"), e("undated", ""))
        assertEquals("today undated", inOrder(list).joinToString(" ") { it.title })
    }

    @Test fun theQuickCheckTakesOnlyWhatIsNotKnownYet() {
        fun e(id: String) = Episode(title = id, date = "2026-12-12", url = "https://www.markiza.sk/relacie/x/video-epizoda/$id", showName = "x")
        val known = setOf(e("1").url, e("2").url, e("3").url)
        // a new one on the head page, the rest already known there and on the next page
        assertEquals(listOf("9"), MarkizaScraper.newSince(listOf(listOf(e("9"), e("1"), e("2")), listOf(e("3"))), known).map { it.title })
        // several new ones spread over the head pages, up to the first page with nothing new
        assertEquals(listOf("9", "8", "7"), MarkizaScraper.newSince(listOf(listOf(e("9"), e("1")), listOf(e("8"), e("7"), e("2")), listOf(e("3"))), known).map { it.title })
        // nothing new on the head page: the pages after it are not looked at
        assertEquals(emptyList<Episode>(), MarkizaScraper.newSince(listOf(listOf(e("1"), e("2")), listOf(e("9"))), known))
        // no baseline: nothing counts as new (the full sync lays the baseline)
        assertEquals(emptyList<Episode>(), MarkizaScraper.newSince(listOf(listOf(e("9"))), emptySet()))
        // the same episode claimed by two pages is taken once
        assertEquals(listOf("9"), MarkizaScraper.newSince(listOf(listOf(e("9")), listOf(e("9"), e("1"))), known).map { it.title })
    }

    @Test fun thePlayerAndItsStream() {
        val html = """<div class="iframe-wrap js-login-player"><iframe data-src="https://media.cms.markiza.sk/embed/A" data-disabled-purpose-src="https://media.cms.markiza.sk/embed/B"></iframe></div>"""
        assertEquals("https://media.cms.markiza.sk/embed/B", MarkizaScraper.parsePlayer(html))
        assertNull(MarkizaScraper.parsePlayer("<html></html>"))
        val player = """player: {"lib":{"source":{"sources":[{"src":"https://cdn.example/yj==,1797/slo.ism/.m3u8","type":"application/x-mpegurl"},{"src":"https://cdn.example/slo.ism/.mpd"}]}}}"""
        assertEquals("https://cdn.example/yj==,1797/slo.ism/.m3u8", MarkizaScraper.parseStream(player))
    }

    private val programme = MarkizaProgramme.parse(
        """{"program":[{"id":"2026-12-12T05:00:00+01:00","channels":[""" +
            """{"id":"markiza","url":"https://www.markiza.sk/live/1-markiza","segments":[{"id":"morning","items":[""" +
            """{"id":1,"start_at":"2026-12-12T20:15:00+01:00","actions":[{"type":"playAVOD","url":"https://www.markiza.sk/relacie/sport/video-epizoda/11-a"}]},""" +
            """{"id":2,"start_at":"2026-12-13T05:00:00+01:00","actions":[{"type":"playVoyo","url":"https://voyo.markiza.sk/x"}]},""" +
            """{"id":3,"start_at":"2026-12-20T05:00:00+01:00","actions":[{"type":"playAVOD","url":"https:\\/\\/www.markiza.sk\\/relacie\\/serial\\/video-epizoda\\/22-b"}]}]}]},""" +
            """{"id":"dajto","url":"https://www.markiza.sk/live/2-dajto","segments":[{"id":"prime","items":[""" +
            """{"id":4,"start_at":"2026-12-12T23:00:00+01:00","actions":[{"type":"playAVOD","url":"https://www.markiza.sk/relacie/sport/video-epizoda/11-a"}]},""" +
            """{"id":5,"start_at":"2026-12-11T14:10:00+01:00","actions":[{"type":"playAVOD","url":"https://www.markiza.sk/relacie/serial/video-epizoda/22-b"}]}]}]},""" +
            """{"id":"nova-sport-1","url":"#","segments":[{"items":[{"start_at":"2026-12-12T20:15:00+01:00","actions":[{"type":"playAVOD","url":"/relacie/x/video-epizoda/33-c"}]}]}]}]}]}"""
    )
    private fun ep(id: String, show: String, date: String) = Episode(title = id, date = date, url = "https://www.markiza.sk/relacie/x/video-epizoda/$id", showName = show)

    @Test fun theProgrammeSaysWhichChannelAndWhen() {
        val list = listOf(ep("11-a", "Šport", "2026-12-12"), ep("22-b", "Seriál", "2026-12-11"), ep("44-d", "Seriál", "2026-12-13"), ep("33-c", "Podcast", "2026-12-12"))
        val now = java.time.Instant.parse("2026-12-13T12:00:00Z")
        for (p in listOf(programme, MarkizaProgramme.fromText(programme.toText()))) assertEquals(
            listOf(
                "markiza:Šport 20:15", "dajto:Šport 20:15",   // on both, the time is of the first
                "dajto:Seriál 14:10",                         // Markíza repeats it only next week
                "dajto:Seriál ",                              // not in the programme: where its show is
                "markiza:Podcast "                            // never on one of the channels
            ),
            p.sort(list, now).map { "${it.showName} ${it.time}" }
        )
    }

    @Test fun theProgrammeReplacesTheChannelTheListNamed() {
        // the list names Markíza when its tile names no channel; the programme's channel replaces it, not prefixes it
        val list = listOf(ep("11-a", "markiza:Šport", "2026-12-12"))
        val now = java.time.Instant.parse("2026-12-13T12:00:00Z")
        assertEquals(
            listOf("markiza:Šport 20:15", "dajto:Šport 20:15"),
            programme.sort(list, now).map { "${it.showName} ${it.time}" }
        )
    }

    /** A tile as the site writes it; [href] defaults to the episode's own page on markiza.sk. */
    private fun tile(show: String, name: String, id: String, slug: String, cls: String = "", href: String? = null) =
        """<article data-tracking-tile-show-name="$show" data-tracking-tile-name="$name" data-tracking-tile-id="$id" data-tracking-tile-asset="episode" class="c-article $cls">""" +
            """<a href="${href ?: "https://www.markiza.sk/relacie/$slug/video-epizoda/$id"}" class="img"><img data-src="https://img.example/r314x175n/x.jpg">""" +
            """<time class="duration" datetime="PT 40M 00S">40:00</time></a><time class="date" datetime="2026-12-10">x</time></article>"""

    @Test fun aChannelPageCarriesItsOwnHeadlineAndNoVoyo() {
        val html = "<html><body>" +
            """<section data-tracking-section-name="">""" + tile("Čarodejnice", "7. epizóda", "211471-x", "carodejnice") + "</section>" +
            """<section data-tracking-section-name="Nové epizódy už teraz na Voyo">""" +
            tile("Vraždy v Karibiku", "2. epizóda", "383726-x", "vrazdy-v-karibiku", cls = "-voyo sssp-hide -oneplay", href = "https://voyo.markiza.sk/serialy/9839-vrazdy-v-karibiku/epizoda/383726-x") + "</section>" +
            """<section data-tracking-section-name="Nestihli ste v TV">""" + tile("Polícia Chicago", "22. epizóda", "382085-x", "policia-chicago") + "</section>" +
            "</body></html>"
        val all = MarkizaScraper.parseChannelPage(html, "klasik")
        assertEquals(listOf("klasik:Čarodejnice", "markiza:Polícia Chicago"), all.map { it.showName })
        assertFalse(all.any { it.url.contains("voyo") })
        // only the headline carousel's places rank; the shared rail's don't
        assertEquals(0, all[0].channelRank)
        assertEquals(Int.MAX_VALUE, all[1].channelRank)
    }

    @Test fun anEpisodeAboutToGoAwayIsNotTodaysNews() {
        // the news of 6 December on 20 December: the time is when the site takes it down
        val goes = tile("Televízne noviny", "6. 12. 2026", "380382-6-12-2026", "televizne-noviny")
            .replace("""datetime="2026-12-10">x<""", """datetime="2026-12-20 19:00:00">Ešte 4 hodiny<""")
        val html = "<html><body>" +
            """<section data-tracking-section-name="Nestihli ste v TV">""" + tile("Polícia Chicago", "22. epizóda", "382085-x", "policia-chicago") + "</section>" +
            """<section data-tracking-section-name="Posledná šanca vidieť">""" + goes + "</section></body></html>"
        assertEquals(listOf("22. epizóda"), MarkizaScraper.parseChannelPage(html, "krimi").map { it.title })
    }

    @Test fun aShowPageCarriesOnlyItsOwnFreeEpisodes() {
        val html = "<html><body>" +
            """<section data-tracking-section-name="">""" + tile("Walker, texaský ranger", "5. epizóda", "328686-x", "walker-texasky-ranger") + "</section>" +
            """<section data-tracking-section-name="Najnovšie videá zo seriálu Walker, texaský ranger">""" +
            tile("Walker, texaský ranger", "13. epizóda", "330000-x", "walker-texasky-ranger", cls = "-voyo -oneplay", href = "https://voyo.markiza.sk/x") +
            tile("Walker, texaský ranger", "12. epizóda", "329999-x", "walker-texasky-ranger") +
            tile("Walker, texaský ranger", "5. epizóda", "328686-x", "walker-texasky-ranger") + "</section>" +
            """<section data-tracking-section-name="Nestihli ste v TV">""" + tile("Góóól!", "18. epizóda", "382122-x", "goool") + "</section>" +
            "</body></html>"
        val all = MarkizaScraper.parseShowPage(html)
        assertEquals(listOf("12. epizóda", "5. epizóda"), all.map { it.title })
        assertEquals(listOf("markiza:Walker, texaský ranger"), all.map { it.showName }.distinct())
    }

    @Test fun theIndexListsEveryShowOnce() {
        val html = "<html><body>" +
            """<a href="https://www.markiza.sk/relacie/walker-texasky-ranger" class="c-show" data-tracking-tile-asset="show" data-tracking-tile-show-name="Walker, texaský ranger">W</a>""" +
            """<a href="https://www.markiza.sk/relacie/carodejnice" class="c-show" data-tracking-tile-asset="show" data-tracking-tile-show-name="Čarodejnice">Č</a>""" +
            """<a href="https://www.markiza.sk/relacie/walker-texasky-ranger" class="c-show" data-tracking-tile-asset="show" data-tracking-tile-show-name="Walker, texaský ranger">W2</a>""" +
            "</body></html>"
        assertEquals(listOf("walker-texasky-ranger", "carodejnice"), MarkizaScraper.parseShowSlugs(html))
    }

    @Test fun theArchiveSurvivesBeingKept() {
        val kept = Episode(title = "12. epizóda\t- Tigrovo oko", date = "2026-12-01", url = "https://www.markiza.sk/relacie/w/video-epizoda/329996-x", showName = "markiza:Walker, texaský ranger", durationSeconds = 2400, thumbnailUrl = "https://img.example/x.jpg")
        assertEquals(listOf(kept), MarkizaScraper.archiveFromText(MarkizaScraper.archiveToText(listOf(kept))))
    }

    @Test fun anEpisodeTheProgrammeDoesNotKnowKeepsItsTilesChannel() {
        val now = java.time.Instant.parse("2026-12-13T12:00:00Z")
        assertEquals(
            listOf("klasik:Čarodejnice"),
            programme.sort(listOf(ep("55-e", "klasik:Čarodejnice", "2026-12-13")), now).map { it.showName }
        )
    }

    @Test fun everyChannelKnowsItsOwnShows() {
        for (ch in SHOW_CHANNELS) for (show in ch.shows) assertEquals(ch, channelOf(show.name))
        for (ch in MARKIZA_CHANNELS) {
            val farma = ch.showName("Farma")
            assertEquals(ch, channelOf(farma))
            assertEquals("${ch.folder}/Farma", ch.folderOf(ch.show(farma)!!))
            assertEquals("${ch.label} • Farma", channelLabel(farma))
        }
        assertEquals(listOf<NewestFeed>(MarkizaFeed, StvrFeed, JojFeed, Joj24Feed, YtSubsFeed), FEEDS)
        assertEquals(MARKIZA_CHANNELS, MarkizaFeed.channels)
        assertEquals(STVR_CHANNELS, StvrFeed.channels)
        assertNull("JOJ archív's are called by their title alone", channelOf("Farma"))
        assertEquals(SHOW_CHANNELS.size, SHOW_CHANNELS.map { it.key }.distinct().size)
        // where downloads have always been
        assertEquals("TA3/hlavne-spravy", Ta3Channel.folderOf(TA3_SHOWS.first()))
    }
}
