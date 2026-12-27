package com.ta3.downloader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Each show's episode list as last loaded, kept on the phone, so its page (and Home's "Pokračovať") is whole from the
 * first frame and the fresh list only changes what is new.
 */
object ShowLists {
    private val lists = ConcurrentHashMap<String, List<Episode>>()
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "show-lists").apply { isDaemon = true } }

    private fun file(context: Context, show: String) =
        File(File(context.filesDir, "show_lists").apply { mkdirs() }, show.replace(Regex("[^A-Za-z0-9_-]"), "_") + "_" + show.hashCode().toUInt() + ".json")

    /** The list of [show] (its [Episode.showName]) as last loaded; null when it never was. */
    fun of(context: Context, show: String): List<Episode>? = lists[show] ?: try {
        val arr = JSONArray(file(context, show).readText())
        (0 until arr.length()).map { fromJson(arr.getJSONObject(it), show, it) }.takeIf { it.isNotEmpty() }?.also { lists[show] = it }
    } catch (e: Exception) { null }

    fun save(context: Context, show: String, list: List<Episode>) {
        if (list.isEmpty() || lists[show] == list) return
        lists[show] = list
        writer.execute {
            try { file(context, show).writeText(JSONArray(list.map { toJson(it, show) }).toString()) } catch (e: Exception) { AppLogger.w("ShowLists", "$show: ${e.message}") }
        }
    }

    fun forget(context: Context, show: String) {
        lists.remove(show)
        writer.execute { file(context, show).delete() }
    }

    /**
     * [fresh] with what only arrives later (pictures, times, lengths) taken over from [known], so a list already on the
     * page doesn't lose and regain them while it is refreshed.
     */
    fun keepKnown(fresh: List<Episode>, known: List<Episode>?): List<Episode> {
        if (known.isNullOrEmpty()) return fresh
        val old = known.associateBy { it.url }
        return fresh.map { e ->
            val o = old[e.url] ?: return@map e
            e.copy(
                thumbnailUrl = e.thumbnailUrl ?: o.thumbnailUrl,
                time = e.time.ifBlank { if (o.date == e.date) o.time else "" },
                durationSeconds = if (e.durationSeconds > 0) e.durationSeconds else o.durationSeconds
            )
        }
    }

    /** A list of several shows ([NewestFeed]) says which one each episode is of. */
    private fun toJson(e: Episode, show: String) = JSONObject().apply { if (e.showName != show) put("show", e.showName) }.put("title", e.title).put("date", e.date).put("time", e.time).put("url", e.url)
        .put("seconds", e.durationSeconds).put("thumb", e.thumbnailUrl ?: "").put("direct", e.directUrl ?: "").put("frank", e.feedRank).put("crank", e.channelRank)

    private fun fromJson(o: JSONObject, show: String, index: Int = 0) = Episode(
        title = o.getString("title"), date = o.getString("date"), time = o.optString("time"), url = o.getString("url"), showName = o.optString("show").ifBlank { show },
        durationSeconds = o.optInt("seconds"), thumbnailUrl = o.optString("thumb").ifBlank { null }, directUrl = o.optString("direct").ifBlank { null },
        feedRank = o.optInt("frank", index), channelRank = o.optInt("crank", Int.MAX_VALUE)
    )
}

/**
 * Each JOJ show's page as last loaded: its seasons, the newest one's first episodes ([ShowLists]) and its description.
 * The list of shows is made from those pages ([JojScraper.fetchShows]), so even a show never opened is here.
 */
object JojPages {
    class Page(val detail: JojShowDetail?, val seasons: List<JojSeason>, val episodes: List<Episode>)

    private fun prefs(context: Context) = context.getSharedPreferences("joj_pages", Context.MODE_PRIVATE)
    private fun listKey(show: JojShow) = "joj:${show.id}"

    /** Whether any were kept yet (not after an update from a version without them). */
    fun any(context: Context) = prefs(context).all.keys.any { it.startsWith("seasons:") }

    fun of(context: Context, show: JojShow): Page {
        val p = prefs(context)
        val detail = p.getString("detail:${show.id}", null)?.let { s ->
            runCatching { JSONObject(s).let { JojShowDetail(it.optString("picture").ifBlank { null }, it.optString("text")) } }.getOrNull()
        }
        val seasons = p.getString("seasons:${show.id}", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { JojSeason(it.getString("id"), it.getString("label")) } } } }.getOrNull()
        }
        // seasons and episodes only together: one without the other would push the rest down when it comes
        val episodes = if (seasons == null) null else ShowLists.of(context, listKey(show))?.map { it.copy(showName = show.title) }
        return Page(detail, if (episodes == null) emptyList() else seasons.orEmpty(), episodes.orEmpty())
    }

    fun save(context: Context, show: JojShow, newest: JojScraper.Newest) {
        if (newest.episodes.isEmpty()) return
        ShowLists.save(context, listKey(show), newest.episodes)
        val seasons = JSONArray(newest.seasons.map { JSONObject().put("id", it.id).put("label", it.label) })
        prefs(context).edit().putString("seasons:${show.id}", seasons.toString()).apply()
    }

    fun save(context: Context, show: JojShow, detail: JojShowDetail) =
        prefs(context).edit().putString("detail:${show.id}", JSONObject().put("picture", detail.backdropUrl ?: "").put("text", detail.description).toString()).apply()
}

/**
 * What the first screen needs from the phone's storage, read while the process starts, so the app's first frame has it:
 * a list that arrives a moment later pushes the rows under it down.
 */
object FirstFrame {
    @Volatile private var downloads: java.util.concurrent.FutureTask<List<DownloadedFile>>? = null
    @Volatile private var jojShows: java.util.concurrent.FutureTask<JojShowCache.Cached?>? = null
    @Volatile private var ta3Shows: java.util.concurrent.FutureTask<Ta3ArchiveCache.Cached?>? = null

    fun start(context: Context) {
        fun <T> task(name: String, read: () -> T) = java.util.concurrent.FutureTask(read).also { Thread(it, name).start() }
        downloads = task("first-downloads") { kotlinx.coroutines.runBlocking { DownloadManager(context).loadRegistry() } }
        jojShows = task("first-joj") { JojShowCache.load(context) }
        ta3Shows = task("first-ta3") { Ta3ArchiveCache.load(context) }
    }

    /** Once: later looks read the files again. Null when reading takes too long. */
    fun downloads(): List<DownloadedFile>? = take(downloads).also { downloads = null }
    fun jojShows(): JojShowCache.Cached? = take(jojShows).also { jojShows = null }
    fun ta3Shows(): Ta3ArchiveCache.Cached? = take(ta3Shows).also { ta3Shows = null }

    private fun <T> take(task: java.util.concurrent.FutureTask<T>?): T? =
        try { task?.get(1500, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (e: Exception) { null }
}
