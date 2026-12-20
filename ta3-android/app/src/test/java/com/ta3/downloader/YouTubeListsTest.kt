package com.ta3.downloader

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class YouTubeListsTest {
    private fun saved(name: String): JsonObject = JsonParser.parseString(javaClass.getResource("/youtube/$name.json")!!.readText()).asJsonObject

    @Test fun channelPageGivesItsVideosAndWhoItIs() {
        val info = YouTubeLists.infoIn(saved("channel_videos"), YtChannelRef("UC28hsAjds3mQzScBtYtkGsQ", ""))
        assertEquals("Marker", info.ref.name)
        assertEquals("@portalmarker", info.ref.at)
        assertEquals("22,7 tis. odberateľov", info.subscribers)
        assertTrue(info.ref.avatar!!.startsWith("https://"))
        val videos = YouTubeLists.videosIn(saved("channel_videos"), info.ref)
        assertEquals("https://www.youtube.com/watch?v=C9jbCpG7gDM", videos.first().episode.url)
        assertEquals(3600 + 18 * 60 + 2, videos.first().episode.durationSeconds)
        assertEquals("6 hours ago", videos.first().published)
        assertEquals("Marker", videos.first().channel)
        assertNotNull(YouTubeLists.continuationIn(saved("channel_videos")))
    }

    @Test fun listOfVideosSaysWhoseEachIs() {
        val first = YouTubeLists.videosIn(saved("search")).first()
        assertEquals("UCtPtlvUpi7lD6eYRLBunbsQ", first.from!!.id)
        assertEquals("HOKEJ PO SLOVENSKY", first.channel)
        assertEquals(147, first.episode.durationSeconds)
    }

    /** The shape of a card in the user's own lists: the channel is in the first line, its picture beside it. */
    @Test fun cardOfOwnListKnowsItsChannel() {
        fun card(id: String, badge: String, type: String = "VIDEO") = """{"lockupViewModel":{"contentId":"$id","contentType":"LOCKUP_CONTENT_TYPE_$type",
            "contentImage":{"thumbnailViewModel":{"overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$badge"}}]}}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"Názov"},
              "image":{"decoratedAvatarViewModel":{"avatar":{"avatarViewModel":{"image":{"sources":[{"url":"https://yt3/a","width":68}]}}}}},
              "metadata":{"contentMetadataViewModel":{"metadataRows":[
                {"metadataParts":[{"text":{"content":"Kanál","commandRuns":[{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UCabc","canonicalBaseUrl":"/@kanal"}}}}]}}]},
                {"metadataParts":[{"text":{"content":"14K views"}},{"text":{"content":"2 days ago"}}]}]}}}}}}"""
        val videos = YouTubeLists.videosIn(JsonParser.parseString("[${card("aaaaaaaaaaa", "12:05")},${card("bbbbbbbbbbb", "LIVE")},${card("ccccccccccc", "Upcoming")},${card("ddddddddddd", "8 videos", "PLAYLIST")}]"))
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), videos.map { it.episode.url.substringAfter("v=") })
        assertEquals(YtChannelRef("UCabc", "Kanál", "@kanal", "https://yt3/a"), videos[0].from)
        assertEquals("2 days ago", videos[0].published)
        assertEquals(725, videos[0].episode.durationSeconds)
        assertFalse(videos[0].live)
        assertTrue(videos[1].live)
    }

    /** YouTube's own "New" is read in both shapes of a list (asked for in English). */
    @Test fun youTubesNewLabelIsRead() {
        fun renderer(id: String, badges: String) = """{"videoRenderer":{"videoId":"$id","title":{"simpleText":"$id"},"lengthText":{"simpleText":"5:00"}$badges}}"""
        fun lockup(id: String, extra: String) = """{"lockupViewModel":{"contentId":"$id","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
            "contentImage":{"thumbnailViewModel":{"overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"5:00"}}]}}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"t $id"},"metadata":{"contentMetadataViewModel":{"metadataRows":[
              {"metadataParts":[{"text":{"content":"Kanál"}}]}$extra]}}}}}}"""
        fun badge(text: String) = ""","badges":[{"metadataBadgeRenderer":{"label":"$text","style":"BADGE_STYLE_TYPE_SIMPLE"}}]"""
        val rows = JsonParser.parseString("[${renderer("a", badge("New"))},${renderer("b", badge("4K"))},${renderer("c", "")}]")
        assertEquals(listOf(true, false, false), YouTubeLists.videosIn(rows).map { it.fresh })
        fun row(text: String) = """,{"metadataParts":[{"text":{"content":"x"}},{"badge":{"badgeViewModel":{"badgeText":"$text"}}}]}"""
        val cards = JsonParser.parseString("[${lockup("d", row("New"))},${lockup("e", row("Live"))},${lockup("f", "")}]")
        assertEquals(listOf(true, false, false), YouTubeLists.videosIn(cards).map { it.fresh })
    }

    @Test fun shortsStayUnderTheVideoBeforeThem() {
        fun video(id: String) = """{"videoRenderer":{"videoId":"$id","title":{"simpleText":"$id"}}}"""
        fun short(id: String) = """{"richItemRenderer":{"content":{"shortsLockupViewModel":{"onTap":{"innertubeCommand":{"reelWatchEndpoint":{"videoId":"$id"}}},
            "overlayMetadata":{"primaryText":{"content":"t $id"}},"thumbnailViewModel":{"thumbnailViewModel":{"image":{"sources":[{"url":"https://p/$id","width":405}]}}}}}}}"""
        val videos = YouTubeLists.videosIn(JsonParser.parseString("[${video("a")},${video("b")},{\"richShelfRenderer\":{\"contents\":[${short("x")},${short("y")}]}},${video("c")}]"))
        assertEquals(listOf("a", "b", "c"), videos.map { it.episode.title })
        assertEquals(listOf(0, 2, 0), videos.map { it.shorts.size })
        assertEquals("https://www.youtube.com/watch?v=x", videos[1].shorts[0].episode.url)
        assertEquals("https://p/x", videos[1].shorts[0].tall)
    }

    /** Where the disc was on YouTube for how far the finger had gone (px, 2.875 to the dp), measured 2026-12-18. */
    @Test fun refreshDiscGoesAsOnYouTube() {
        fun at(over: Float) = com.ta3.downloader.ui.Pull.of(over, 184f, 308f)
        for ((over, y) in listOf(94f to 156f, 154f to 252f, 211f to 334f, 634f to 594f, 694f to 608f, 874f to 616f)) assertEquals(y, at(over).y, 14f)
        assertFalse(at(184f).enough); assertTrue(at(185f).enough)
        assertEquals(0.8f, at(400f).arc, 0.001f)
    }

    @Test fun whatWasNotShownYetComesFirst() {
        fun v(id: String) = FoundVideo(Episode(id, "", url = id, showName = ""), "")
        assertEquals(listOf("c", "d", "a", "b"), YouTubeLists.newFirst(listOf("a", "c", "b", "d").map(::v), setOf("a", "b")).map { it.episode.url })
        val withShorts = listOf(v("a"), v("b").copy(shorts = listOf(v("s"))), v("c"))
        assertEquals(listOf(0, 1, 0), YouTubeLists.newFirst(withShorts, setOf("a", "b")).map { it.shorts.size })
    }

    @Test fun channelWithNothingNewStartsWithItsLatest() {
        fun e(id: String, date: String, seconds: Int = 600) = Episode(id, date, url = id, showName = "", durationSeconds = seconds)
        val days = setOf("2026-12-17", "2026-12-18")
        assertNull(AutoDownloadWorker.firstOf(listOf(e("new", "2026-12-18"), e("old", "2026-12-01")), days))
        assertEquals("old", AutoDownloadWorker.firstOf(listOf(e("unknown", "1970-01-01"), e("onair", "2026-12-10", 0), e("old", "2026-12-01"), e("older", "2026-11-01")), days)?.url)
        assertNull(AutoDownloadWorker.firstOf(emptyList(), days))
    }

    @Test fun signedOutAnswerHasNothing() {
        assertTrue(YouTubeLists.videosIn(saved("signed_out")).isEmpty())
        assertNull(YouTubeLists.continuationIn(saved("signed_out")))
    }

    @Test fun ruleBelongsToItsChannelByIdOrAddress() {
        val marker = YtChannelRef("UC28hsAjds3mQzScBtYtkGsQ", "Marker", "@PortalMarker")
        fun rule(id: String, url: String) = YouTubeChannel("x", "x", id, url)
        assertTrue(rule("UC28hsAjds3mQzScBtYtkGsQ", "").isOf(marker))
        assertTrue(rule("", "https://www.youtube.com/@portalmarker/videos").isOf(marker))
        assertTrue(rule("", "https://www.youtube.com/channel/UC28hsAjds3mQzScBtYtkGsQ").isOf(marker))
        assertFalse(rule("", "https://www.youtube.com/@iny").isOf(marker))
        assertFalse(rule("", "https://joj24.noviny.sk/politika-24").isOf(marker))
        assertTrue(rule("", "https://www.youtube.com/@Bra%C5%88oZ%C3%A1vodsk%C3%BD").isOf(YtChannelRef("", "", "@BraňoZávodský")))
    }

    @Test fun changedBuiltInWinsButAnOldCopyDoesNot() {
        val builtIn = YouTubeChannel("a", "a", "", "https://www.youtube.com/@a", titleFilter = "old")
        fun merged(edited: Boolean) = CustomChannelManager.mergeChannels(listOf(builtIn), listOf(builtIn.copy(titleFilter = "new", edited = edited))).single().titleFilter
        assertEquals("new", merged(true))
        assertEquals("old", merged(false))
    }

    @Test fun startingChannelsAreOrdinaryOnesOfTheUser() {
        val mine = YouTubeChannel("mine", "Mine", "", "https://www.youtube.com/@mine")
        // an update from a version that had them built in: the user's own are kept, after them
        val first = CustomChannelManager.withStarting(listOf(mine))
        assertEquals(listOf("brano-zavodsky", "bardy-a-kacer", "portalmarker", "na-telo-plus", "tn-live-politika", "mine"), first.map { it.name })
        assertTrue(STARTING_CHANNELS.none { Joj24Scraper.handles(it) })
        assertTrue(JOJ24_SHOWS.all { Joj24Scraper.handles(it) })
        // handed over once: nothing is added again, changes stay, and a removed one doesn't come back
        val changed = first.map { if (it.name == "portalmarker") it.copy(displayName = "Môj Marker") else it }
        assertEquals(changed, CustomChannelManager.withStarting(changed))
        val without = CustomChannelManager.without(CustomChannelManager.without(changed, "portalmarker"), "mine")
        assertEquals(without, CustomChannelManager.withStarting(without))
        assertTrue(without.first { it.name == "portalmarker" }.removed)
        assertTrue(without.none { it.name == "mine" })
    }

    @Test fun youTubeGoesFirstAndTheRestKeepTheirOrder() {
        assertEquals(listOf("yt", "stvr", "ta3", "prehraj"), AppSettings.ytFirst(listOf("stvr", "ta3", "yt", "prehraj")))
        assertEquals(listOf(Tab.YOUTUBE, Tab.EPISODES, Tab.MARKIZA), MainViewModel.orderTabs(listOf("yt", "ta3", "stvr", "markiza")).take(3))
    }

    @Test fun videoDownloadedFromTheBroadcastersSiteIsRecognised() {
        val today = java.time.LocalDate.parse("2026-12-18")
        fun file(title: String, date: String, url: String = "https://plus.noviny.sk/$title") = DownloadedFile(url, title, date, "joj24-sme-v-kaviarni", "/x/$title", 1)
        fun video(title: String, ago: String?, id: String = "v") = FoundVideo(Episode(title, "", url = "https://www.youtube.com/watch?v=$id", showName = "Televízia JOJ"), "Televízia JOJ", published = ago)
        val newest = file("Sme v kaviarni: Pípajúci trkvasi", "2026-12-18")
        val files = listOf(
            newest, file("Sme v kaviarni: Ficova britva", "2026-12-11"), file("Politika", "2026-12-18"),
            file("Hlavné správy TA3 dnes", "2026-12-18", "a"), file("Hlavné správy TA3 dnes", "2026-12-17", "b")
        )
        fun found(v: FoundVideo) = SameRecording.find(v, files, today)
        assertEquals(newest, found(video("24 podcast - Sme v kaviarni: Pípajúci trkvasi", "6 hours ago")))
        assertNull(found(video("24 podcast - Sme v kaviarni: Iný názov", "6 hours ago")))
        assertNull("another day", found(video("24 podcast - Sme v kaviarni: Pípajúci trkvasi", "5 days ago")))
        assertNull("a title that says little", found(video("Politika týždňa na YouTube", "6 hours ago")))
        assertNull("a title every day has", found(video("Hlavné správy TA3 dnes", "6 hours ago")))
        assertEquals("the address is enough", files[3], SameRecording.find(FoundVideo(Episode("x", "", url = "a", showName = ""), ""), files, today))
    }

    @Test fun newNamesAreReadableAndFree() {
        assertEquals("brano-zavodsky-2", CustomChannelManager.newName("Braňo Závodský", setOf("brano-zavodsky")))
        assertEquals("kanal", CustomChannelManager.newName("日本", emptySet()))
    }

    /** The known answer of YouTube's own scheme: SHA-1 of "time key origin". */
    @Test fun authorizationIsTimeAndHash() {
        val expected = java.security.MessageDigest.getInstance("SHA-1").digest("1700000000 key https://www.youtube.com".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("SAPISIDHASH 1700000000_$expected", YouTubeAccount.authorization("key", 1700000000))
        assertTrue(YouTubeAccount.complete("a=b; SAPISID=x/y; LOGIN_INFO=z"))
        assertFalse(YouTubeAccount.complete("SAPISID=x"))
        assertFalse(YouTubeAccount.complete(null))
    }

    @Test fun liveChannelAndItsNextPage() = runBlocking {
        assumeTrue("set LIVE_TESTS=1 to run", System.getenv("LIVE_TESTS") == "1")
        val (info, page) = YouTubeLists.channel(YtChannelRef("", "", "@PortalMarker"))
        assertEquals("UC28hsAjds3mQzScBtYtkGsQ", info.ref.id)
        println("LIVE $info videos=${page.videos.size}")
        val next = page.more!!()
        println("LIVE next=${next.videos.size} more=${next.more != null}")
        assertTrue(next.videos.isNotEmpty() && next.videos.none { v -> page.videos.any { it.episode.url == v.episode.url } })
        assertTrue(next.videos.all { it.from?.name == "Marker" })
        println("LIVE streams=${YouTubeLists.videos(info.ref, YtPart.STREAMS).videos.size}")
    }
}
