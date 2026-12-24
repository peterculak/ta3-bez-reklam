package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A channel on YouTube. [id] ("UC…") is empty for one known only by its [address] until its page is opened. */
data class YtChannelRef(val id: String, val name: String, val handle: String = "", val avatar: String? = null) {
    val address: String get() = when {
        handle.startsWith("http") -> handle
        handle.isNotBlank() -> "https://www.youtube.com/$handle"
        else -> "https://www.youtube.com/channel/$id"
    }
    /** "@PortalMarker", from whichever form the address has. */
    val at: String get() = AT.find(java.net.URLDecoder.decode(handle, "UTF-8"))?.value?.lowercase().orEmpty()

    private companion object { val AT = Regex("""@[^/?\s]+""") }
}

/** A channel's own page. */
data class YtChannelInfo(val ref: YtChannelRef, val banner: String?, val subscribers: String?, val hasStreams: Boolean)

/** The user's own lists of videos; both need the sign-in. */
enum class YtFeed(val label: String, internal val browseId: String, internal val chip: String? = null) {
    HOME("Domov", "FEwhat_to_watch"), SUBSCRIPTIONS("Odbery", "FEsubscriptions"),
    MUSIC("Hudba", "FEwhat_to_watch", "Music"), LIVE("Naživo", "FEwhat_to_watch", "Live"), PODCASTS("Podcasty", "FEwhat_to_watch", "Podcasts")
}

/** Who is signed in. */
data class YtAccount(val name: String, val handle: String, val avatar: String?)

/** One day of what was watched on YouTube; [day] is null when its heading can't be read. The next page may go on with the same day. */
/**
 * One of YouTube's notifications (the bell). [who] is the channel when the message says "X uploaded: Title", else null;
 * [video] is what it opens (a Short when [short]), null when it opens nothing we play.
 */
data class YtNotice(
    val id: String, val who: String?, val text: String, val ago: String, val avatar: String?, val picture: String?,
    val read: Boolean, val video: String?, val short: Boolean
)

data class YtDay(val day: LocalDate?, val videos: List<FoundVideo>, val shorts: List<FoundVideo>)

/** What was watched on YouTube, newest first; [more] brings the next page, null at the end. */
/** Some Shorts of YouTube's endless list and the token for the next page; null at its end. */
class YtShortsPage(val shorts: List<FoundVideo>, val next: String?)

class YtHistoryPage(val days: List<YtDay>, val more: (suspend () -> YtHistoryPage)?)

/** A playlist in the user's library. [owner]: whose it is when they only saved it; null for their own, which say [privacy] (null when unknown). */
data class YtPlaylist(
    val id: String, val title: String, val count: Int?, val picture: String?, val owner: YtChannelRef? = null, val privacy: YtPrivacy? = null
) {
    /** The grey line under its name in the Library, as YouTube's: "Súkromné · Playlist", "<owner> · Playlist"; Watch Later and Liked only "Súkromné". */
    val kind: String get() = when {
        id == WATCH_LATER || id == LIKED -> YtPrivacy.PRIVATE.label
        owner != null -> "${owner.name} · Playlist"
        privacy != null -> "${privacy.label} · Playlist"
        else -> "Playlist"
    }

    companion object {
        const val WATCH_LATER = "WL"
        const val LIKED = "LL"
    }
}

/** One of YouTube's own playlists in Rebríčky → Hudba, standing under [heading]. */
data class YtChart(val heading: String, val playlist: YtPlaylist)

/** YouTube Charts' playlists in the order Rebríčky → Hudba shows them; they are not among the user's own. */
val YtCharts: List<YtChart> = YtChannelRef("", "YouTube Charts").let { by ->
    fun chart(heading: String, id: String, title: String) = YtChart(heading, YtPlaylist(id, title, null, null, owner = by))
    listOf(
        chart("Denné rebríčky", "PL4fGSI1pDJn6t3TXLGiiJdD-sZbrG3tG0", "Najlepšie hudobné videá dňa"),
        chart("Týždenné rebríčky", "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i", "100 naj skladieb na svete"),
        chart("Týždenné rebríčky", "PL4fGSI1pDJn5kI81J1fYWK5eZRl1zJ5kM", "100 najlepších hudobných videí")
    )
}

/** A category of Rebríčky → Hype with its videos in the order of their rank. */
data class YtShelf(val title: String, val videos: List<FoundVideo>)

/** A playlist a video can be saved to, as YouTube's Save sheet lists it: [privacy] is PRIVATE, UNLISTED or PUBLIC; [has]: the video is in it. */
data class YtSaveTarget(val id: String, val title: String, val privacy: String, val has: Boolean)

/** Who can see a new playlist, as YouTube's "Set visibility" says it; [key] is youtube.com's word. */
enum class YtPrivacy(val key: String, val label: String, val line: String) {
    PUBLIC("PUBLIC", "Verejné", "Ktokoľvek ho môže vyhľadať a pozrieť"),
    UNLISTED("UNLISTED", "Nezaradené", "Ktokoľvek s odkazom ho môže pozrieť"),
    PRIVATE("PRIVATE", "Súkromné", "Môžete ho pozrieť iba vy");
    companion object {
        fun of(key: String): YtPrivacy = entries.firstOrNull { it.key == key } ?: PRIVATE
        /** What a playlist's first line says, in English or Slovak ("Private", "Súkromné"); null for anything else, such as a channel's name. */
        fun ofWord(word: String?): YtPrivacy? = entries.firstOrNull { it.key.equals(word, true) || it.label.equals(word, true) }
    }
}

/** Which of a channel's videos: [tab] is [YouTubeChannel.tab]. */
enum class YtPart(val label: String, val tab: String, internal val params: String) {
    VIDEOS("Videá", "videos", "EgZ2aWRlb3PyBgQKAjoA"), STREAMS("Živé", "streams", "EgdzdHJlYW1z8gYECgJ6AA==")
}

/** Whether this download rule takes its videos from [ref]. */
internal fun YouTubeChannel.isOf(ref: YtChannelRef): Boolean =
    if (channelId.isNotBlank() && ref.id.isNotBlank()) channelId == ref.id
    else YtChannelRef("", "", channelUrl).at.let { it.isNotEmpty() && it == ref.at } || ref.id.isNotBlank() && channelUrl.contains(ref.id)

