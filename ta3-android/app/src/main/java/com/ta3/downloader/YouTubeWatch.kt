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
 * line, recommendations). The video is looked up with the sign-in only for its tracking addresses (it plays signed out); that look-up and the two pings carry
 * the sign-in. Every failure is logged as a status code only and ignored: it never touches playback.
 */
object YouTubeWatch {
    private const val TAG = "YouTubeWatch"
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"

    /** The two base addresses a look-up of a video gives. */
    class Tracking(val playback: String, val watchtime: String, val agent: String = "")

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

    /** A client to look a video up as: its context, its header numbers and the User-Agent its pings carry. */
    private class Client(val name: String, val number: String, val version: String, val agent: String)

    private val CLIENTS = listOf(
        Client("WEB", "1", "2.20261217.11.00", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"),
        Client("MWEB", "2", "2.20261218.00.00", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"),
        Client("TVHTML5", "7", "7.20250120.19.00", "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"))

    /**
     * Looks [videoId] up WITH the sign-in, only for the tracking addresses (the streams in the answer are never used); the
     * first client whose answer has them wins. Logs per client the playability and whether tracking came, nothing else.
     */
    private fun tracking(videoId: String): Tracking? {
        val headers = YouTubeAccount.headers() ?: return null
        for (c in CLIENTS) {
            val body = mapOf("context" to mapOf("client" to mapOf("clientName" to c.name, "clientVersion" to c.version, "hl" to "en", "gl" to "SK")), "videoId" to videoId, "contentCheckOk" to true, "racyCheckOk" to true)
            val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", c.agent).header("Origin", "https://www.youtube.com")
                .header("X-Youtube-Client-Name", c.number).header("X-Youtube-Client-Version", c.version)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .post(Gson().toJson(body).toRequestBody("application/json".toMediaType())).build()
            try {
                client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) { AppLogger.d(TAG, "${c.name} look-up: HTTP ${r.code}"); return@use }
                    val answer = JsonParser.parseString(r.body?.string().orEmpty()).asJsonObject
                    val status = answer.getAsJsonObject("playabilityStatus")?.get("status")?.asString
                    val t = answer.getAsJsonObject("playbackTracking")
                    val x = t?.getAsJsonObject("videostatsPlaybackUrl")?.get("baseUrl")?.asString
                    val y = t?.getAsJsonObject("videostatsWatchtimeUrl")?.get("baseUrl")?.asString
                    AppLogger.d(TAG, "${c.name} look-up: $status, tracking ${if (x != null && y != null) "yes" else "no"}")
                    if (x != null && y != null) return Tracking(x, y, c.agent)
                }
            } catch (e: java.io.IOException) { AppLogger.d(TAG, "${c.name} look-up: ${e.javaClass.simpleName}") }
        }
        return null
    }

    /** One ping, with the sign-in, to s.youtube.com only. */
    private fun ping(what: String, url: String, agent: String) {
        val headers = YouTubeAccount.headers() ?: return
        if (!url.startsWith("https://s.youtube.com/")) { AppLogger.d(TAG, "$what: not an s.youtube.com address"); return }
        val request = Request.Builder().url(url).header("User-Agent", agent).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build()
        try {
            client.newCall(request).execute().use { AppLogger.d(TAG, "$what: HTTP ${it.code}") }
        } catch (e: java.io.IOException) { AppLogger.d(TAG, "$what: ${e.javaClass.simpleName}") }
    }

    /**
     * What one video's watch has sent so far. Driven from the main thread: [tick] every second with whether it plays and
     * where it is, [stop] when it pauses, ends or another video comes.
     */
    class Watch(val videoId: String, val live: Boolean = false) {
        private val cpn = newCpn()
        @Volatile private var tracking: Tracking? = null
        private var lookedUp = false
        private var playedMs = 0L
        private var started = false
        private var segmentFrom = -1L
        private var lastMs = 0L
        private var sinceReport = 0L

        /** [positionMs]: where the video is (ignored for a live one: how long it has played counts). */
        fun tick(playing: Boolean, positionMs: Long, stepMs: Long = 1000) {
            if (!playing) return stop(if (live) lastMs else positionMs)
            if (!lookedUp) { lookedUp = true; scope.launch { tracking = runCatching { tracking(videoId) }.getOrElse { AppLogger.d(TAG, "tracking look-up: ${it.javaClass.simpleName}"); null } } }
            playedMs += stepMs; sinceReport += stepMs
            // live: seconds since it started playing
            val positionMs = if (live) playedMs else positionMs
            if (segmentFrom < 0) segmentFrom = if (live) playedMs - stepMs else positionMs
            lastMs = positionMs
            val t = tracking ?: return
            if (!started && playedMs >= 1000) {
                started = true
                segmentFrom = positionMs
                sinceReport = 0
                val url = playbackUrl(t, cpn, positionMs)
                scope.launch { ping("started", url, t.agent) }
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
            scope.launch { ping("watchtime", url, t.agent) }
        }
    }
}
