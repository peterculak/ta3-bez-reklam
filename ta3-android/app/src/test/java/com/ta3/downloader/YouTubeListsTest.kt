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
import com.ta3.downloader.ui.LibraryOrder
import com.ta3.downloader.ui.libraryOrder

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

    /** YouTube's guide: its followed channels in order, those with the blue dot marked; also those under "show more". */
    @Test fun guideGivesChannelsInOrderWithWhichAreNew() {
        fun entry(id: String, style: String = "DEFAULT") = """{"guideEntryRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}},"presentationStyle":"GUIDE_ENTRY_PRESENTATION_STYLE_$style"}}"""
        val answer = JsonParser.parseString("""{"items":[{"guideSubscriptionsSectionRenderer":{"items":[
            ${entry("UCaaa", "NEW_CONTENT")},
            ${entry("FEhistory")},
            ${entry("UCbbb")},
            {"guideCollapsibleEntryRenderer":{"expandableItems":[${entry("UCccc", "NEW_CONTENT")}, ${entry("UCaaa")}]}}
        ]}}]}""")
        assertEquals(listOf("UCaaa" to true, "UCbbb" to false, "UCccc" to true), YouTubeLists.guideChannelsIn(answer))
    }

    @Test fun listOfVideosSaysWhoseEachIs() {
        val first = YouTubeLists.videosIn(saved("search")).first()
        assertEquals("UCtPtlvUpi7lD6eYRLBunbsQ", first.from!!.id)
        assertEquals("HOKEJ PO SLOVENSKY", first.channel)
        assertEquals(147, first.episode.durationSeconds)
    }

    /** The shape of a card in the user's own lists: the channel is in the first line, its picture beside it. */
    @Test fun cardOfOwnListKnowsItsChannel() {
        fun card(id: String, badge: String, type: String = "VIDEO", style: String = "DEFAULT") = """{"lockupViewModel":{"contentId":"$id","contentType":"LOCKUP_CONTENT_TYPE_$type",
            "contentImage":{"thumbnailViewModel":{"overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"$badge","badgeStyle":"THUMBNAIL_OVERLAY_BADGE_STYLE_$style"}}]}}]}},
            "metadata":{"lockupMetadataViewModel":{"title":{"content":"Názov"},
              "image":{"decoratedAvatarViewModel":{"avatar":{"avatarViewModel":{"image":{"sources":[{"url":"https://yt3/a","width":68}]}}}}},
              "metadata":{"contentMetadataViewModel":{"metadataRows":[
                {"metadataParts":[{"text":{"content":"Kanál","commandRuns":[{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UCabc","canonicalBaseUrl":"/@kanal"}}}}]}}]},
                {"metadataParts":[{"text":{"content":"14K views"}},{"text":{"content":"2 days ago"}}]}]}}}}}}"""
        // live and still-to-come are told by YouTube's codes, so Slovak words ("NAŽIVO") read the same as English ones
        val videos = YouTubeLists.videosIn(JsonParser.parseString("[${card("aaaaaaaaaaa", "12:05")},${card("bbbbbbbbbbb", "LIVE", style = "LIVE")},${card("ccccccccccc", "Upcoming")},${card("ddddddddddd", "8 videos", "PLAYLIST")},${card("eeeeeeeeeee", "NAŽIVO", style = "LIVE")},${card("fffffffffff", "Pripravované")}]"))
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "eeeeeeeeeee"), videos.map { it.episode.url.substringAfter("v=") })
        assertEquals(YtChannelRef("UCabc", "Kanál", "@kanal", "https://yt3/a"), videos[0].from)
        assertEquals("2 days ago", videos[0].published)
        assertEquals(725, videos[0].episode.durationSeconds)
        assertFalse(videos[0].live)
        assertTrue(videos[1].live)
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

    // account, history, playlists, playlist_*: the shapes of real answers (2026-12-20), everything personal replaced

    @Test fun accountSaysWhoIsSignedIn() {
        assertEquals(YtAccount("Jana Nováková", "@jana", "https://yt3.ggpht.com/example=s256-c-k-c0x00ffffff-no-rj"), YouTubeLists.accountIn(saved("account")))
        assertNull(YouTubeLists.accountIn(saved("signed_out")))
        assertEquals("https://yt3/a", YouTubeLists.larger("https://yt3/a"))
    }

    @Test fun historyIsReadByDays() {
        val sunday = java.time.LocalDate.parse("2026-12-20")
        val days = YouTubeLists.daysIn(saved("history"), sunday)
        // the last heading there has no videos yet: they come with the next page
        assertEquals(listOf(sunday, sunday.minusDays(1)), days.map { it.day })
        assertEquals(listOf(2, 2), days.map { it.videos.size })
        assertEquals("each day's Shorts stay with it", listOf(2, 2), days.map { it.shorts.size })
        assertTrue(days.all { d -> d.shorts.all { it.short } && d.videos.all { it.shorts.isEmpty() } })
        val first = days[0].videos[0]
        assertEquals("Kanál 1", first.channel)
        assertEquals("Kanál 1", first.episode.showName)
        assertNull("the history has no link to the channel", first.from)
        assertNotNull(first.avatar)
        assertTrue(first.episode.durationSeconds > 0)
        assertTrue(days.flatMap { it.videos }.mapNotNull { it.seen }.run { isNotEmpty() && all { it in 10..100 } })
        assertEquals("NEXT", YouTubeLists.continuationIn(saved("history")))
    }

    @Test fun headingOfTheHistoryIsADay() {
        val sunday = java.time.LocalDate.parse("2026-12-20")
        fun day(heading: String, today: java.time.LocalDate = sunday) = YouTubeLists.dayOf(heading, today)?.toString()
        assertEquals("2026-12-18", day("Friday"))
        assertEquals("2026-12-14", day("Monday"))
        assertEquals("a week ago, never today", "2026-12-13", day("Sunday"))
        assertEquals("2026-12-13", day("Dec 13"))
        assertEquals("2025-12-31", day("Dec 31"))
        assertEquals("2024-03-05", day("Mar 5, 2024"))
        assertEquals("2024-02-29", day("Feb 29"))
        assertNull(day("Something else"))
        assertNull(YouTubeLists.dayOf(null, sunday))
    }

    @Test fun libraryGivesOwnAndSavedPlaylists() {
        val all = YouTubeLists.playlistsIn(saved("playlists"))
        assertEquals(listOf("WL", "LL", "PLown", "PLsaved"), all.map { it.id })
        assertEquals(listOf("Pozrieť neskôr", "Páči sa mi to", "Recepty", "Koncerty"), all.map { it.title })
        assertEquals(listOf(478, 37, 2, 150), all.map { it.count })
        assertEquals(listOf(null, null, null, YtChannelRef("UCfilharmonia", "Filharmónia", "@filharmonia")), all.map { it.owner })
        assertTrue(all.all { it.picture!!.startsWith("https://") })
        assertTrue("a playlist isn't a video", YouTubeLists.videosIn(saved("playlists")).isEmpty())
    }

    @Test fun playlistsSayWhoCanSeeThemAsYouTubeDoes() {
        val all = YouTubeLists.playlistsIn(saved("playlists"))
        assertEquals(listOf(YtPrivacy.PRIVATE, YtPrivacy.PRIVATE, YtPrivacy.PRIVATE, null), all.map { it.privacy })
        assertEquals(listOf("Súkromné", "Súkromné", "Súkromné · Playlist", "Filharmónia · Playlist"), all.map { it.kind })
        assertEquals(YtPrivacy.PUBLIC, YtPrivacy.ofWord("Public")); assertEquals(YtPrivacy.PUBLIC, YtPrivacy.ofWord("Verejné"))
        assertEquals(YtPrivacy.UNLISTED, YtPrivacy.ofWord("Unlisted")); assertEquals(YtPrivacy.UNLISTED, YtPrivacy.ofWord("Nezaradené"))
        assertEquals(YtPrivacy.PRIVATE, YtPrivacy.ofWord("Súkromné"))
        assertNull(YtPrivacy.ofWord("Filharmónia")); assertNull(YtPrivacy.ofWord(null))
        assertEquals("Verejné · Playlist", YtPlaylist("PLx", "X", null, null, privacy = YtPrivacy.PUBLIC).kind)
        assertEquals("unknown privacy", "Playlist", YtPlaylist("PLx", "X", null, null).kind)
    }

    @Test fun playlistGivesItsVideos() {
        val videos = YouTubeLists.videosIn(saved("playlist_long"))
        assertEquals(listOf("Pozreté", "Nepozreté", "Bez kanála"), videos.map { it.episode.title })
        assertEquals(YtChannelRef("UCkanal", "Kanál", "@kanal"), videos[0].from)
        assertNotNull(videos[0].seen); assertNull(videos[1].seen)
        assertNull(videos[2].from)
        assertTrue(videos.all { it.episode.durationSeconds > 0 && it.published!!.endsWith("ago") && !it.live && !it.short })
        assertEquals("NEXT", YouTubeLists.playlistContinuationIn(saved("playlist_long")))
    }

    /** The newer shape of a playlist: cards, and two continuations, of which the second brings recommendations. */
    @Test fun playlistOfCardsGoesOnWithItsOwnVideos() {
        fun card(id: String, type: String) = """{"lockupViewModel":{"contentId":"$id","contentType":"LOCKUP_CONTENT_TYPE_$type",
            "contentImage":{"thumbnailBadgeViewModel":{"text":"4:20"}},"metadata":{"lockupMetadataViewModel":{"title":{"content":"$id"}}}}}"""
        fun next(token: String) = """{"continuationItemViewModel":{"trigger":"x","continuationCommand":{"innertubeCommand":{"commandMetadata":{},"continuationCommand":{"token":"$token","request":"CONTINUATION_REQUEST_TYPE_BROWSE"}}}}}"""
        val first = JsonParser.parseString("""{"contents":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[${card("a", "VIDEO")},${card("b", "SHORT")},${next("OWN")}]}},${next("RECOMMENDED")}]}}}""").asJsonObject
        assertEquals("OWN", YouTubeLists.playlistContinuationIn(first))
        assertEquals(listOf("a" to false, "b" to true), YouTubeLists.videosIn(first, allShorts = true).map { it.episode.title to it.short })
        assertEquals("elsewhere as before", listOf("a"), YouTubeLists.videosIn(first).map { it.episode.title })
        fun later(more: String) = JsonParser.parseString("""{"contents":{},"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${card("c", "VIDEO")}$more]}}]}""").asJsonObject
        assertEquals("THIRD", YouTubeLists.playlistContinuationIn(later("," + next("THIRD"))))
        assertNull(YouTubeLists.playlistContinuationIn(later("")))
    }

    /** Under a whole playlist YouTube has a continuation that brings recommendations. */
    @Test fun shortPlaylistHasNoNextPage() {
        assertEquals("EMPTY", YouTubeLists.continuationIn(saved("playlist_short")))
        assertNull(YouTubeLists.playlistContinuationIn(saved("playlist_short")))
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

    @Test fun homeFiltersHaveTheirTokens() {
        val chips = YouTubeLists.chipsIn(saved("home_chips"))
        assertEquals("TOKEN_1", chips["Podcasts"])
        assertEquals("TOKEN_3", chips["Music"])
        assertEquals("TOKEN_9", chips["Live"])
        assertFalse("the chosen one has none", chips.containsKey("All"))
        assertEquals(12, chips.size)
    }

    /** The Library's chips: "Recently added" opens a sheet and has no params, the others read the same list with theirs. */
    @Test fun libraryFiltersHaveTheirParams() {
        fun chip(text: String, tap: String) = """{"chipViewModel":{"text":"$text","tapCommand":$tap}}"""
        fun reads(params: String) = """{"innertubeCommand":{"browseEndpoint":{"browseId":"FEplaylist_aggregation","params":"$params"}}}"""
        val answer = JsonParser.parseString("""{"header":{"chipBarViewModel":{"chips":[
            ${chip("Recently added", """{"innertubeCommand":{"showSheetCommand":{}}}""")},
            ${chip("Playlists", reads("AAA%3D%3D"))},
            ${chip("Music", reads("BBB%3D%3D"))}
        ]}}}""")
        assertEquals(mapOf("Playlists" to "AAA%3D%3D", "Music" to "BBB%3D%3D"), YouTubeLists.playlistFiltersIn(answer))
        assertTrue(YouTubeLists.playlistFiltersIn(saved("playlists")).isEmpty())
    }

    @Test fun libraryOrdersWithSlovakLetters() {
        fun p(id: String, title: String, owner: YtChannelRef? = null) = YtPlaylist(id, title, null, null, owner = owner)
        val all = listOf(
            p("a", "Šport", YtChannelRef("", "X")), p("b", "Cesta"), p(YtPlaylist.LIKED, "Páči sa mi to"),
            p("c", "Čaj"), p("d", "Sen"), p(YtPlaylist.WATCH_LATER, "Pozrieť neskôr")
        )
        fun titles(o: LibraryOrder) = libraryOrder(all, o).map { it.title }
        // as YouTube gave them
        assertEquals(all.map { it.title }, titles(LibraryOrder.RECENT))
        assertEquals(listOf("Cesta", "Čaj", "Páči sa mi to", "Pozrieť neskôr", "Sen", "Šport"), titles(LibraryOrder.A_Z))
        assertEquals(listOf("Šport", "Sen", "Pozrieť neskôr", "Páči sa mi to", "Čaj", "Cesta"), titles(LibraryOrder.Z_A))
    }

    @Test fun filterPageGivesVideosAndTheNextPage() {
        val page = saved("chip_page")
        assertEquals(3, YouTubeLists.videosIn(page).size)
        assertEquals("TOKEN_13", YouTubeLists.continuationIn(page))
    }

    @Test
    fun `a Short to start on signed out comes with the token for the ones after it`() {
        val answer = JsonParser.parseString("""{"replacementEndpoint":{"reelWatchEndpoint":{"videoId":"abc123"}},"sequenceContinuation":"SEQ_1"}""")
        val short = YouTubeLists.shortsStartIn(answer)!!
        assertEquals("https://www.youtube.com/watch?v=abc123", short.episode.url)
        assertEquals("SEQ_1", short.sequence)
        assertTrue(short.short)
        assertEquals("", short.episode.title)
        assertEquals("https://i.ytimg.com/vi/abc123/oar2.jpg", short.tall)
        assertNull(YouTubeLists.shortsStartIn(JsonParser.parseString("""{"replacementEndpoint":{"reelWatchEndpoint":{"videoId":"abc123"}}}""")))
    }

    @Test fun bellCountIsReadFromItsAction() {
        assertEquals(3, YouTubeLists.unseenIn(JsonParser.parseString("""{"actions":[{"updateNotificationsUnseenCountAction":{"unseenCount":3,"timeoutMs":1800000}}]}""")))
        assertEquals(0, YouTubeLists.unseenIn(JsonParser.parseString("""{"actions":[{"updateNotificationsUnseenCountAction":{"timeoutMs":1800000}}]}""")))
        assertEquals(0, YouTubeLists.unseenIn(JsonParser.parseString("""{}""")))
    }

    /** The bell's page: a video, a Short and a message that isn't "X uploaded: Y". */
    @Test fun noticesAreReadWithWhoAndWhatTheyOpen() {
        fun notice(id: String, message: String, endpoint: String, read: Boolean) = """{"notificationRenderer":{"notificationId":"$id",
            "thumbnail":{"thumbnails":[{"url":"https://a/small","width":48},{"url":"https://a/big","width":96}]},
            "videoThumbnail":{"thumbnails":[{"url":"https://v/pic","width":240}]},
            "shortMessage":{"simpleText":"$message"},"sentTimeText":{"simpleText":"pred 5 dňami"},"read":$read,
            "navigationEndpoint":{"commandMetadata":{},$endpoint}}}"""
        val answer = JsonParser.parseString("""{"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{"sections":[{"multiPageMenuNotificationSectionRenderer":{"items":[
            ${notice("n1", "Aktuality.sk uploaded: Tisícové platby", """"watchEndpoint":{"videoId":"VIDEO000001"}""", false)},
            ${notice("n2", "Denník N uploaded: Revízor", """"reelWatchEndpoint":{"videoId":"SHORT000001"}""", true)},
            ${notice("n3", "Someone liked your comment", """"browseEndpoint":{"browseId":"x"}""", false)}
        ]}}]}}}}]}""")
        val list = YouTubeLists.noticesIn(answer)
        assertEquals(listOf("n1", "n2", "n3"), list.map { it.id })
        with(list[0]) {
            assertEquals("Aktuality.sk", who); assertEquals("Nové video: Tisícové platby", text); assertEquals("pred 5 dňami", ago)
            assertEquals("https://a/big", avatar); assertEquals("https://v/pic", picture)
            assertFalse(read); assertEquals("VIDEO000001", video); assertFalse(short)
        }
        assertEquals("SHORT000001", list[1].video); assertTrue(list[1].short); assertTrue(list[1].read)
        with(list[2]) { assertNull(who); assertEquals("Someone liked your comment", text); assertNull(video); assertNull(YouTubeLists.foundIn(this)) }
        assertEquals("Tisícové platby", YouTubeLists.foundIn(list[0])!!.episode.title)
        assertTrue(YouTubeLists.foundIn(list[1])!!.short)
    }

    @Test fun noticeHeadingsGoByHowLongAgo() {
        assertEquals("Dnes", YouTubeLists.noticeHeading("pred 5 sekundami"))
        assertEquals("Dnes", YouTubeLists.noticeHeading("pred 3 minútami"))
        assertEquals("Dnes", YouTubeLists.noticeHeading("pred 2 hodinami"))
        assertEquals("Tento týždeň", YouTubeLists.noticeHeading("pred 5 dňami"))
        assertEquals("Tento týždeň", YouTubeLists.noticeHeading("pred 1 dňom"))
        assertEquals("Staršie", YouTubeLists.noticeHeading("pred 10 dňami"))
        assertEquals("Staršie", YouTubeLists.noticeHeading("pred 2 týždňami"))
        assertEquals("Staršie", YouTubeLists.noticeHeading("pred 3 mesiacmi"))
    }

    private val cardsPage = JsonParser.parseString("""{"items":[
        {"videoCardRenderer":{"videoId":"vid1","title":{"runs":[{"text":"Game one"}]},
          "bylineText":{"runs":[{"text":"Asimister","navigationEndpoint":{"browseEndpoint":{"browseId":"UCaaa","canonicalBaseUrl":"/@Asimister"}}}]},
          "metadataText":{"simpleText":"110 tis. zhliadnutí · pred 4 dňami"},"lengthText":{"simpleText":"31:57"},
          "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"simpleText":"31:57"},"style":"DEFAULT"}}]}},
        {"videoCardRenderer":{"videoId":"vid2","title":{"simpleText":"Live now"},
          "bylineText":{"runs":[{"text":"Streamer","navigationEndpoint":{"browseEndpoint":{"browseId":"UCbbb"}}}]},
          "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"simpleText":"NAŽIVO"},"style":"LIVE"}}]}},
        {"gridVideoRenderer":{"videoId":"vid3","title":{"runs":[{"text":"Hype one"}]},
          "shortBylineText":{"runs":[{"text":"EXACT","navigationEndpoint":{"browseEndpoint":{"browseId":"UCccc"}}}]},
          "thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"text":{"simpleText":"19:22"},"style":"DEFAULT"}}]}},
        {"gameCardRenderer":{"game":{"gameDetailsRenderer":{"title":{"simpleText":"Roblox"}}}}}
    ]}""")

    /** The cards of Hry and Hype are read only when asked for: every other list stays as it was. */
    @Test fun cardsAreReadOnlyWhenAskedFor() {
        assertTrue(YouTubeLists.videosIn(cardsPage).isEmpty())
        val v = YouTubeLists.videosIn(cardsPage, cards = true)
        assertEquals(listOf("vid1", "vid2", "vid3"), v.map { it.episode.url.substringAfter("v=") })
        assertEquals("Game one", v[0].episode.title)
        assertEquals("Asimister", v[0].channel)
        assertEquals("UCaaa", v[0].from?.id)
        assertEquals(31 * 60 + 57, v[0].episode.durationSeconds)
        assertEquals("110 tis. zhliadnutí · pred 4 dňami", v[0].facts)
        assertEquals("pred 4 dňami", v[0].published)
        assertFalse(v[0].live)
        // live by the overlay's style code, not by its words
        assertTrue(v[1].live)
        assertEquals("Live now", v[1].episode.title)
        // a grid card has the channel and the length only
        assertEquals("EXACT", v[2].channel)
        assertEquals(19 * 60 + 22, v[2].episode.durationSeconds)
        assertNull(v[2].facts)
    }

    @Test fun hypeShelvesKeepTheirTitlesAndRankOrder() {
        fun grid(id: String) = """{"gridVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"T $id"}]},"shortBylineText":{"runs":[{"text":"C","navigationEndpoint":{"browseEndpoint":{"browseId":"UCx"}}}]}}}"""
        val answer = JsonParser.parseString("""{"contents":[
            {"shelfRenderer":{"title":{"simpleText":"100 naj"},"content":{"horizontalListRenderer":{"items":[${grid("a1")},${grid("a2")},${grid("a3")}]}}}},
            {"shelfRenderer":{"title":{"simpleText":"Hry"},"content":{"horizontalListRenderer":{"items":[${grid("b1")},${grid("b2")}]}}}},
            {"shelfRenderer":{"title":{"simpleText":"Empty"},"content":{"horizontalListRenderer":{"items":[]}}}}
        ]}""")
        val shelves = YouTubeLists.hypeIn(answer)
        assertEquals(listOf("100 naj", "Hry"), shelves.map { it.title })
        assertEquals(listOf("a1", "a2", "a3"), shelves[0].videos.map { it.episode.url.substringAfter("v=") })
        assertEquals(listOf("b1", "b2"), shelves[1].videos.map { it.episode.url.substringAfter("v=") })
    }

    @Test fun chartsAreYouTubesOwnPlaylistsUnderTheirHeadings() {
        assertEquals(listOf("Denné rebríčky", "Týždenné rebríčky", "Týždenné rebríčky"), YtCharts.map { it.heading })
        assertEquals("YouTube Charts", YtCharts.first().playlist.owner?.name)
    }
}