/** What youtube.com's page of a video shows under its title, and the videos it lists next to it. */
data class YtWatchFacts(
    val handle: String?, val channelId: String?, val avatar: String?, val views: String?, val likes: String?, val ago: String?,
    val related: List<FoundVideo>
)

/** The grey part of the line under a video's title. */
internal fun YtWatchFacts.grey(): String = listOfNotNull(views, likes?.let { "$it páči sa mi" }, ago).joinToString(" ")

/** The sign-in isn't there or has stopped working. */
class SignedOutException : Exception("Not signed in to YouTube")

/** Lists read the way youtube.com itself reads them: the user's own with [YouTubeAccount], a channel's without it. */
object YouTubeLists {
    private const val TAG = "YouTubeLists"
    private const val CLIENT = "2.20261217.11.00"
    /** Enough for a couple of thousand channels followed. */
    private const val MAX_PAGES = 30

    // the sign-in goes to youtube.com only, never along to another address
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val gson = Gson()

    /** The tokens of Home's filters (its chips) from the last read of Home's first page. */
    @Volatile private var chips: Map<String, String> = emptyMap()

    /** Whether [feed] can be read: not a filter, or one Home's last answer had. */
    fun has(feed: YtFeed): Boolean = feed.chip == null || chips.containsKey(feed.chip)

    suspend fun feed(feed: YtFeed): FoundPage {
        val chip = feed.chip
        if (chip == null) {
            val answer = ask("browse", mapOf("browseId" to feed.browseId), own = true)
            if (feed == YtFeed.HOME) chips = chipsIn(answer)
            return page(answer, own = true, channel = null)
        }
        if (chips[chip] == null) feed(YtFeed.HOME)
        val token = chips[chip] ?: return FoundPage(emptyList(), null)
        val page = page(ask("browse", mapOf("continuation" to token), own = true), own = true, channel = null)
        AppLogger.d(TAG, "Filter $chip: ${page.videos.size} videos on the first page, more=${page.more != null}")
        return page
    }

    /** Home's filters: the chip's words → the token that reads its list; only chips that have one. */
    internal fun chipsIn(answer: JsonElement): Map<String, String> {
        val found = LinkedHashMap<String, String>()
        for (c in all(answer, "chipCloudChipRenderer")) {
            val label = c.at("text").words() ?: continue
            val token = find(c, "continuationCommand")?.at("token")?.text ?: continue
            found.putIfAbsent(label, token)
        }
        return found
    }

    /** Every channel the user follows. */
    suspend fun subscriptions(): List<YtChannelRef> {
        val all = LinkedHashMap<String, YtChannelRef>()
        var answer = ask("browse", mapOf("browseId" to "FEchannels"), own = true)
        repeat(MAX_PAGES) {
            for (c in channelsIn(answer)) all.putIfAbsent(c.id, c)
            answer = ask("browse", mapOf("continuation" to (continuationIn(answer) ?: return all.values.toList())), own = true)
        }
        return all.values.toList()
    }

    /**
     * The channels in YouTube's guide (the side list), in its order, each with whether YouTube shows the blue dot of new videos
     * beside it. That is how Odbery's row of pictures knows which channels have something new.
     */
    suspend fun guideChannels(): List<Pair<String, Boolean>> = guideChannelsIn(ask("guide", emptyMap(), own = true))

    internal fun guideChannelsIn(answer: JsonElement): List<Pair<String, Boolean>> {
        val channels = LinkedHashMap<String, Boolean>()
        // also the entries inside the collapsed "show more": walk goes into them by itself
        walk(answer) { key, v ->
            if (key != "guideEntryRenderer") return@walk false
            val id = v.at("navigationEndpoint", "browseEndpoint", "browseId")?.text
            if (id != null && id.startsWith("UC")) channels.putIfAbsent(id, v.at("presentationStyle")?.text == "GUIDE_ENTRY_PRESENTATION_STYLE_NEW_CONTENT")
            true
        }
        return channels.map { it.key to it.value }
    }

    /** How many notifications YouTube's bell says are new. */
    suspend fun unseenNotices(): Int = unseenIn(ask("notification/get_unseen_count", emptyMap(), own = true, hl = "sk"))

    /** The notifications of the bell's page, newest first; one page of them is enough. */
    suspend fun notices(): List<YtNotice> = noticesIn(ask(
        "notification/get_notification_menu", mapOf("notificationsMenuRequestType" to "NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX"), own = true, hl = "sk"
    ))

    internal fun unseenIn(answer: JsonElement): Int =
        find(answer, "updateNotificationsUnseenCountAction")?.at("unseenCount")?.text?.toIntOrNull() ?: 0

    /** YouTube's message is English even asked in Slovak. */
    private val UPLOADED = Regex("""^(.+?) uploaded: (.+)$""")
    internal const val NEW_VIDEO = "Nové video: "

    internal fun noticesIn(answer: JsonElement): List<YtNotice> = all(answer, "notificationRenderer").mapNotNull { n ->
        val message = n.get("shortMessage").words() ?: return@mapNotNull null
        val up = UPLOADED.find(message)
        val reel = find(n.get("navigationEndpoint"), "reelWatchEndpoint")
        val video = (reel ?: find(n.get("navigationEndpoint"), "watchEndpoint"))?.at("videoId")?.text
        val text = if (up != null) NEW_VIDEO + up.groupValues[2] else message
        YtNotice(
            n.at("notificationId")?.text ?: "${video.orEmpty()}:$text", up?.groupValues?.get(1), text, n.get("sentTimeText").words().orEmpty(),
            pictureIn(n.at("thumbnail", "thumbnails")), pictureIn(n.at("videoThumbnail", "thumbnails")),
            n.at("read")?.text == "true", video, reel != null
        )
    }

    /** The video (or Short) a notice opens, as the lists carry one; null when it opens none. */
    fun foundIn(n: YtNotice): FoundVideo? {
        val id = n.video ?: return null
        val from = n.who?.let { YtChannelRef("", it, avatar = n.avatar) }
        val found = video(id, n.text.removePrefix(NEW_VIDEO), from, null, 0, false) ?: return null
        return if (n.short) found.copy(short = true, tall = "https://i.ytimg.com/vi/$id/oar2.jpg") else found
    }

