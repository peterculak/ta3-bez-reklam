package com.ta3.downloader

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/**
 * Scraper for https://prehraj.to/
 *
 * Flow:
 *  1. login()       – POST credentials, store session cookie
 *  2. search(q)     – GET /hledej/<query>, parse results
 *  3. resolveVideoUrl(pageUrl) – GET movie page with cookie, extract direct MP4 URL
 */
object PrehrajScraper {

    private const val TAG = "PrehrajScraper"
    private const val BASE = "https://prehraj.to"
    private val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    // In-memory session cookie: set by a login that worked, cleared when the site no longer takes it (PrehrajLogin.ended)
    @Volatile
    var sessionCookie: String = ""
        private set

    val isLoggedIn: Boolean get() = sessionCookie.isNotEmpty()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .cookieJar(CookieJar.NO_COOKIES)   // we manage cookies manually
        .build()

    // ─── HTTP helpers ─────────────────────────────────────────────────────────

    /** The site answered, but not with the page: 429 when it was asked too often. */
    class HttpError(val code: Int, url: String) : Exception("HTTP $code for $url")

    /** The site says the e-mail or the password is wrong. */
    class WrongLogin : Exception("Prehraj.to says the e-mail or password is wrong")

    private class Answer(val code: Int, val html: String, val setCookies: List<String>) {
        /** Whether the site took our session for over: it then empties the access token (its sign-in form is on every page). */
        val sessionOver get() = code != 429 && tokenAfter(setCookies) == ""
    }

    /** What an answer's Set-Cookie headers leave in access_token: "" when they take it away, null when they leave it be. */
    internal fun tokenAfter(setCookies: List<String>): String? =
        setCookies.lastOrNull { it.startsWith("access_token=") }?.substringBefore(";")?.substringAfter("=")

    /** [cookie] with the session's tokens as an answer renewed them. */
    internal fun renewed(cookie: String, setCookies: List<String>): String {
        val new = setCookies.map { it.substringBefore(";") }.filter { it.endsWith("=").not() }
            .associate { it.substringBefore("=") to it.substringAfter("=") }
            .filterKeys { it == "access_token" || it == "refresh_token" }
        if (new.isEmpty()) return cookie
        return cookie.split("; ").joinToString("; ") { c -> new[c.substringBefore("=")]?.let { "${c.substringBefore("=")}=$it" } ?: c }
    }

    /** Set when even a fresh session is taken for over: then that says nothing, and no session is ended for it. */
    @Volatile private var alwaysOver = false

    private const val LOGIN_FORM = "loginDialog-login-loginForm"

