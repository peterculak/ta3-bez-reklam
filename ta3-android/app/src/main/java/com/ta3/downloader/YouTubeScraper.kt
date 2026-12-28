package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonObject
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.concurrent.TimeUnit

/**
 * Scraper for YouTube channels using the public RSS feed for episode listing
 * and NewPipeExtractor for resolving direct audio stream URLs.
 */
object YouTubeScraper {

    private const val TAG = "YouTubeScraper"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var initialized = false

    /**
     * Initialize NewPipeExtractor with our OkHttp-based downloader.
     * Safe to call multiple times — only initializes once.
     */
    fun ensureInitialized() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(DownloaderImpl.getInstance())
                    initialized = true
                    AppLogger.d(TAG, "NewPipe initialized")
                }
            }
        }
    }

    /**
     * Fetch recent videos from a YouTube channel's "Streams" tab.
     * Uses a direct HTML request and extracts video info from ytInitialData.
     * This avoids the RSS feed (which only lists uploaded clips, not live streams).
     */
    private fun todayString(): String {
        val cal = java.util.Calendar.getInstance()
        return "%04d-%02d-%02d".format(
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    private fun parseDurationToSeconds(durationText: String?): Int {
        if (durationText.isNullOrEmpty()) return 0
        val parts = durationText.trim().split(":")
        return when (parts.size) {
            3 -> (parts[0].toIntOrNull() ?: 0) * 3600 + (parts[1].toIntOrNull() ?: 0) * 60 + (parts[2].toIntOrNull() ?: 0)
            2 -> (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
            else -> 0
        }
    }

    suspend fun fetchEpisodes(channel: YouTubeChannel): List<Episode> = withContext(Dispatchers.IO) {
        if (Joj24Scraper.handles(channel)) return@withContext Joj24Scraper.fetchEpisodes(channel)
        val streamsUrl = if (channel.channelId.isNotEmpty()) {
            "https://www.youtube.com/channel/${channel.channelId}/${channel.tab}"
        } else {
            if (channel.channelUrl.endsWith("/${channel.tab}")) {
                channel.channelUrl
            } else {
                "${channel.channelUrl.removeSuffix("/")}/${channel.tab}"
            }
        }
        AppLogger.d(TAG, "Fetching streams HTML: $streamsUrl")

        val request = Request.Builder()
            .url(streamsUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+478")
            .build()
            
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} fetching $streamsUrl")
            response.body?.string() ?: ""
        }
        AppLogger.d(TAG, "fetchEpisodes: channel=${channel.name} today=${todayString()} htmlBytes=${html.length}")

        val episodes = mutableListOf<Episode>()

        // Use indexOf and substring instead of Regex to prevent StackOverflowError on massive HTML strings
        val jsonString = extractYtInitialDataJson(html)
        
        fun resolveRelativeTime(relativeTime: String, videoId: String): String {
            if (relativeTime.isNotBlank()) return relativeTime
            val fromJson = findRelativeTimeInRawJson(jsonString ?: "", videoId)
            if (fromJson.isNotBlank()) return fromJson
            // Last resort: check raw JSON for LIVE_BADGE / isLive near this videoId.
            // A brand-new stream may have no relative-time text yet but will have a live badge.
            // Without this check parseRelativeDate("") returns "1970-01-01" and the episode is silently dropped.
            val anchor = (jsonString ?: "").indexOf("\"videoId\":\"$videoId\"")
            if (anchor != -1) {
                val chunk = (jsonString ?: "").substring(anchor, minOf(anchor + 2000, (jsonString ?: "").length))
                if (chunk.contains("LIVE_BADGE", ignoreCase = true) ||
                    chunk.contains("\"style\":\"LIVE\"", ignoreCase = true) ||
                    chunk.contains("\"isLive\":true", ignoreCase = true)) {
                    AppLogger.d(TAG, "  $videoId: no time text found but LIVE badge detected — treating as today")
                    return "live"
                }
            }
            AppLogger.w(TAG, "  $videoId: no time found anywhere — will resolve to 1970-01-01 and be skipped")
            return ""
        }
        
        if (jsonString != null) {
            val gson = Gson()
            val json = gson.fromJson(jsonString, JsonObject::class.java)
            
            val seenIds = mutableSetOf<String>()
            
            val queue = java.util.LinkedList<com.google.gson.JsonElement>()
            queue.add(json)
            
            while (queue.isNotEmpty()) {
                val element = queue.poll() ?: continue
                if (element.isJsonArray) {
                    element.asJsonArray.forEach { queue.add(it) }
                } else if (element.isJsonObject) {
                    val obj = element.asJsonObject
                    if (obj.has("lockupViewModel")) {
                        if (obj.toString().contains("BADGE_STYLE_TYPE_MEMBERS_ONLY") || obj.toString().contains("Len pre členov")) {
                            AppLogger.d(TAG, "Skipping members-only video (lockupViewModel)")
                            continue
                        }
                        try {
                            val lockup = obj.getAsJsonObject("lockupViewModel")
                            val title = lockup.getAsJsonObject("metadata")
                                .getAsJsonObject("lockupMetadataViewModel")
                                .getAsJsonObject("title")
                                .get("content").asString
                            val url = lockup.getAsJsonObject("rendererContext")
                                .getAsJsonObject("commandContext")
                                .getAsJsonObject("onTap")
                                .getAsJsonObject("innertubeCommand")
                                .getAsJsonObject("commandMetadata")
                                .getAsJsonObject("webCommandMetadata")
                                .get("url").asString
                            
                            var relativeTime = ""
                            try {
                                val rows = lockup.getAsJsonObject("metadata")
                                    .getAsJsonObject("lockupMetadataViewModel")
                                    .getAsJsonObject("metadata")
                                    .getAsJsonObject("contentMetadataViewModel")
                                    .getAsJsonArray("metadataRows")
                                if (rows.size() > 0) {
                                    val parts = rows.get(rows.size() - 1).asJsonObject.getAsJsonArray("metadataParts")
                                    if (parts.size() > 0) {
                                        val textObj = parts.get(parts.size() - 1).asJsonObject.getAsJsonObject("text")
                                        relativeTime = if (textObj.has("content")) textObj.get("content").asString else textObj.get("simpleText").asString
                                    }
                                }
                            } catch (e: Exception) {
                                // Fallback for alternative JSON structures
                                val match = Regex("""\"(?:accessibilityLabel|content|simpleText)\"\s*:\s*\"([^\"]*(?:ago|day|week|month|year|hodin|minút|sekund|deň|dňom|dní|dnem|týždeň|týždň|mesiac|rok|live|naživo|stream|včera|predvčerom)[^\"]*)\"""", RegexOption.IGNORE_CASE).find(lockup.toString())
                                if (match != null) {
                                    relativeTime = match.groupValues[1]
                                }
                            }
                            
                            val videoIdMatch = Regex("""/watch\?v=([^&]+)""").find(url)
                            if (videoIdMatch != null && title.isNotEmpty()) {
                                val videoId = videoIdMatch.groupValues[1]
                                if (!seenIds.contains(videoId)) {
                                    seenIds.add(videoId)
                                    val resolvedTime = resolveRelativeTime(relativeTime, videoId)
                                    val parsedDate = parseRelativeDate(resolvedTime)
                                    val durationSeconds = extractDurationSeconds(obj)
                                    AppLogger.d(TAG, "  lockup videoId=$videoId rawTime='$relativeTime' resolved='$resolvedTime' date=$parsedDate dur=$durationSeconds title='${title.take(60)}'")
                                    episodes.add(
                                        Episode(
                                            title = title,
                                            date = parsedDate,
                                            time = "",
                                            url = "https://www.youtube.com/watch?v=$videoId",
                                            showName = channel.name,
                                            durationSeconds = durationSeconds,
                                            thumbnailUrl = thumbnailFor(videoId)
                                        )
                                    )
                                }
                            }
                        } catch (e: Exception) {}
                    } else if (obj.has("videoWithContextRenderer")) {
                        if (obj.toString().contains("BADGE_STYLE_TYPE_MEMBERS_ONLY") || obj.toString().contains("Len pre členov")) {
                            AppLogger.d(TAG, "Skipping members-only video (videoWithContextRenderer)")
                            continue
                        }
                        try {
                            val renderer = obj.getAsJsonObject("videoWithContextRenderer")
                            val videoId = renderer.get("videoId").asString
                            val title = renderer.getAsJsonObject("headline")
                                .getAsJsonArray("runs").get(0).asJsonObject.get("text").asString

                            var relativeTime = ""
                            try {
                                relativeTime = renderer.getAsJsonObject("publishedTimeText").get("simpleText").asString
                            } catch (e: Exception) {
                                try {
                                    val runs = renderer.getAsJsonObject("publishedTimeText").getAsJsonArray("runs")
                                    var combined = ""
                                    for (i in 0 until runs.size()) {
                                        combined += runs.get(i).asJsonObject.get("text").asString
                                    }
                                    relativeTime = combined
                                } catch (e: Exception) {}
                            }

                            if (videoId.isNotEmpty() && title.isNotEmpty() && !seenIds.contains(videoId)) {
                                seenIds.add(videoId)
                                val resolvedTime = resolveRelativeTime(relativeTime, videoId)
                                val parsedDate = parseRelativeDate(resolvedTime)
                                val durationSeconds = extractDurationSeconds(obj)
                                AppLogger.d(TAG, "  videoWithContext videoId=$videoId rawTime='$relativeTime' resolved='$resolvedTime' date=$parsedDate dur=$durationSeconds title='${title.take(60)}'")
                                episodes.add(
                                    Episode(
                                        title = title,
                                        date = parsedDate,
                                        time = "",
                                        url = "https://www.youtube.com/watch?v=$videoId",
                                        showName = channel.name,
                                        durationSeconds = durationSeconds,
                                        thumbnailUrl = thumbnailFor(videoId)
                                    )
                                )
                            }
                        } catch (e: Exception) {}
                    } else if (obj.has("videoRenderer")) {
                        if (obj.toString().contains("BADGE_STYLE_TYPE_MEMBERS_ONLY") || obj.toString().contains("Len pre členov")) {
                            AppLogger.d(TAG, "Skipping members-only video (videoRenderer)")
                            continue
                        }
                        try {
                            val renderer = obj.getAsJsonObject("videoRenderer")
                            val videoId = renderer.get("videoId").asString
                            val title = renderer.getAsJsonObject("title")
                                .getAsJsonArray("runs").get(0).asJsonObject.get("text").asString
                                
                            var relativeTime = ""
                            try {
                                relativeTime = renderer.getAsJsonObject("publishedTimeText").get("simpleText").asString
                            } catch (e: Exception) {
                                try {
                                    val runs = renderer.getAsJsonObject("publishedTimeText").getAsJsonArray("runs")
                                    var combined = ""
                                    for (i in 0 until runs.size()) {
                                        combined += runs.get(i).asJsonObject.get("text").asString
                                    }
                                    relativeTime = combined
                                } catch (e: Exception) {}
                            }
                            
                            if (videoId.isNotEmpty() && title.isNotEmpty() && !seenIds.contains(videoId)) {
                                seenIds.add(videoId)
                                val resolvedTime = resolveRelativeTime(relativeTime, videoId)
                                val parsedDate = parseRelativeDate(resolvedTime)
                                val durationSeconds = extractDurationSeconds(obj)
                                AppLogger.d(TAG, "  videoRenderer videoId=$videoId rawTime='$relativeTime' resolved='$resolvedTime' date=$parsedDate dur=$durationSeconds title='${title.take(60)}'")
                                episodes.add(
                                    Episode(
                                        title = title,
                                        date = parsedDate,
                                        time = "",
                                        url = "https://www.youtube.com/watch?v=$videoId",
                                        showName = channel.name,
                                        durationSeconds = durationSeconds,
                                        thumbnailUrl = thumbnailFor(videoId)
                                    )
                                )
                            }
                        } catch (e: Exception) {}
                    } else {
                        obj.entrySet().forEach { queue.add(it.value) }
                    }
                }
            }
        } else {
            AppLogger.w(TAG, "ytInitialData not found on streams page — channel=${channel.name}")
        }

        // Channel search results come back in relevance order; show newest first (stable, so same-day items keep YouTube's order).
        val matching = filterByTitle(episodes, channel.titleFilter).sortedByDescending { it.date }
        val todayCount = matching.count { it.date == todayString() }
        AppLogger.d(TAG, "fetchEpisodes done: channel=${channel.name} total=${episodes.size} afterTitleFilter=${matching.size} matchToday=$todayCount today=${todayString()}")
        if (todayCount == 0 && matching.isNotEmpty()) {
            val mostRecent = matching.map { it.date }.filter { it != "1970-01-01" }.maxOrNull() ?: "none"
            AppLogger.w(TAG, "  No episodes match today — most recent date is $mostRecent")
        }
        matching
    }

    /** Drop episodes shorter than [minSeconds]; episodes with unknown duration (0) are kept. */
    /**
     * YouTube serves a picture for every video at a predictable address, so listing it costs no extra request.
     * hqdefault (480 px wide) rather than mqdefault (320 px): the black bars it adds top and bottom are cropped by the card.
     */
    fun thumbnailFor(videoId: String): String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    fun filterByMinDuration(episodes: List<Episode>, minSeconds: Int): List<Episode> =
        if (minSeconds <= 0) episodes else episodes.filter { it.durationSeconds == 0 || it.durationSeconds >= minSeconds }

    /** Keep only episodes whose title contains [filter] (case-insensitive); no filter keeps everything. */
    fun filterByTitle(episodes: List<Episode>, filter: String?): List<Episode> =
        if (filter.isNullOrBlank()) episodes else episodes.filter { it.title.contains(filter, ignoreCase = true) }

    /**
     * Extract ytInitialData JSON from a YouTube channel page.
     * Desktop pages embed raw JSON; mobile pages hex-encode it inside a JS string literal.
     */
    private fun extractYtInitialDataJson(html: String): String? {
        val startMarker = "var ytInitialData = "
        val startIndex = html.indexOf(startMarker)
        if (startIndex == -1) return null

        val jsonStart = startIndex + startMarker.length
        val endMarker = ";</script>"
        val endIndex = html.indexOf(endMarker, jsonStart)
        if (endIndex == -1) return null

        var raw = html.substring(jsonStart, endIndex).trim()
        if (raw.startsWith("'") && raw.endsWith("'")) {
            raw = decodeHexEscapedJsString(raw.substring(1, raw.length - 1))
        }
        return raw
    }

    /** Decode mobile YouTube's `\x7b\x22...` string encoding back to UTF-8 JSON. */
    private fun decodeHexEscapedJsString(encoded: String): String {
        return encoded.replace(Regex("""\\x([0-9a-fA-F]{2})""")) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
    }

    /** Locate published-time text near a video ID inside the raw JSON blob.
     *
     * IMPORTANT: Only search for the `publishedTimeText` field — NOT a generic `"text"` field.
     * The broad pattern previously used here matched channel names (e.g. "Braňo Závodský Naživo"),
     * episode titles, and accessibility labels that happened to contain Slovak/English keywords
     * ("Naživo", "rok", "mesiac", "Stream", etc.). That caused parseRelativeDate to return
     * today's date for all episodes, triggering a mass re-download after every auto-delete.
     */
    private fun findRelativeTimeInRawJson(rawJson: String, videoId: String): String {
        if (rawJson.isBlank()) return ""

        val anchor = rawJson.indexOf("\"videoId\":\"$videoId\"")
        if (anchor == -1) return ""

        val chunk = rawJson.substring(anchor, minOf(anchor + 4000, rawJson.length))

        // Pattern 1: publishedTimeText.simpleText  e.g. {"publishedTimeText":{"simpleText":"Streamed 3 weeks ago"}}
        val simpleTextPattern = Regex(""""publishedTimeText"\s*:\s*\{\s*"simpleText"\s*:\s*"([^"]+)"""")
        simpleTextPattern.find(chunk)?.let { return it.groupValues[1] }

        // Pattern 2: publishedTimeText.runs[]  e.g. {"publishedTimeText":{"runs":[{"text":"Streamed 3 weeks ago"}]}}
        val runsPattern = Regex(""""publishedTimeText"[^}]{0,200}"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"([^"]+)"""")
        runsPattern.find(chunk)?.let { return it.groupValues[1] }

        return ""
    }

    /** The day each video looked up came out (its search result only says "3 months ago"). */
    private val published = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun publishedOn(videoUrl: String): String? = published[videoUrl]

    /** Whose each video looked up is: the list of Shorts doesn't say. */
    private val uploaders = java.util.concurrent.ConcurrentHashMap<String, YtChannelRef>()
    fun uploaderOf(videoUrl: String): YtChannelRef? = uploaders[videoUrl]
    /** Title and length as the player's look-up saw them: the Shorts of YouTube's endless list come without. */
    private val names = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val lengths = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun nameOf(videoUrl: String): String? = names[videoUrl]
    fun lengthOf(videoUrl: String): Int? = lengths[videoUrl]

    /** The subtitles each video looked up offers; they come with it. */
    private val subtitles = java.util.concurrent.ConcurrentHashMap<String, List<Subtitles.Offer>>()
    /** What subtitles a video offers. [fresh]: looked up now, as their addresses stop working after hours. */
    suspend fun subtitlesOf(videoUrl: String, fresh: Boolean = false): List<Subtitles.Offer> = withContext(Dispatchers.IO) {
        if (!fresh) subtitles[videoUrl]?.let { return@withContext it }
        ensureInitialized()
        lookUp(videoUrl)
        subtitles[videoUrl].orEmpty()
    }

    private fun lookUp(videoUrl: String): StreamInfo = StreamInfo.getInfo(ServiceList.YouTube, videoUrl).also { info ->
        subtitles[videoUrl] = info.subtitles.orEmpty().map {
            Subtitles.Offer(it.languageTag, it.isAutoGenerated, it.content.replace(Regex("&fmt=[^&]*"), "") + "&fmt=json3")
        }
        info.name?.takeIf { it.isNotBlank() }?.let { names[videoUrl] = it }
        if (info.duration > 0) lengths[videoUrl] = info.duration.toInt()
        // the storyboards come with it: cinema mode's light is made from them
        youTubeVideoId(videoUrl)?.let { com.ta3.downloader.player.Previews.note(it, info.previewFrames) }
        val id = info.uploaderUrl?.substringAfter("/channel/", "")?.substringBefore('/').orEmpty()
        if (id.isNotBlank() && !info.uploaderName.isNullOrBlank())
            uploaders[videoUrl] = YtChannelRef(id, info.uploaderName, avatar = info.uploaderAvatars.maxByOrNull { it.width }?.url)
        info.uploadDate?.offsetDateTime()?.let {
            published[videoUrl] = it.atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            // a broadcast still on gives the moment it was set up
            if (info.streamType == StreamType.VIDEO_STREAM || info.streamType == StreamType.AUDIO_STREAM) BroadcastTimes.note(videoUrl, slovak(it))
        }
    }

    private val BRATISLAVA = java.time.ZoneId.of("Europe/Bratislava")
    private val DAY_AND_TIME = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.US)
    private fun slovak(at: java.time.OffsetDateTime): String = at.atZoneSameInstant(BRATISLAVA).format(DAY_AND_TIME)

    private val VIDEO_URL = Regex("""https?://(?:(?:www\.|m\.)?youtube\.com/(?:watch\?v=|live/|shorts/)|youtu\.be/)[\w-]{11}.*""")
    internal fun isVideoUrl(url: String): Boolean = VIDEO_URL.matches(url)

    /**
     * When a video came out, from its page: "2026-12-11 12:54" in Slovak time, "" when the page doesn't say. A live
     * broadcast comes out when its recording does; until then the page gives the moment it was set up, which is left out.
     */
    internal fun parseUploaded(videoHtml: String): String {
        fun moment(name: String): java.time.OffsetDateTime? =
            Regex("<meta itemprop=\"$name\" content=\"([^\"]+)\"").find(videoHtml)
                ?.let { runCatching { java.time.OffsetDateTime.parse(it.groupValues[1]) }.getOrNull() }
        val uploaded = moment("uploadDate") ?: return ""
        if (moment("startDate") != null && moment("endDate")?.isAfter(uploaded) != false) return ""
        return slovak(uploaded)
    }

    /** For [BroadcastTimes]: downloads whose video isn't looked up any more. */
    internal suspend fun fetchUploaded(episode: Episode): String {
        val html = BroadcastTimes.page(client, episode.url, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36") ?: return ""
        val uploaded = parseUploaded(html)
        // a consent page, or "confirm you're not a bot": not an answer, ask another time
        if (uploaded.isEmpty() && ("\"playabilityStatus\"" !in html || "not a bot" in html)) throw Exception("not the video's page")
        return uploaded
    }

    /** Searches all of YouTube for videos. Nothing found is an empty page. */
    suspend fun search(query: String): FoundPage = withContext(Dispatchers.IO) {
        ensureInitialized()
        val started = System.currentTimeMillis()
        val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val info = readable { SearchInfo.getInfo(ServiceList.YouTube, handler) }
        if (info.relatedItems.isEmpty()) info.errors.firstOrNull { it !is SearchExtractor.NothingFoundException }?.let { throw it }
        AppLogger.d(TAG, "Search: ${info.relatedItems.size} results in ${System.currentTimeMillis() - started} ms")
        foundPage(handler, info.relatedItems, info.nextPage)
    }

    /** YouTube now and then answers with a page that can't be read, mostly the first time; asked again it is fine. */
    private suspend fun <T> readable(ask: () -> T): T {
        repeat(2) {
            try { return ask() } catch (e: ParsingException) {
                if (e is ContentNotAvailableException) throw e
                AppLogger.w(TAG, "Unreadable answer from YouTube, asking again: ${e.message}")
                kotlinx.coroutines.delay(300)
            }
        }
        return ask()
    }

    private fun foundPage(handler: SearchQueryHandler, items: List<InfoItem>, next: Page?): FoundPage = FoundPage(
        items.filterIsInstance<StreamInfoItem>().mapNotNull(::foundVideo),
        if (!Page.isValid(next)) null else suspend {
            withContext(Dispatchers.IO) {
                val page = readable { SearchInfo.getMoreItems(ServiceList.YouTube, handler, next) }
                foundPage(handler, page.items, page.nextPage)
            }
        }
    )

    /** Null for what nobody can play here: members only, paid, or not out yet. */
    private fun foundVideo(item: StreamInfoItem): FoundVideo? {
        if (item.contentAvailability !in setOf(ContentAvailability.AVAILABLE, ContentAvailability.UNKNOWN)) return null
        val id = item.url.substringAfter("watch?v=", "").take(11).takeIf { it.length == 11 } ?: return null
        val channel = item.uploaderName.orEmpty().trim()
        // a channel of the app's own keeps its key, so its downloads stay together
        val known = CustomChannelManager.getAllYouTubeChannels().firstOrNull { it.channelId.isNotEmpty() && item.uploaderUrl.orEmpty().endsWith(it.channelId) }
        return FoundVideo(
            Episode(
                title = item.name, date = "", url = "https://www.youtube.com/watch?v=$id",
                showName = known?.name ?: channel.ifBlank { "YouTube" },
                durationSeconds = item.duration.coerceAtLeast(0).toInt(), thumbnailUrl = thumbnailFor(id)
            ),
            channel = channel, published = item.textualUploadDate,
            live = item.streamType == StreamType.LIVE_STREAM || item.streamType == StreamType.AUDIO_LIVE_STREAM,
            short = item.isShortFormContent,
            from = item.uploaderUrl?.substringAfter("/channel/", "")?.takeIf { it.startsWith("UC") }
                ?.let { YtChannelRef(it, channel, avatar = item.uploaderAvatars.maxByOrNull { a -> a.width }?.url) }
        )
    }

    /** Why a video or a search failed, for the listener; null when there is nothing more to say than that it did. */
    fun reasonOf(e: Throwable): String? = when (e) {
        is AgeRestrictedContentException -> "Video je len pre prihlásených (vekové obmedzenie)."
        is PrivateContentException -> "Video je súkromné."
        is GeographicRestrictionException -> "Video nie je dostupné v tejto krajine."
        is PaidContentException, is YoutubeMusicPremiumContentException -> "Video je len pre platiacich."
        is ContentNotAvailableException -> "Video už nie je dostupné."
        is java.io.IOException -> "Skontrolujte pripojenie na internet."
        else -> null
    }

    /**
     * Resolve the best audio-only stream URL for a YouTube video.
     * Uses NewPipeExtractor to extract the direct audio URL that can be passed to FFmpeg.
     */
    suspend fun resolveAudioUrlAndDuration(videoUrl: String): Pair<String, Long> = withContext(Dispatchers.IO) {
        ensureInitialized()
        AppLogger.d(TAG, "Resolving audio URL for: $videoUrl")

        val streamInfo = lookUp(videoUrl)
        val audioStreams = streamInfo.audioStreams
        val durationMs = streamInfo.duration * 1000L

        if (audioStreams.isEmpty()) {
            throw Exception("No audio streams found for $videoUrl")
        }

        val englishStreams = audioStreams.filter { it.audioLocale?.language == "en" }
        val targetStreams = if (englishStreams.isNotEmpty()) englishStreams else audioStreams

        // Prefer m4a/AAC streams for best compatibility with -c:a copy in FFmpeg
        val bestStream: AudioStream = targetStreams
            .filter { it.format?.name?.contains("m4a", ignoreCase = true) == true ||
                      it.format?.name?.contains("aac", ignoreCase = true) == true ||
                      it.format?.mimeType?.contains("mp4", ignoreCase = true) == true }
            .maxByOrNull { it.averageBitrate }
            ?: targetStreams.maxByOrNull { it.averageBitrate }
            ?: targetStreams.first()

        var url = bestStream.content ?: throw Exception("Audio stream URL is null for $videoUrl")
        
        // YouTube often embeds &range=0-65535 into the URL to force players to only fetch the initialization chunk.
        // We must strip this out so our OkHttp downloader can fetch the FULL file and manage its own chunking.
        url = url.replace(Regex("&range=[0-9]+-[0-9]+"), "")
                 .replace(Regex("\\?range=[0-9]+-[0-9]+&"), "?")
                 .replace(Regex("\\?range=[0-9]+-[0-9]+$"), "")

        AppLogger.d(TAG, "Resolved audio URL (bitrate=${bestStream.averageBitrate}): ${url.take(80)}...")
        Pair(url, durationMs)
    }

    /**
     * A single URL a video player can stream directly: the best stream that already contains audio and video, else HLS (live streams,
     * which some players such as VLC handle badly).
     */
    suspend fun resolvePlayableUrl(videoUrl: String): String = withContext(Dispatchers.IO) {
        ensureInitialized()
        val info = lookUp(videoUrl)
        // A plain progressive file plays everywhere; VLC crashes on YouTube's HLS playlists, so HLS is the last resort.
        val muxed = info.videoStreams?.maxByOrNull { it.resolution?.replace(Regex("[^0-9]"), "")?.toIntOrNull() ?: 0 }
        AppLogger.d(TAG, "Play URL: muxed=${muxed?.resolution} hls=${!info.hlsUrl.isNullOrEmpty()}")
        muxed?.content?.let { return@withContext it }
        info.hlsUrl?.takeIf { it.isNotEmpty() }
            ?: throw Exception("YouTube nedáva prehrateľný stream pre toto video")
    }

    /** One track of a video as YouTube serves it: where its header and its index of pieces are, in bytes. */
    class TvTrack(
        val url: String, val codec: String, val bitrate: Int, val header: String, val index: String,
        val width: Int = 0, val height: Int = 0, val fps: Int = 0
    )
    /** What a TV can play of a video as it comes: its picture in several sizes, best first, and its sound. */
    class TvTracks(val pictures: List<TvTrack>, val sound: TvTrack, val seconds: Long)

    suspend fun resolveTvTracks(videoUrl: String): TvTracks = withContext(Dispatchers.IO) {
        ensureInitialized()
        val info = lookUp(videoUrl)
        val pictures = info.videoOnlyStreams.orEmpty()
            .filter { it.isUrl && it.codec?.startsWith("avc1") == true && it.height in 1..1080 && it.indexEnd > 0 }
            .distinctBy { it.height }.sortedByDescending { it.height }
            .map { TvTrack(it.content, it.codec, it.bitrate, "${it.initStart}-${it.initEnd}", "${it.indexStart}-${it.indexEnd}", it.width, it.height, it.fps) }
        val sounds = info.audioStreams.orEmpty().filter { it.isUrl && it.codec?.startsWith("mp4a") == true && it.indexEnd > 0 }
        // the original, not a machine's dubbing
        val original = sounds.filter { it.audioTrackType == null || it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL }
        val sound = original.ifEmpty { sounds }.maxByOrNull { it.averageBitrate }
            ?.let { TvTrack(it.content, it.codec, it.bitrate, "${it.initStart}-${it.initEnd}", "${it.indexStart}-${it.indexEnd}") }
        if (pictures.isEmpty() || sound == null) throw Exception("No tracks a TV plays in $videoUrl")
        TvTracks(pictures, sound, info.duration)
    }

    /**
     * Resolve the best video-only stream up to [maxHeight] and the audio stream of a YouTube video. H.264: any TV plays
     * it, and at 720p it is half the size of the others.
     */
    suspend fun resolveVideoAndAudio(videoUrl: String, maxHeight: Int): Triple<String, String, Long> = withContext(Dispatchers.IO) {
        ensureInitialized()
        AppLogger.d(TAG, "Resolving video and audio URLs for: $videoUrl")

        val streamInfo = lookUp(videoUrl)
        val durationMs = streamInfo.duration * 1000L

        // Find best audio stream
        val audioStreams = streamInfo.audioStreams
        if (audioStreams.isEmpty()) {
            throw Exception("No audio streams found for $videoUrl")
        }

        val englishStreams = audioStreams.filter { it.audioLocale?.language == "en" }
        val targetStreams = if (englishStreams.isNotEmpty()) englishStreams else audioStreams

        val bestAudio = targetStreams
            .filter { it.format?.name?.contains("m4a", ignoreCase = true) == true ||
                      it.format?.name?.contains("aac", ignoreCase = true) == true ||
                      it.format?.mimeType?.contains("mp4", ignoreCase = true) == true }
            .maxByOrNull { it.averageBitrate }
            ?: targetStreams.maxByOrNull { it.averageBitrate }
            ?: targetStreams.first()

        var aUrl = bestAudio.content ?: throw Exception("Audio stream URL is null for $videoUrl")
        aUrl = aUrl.replace(Regex("&range=[0-9]+-[0-9]+"), "")
                   .replace(Regex("\\?range=[0-9]+-[0-9]+&"), "?")
                   .replace(Regex("\\?range=[0-9]+-[0-9]+$"), "")

        // Find best video stream
        val videos = streamInfo.videoOnlyStreams?.filter {
            it.codec?.startsWith("avc1") == true && (it.resolution?.substringBefore('p')?.toIntOrNull() ?: 0) in 1..maxHeight
        }
        var bestVideo = videos?.maxByOrNull { 
            it.resolution?.substringBefore('p')?.toIntOrNull() ?: 0
        }
        if (bestVideo == null) {
            // Fallback to muxed streams if no video-only streams exist
            bestVideo = streamInfo.videoStreams?.maxByOrNull { 
                it.resolution?.replace(Regex("[^0-9]"), "")?.toIntOrNull() ?: 0 
            }
        }
        if (bestVideo == null) {
            throw Exception("No video streams found for $videoUrl")
        }

        var vUrl = bestVideo.content ?: throw Exception("Video stream URL is null for $videoUrl")
        vUrl = vUrl.replace(Regex("&range=[0-9]+-[0-9]+"), "")
                   .replace(Regex("\\?range=[0-9]+-[0-9]+&"), "?")
                   .replace(Regex("\\?range=[0-9]+-[0-9]+$"), "")

        AppLogger.d(TAG, "Resolved video URL (resolution=${bestVideo.resolution}): ${vUrl.take(80)}...")
        AppLogger.d(TAG, "Resolved audio URL (bitrate=${bestAudio.averageBitrate}): ${aUrl.take(80)}...")
        
        Triple(vUrl, aUrl, durationMs)
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (compatible; Feedparser)")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} fetching $url")
            response.body?.string() ?: ""
        }
    }

    /**
     * Quickly fetch basic details for a shared YouTube URL without needing to scrape the whole channel.
     * Generates an Episode object with the correct Title and Channel Name to pass to the downloader.
     */
    suspend fun resolveSharedVideoDetails(videoUrl: String): Episode = withContext(Dispatchers.IO) {
        ensureInitialized()
        AppLogger.d(TAG, "Resolving shared video details for: $videoUrl")

        val streamInfo = lookUp(videoUrl)
        
        val title = streamInfo.name ?: "Neznáme video"
        val uploader = streamInfo.uploaderName ?: "Zdieľané video"
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

        Episode(
            title = title,
            date = today,
            time = "",
            url = videoUrl,
            showName = uploader
        )
    }
    private fun extractDurationSeconds(obj: com.google.gson.JsonObject): Int {
        val str = obj.toString()
        val durationMatch = Regex("""\"(?:thumbnailOverlayTimeStatusRenderer|lengthText)\".*?\"(?:simpleText|text)\"\s*:\s*\"([0-9:]+)\"""").find(str)
        if (durationMatch != null) {
            return parseDurationToSeconds(durationMatch.groupValues[1])
        }
        val a11yMatch = Regex("""\"label\"\s*:\s*\"([^\"]+)\"""").find(str)
        if (a11yMatch != null) {
            return parseA11yDurationToSeconds(a11yMatch.groupValues[1])
        }
        return 0
    }

    private fun parseA11yDurationToSeconds(text: String): Int {
        var total = 0
        val hMatch = Regex("""(\d+)\s+hour""").find(text)
        if (hMatch != null) total += hMatch.groupValues[1].toInt() * 3600
        
        val mMatch = Regex("""(\d+)\s+minute""").find(text)
        if (mMatch != null) total += mMatch.groupValues[1].toInt() * 60
        
        val sMatch = Regex("""(\d+)\s+second""").find(text)
        if (sMatch != null) total += sMatch.groupValues[1].toInt()
        
        return total
    }

    fun parseRelativeDate(relativeStr: String, referenceCal: java.util.Calendar? = null): String {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            if (relativeStr.isBlank()) return "1970-01-01"
            
            val cal = referenceCal ?: java.util.Calendar.getInstance()
            val text = relativeStr.lowercase()
            
            var num = Regex("""(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            if (text.contains("predvčerom")) num = 2
            
            val abbrev = Regex("""(\d+)\s*(y|yr|mo|w|d|h|hr|min|m|s|sec)\s+ago\b""").find(text)
            if (abbrev != null) {
                // YouTube's compact format, e.g. "3mo ago", "2w ago", "9d ago", "5h ago"
                when (abbrev.groupValues[2]) {
                    "y", "yr" -> cal.add(java.util.Calendar.YEAR, -num)
                    "mo" -> cal.add(java.util.Calendar.MONTH, -num)
                    "w" -> cal.add(java.util.Calendar.DAY_OF_YEAR, -(num * 7))
                    "d" -> cal.add(java.util.Calendar.DAY_OF_YEAR, -num)
                    else -> {} // hours/minutes/seconds: today
                }
            } else if (text.contains("year") || text.contains("rok") || text.contains("rokmi") || text.contains("roky")) {
                cal.add(java.util.Calendar.YEAR, -num)
            } else if (text.contains("month") || text.contains("mesiac") || text.contains("mesiacmi") || text.contains("mesiace")) {
                cal.add(java.util.Calendar.MONTH, -num)
            } else if (text.contains("week") || text.contains("týždeň") || text.contains("týždňami") ||
                text.contains("týždne") || text.contains("týždňom")) {
                cal.add(java.util.Calendar.DAY_OF_YEAR, -(num * 7))
            } else if (text.contains("day") || text.contains("deň") || text.contains("dňom") ||
                text.contains("dňami") || text.contains("dní") || text.contains("dnem") ||
                text.contains("včera") || text.contains("predvčerom")) {
                cal.add(java.util.Calendar.DAY_OF_YEAR, -num)
            } else if (text.contains("hour") || text.contains("hodin") || text.contains("minute") ||
                text.contains("minút") || text.contains("second") || text.contains("sekund") || text.contains("dnes")) {
                // Keep as today
            } else if (text.trim().replace(Regex("""^(streamed|streamované|premiered|premiéra|premiere)\s+"""), "").trim()
                    .let { it in setOf("live", "live now", "naživo", "streamed", "premiere", "premiéra", "streamované") }) {
                // Keep as today
            } else {
                return "1970-01-01"
            }
            
            return sdf.format(cal.time)
        }
    }