    /** The heading a notice stands under: what came minutes or hours ago is today's, up to a week ago this week's, the rest older. */
    internal fun noticeHeading(ago: String): String {
        val (count, unit) = Regex("""(\d+)\s+(\p{L}+)""").find(ago)?.destructured?.let { (n, u) -> (n.toIntOrNull() ?: 0) to u.lowercase() } ?: (0 to "")
        return when {
            unit.startsWith("sekund") || unit.startsWith("min") || unit.startsWith("hod") -> "Dnes"
            (unit.startsWith("deň") || unit.startsWith("dň") || unit.startsWith("dní")) && count <= 7 -> "Tento týždeň"
            else -> "Staršie"
        }
    }

    suspend fun account(): YtAccount =
        accountIn(ask("account/account_menu", emptyMap(), own = true)) ?: throw java.io.IOException("YouTube didn't say who is signed in")

    /** What the user watched on YouTube itself. What this app plays isn't there: it plays signed out. */
    suspend fun history(): YtHistoryPage = historyPage(ask("browse", mapOf("browseId" to "FEhistory"), own = true))

    private fun historyPage(answer: JsonObject): YtHistoryPage {
        val next = continuationIn(answer)
        return YtHistoryPage(daysIn(answer, LocalDate.now()), if (next == null) null else suspend {
            historyPage(ask("browse", mapOf("continuation" to next), own = true))
        })
    }

    /** The tokens of the Library's filters (its chips) from the last read of the list: the chip's words → its params. */
    @Volatile private var playlistFilters: Map<String, String> = emptyMap()

    /** The user's playlists and those they saved, with Pozrieť neskôr and Páči sa mi to among them. */
    suspend fun playlists(): List<YtPlaylist> = playlistsRead(null)

    /** The playlists YouTube takes for music (the Library's "Music" filter); none when it has no such filter. */
    suspend fun musicPlaylists(): List<YtPlaylist> {
        // the filters come with the plain list's first page
        if (playlistFilters["Music"] == null) ask("browse", mapOf("browseId" to "FEplaylist_aggregation"), own = true).let { playlistFilters = playlistFiltersIn(it) }
        val params = playlistFilters["Music"] ?: return emptyList()
        return playlistsRead(params)
    }

    private suspend fun playlistsRead(params: String?): List<YtPlaylist> {
        val all = LinkedHashMap<String, YtPlaylist>()
        var answer = ask("browse", buildMap { put("browseId", "FEplaylist_aggregation"); if (params != null) put("params", params) }, own = true)
        if (params == null) playlistFilters = playlistFiltersIn(answer)
        repeat(MAX_PAGES) {
            for (p in playlistsIn(answer)) all.putIfAbsent(p.id, p)
            answer = ask("browse", mapOf("continuation" to (continuationIn(answer) ?: return all.values.toList())), own = true)
        }
        return all.values.toList()
    }

    /** The Library's filters: the chip's words → the params that read its list; only chips that have them ("Recently added" opens a sheet). */
    internal fun playlistFiltersIn(answer: JsonElement): Map<String, String> {
        val found = LinkedHashMap<String, String>()
        for (c in all(answer, "chipViewModel")) {
            val label = c.at("text")?.text?.trim()?.ifBlank { null } ?: continue
            val params = find(c.get("tapCommand"), "browseEndpoint")?.at("params")?.text ?: continue
            found.putIfAbsent(label, params)
        }
        return found
    }

    /** The videos of the playlist [id], also [YtPlaylist.WATCH_LATER] and [YtPlaylist.LIKED]. */
    suspend fun playlist(id: String): FoundPage = playlistPage(ask("browse", mapOf("browseId" to "VL$id"), own = true))

    private fun playlistPage(answer: JsonObject): FoundPage {
        val next = playlistContinuationIn(answer)
        return FoundPage(videosIn(answer, allShorts = true), if (next == null) null else suspend {
            playlistPage(ask("browse", mapOf("continuation" to next), own = true))
        })
    }

    /** Hype's categories, each with its videos; asked in Slovak, signed in when signed in. */
    suspend fun hype(): List<YtShelf> = hypeIn(ask("browse", mapOf("browseId" to "FEhype_leaderboard"), own = YouTubeAccount.headers() != null, hl = "sk"))

    internal fun hypeIn(answer: JsonElement): List<YtShelf> = all(answer, "shelfRenderer").mapNotNull { shelf ->
        val title = shelf.get("title").words() ?: return@mapNotNull null
        videosIn(shelf, cards = true).takeIf { it.isNotEmpty() }?.let { YtShelf(title, it) }
    }

    /** The videos of Hry (YouTube's gaming page), in page order; the rows of games and of Playables aren't videos. */
    suspend fun gaming(): FoundPage =
        FoundPage(videosIn(ask("browse", mapOf("browseId" to "FEgaming_destination"), own = YouTubeAccount.headers() != null, hl = "sk"), cards = true), null)