    private suspend fun get(url: String, cookie: String): Answer = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "sk,cs;q=0.9,en;q=0.8")
        if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
        client.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 429) AppLogger.w(TAG, "Refused (HTTP 429), Retry-After=${resp.header("Retry-After")}")
            Answer(resp.code, resp.body?.string().orEmpty(), resp.headers.values("Set-Cookie"))
        }
    }

    /** The page at [url], signed in when there are saved details: signs in first, and once more if the session has ended. */
    private suspend fun page(url: String): String {
        PrehrajLogin.ensure()
        val cookie = sessionCookie
        var answer = get(url, cookie)
        if (cookie.isNotEmpty() && !alwaysOver && answer.sessionOver) {
            PrehrajLogin.ended(cookie)
            PrehrajLogin.ensure()
            if (isLoggedIn) answer = get(url, sessionCookie).also { alwaysOver = it.sessionOver }
        } else if (cookie.isNotEmpty()) renew(cookie, renewed(cookie, answer.setCookies))
        if (answer.code !in 200..299) throw HttpError(answer.code, url)
        return answer.html
    }

    // ─── Login ────────────────────────────────────────────────────────────────

    /**
     * Perform a login to prehraj.to:
     *  1. GET /prihlasit to harvest the CSRF token
     *  2. POST credentials + CSRF token
     *  3. Store the session cookie
     *
     * Throws [WrongLogin], [HttpError] or a network error; the session there was stays until a login works.
     * Use [PrehrajLogin], which knows the saved details and when to try again.
     */
    suspend fun login(email: String, password: String): Unit = withContext(Dispatchers.IO) {
        val noRedirectClient = client.newBuilder().followRedirects(false).build()
        val jar = linkedMapOf<String, String>()   // cookie name -> value (later Set-Cookie wins)
        fun absorb(resp: Response) = resp.headers.values("Set-Cookie").forEach {
            val nv = it.substringBefore(";")
            jar[nv.substringBefore("=")] = nv.substringAfter("=", "")
        }
        fun cookieHeader() = jar.entries.filter { it.value.isNotEmpty() }.joinToString("; ") { "${it.key}=${it.value}" }

        // Step 1: load the page like a browser — gets the session cookies and the form's hidden fields
        val homeHtml = noRedirectClient.newCall(
            Request.Builder().url("$BASE/").header("User-Agent", UA)
                .header("Accept-Language", "sk,cs;q=0.9,en;q=0.8").build()
        ).execute().use {
            if (!it.isSuccessful) throw HttpError(it.code, "$BASE/ (sign-in form)")
            absorb(it); it.body?.string().orEmpty()
        }

        val form = Jsoup.parse(homeHtml).selectFirst("form[id=frm-$LOGIN_FORM]")
        val action = form?.attr("action")?.takeIf { it.isNotEmpty() } ?: "/?frm=$LOGIN_FORM"
        val formBuilder = FormBody.Builder()
        // Hidden inputs (_do, any CSRF/_token_ fields)
        form?.select("input[type=hidden]")?.forEach { formBuilder.add(it.attr("name"), it.attr("value")) }
        if (form == null || form.select("input[name=_do]").isEmpty()) {
            formBuilder.add("_do", "$LOGIN_FORM-submit")
        }
        formBuilder.add("email", email).add("password", password)
            .add("remember_login", "on").add("login", "Přihlásit se")
        AppLogger.i(TAG, "Login form: action=$action formFound=${form != null} hidden=${form?.select("input[type=hidden]")?.map { it.attr("name") }} cookies=${jar.keys}")

        // Step 2: POST
        val loginReq = Request.Builder()
            .url(if (action.startsWith("http")) action else "$BASE$action")
            .header("User-Agent", UA)
            .header("Referer", "$BASE/")
            .header("Origin", BASE)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "sk,cs;q=0.9,en;q=0.8")
            .header("Cookie", cookieHeader())
            .post(formBuilder.build())
            .build()

        var location: String?
        noRedirectClient.newCall(loginReq).execute().use { resp ->
            absorb(resp)
            location = resp.header("Location")
            AppLogger.i(TAG, "Login POST ${resp.code} Location=$location")
            if (resp.code >= 400) throw HttpError(resp.code, "the sign-in")
            // wrong details: the same page again, with "byly zadány špatné přihlašovací údaje" above the form
            if (location == null && jar["access_token"].isNullOrEmpty()) {
                val says = Jsoup.parse(resp.body?.string().orEmpty()).select("form[id=frm-$LOGIN_FORM] .errors, .callout.alert")
                    .map { it.text().trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" | ")
                AppLogger.w(TAG, "Login refused: '${says.take(200)}'")
                if (says.contains("přihlašovací údaje", ignoreCase = true)) throw WrongLogin()
            }
        }

        // Step 3: follow redirects, carrying cookies
        var hops = 0
        while (location != null && hops < 5) {
            hops++
            val url = if (location!!.startsWith("http")) location!! else "$BASE$location"
            noRedirectClient.newCall(
                Request.Builder().url(url).header("User-Agent", UA).header("Cookie", cookieHeader()).get().build()
            ).execute().use { r ->
                absorb(r)
                location = r.header("Location")
                val page = try { r.body?.string().orEmpty() } catch (_: Exception) { "" }
                val msg = Jsoup.parse(page).select("[class*=flash], [class*=error], [class*=alert]")
                    .map { it.text().trim() }.filter { it.isNotEmpty() }.distinct().take(3).joinToString(" | ")
                AppLogger.i(TAG, "Login hop ${r.code} -> ${location ?: "(end)"} from $url msg='${msg.take(200)}'")
            }
        }

        // Names + whether non-empty only (never the values)
        AppLogger.i(TAG, "Login cookies: " + jar.entries.joinToString(", ") { "${it.key}=${if (it.value.isEmpty()) "<empty>" else "set"}" })
        if (jar["access_token"].isNullOrEmpty()) {
            throw Exception("Prehraj.to gave no access token")
        }
        sessionCookie = cookieHeader()
        Log.d(TAG, "Session cookie stored (${sessionCookie.length} chars)")
    }

    // ─── Search ───────────────────────────────────────────────────────────────

    private class Remembered(val files: List<PrehrajMovie>, val at: Long)

    /** This run's answers, for every place that searches: the site refuses more than a few requests in a row. */
    private val remembered = java.util.concurrent.ConcurrentHashMap<String, Remembered>()
    private const val FOUND_MS = 60 * 60_000L
    /** Nothing found: a file can be added any time. */
    private const val NOTHING_MS = 10 * 60_000L

    /** One search at a time, whoever asks. */
    private val searching = Mutex()

    private fun remembered(query: String, again: Boolean): List<PrehrajMovie>? {
        val r = remembered[query] ?: return null
        val age = android.os.SystemClock.elapsedRealtime() - r.at
        return if (r.files.isEmpty()) r.files.takeIf { !again && age < NOTHING_MS } else r.files.takeIf { age < FOUND_MS }
    }

    /**
     * Prehraj.to's files for [query], the first page of them (the site wants a login for the next ones); from memory
     * when it was asked lately. [again] asks anew if nothing was found the last time.
     */
    suspend fun search(query: String, again: Boolean = false): List<PrehrajMovie> =
        remembered(query, again) ?: searching.withLock {
            remembered(query, again) ?: run {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
                val html = page("$BASE/hledej/$encoded")
                val files = withContext(Dispatchers.Default) { parseListing(html).distinctBy { it.pageUrl } }
                AppLogger.i(TAG, "Search '$query' loggedIn=$isLoggedIn htmlLen=${html.length} files=${files.size}")
                // signed out abroad every search finds nothing, which says nothing about the film
                if (files.isNotEmpty() || isLoggedIn) remembered[query] = Remembered(files, android.os.SystemClock.elapsedRealtime())
                files
            }
        }

    /**
     * A film's files, best first. Its names are tried one after another, each with the [year], and the first that finds
     * the film ends the search; the names without the year only when nothing at all was found. Files that are not this
     * film drop out, unless none is left (then all, unranked).
     */
    suspend fun findFilm(names: List<String>, year: String, minutes: Int, again: Boolean = false): List<PrehrajMovie> {
        val wanted = PrehrajPick.Wanted(names, year = year, minutes = minutes)
        var all = emptyList<PrehrajMovie>()
        val withYear = names.map { "$it $year".trim() }.distinct()
        for (queries in listOf(withYear, names.distinct() - withYear.toSet())) {
            for (q in queries) {
                all = (all + search(q, again)).distinctBy { it.pageUrl }
                if (PrehrajPick.hasFilm(all, wanted)) return PrehrajPick.rank(all, wanted)
            }
            if (all.isNotEmpty()) break
        }
        return PrehrajPick.rank(all, wanted).ifEmpty { all }
    }

    /** [search] for Hľadať: the files as videos to play. */
    suspend fun find(query: String): FoundPage = FoundPage(search(query).map(::foundVideo), more = null)

    private fun foundVideo(m: PrehrajMovie) = FoundVideo(
        Episode(title = m.title, date = "", url = m.pageUrl, showName = "prehraj", durationSeconds = m.seconds,
            thumbnailUrl = m.thumbnailUrl.ifBlank { null }),
        channel = "Prehraj.to", facts = com.ta3.downloader.ui.fileFacts(m, length = false).ifBlank { null }
    )

    /** An error whose message is meant for the listener. */
    class Explained(message: String) : Exception(message)

    /** Why a search or a file failed, for the listener; null when there is nothing more to say than that it did. */
    fun reasonOf(e: Throwable): String? = when {
        e is Explained -> e.message
        e is HttpError && e.code == 429 -> "Prehraj.to odmietlo požiadavku, zrejme ich bolo priveľa naraz. Skúste o chvíľu znova."
        e is HttpError && e.code == 404 -> "Súbor už na Prehraj.to nie je."
        e is java.io.IOException -> "Skontrolujte pripojenie na internet."
        else -> null
    }

    /**
     * The results of a search page: each `div.video-wrapper > a.video--link` with its title, thumbnail, and the tags
     * on its picture (length "02:28:08", size "3.28 GB", "HD").
     */
    fun parseListing(html: String): List<PrehrajMovie> {
        val results = mutableListOf<PrehrajMovie>()
        Jsoup.parse(html).select("div.video-wrapper").forEach { wrapper ->
            val link  = wrapper.select("a.video--link").firstOrNull() ?: return@forEach
            val href  = link.attr("href").takeIf { it.isNotEmpty() } ?: return@forEach
            val title = link.attr("title").trim().ifEmpty {
                link.select("h3.video__title, .video__title").text().trim()
            }
            if (title.isEmpty()) return@forEach

            val pageUrl = if (href.startsWith("http")) href else "$BASE$href"

            // First real thumbnail (not lazy-loaded)
            var thumb = link.select("img.thumb1").attr("src")
            if (thumb.isEmpty()) thumb = link.select("img.thumb").firstOrNull()?.attr("src") ?: ""
            if (thumb.startsWith("/")) thumb = "$BASE$thumb"

            results.add(PrehrajMovie(
                title = title, pageUrl = pageUrl, thumbnailUrl = thumb,
                seconds = PrehrajPick.parseLength(link.select(".video__tag--time").text()),
                bytes = PrehrajPick.parseSize(link.select(".video__tag--size").text()),
                hd = link.select(".video__tag--format .format__text").text().contains("HD", ignoreCase = true)
            ))
        }
        return results
    }

    // ─── Resolve video URL ────────────────────────────────────────────────────

    /**
     * Fetch the movie detail page and extract the direct video URL.
     * Uses the session when there is one. Without it the site still gives the video to Slovak and Czech addresses;
     * from elsewhere the page is a 404.
     *
     * The video URL appears as:
     *  - A <video src="..."> or <source src="..."> tag, OR
     *  - A JSON payload: "file":"<url>" or "src":"<url>"
     */
    suspend fun resolveVideoUrl(pageUrl: String): String = withContext(Dispatchers.IO) {
        val rawHtml = try { page(pageUrl) } catch (e: HttpError) {
            AppLogger.w(TAG, "No page $pageUrl loggedIn=$isLoggedIn: ${e.message}")
            if (!isLoggedIn && e.code == 404)
                throw Explained("Prehraj.to bez prihlásenia funguje len zo Slovenska a Česka (alebo súbor už neexistuje)")
            throw e
        }
        AppLogger.i(TAG, "Resolving $pageUrl loggedIn=$isLoggedIn")
        // Decode HTML entities so &amp; in CDN URLs doesn't strip the token params
        val html = rawHtml.replace("&amp;", "&")

        // Strategy 1: <video src="..."> or <source src="...">
        val doc = Jsoup.parse(html)
        val videoTag = doc.select("video[src], source[src]").firstOrNull()
        if (videoTag != null) {
            val src = videoTag.attr("src")
            if (src.isNotEmpty() && (src.contains(".mp4") || src.contains(".mkv") || src.contains("cdn"))) {
                Log.d(TAG, "Found video src in tag: ${src.take(80)}")
                return@withContext src
            }
        }

        // Strategy 2: CDN URL with token params anywhere in page source (most reliable)
        val cdnRegex = Regex("""https://[a-z0-9\-]+\.(?:premiumcdn|cdn|storage|stream)[^\s"'<>]+\.mp4[^\s"'<>]*""")
        val cdnMatch = cdnRegex.find(html)
        if (cdnMatch != null) {
            val url = cdnMatch.value.replace("\\/", "/")
            Log.d(TAG, "Found CDN URL: ${url.take(80)}")
            return@withContext url
        }

        // Strategy 3: Any mp4 URL
        val mp4Regex = Regex("""https://[^\s"'<>]+\.mp4[^\s"'<>]*""")
        val mp4Match = mp4Regex.find(html)
        if (mp4Match != null) {
            val url = mp4Match.value.replace("\\/", "/")
            Log.d(TAG, "Found MP4 URL: ${url.take(80)}")
            return@withContext url
        }

        throw Exception("Could not find video URL on page: $pageUrl")
    }

    /**
     * The stream of a series episode the player reaches in a queue: tries [queries] in turn, ranks the files found
     * ([PrehrajPick]: the episode's [code] "S01E03" in the name, its [minutes], dubbing, quality) and plays the best
     * one that resolves.
     */
    suspend fun resolveEpisode(queries: List<String>, code: String, minutes: Int = 0): String =
        resolveFirst(episodePages(queries, code, minutes))

    /** The pages of an episode's files, best first. */
    suspend fun episodePages(queries: List<String>, code: String, minutes: Int = 0): List<String> {
        val m = Regex("""S(\d+)E(\d+)""").find(code)
        val season = m?.groupValues?.get(1)?.toInt() ?: 0
        val episode = m?.groupValues?.get(2)?.toInt() ?: 0
        // the queries are "<series name> S01E03": the names are what a file's name must hold
        val titles = queries.map { it.replace(code, "").trim() }.filter { it.isNotEmpty() }.distinct()
        for (q in queries) {
            val ranked = PrehrajPick.rank(search(q), PrehrajPick.Wanted(titles, season = season, episode = episode, minutes = minutes))
            if (ranked.isEmpty()) continue
            return ranked.map { it.pageUrl }
        }
        throw Exception("No file found for $code")
    }

    /** The stream of the first of [pageUrls] (best first) that resolves: a file can be gone or broken. */
    suspend fun resolveFirst(pageUrls: List<String>): String {
        var last: Exception? = null
        for (url in pageUrls.take(4)) {
            try { return resolveVideoUrl(url) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (e is HttpError && e.code == 429) throw e   // the next file would be refused too
                last = e
                AppLogger.w(TAG, "No stream on $url (${e.message}), trying the next file")
            }
        }
        throw last ?: Exception("No file to play")
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun isMovieDetailUrl(url: String): Boolean {
        // Match: https://prehraj.to/<slug>/<hex-like-id>
        return url.startsWith("$BASE/") &&
               url.removePrefix("$BASE/").count { it == '/' } == 1 &&
               url.length > BASE.length + 5
    }

    fun clearSession() {
        sessionCookie = ""
    }

    @Synchronized
    private fun renew(old: String, new: String) {
        if (new == old || sessionCookie != old) return
        sessionCookie = new
        AppLogger.i(TAG, "Session renewed by the site")
    }

    /** Clears the session only if it is still [cookie]'s; false when it is another one. */
    @Synchronized
    fun clearSession(cookie: String): Boolean = (sessionCookie == cookie).also { if (it) sessionCookie = "" }
}
