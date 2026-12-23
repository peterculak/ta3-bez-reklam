package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Tells the user's YouTube account what was watched in the app, as the YouTube app does (history on every device, the red
 * line, recommendations). The video is looked up signed out, as everything else; only the two pings to s.youtube.com carry
 * the sign-in. Every failure is logged as a status code only and ignored: it never touches playback.
 */
object YouTubeWatch {
    private const val TAG = "YouTubeWatch"
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"
    private const val AGENT = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    /** The two base addresses a look-up of a video gives. */
    class Tracking(val playback: String, val watchtime: String)

    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One watch's own id: 16 characters, as yt-dlp makes it. */
    internal fun newCpn(random: java.util.Random = java.security.SecureRandom()): String =
        String(CharArray(16) { ALPHABET[random.nextInt(256) and 63] })

    /** [base] with [params] added; what it has stays. */
    internal fun withParams(base: String, params: List<Pair<String, String>>): String =
        base + params.joinToString("") { (k, v) -> "&$k=${java.net.URLEncoder.encode(v, "UTF-8")}" }

    private fun seconds(ms: Long) = "%.3f".format(java.util.Locale.ROOT, ms / 1000.0)

    internal fun playbackUrl(t: Tracking, cpn: String, positionMs: Long) =
        withParams(t.playback, listOf("ver" to "2", "cpn" to cpn, "cmt" to seconds(positionMs)))

    internal fun watchtimeUrl(t: Tracking, cpn: String, positionMs: Long, fromMs: Long) =
        withParams(t.watchtime, listOf("ver" to "2", "cpn" to cpn, "cmt" to seconds(positionMs), "st" to seconds(fromMs), "et" to seconds(positionMs)))

    /** Looks [videoId] up signed out as the iOS app does; null when it has no tracking. */
    private fun tracking(videoId: String): Tracking? {
        val body = mapOf(
            "context" to mapOf("client" to mapOf(
                "clientName" to "IOS", "clientVersion" to "20.10.4", "deviceMake" to "Apple", "deviceModel" to "iPhone16,2",
                "osName" to "iPhone", "osVersion" to "18.3.2.22D82", "hl" to "en", "gl" to "SK")),
            "videoId" to videoId, "contentCheckOk" to true, "racyCheckOk" to true)
        val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", AGENT).header("X-Youtube-Client-Name", "5").header("X-Youtube-Client-Version", "20.10.4")
            .post(Gson().toJson(body).toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) { AppLogger.d(TAG, "tracking look-up: HTTP ${r.code}"); return null }
            val t = JsonParser.parseString(r.body?.string().orEmpty()).asJsonObject.getAsJsonObject("playbackTracking")
            val a = t?.getAsJsonObject("videostatsPlaybackUrl")?.get("baseUrl")?.asString
            val b = t?.getAsJsonObject("videostatsWatchtimeUrl")?.get("baseUrl")?.asString
            if (a == null || b == null) { AppLogger.d(TAG, "tracking look-up: no tracking in the answer"); return null }
            return Tracking(a, b)
        }
    }

    /** One ping, with the sign-in, to s.youtube.com only. */
    private fun ping(what: String, url: String) {
        val headers = YouTubeAccount.headers() ?: return
        if (!url.startsWith("https://s.youtube.com/")) { AppLogger.d(TAG, "$what: not an s.youtube.com address"); return }
        val request = Request.Builder().url(url).header("User-Agent", AGENT).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build()
        try {
            client.newCall(request).execute().use { AppLogger.d(TAG, "$what: HTTP ${it.code}") }
        } catch (e: java.io.IOException) { AppLogger.d(TAG, "$what: ${e.javaClass.simpleName}") }
    }

    /**
     * What one video's watch has sent so far. Driven from the main thread: [tick] every second with whether it plays and
     * where it is, [stop] when it pauses, ends or another video comes.
     */
    class Watch(val videoId: String) {
        private val cpn = newCpn()
        @Volatile private var tracking: Tracking? = null
        private var lookedUp = false
        private var playedMs = 0L
        private var started = false
        private var segmentFrom = -1L
        private var lastMs = 0L
        private var sinceReport = 0L

        /** [positionMs]: where the video is (live: how long it has played). */
        fun tick(playing: Boolean, positionMs: Long, stepMs: Long = 1000) {
            if (!playing) return stop(positionMs)
            if (!lookedUp) { lookedUp = true; scope.launch { tracking = runCatching { tracking(videoId) }.getOrElse { AppLogger.d(TAG, "tracking look-up: ${it.javaClass.simpleName}"); null } } }
            if (segmentFrom < 0) segmentFrom = positionMs
            playedMs += stepMs; sinceReport += stepMs; lastMs = positionMs
            val t = tracking ?: return
            if (!started && playedMs >= 1000) {
                started = true
                segmentFrom = positionMs
                sinceReport = 0
                val url = playbackUrl(t, cpn, positionMs)
                scope.launch { ping("started", url) }
            } else if (started && sinceReport >= 30_000) report(t, positionMs)
        }

        /** Paused, ended or left: the stretch played since the last report. */
        fun stop(positionMs: Long = lastMs) {
            val t = tracking
            if (t != null && started && segmentFrom >= 0 && sinceReport > 0) report(t, positionMs)
            segmentFrom = -1
        }

        private fun report(t: Tracking, positionMs: Long) {
            val url = watchtimeUrl(t, cpn, positionMs, segmentFrom.coerceAtMost(positionMs))
            segmentFrom = positionMs
            sinceReport = 0
            scope.launch { ping("watchtime", url) }
        }
    }
}