    /** A picture from [address], read without the sign-in. */
    internal suspend fun picture(address: String): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(address).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code} for a picture")
            r.body?.bytes()?.takeIf { it.isNotEmpty() } ?: throw java.io.IOException("An empty picture")
        }
    }

    /** [ref]'s page with its newest videos. */
    suspend fun channel(ref: YtChannelRef): Pair<YtChannelInfo, FoundPage> {
        val id = ref.id.ifBlank { idOf(ref.address) }
        val answer = ask("browse", mapOf("browseId" to id, "params" to YtPart.VIDEOS.params))
        val info = infoIn(answer, ref.copy(id = id))
        return info to page(answer, own = false, channel = info.ref)
    }

    suspend fun videos(ref: YtChannelRef, part: YtPart): FoundPage =
        page(ask("browse", mapOf("browseId" to ref.id, "params" to part.params)), own = false, channel = ref)

    /**
     * The recommendations pulled down for new ones. YouTube often answers with nearly the list it gave before, so what
     * wasn't in [seen] comes first, from its next pages too when the first has little of it.
     */
    suspend fun newRecommendations(seen: List<FoundVideo>): FoundPage {
        val old = seen.map { it.episode.url }.toSet()
        var page = feed(YtFeed.HOME)
        var all = page.videos
        repeat(MORE_FOR_NEW) {
            if (all.count { it.episode.url !in old } >= ENOUGH_NEW) return@repeat
            page = (page.more ?: return@repeat)()
            all = (all + page.videos).distinctBy { it.episode.url }
        }
        AppLogger.d(TAG, "Recommendations again: ${all.count { it.episode.url !in old }} of ${all.size} not shown before")
        return FoundPage(newFirst(all, old), page.more)
    }

    /** [videos] with those not in [seen] first; the blocks of Shorts stay as far down the list as they were. */
    internal fun newFirst(videos: List<FoundVideo>, seen: Set<String>): List<FoundVideo> =
        videos.partition { it.episode.url !in seen }.run { first + second }.mapIndexed { i, v -> v.copy(shorts = videos[i].shorts) }

    private const val MORE_FOR_NEW = 3
    private const val ENOUGH_NEW = 12

    private suspend fun idOf(address: String): String =
        ask("navigation/resolve_url", mapOf("url" to address)).at("endpoint", "browseEndpoint", "browseId")?.text?.takeIf { it.startsWith("UC") }
            ?: throw Exception("Kanál sa na YouTube nenašiel")

    private fun page(answer: JsonObject, own: Boolean, channel: YtChannelRef?): FoundPage {
        val next = continuationIn(answer)
        return FoundPage(videosIn(answer, channel), if (next == null) null else suspend {
            page(ask("browse", mapOf("continuation" to next), own), own, channel)
        })
    }

    /** YouTube's search filter "Shorts". */
    private const val SHORTS_ONLY = "EgIQCQ=="

    /** The Shorts found for [query] (no sign-in), and the next page of them by [FoundPage.more]. */
    suspend fun searchShorts(query: String): FoundPage = shortsFound(ask("search", mapOf("query" to query, "params" to SHORTS_ONLY)))

    /** Only the Shorts of a search answer (the few ordinary videos among them are left out). */
    internal fun shortsFound(answer: JsonObject): FoundPage {
        val next = continuationIn(answer, "CONTINUATION_REQUEST_TYPE_SEARCH")
        return FoundPage(
            all(answer, "shortsLockupViewModel").mapNotNull(::ofShort).distinctBy { it.episode.url },
            if (next == null) null else suspend { shortsFound(ask("search", mapOf("continuation" to next))) }
        )
    }

    /** The Shorts that YouTube goes on with after the one whose feed gave [sequence] (or after a page's token): endlessly, and not the block's. */
    suspend fun shortsAfter(sequence: String): YtShortsPage =
        shortsIn(ask("reel/reel_watch_sequence", mapOf("sequenceParams" to sequence), own = YouTubeAccount.headers() != null))

    /** The Short to start on when nobody is signed in: what youtube.com/shorts itself asks, with the token its endless list goes on from. */
    suspend fun shortsStart(): FoundVideo =
        shortsStartIn(ask("reel/reel_item_watch", mapOf("inputType" to "REEL_WATCH_INPUT_TYPE_SEEDLESS", "params" to "CA8%3D", "disablePlayerResponse" to true)))
            ?: throw java.io.IOException("YouTube gave no Short to start on")

    /** The first Short of [answer] with the token for the ones after it; null when it has no video or no token. */
    internal fun shortsStartIn(answer: JsonElement): FoundVideo? {
        val id = answer.at("replacementEndpoint", "reelWatchEndpoint", "videoId")?.text ?: return null
        val sequence = answer.at("sequenceContinuation")?.text ?: return null
        // the answer's own picture is a frame from the video's start, so the upright one is used
        return titlelessShort(id, "https://i.ytimg.com/vi/$id/oar2.jpg").copy(sequence = sequence)
    }

    /** A Short known by its id only; the player's look-up gives it a title. */
    private fun titlelessShort(id: String, tall: String) = FoundVideo(
        Episode("", "", url = "https://www.youtube.com/watch?v=$id", showName = "YouTube", thumbnailUrl = YouTubeScraper.thumbnailFor(id)),
        channel = "", short = true, tall = tall
    )

    /**
     * Every entry with a video is a Short; YouTube gives details for only the first of a page, so the others have no title
     * until the player has looked them up. Adverts have no video and are left out.
     */
    internal fun shortsIn(answer: JsonElement): YtShortsPage {
        var adverts = 0
        val shorts = ((answer.at("entries") as? JsonArray) ?: JsonArray()).mapNotNull { entry ->
            val watch = entry.at("command", "reelWatchEndpoint") as? JsonObject
            val id = watch?.at("videoId")?.text
            if (id == null) { adverts++; return@mapNotNull null }
            val about = watch.at("unserializedPrefetchData", "playerResponse", "videoDetails")
            val title = about?.at("title")?.text
            val channelId = about?.at("channelId")?.text
            val author = about?.at("author")?.text
            val tall = pictureIn(watch.at("thumbnail", "thumbnails")) ?: "https://i.ytimg.com/vi/$id/oar2.jpg"
            if (title == null) {
                titlelessShort(id, tall)
            } else {
                video(id, title, if (channelId != null && author != null) YtChannelRef(channelId, author) else null, published = null,
                    seconds = about.at("lengthSeconds")?.text?.toIntOrNull() ?: 0, live = false)?.copy(short = true, tall = tall)
            }
        }
        AppLogger.d(TAG, "Shorts page: ${shorts.size} Shorts, ${shorts.count { it.episode.title.isBlank() }} without title, $adverts adverts")
        return YtShortsPage(shorts, answer.at("continuationEndpoint", "continuationCommand", "token")?.text)
    }

    /**
     * Follows [channelId], or stops following it when not [on], as YouTube's own Subscribe button does. Only an answer that
     * says the channel is now as asked counts.
     */
    suspend fun subscribe(channelId: String, on: Boolean) {
        val answer = ask(
            if (on) "subscription/subscribe" else "subscription/unsubscribe",
            mapOf("channelIds" to listOf(channelId), "params" to (if (on) "EgIIAhgA" else "CgIIAhgA")), own = true
        )
        if (subscribedIn(answer) != on) throw java.io.IOException("YouTube didn't change the subscription")
    }

    /** Whether the channel is followed after a subscribe or unsubscribe, as its answer says; null when it doesn't say. */
    internal fun subscribedIn(answer: JsonElement): Boolean? =
        find(answer, "updateSubscribeButtonAction")?.at("subscribed")?.text?.toBooleanStrictOrNull()

    /** The playlists [videoId] can be saved to, Pozrieť neskôr first, in YouTube's order, and whether it is in each. */
    suspend fun saveTargets(videoId: String): List<YtSaveTarget> =
        saveTargetsIn(ask("playlist/get_add_to_playlist", mapOf("videoIds" to listOf(videoId)), own = true))

    /**
     * Puts [videoId] into the playlist [playlistId], or takes it out when not [on]. Only an answer that says it was done
     * counts. youtube.com's list of playlists says so a little later, not at once (measured 2026-12-21).
     */
    suspend fun setInPlaylist(playlistId: String, videoId: String, on: Boolean) {
        val action = if (on) mapOf("action" to "ACTION_ADD_VIDEO", "addedVideoId" to videoId)
        else mapOf("action" to "ACTION_REMOVE_VIDEO_BY_VIDEO_ID", "removedVideoId" to videoId)
        val answer = ask("browse/edit_playlist", mapOf("playlistId" to playlistId, "actions" to listOf(action)), own = true)
        if (!editedIn(answer)) throw java.io.IOException("YouTube didn't change the playlist")
    }

    /** A new playlist called [title] with [videoId] in it; its id. */
    suspend fun createPlaylist(title: String, privacy: YtPrivacy, videoId: String): String =
        createdIn(ask("playlist/create", mapOf("title" to title, "privacyStatus" to privacy.key, "videoIds" to listOf(videoId)), own = true))
            ?: throw java.io.IOException("YouTube didn't create the playlist")

    internal fun saveTargetsIn(answer: JsonElement): List<YtSaveTarget> = all(answer, "playlistAddToOptionRenderer").mapNotNull { p ->
        val id = p.at("playlistId")?.text ?: return@mapNotNull null
        val title = if (id == YtPlaylist.WATCH_LATER) "Pozrieť neskôr" else p.at("title").words() ?: return@mapNotNull null
        YtSaveTarget(id, title, p.at("privacy")?.text ?: "PRIVATE", p.at("containsSelectedVideos")?.text == "ALL")
    }

    internal fun editedIn(answer: JsonElement): Boolean = answer.at("status")?.text == "STATUS_SUCCEEDED"

    internal fun createdIn(answer: JsonElement): String? = answer.at("playlistId")?.text?.ifBlank { null }

    /** What youtube.com's page of a video says about it, in Slovak; null when it can't be read. Asked once for each video. */
    suspend fun watchFacts(videoId: String): YtWatchFacts? {
        synchronized(factsOf) { factsOf[videoId] }?.let { return it }
        return try {
            watchFactsIn(ask("next", mapOf("videoId" to videoId), own = YouTubeAccount.isSignedIn.value, hl = "sk")).also { synchronized(factsOf) { factsOf[videoId] = it } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { AppLogger.d(TAG, "next $videoId: ${e.message}"); null }
    }

    /** The last 30 videos' facts. */
    private val factsOf = object : LinkedHashMap<String, YtWatchFacts>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, YtWatchFacts>) = size > 30
    }

    internal fun watchFactsIn(answer: JsonElement): YtWatchFacts {
        val owner = find(answer, "videoOwnerRenderer")
        val link = owner?.at("navigationEndpoint", "browseEndpoint")
        val like = find(answer, "likeButtonViewModel")?.let { all(it, "buttonViewModel").firstOrNull() }?.at("title")?.text?.trim()
        return YtWatchFacts(
            handle = link?.at("canonicalBaseUrl")?.text?.takeIf { it.startsWith("/@") }?.removePrefix("/"),
            channelId = link?.at("browseId")?.text?.takeIf { it.startsWith("UC") },
            avatar = pictureIn(owner?.at("thumbnail", "thumbnails")),
            // a video of the last hours has no short form: the whole count says it
            views = find(answer, "videoViewCountRenderer")?.let { it.at("shortViewCount").words() ?: it.at("viewCount").words() },
            // a count ("1,1 mil."), not a word such as "Páči sa mi"
            likes = like?.takeIf { it.firstOrNull()?.isDigit() == true },
            ago = find(answer, "videoPrimaryInfoRenderer")?.at("relativeDateText").words(),
            related = videosIn(answer).filter { !it.short }.map { it.copy(shorts = emptyList(), facts = it.published) }
        )
    }

    private suspend fun ask(what: String, about: Map<String, Any>, own: Boolean = false, hl: String = "en"): JsonObject = withContext(Dispatchers.IO) {
        val account = if (own) YouTubeAccount.headers() ?: throw SignedOutException() else emptyMap()
        val body = mapOf("context" to mapOf("client" to mapOf("clientName" to "WEB", "clientVersion" to CLIENT, "hl" to hl, "gl" to "SK") + (if (own) hereAndNow() else emptyMap()))) + about
        val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/$what?prettyPrint=false")
            .header("Origin", "https://www.youtube.com")
            .header("X-Youtube-Client-Name", "1").header("X-Youtube-Client-Version", CLIENT)
            .apply { account.forEach { (name, value) -> header(name, value) } }
            .post(gson.toJson(body).toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { r ->
            if (own && r.code == 401) throw SignedOutException()
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code} from YouTube ($what)")
            val answer = JsonParser.parseString(r.body?.string().orEmpty()).asJsonObject
            if (own && answer.at("responseContext", "mainAppWebResponseContext", "loggedOut")?.text == "true") throw SignedOutException()
            AppLogger.d(TAG, "$what ${about["browseId"] ?: "more"}: ok")
            answer
        }
    }

    /** So that "Today" in the history is the user's day, not California's. */
    private fun hereAndNow(): Map<String, Any> = ZoneId.systemDefault().let { zone ->
        mapOf("timeZone" to zone.id, "utcOffsetMinutes" to zone.rules.getOffset(java.time.Instant.now()).totalSeconds / 60)
    }

    // ─── Reading the answers ───────────────────────────────────────────────────

    private fun JsonElement.at(vararg path: String): JsonElement? =
        path.fold(this as JsonElement?) { e, key -> (e as? JsonObject)?.get(key) }
    private val JsonElement.text: String? get() = if (isJsonPrimitive) asString else null
    /** YouTube's three ways of writing a text. */
    private fun JsonElement?.words(): String? = this?.let {
        it.at("simpleText")?.text ?: it.at("content")?.text
            ?: (it.at("runs") as? JsonArray)?.joinToString("") { r -> r.at("text")?.text.orEmpty() }
    }?.trim()?.ifBlank { null }

    /** What isn't the page's own list. */
    private val ASIDE = setOf("engagementPanels", "topbar", "frameworkUpdates", "responseContext", "adSlotRenderer", "header")

    /** Goes through [e] in the order it is shown; [visit] returns true for what it has dealt with. */
    private fun walk(e: JsonElement?, visit: (key: String, value: JsonObject) -> Boolean) {
        when (e) {
            is JsonArray -> e.forEach { walk(it, visit) }
            is JsonObject -> for ((key, value) in e.entrySet()) {
                if (key in ASIDE || value is JsonObject && visit(key, value)) continue
                walk(value, visit)
            }
            else -> {}
        }
    }

    /** The first object called [name] anywhere in [e]. */
    private fun find(e: JsonElement?, name: String): JsonObject? = when (e) {
        is JsonArray -> e.firstNotNullOfOrNull { find(it, name) }
        is JsonObject -> e.get(name) as? JsonObject ?: e.entrySet().firstNotNullOfOrNull { find(it.value, name) }
        else -> null
    }

    private fun all(e: JsonElement?, name: String, into: MutableList<JsonObject> = mutableListOf()): List<JsonObject> {
        when (e) {
            is JsonArray -> e.forEach { all(it, name, into) }
            is JsonObject -> e.entrySet().forEach { (k, v) -> if (k == name && v is JsonObject) into.add(v) else all(v, name, into) }
            else -> {}
        }
        return into
    }

    private val LENGTH = Regex("""\d{1,2}(:\d{2}){1,2}""")
    private fun seconds(length: String?): Int = length?.takeIf { LENGTH.matches(it) }?.split(":")?.fold(0) { sum, n -> sum * 60 + n.toInt() } ?: 0
    private val WHEN = Regex("""\bago\b|^Streamed|^Premiered|\bpred\s+\d""", RegexOption.IGNORE_CASE)

    /**
     * [allShorts]: also those that are an item of the list like any other, as in a playlist. [cards]: also the cards of Hry and
     * Hype (videoCardRenderer, gridVideoRenderer); no other list has them, so they are read only when asked for.
     */
    internal fun videosIn(answer: JsonElement, channel: YtChannelRef? = null, allShorts: Boolean = false, cards: Boolean = false): List<FoundVideo> {
        val videos = mutableListOf<FoundVideo>()
        // by how many videos are before them
        val shorts = sortedMapOf<Int, MutableList<FoundVideo>>()
        walk(answer) { key, v ->
            when (key) {
                "lockupViewModel" -> {
                    val short = v.at("contentType")?.text == "LOCKUP_CONTENT_TYPE_SHORT"
                    if (short && allShorts || v.at("contentType")?.text == "LOCKUP_CONTENT_TYPE_VIDEO") ofLockup(v, channel)?.let { videos.add(if (short) it.copy(short = true) else it) }
                    true
                }
                "shortsLockupViewModel" -> { if (channel == null) ofShort(v)?.let { shorts.getOrPut(videos.size) { mutableListOf() }.add(it) }; true }
                "videoRenderer" -> { ofRenderer(v, channel)?.let(videos::add); true }
                "playlistVideoRenderer" -> { ofPlaylist(v)?.let(videos::add); true }
                "videoCardRenderer", "gridVideoRenderer" -> if (cards) { ofCard(v, channel)?.let(videos::add); true } else false
                else -> false
            }
        }
        for ((before, found) in shorts) {
            val i = (before - 1).coerceAtLeast(0)
            if (i < videos.size) videos[i] = videos[i].copy(shorts = (videos[i].shorts + found).distinctBy { it.episode.url })
        }
        return videos.distinctBy { it.episode.url }
    }

    internal fun ofShort(v: JsonObject): FoundVideo? {
        val watch = find(v.get("onTap"), "reelWatchEndpoint")
        val id = watch?.at("videoId")?.text
        return video(id, v.at("overlayMetadata", "primaryText").words(), channel = null, published = null, seconds = 0, live = false)
            ?.copy(sequence = watch?.at("sequenceParams")?.text, short = true, tall = pictureIn(find(v.get("thumbnailViewModel"), "image")?.get("sources") ?: v.at("thumbnail", "sources")) ?: "https://i.ytimg.com/vi/$id/oar2.jpg")
    }

    private fun ofLockup(v: JsonObject, channel: YtChannelRef?): FoundVideo? {
        val about = v.at("metadata", "lockupMetadataViewModel") ?: return null
        val badges = all(v.get("contentImage"), "thumbnailBadgeViewModel")
        val signs = badges.mapNotNull { it.at("text")?.text }
        // by YouTube's codes, not its words: the words come in whichever language was asked for
        val live = badges.any { it.at("badgeStyle")?.text?.contains("LIVE") == true }
        val length = signs.firstOrNull { LENGTH.matches(it) }
        // a video with neither a length nor the live sign hasn't started: a premiere or a stream still to come
        if (length == null && !live && v.at("contentType")?.text == "LOCKUP_CONTENT_TYPE_VIDEO" || v.toString().contains("MEMBERS_ONLY")) return null
        val lines = all(about.at("metadata"), "text").mapNotNull { it.words() }
        val image = all(about.at("image"), "avatarViewModel").firstOrNull()
        val face = pictureIn(image?.at("image", "sources"))
        val from = channel ?: channelAt(about, name = lines.firstOrNull(), avatar = face)
        return video(v.at("contentId")?.text, about.at("title").words(), from, lines.lastOrNull { WHEN.containsMatchIn(it) }, seconds(length), live)
            ?.copy(seen = find(v.get("contentImage"), "thumbnailOverlayProgressBarViewModel")?.at("startPercent").percent())
            // the history names the channel without a link to it; with no picture beside it the first line can be anything
            ?.let { if (from == null && face != null && lines.isNotEmpty()) it.copy(episode = it.episode.copy(showName = lines.first()), channel = lines.first(), avatar = face) else it }
    }

    private fun JsonElement?.percent(): Int? = this?.text?.toDoubleOrNull()?.toInt()?.takeIf { it in 1..100 }

    /** A line of a playlist. Some have no channel. */
    private fun ofPlaylist(v: JsonObject): FoundVideo? {
        if (v.at("isPlayable")?.text == "false" || v.has("upcomingEventData")) return null
        val by = v.get("shortBylineText")
        val length = v.get("lengthText").words()
        val info = (v.at("videoInfo", "runs") as? JsonArray)?.mapNotNull { it.at("text")?.text }.orEmpty()
        return video(
            v.at("videoId")?.text, v.get("title").words(), channelAt(by, by.words(), avatar = null), info.lastOrNull { WHEN.containsMatchIn(it) },
            seconds(length), live = length == null && v.toString().contains("\"LIVE\"")
        )?.copy(
            seen = find(v.get("thumbnailOverlays"), "thumbnailOverlayResumePlaybackRenderer")?.at("percentDurationWatched").percent(),
            short = v.at("navigationEndpoint", "commandMetadata", "webCommandMetadata", "url")?.text?.startsWith("/shorts/") == true
        )
    }

    /** A card of Hry (its views and age in one text, or each in its own) or of Hype (only the channel). */
    private fun ofCard(v: JsonObject, channel: YtChannelRef?): FoundVideo? {
        val by = v.get("bylineText") ?: v.get("shortBylineText")
        val from = channel ?: channelAt(by, by.words(), pictureIn(v.at("channelThumbnail", "thumbnails")))
        val overlay = find(v.get("thumbnailOverlays"), "thumbnailOverlayTimeStatusRenderer")
        val length = v.get("lengthText").words() ?: overlay?.get("text").words()
        // "110 tis. zhliadnutí · pred 4 dňami", shown as it is
        val meta = v.get("metadataText").words()
            ?: listOfNotNull(v.get("shortViewCountText").words(), v.get("publishedTimeText").words()).joinToString(" · ").ifBlank { null }
        return video(
            v.at("videoId")?.text, v.get("title").words(), from, meta?.split(" · ")?.lastOrNull { WHEN.containsMatchIn(it) }, seconds(length),
            // by YouTube's code, not its words
            live = overlay?.at("style")?.text == "LIVE"
        )?.copy(facts = meta)
    }

    private fun ofRenderer(v: JsonObject, channel: YtChannelRef?): FoundVideo? {
        if (v.has("upcomingEventData") || v.toString().contains("MEMBERS_ONLY")) return null
        if (v.at("navigationEndpoint", "commandMetadata", "webCommandMetadata", "url")?.text?.startsWith("/shorts/") == true) return null
        val by = v.get("longBylineText") ?: v.get("ownerText") ?: v.get("shortBylineText")
        val from = channel ?: channelAt(by, by.words(), pictureIn(v.at("channelThumbnailSupportedRenderers", "channelThumbnailWithLinkRenderer", "thumbnail", "thumbnails")))
        val length = v.get("lengthText").words()
        return video(v.at("videoId")?.text, v.get("title").words(), from, v.get("publishedTimeText").words(), seconds(length), live = length == null && v.toString().contains("_LIVE_NOW"))
    }

    private fun video(id: String?, title: String?, channel: YtChannelRef?, published: String?, seconds: Int, live: Boolean): FoundVideo? {
        if (id == null || title == null) return null
        val name = channel?.name.orEmpty()
        return FoundVideo(
            Episode(title, "", url = "https://www.youtube.com/watch?v=$id", showName = name.ifBlank { "YouTube" }, durationSeconds = seconds, thumbnailUrl = YouTubeScraper.thumbnailFor(id)),
            channel = name, published = published, live = live, from = channel
        )
    }

    /** The channel [e] links to. */
    private fun channelAt(e: JsonElement?, name: String?, avatar: String?): YtChannelRef? {
        val link = all(e, "browseEndpoint").firstOrNull { it.at("browseId")?.text?.startsWith("UC") == true } ?: return null
        return YtChannelRef(link.at("browseId")!!.text!!, name ?: return null, link.at("canonicalBaseUrl")?.text.orEmpty().removePrefix("/"), avatar)
    }

    /** The largest of a picture's sizes. */
    private fun pictureIn(sizes: JsonElement?): String? =
        (sizes as? JsonArray)?.maxByOrNull { it.at("width")?.text?.toIntOrNull() ?: 0 }?.at("url")?.text?.let { if (it.startsWith("//")) "https:$it" else it }

    internal fun channelsIn(answer: JsonElement): List<YtChannelRef> {
        val channels = mutableListOf<YtChannelRef>()
        walk(answer) { key, v ->
            if (key != "channelRenderer") return@walk false
            val id = v.at("channelId")?.text
            val name = v.get("title").words()
            if (id != null && name != null) channels += YtChannelRef(
                id, name, v.at("navigationEndpoint", "browseEndpoint", "canonicalBaseUrl")?.text.orEmpty().removePrefix("/"), pictureIn(v.at("thumbnail", "thumbnails"))
            )
            true
        }
        return channels
    }

    internal fun accountIn(answer: JsonElement): YtAccount? {
        val v = find(answer, "activeAccountHeaderRenderer") ?: return null
        return YtAccount(v.get("accountName").words() ?: return null, v.get("channelHandle").words().orEmpty(), pictureIn(v.at("accountPhoto", "thumbnails"))?.let(::larger))
    }

    /** The same picture of a person, large enough for the top of a page: the size is in its address. */
    internal fun larger(avatar: String): String = avatar.replace(Regex("=s\\d+(?=-|$)"), "=s256")

    internal fun daysIn(answer: JsonElement, today: LocalDate): List<YtDay> =
        all(answer, "itemSectionRenderer").mapNotNull { section ->
            val contents = section.get("contents") ?: return@mapNotNull null   // a heading may come before its videos, which are on the next page
            // the Shorts are the day's first block, with no video before them to belong to; now and then one is among the videos
            val (among, videos) = videosIn(contents, allShorts = true).map { it.copy(shorts = emptyList(), facts = it.published) }.partition { it.short }
            val shorts = (all(contents, "shortsLockupViewModel").mapNotNull(::ofShort) + among).distinctBy { it.episode.url }
            if (videos.isEmpty() && shorts.isEmpty()) null
            else YtDay(dayOf(section.at("header", "itemSectionHeaderRenderer", "title").words(), today), videos, shorts)
        }

    private val DAY = DateTimeFormatter.ofPattern("MMM d yyyy", Locale.ENGLISH)

    /** "Today", "Friday", "Dec 13" or "Dec 13, 2025" as a date. */
    internal fun dayOf(heading: String?, today: LocalDate): LocalDate? {
        if (heading == null) return null
        if (heading.equals("Today", true)) return today
        if (heading.equals("Yesterday", true)) return today.minusDays(1)
        DayOfWeek.entries.firstOrNull { it.name.equals(heading, true) }?.let { return today.with(TemporalAdjusters.previous(it)) }
        fun read(text: String) = runCatching { LocalDate.parse(text, DAY) }.getOrNull()
        read(heading.replace(",", ""))?.let { return it }
        // without a year it is the last such day; Feb 29 exists only in some
        return (today.year downTo today.year - 4).firstNotNullOfOrNull { y -> read("$heading $y")?.takeIf { !it.isAfter(today) && it.dayOfMonth.toString() == heading.substringAfter(' ') } }
    }

    internal fun playlistsIn(answer: JsonElement): List<YtPlaylist> {
        val playlists = mutableListOf<YtPlaylist>()
        walk(answer) { key, v ->
            if (key != "lockupViewModel") return@walk false
            val about = v.at("metadata", "lockupMetadataViewModel")
            val id = v.at("contentId")?.text
            val title = about?.at("title").words()
            if (v.at("contentType")?.text == "LOCKUP_CONTENT_TYPE_PLAYLIST" && id != null && title != null) {
                val count = all(v.get("contentImage"), "thumbnailBadgeViewModel").firstNotNullOfOrNull { COUNT.find(it.at("text")?.text.orEmpty()) }
                // the first line is whose it is; for the user's own "Private", "Public" or "Unlisted", with no link
                val first = all(about?.at("metadata"), "text").firstNotNullOfOrNull { it.words() }
                playlists += YtPlaylist(
                    id, when (id) { YtPlaylist.WATCH_LATER -> "Pozrieť neskôr"; YtPlaylist.LIKED -> "Páči sa mi to"; else -> title },
                    count?.value?.substringBefore(' ')?.filter(Char::isDigit)?.let { it.toIntOrNull() ?: 0 },
                    pictureIn(find(v.at("contentImage", "collectionThumbnailViewModel", "primaryThumbnail"), "image")?.get("sources")),
                    owner = channelAt(about?.at("metadata"), first, avatar = null),
                    privacy = YtPrivacy.ofWord(first)
                )
            }
            true
        }
        return playlists
    }

    private val COUNT = Regex("""^([\d.,]+|No) (video|episode|lesson)s?$""")

    /** The next page of a playlist. Under the list is another continuation, of videos YouTube recommends: only the list's own counts. */
    internal fun playlistContinuationIn(answer: JsonObject): String? =
        (answer.get("onResponseReceivedActions") ?: find(answer.get("contents"), "itemSectionRenderer"))?.let(::continuationIn)

    private val SUBSCRIBERS = Regex("""([\d.,]+)\s*(thousand|million)?\s+subscribers?""")

    internal fun infoIn(answer: JsonObject, ref: YtChannelRef): YtChannelInfo {
        val meta = answer.at("metadata", "channelMetadataRenderer")
        val head = find(answer.get("header"), "pageHeaderViewModel")
        val vanity = meta?.at("vanityChannelUrl")?.text?.let { YtChannelRef("", "", it).at }
        val name = meta?.at("title")?.text ?: ref.name
        val subscribers = SUBSCRIBERS.find(head?.at("metadata")?.toString().orEmpty())?.destructured?.let { (n, unit) -> followers(n, unit) }
        return YtChannelInfo(
            ref.copy(
                id = meta?.at("externalId")?.text ?: ref.id, name = name, handle = vanity?.ifBlank { null } ?: ref.handle,
                avatar = pictureIn(meta?.at("avatar", "thumbnails")) ?: ref.avatar
            ),
            banner = pictureIn(find(head?.get("banner"), "image")?.get("sources")),
            subscribers = subscribers,
            hasStreams = all(answer.get("contents"), "tabRenderer").any { it.at("endpoint", "commandMetadata", "webCommandMetadata", "url")?.text?.endsWith("/streams") == true }
        )
    }

    /** "22.7 thousand" as "22,7 tis. odberateľov". */
    internal fun followers(number: String, unit: String): String =
        (if (unit.isBlank()) number.replace(",", " ") else number.replace('.', ',') + if (unit == "million") " mil." else " tis.") + " odberateľov"

    /** What to ask with for the rest of the list; null at its end. */
    internal fun continuationIn(answer: JsonElement, request: String = "CONTINUATION_REQUEST_TYPE_BROWSE"): String? {
        var token: String? = null
        walk(answer) { key, v ->
            if (key != "continuationItemRenderer" && key != "continuationItemViewModel") return@walk false
            // the newer of the two has the command inside another of the same name
            find(v, "continuationCommand")?.let { if (it.has("token")) it else find(it, "continuationCommand") }?.takeIf { it.at("request")?.text == request }?.at("token")?.text?.let { token = it }
            true
        }
        return token
    }
}
