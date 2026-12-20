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
enum class YtFeed(val label: String, internal val browseId: String) {
    HOME("Odporúčané", "FEwhat_to_watch"), SUBSCRIPTIONS("Odbery", "FEsubscriptions")
}

/** Which of a channel's videos: [tab] is [YouTubeChannel.tab]. */
enum class YtPart(val label: String, val tab: String, internal val params: String) {
    VIDEOS("Videá", "videos", "EgZ2aWRlb3PyBgQKAjoA"), STREAMS("Živé", "streams", "EgdzdHJlYW1z8gYECgJ6AA==")
}

/** Whether this download rule takes its videos from [ref]. */
internal fun YouTubeChannel.isOf(ref: YtChannelRef): Boolean =
    if (channelId.isNotBlank() && ref.id.isNotBlank()) channelId == ref.id
    else YtChannelRef("", "", channelUrl).at.let { it.isNotEmpty() && it == ref.at } || ref.id.isNotBlank() && channelUrl.contains(ref.id)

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

    suspend fun feed(feed: YtFeed): FoundPage = page(ask("browse", mapOf("browseId" to feed.browseId), own = true), own = true, channel = null)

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

    private suspend fun ask(what: String, about: Map<String, String>, own: Boolean = false): JsonObject = withContext(Dispatchers.IO) {
        val account = if (own) YouTubeAccount.headers() ?: throw SignedOutException() else emptyMap()
        val body = mapOf("context" to mapOf("client" to mapOf("clientName" to "WEB", "clientVersion" to CLIENT, "hl" to "en", "gl" to "SK"))) + about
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
    private val WHEN = Regex("""\bago\b|^Streamed|^Premiered""", RegexOption.IGNORE_CASE)

    internal fun videosIn(answer: JsonElement, channel: YtChannelRef? = null): List<FoundVideo> {
        val videos = mutableListOf<FoundVideo>()
        // by how many videos are before them
        val shorts = sortedMapOf<Int, MutableList<FoundVideo>>()
        walk(answer) { key, v ->
            when (key) {
                "lockupViewModel" -> { if (v.at("contentType")?.text == "LOCKUP_CONTENT_TYPE_VIDEO") ofLockup(v, channel)?.let(videos::add); true }
                "shortsLockupViewModel" -> { if (channel == null) ofShort(v)?.let { shorts.getOrPut(videos.size) { mutableListOf() }.add(it) }; true }
                "videoRenderer" -> { ofRenderer(v, channel)?.let(videos::add); true }
                else -> false
            }
        }
        for ((before, found) in shorts) {
            val i = (before - 1).coerceAtLeast(0)
            if (i < videos.size) videos[i] = videos[i].copy(shorts = (videos[i].shorts + found).distinctBy { it.episode.url })
        }
        return videos.distinctBy { it.episode.url }
    }

    private fun ofShort(v: JsonObject): FoundVideo? {
        val id = find(v.get("onTap"), "reelWatchEndpoint")?.at("videoId")?.text
        return video(id, v.at("overlayMetadata", "primaryText").words(), channel = null, published = null, seconds = 0, live = false)
            ?.copy(short = true, tall = pictureIn(find(v.get("thumbnailViewModel"), "image")?.get("sources") ?: v.at("thumbnail", "sources")) ?: "https://i.ytimg.com/vi/$id/oar2.jpg")
    }

    private fun ofLockup(v: JsonObject, channel: YtChannelRef?): FoundVideo? {
        val about = v.at("metadata", "lockupMetadataViewModel") ?: return null
        val badges = all(v.get("contentImage"), "thumbnailBadgeViewModel")
        val signs = badges.mapNotNull { it.at("text")?.text }
        if (signs.any { it.equals("upcoming", true) } || v.toString().contains("MEMBERS_ONLY")) return null
        val lines = all(about.at("metadata"), "text").mapNotNull { it.words() }
        val image = all(about.at("image"), "avatarViewModel").firstOrNull()
        val from = channel ?: channelAt(about, name = lines.firstOrNull(), avatar = pictureIn(image?.at("image", "sources")))
        val live = badges.any { it.at("badgeStyle")?.text?.contains("LIVE") == true } || signs.any { it.equals("live", true) }
        val fresh = all(v, "badgeViewModel").any { it.at("badgeText")?.text == "New" }
        return video(v.at("contentId")?.text, about.at("title").words(), from, lines.lastOrNull { WHEN.containsMatchIn(it) }, seconds(signs.firstOrNull { LENGTH.matches(it) }), live, fresh)
    }

    private fun ofRenderer(v: JsonObject, channel: YtChannelRef?): FoundVideo? {
        if (v.has("upcomingEventData") || v.toString().contains("MEMBERS_ONLY")) return null
        if (v.at("navigationEndpoint", "commandMetadata", "webCommandMetadata", "url")?.text?.startsWith("/shorts/") == true) return null
        val by = v.get("longBylineText") ?: v.get("ownerText") ?: v.get("shortBylineText")
        val from = channel ?: channelAt(by, by.words(), pictureIn(v.at("channelThumbnailSupportedRenderers", "channelThumbnailWithLinkRenderer", "thumbnail", "thumbnails")))
        val length = v.get("lengthText").words()
        val fresh = (v.get("badges") as? JsonArray)?.any { it.at("metadataBadgeRenderer", "label")?.text == "New" } == true
        return video(v.at("videoId")?.text, v.get("title").words(), from, v.get("publishedTimeText").words(), seconds(length), live = length == null && v.toString().contains("_LIVE_NOW"), fresh = fresh)
    }

    private fun video(id: String?, title: String?, channel: YtChannelRef?, published: String?, seconds: Int, live: Boolean, fresh: Boolean = false): FoundVideo? {
        if (id == null || title == null) return null
        val name = channel?.name.orEmpty()
        return FoundVideo(
            Episode(title, "", url = "https://www.youtube.com/watch?v=$id", showName = name.ifBlank { "YouTube" }, durationSeconds = seconds, thumbnailUrl = YouTubeScraper.thumbnailFor(id)),
            channel = name, published = published, live = live, from = channel, fresh = fresh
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
    internal fun continuationIn(answer: JsonElement): String? {
        var token: String? = null
        walk(answer) { key, v ->
            if (key != "continuationItemRenderer") return@walk false
            find(v, "continuationCommand")?.takeIf { it.at("request")?.text == "CONTINUATION_REQUEST_TYPE_BROWSE" }?.at("token")?.text?.let { token = it }
            true
        }
        return token
    }
}
