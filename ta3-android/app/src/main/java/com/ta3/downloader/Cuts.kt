package com.ta3.downloader

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** What a suggested cut was found by. */
enum class CutBy { GUESS, LEARNED, AI }

/** A recording and where its programme is in it. Times are seconds from the start of the whole recording. PERSISTED (cuts.json). */
data class Cut(
    /** [Recording.id], the download's address. */
    @field:SerializedName("id") val id: String,
    @field:SerializedName("channel") val channel: String,
    @field:SerializedName("title") val title: String,
    /** The programme by the guide. */
    @field:SerializedName("guideStart") val guideStart: Double,
    @field:SerializedName("guideEnd") val guideEnd: Double,
    @field:SerializedName("length") val length: Double,
    /** Suggested, or cut to when [doneAt] is set. */
    @field:SerializedName("start") val start: Double = 0.0,
    @field:SerializedName("end") val end: Double = length,
    @field:SerializedName("by") val by: CutBy? = null,
    /** Good enough to be cut without asking, once the show's suggestions have proved right. */
    @field:SerializedName("sure") val sure: Boolean = false,
    /** The phone has looked at it. */
    @field:SerializedName("looked") val looked: Boolean = false,
    /** Only the notice that the programme isn't sent over the internet was recorded. */
    @field:SerializedName("blank") val blank: Boolean = false,
    /** [FINDER] when it was looked at: a better one looks again. */
    @field:SerializedName("finder") val finder: Int = 0,
    /** Times the AI was started on it; [AI_DONE] when it has answered. */
    @field:SerializedName("ai") val ai: Int = 0,
    /** The user chose to keep it whole. */
    @field:SerializedName("kept") val kept: Boolean = false,
    /** When it was cut (epoch ms). */
    @field:SerializedName("doneAt") val doneAt: Long? = null,
    /** The whole recording, while it is kept. */
    @field:SerializedName("original") val original: String? = null,
    /** What the phone suggested without the AI: [start] and [end] become the AI's or the user's, this stays to be compared with them ([CutLog]). */
    @field:SerializedName("guess") val guess: Guess? = null
) {
    data class Guess(@field:SerializedName("start") val start: Double, @field:SerializedName("end") val end: Double, @field:SerializedName("by") val by: CutBy?)

    val key: String get() = TvSubscriptions.keyOf(channel, title)
    companion object {
        const val AI_DONE = 100
        /** Counted up when the way cuts are found gets better. */
        const val FINDER = 6
    }
}

/** How a show begins and ends, from the last cut the user made or confirmed ([SoundPrint]). PERSISTED (cut_shows.json). */
data class CutShow(
    @field:SerializedName("key") val key: String,
    @field:SerializedName("opening") val opening: List<Int> = emptyList(),
    @field:SerializedName("ending") val ending: List<Int> = emptyList(),
    /** Suggestions in a row that the user left as they were. */
    @field:SerializedName("right") val right: Int = 0
)

/** Cutting recordings to the programme alone: what is suggested, what was cut, and the whole recordings kept for a while. */
object Cuts {
    private const val TAG = "Cuts"
    /** So long the whole recording can be brought back. */
    const val KEEP_MS = 7 * 24 * 3_600_000L
    /** So many right suggestions in a row, and a show is cut without asking. */
    const val TRUSTED = 2
    /** A suggestion moved by less than this was right. */
    private const val SLACK = 3.0
    /** So much of a show's beginning and end is remembered. */
    internal const val PRINT_SECONDS = 40.0

    private val gson = Gson()
    private var dir: File? = null
    private val _all = MutableStateFlow<List<Cut>>(emptyList())
    val all: StateFlow<List<Cut>> = _all
    private var shows: List<CutShow> = emptyList()
    /** Being cut or brought back now. */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy
    /** Counts files that were cut or brought back. */
    private val _changed = MutableStateFlow(0)
    val changed: StateFlow<Int> = _changed
    private val cutting = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private inline fun <reified T> read(name: String): List<T> = runCatching {
        gson.fromJson<List<T>>(File(dir, name).readText(), TypeToken.getParameterized(List::class.java, T::class.java).type)
    }.getOrNull().orEmpty()

    private fun write(name: String, what: Any) {
        val fresh = File(dir ?: return, "$name.new")
        fresh.writeText(gson.toJson(what))
        fresh.renameTo(File(dir, name))
    }

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        dir = context.filesDir
        _all.value = read("cuts.json")
        shows = read("cut_shows.json")
        scope.launch { tidy(context.applicationContext) }
    }

    fun of(id: String): Cut? = _all.value.find { it.id == id }
    @Synchronized fun show(key: String): CutShow = shows.find { it.key == key } ?: CutShow(key)

    @Synchronized
    private fun put(cut: Cut) { _all.value = _all.value.filter { it.id != cut.id } + cut; write("cuts.json", _all.value) }
    @Synchronized
    internal fun change(id: String, how: (Cut) -> Cut): Cut? = of(id)?.let(how)?.also(::put)
    @Synchronized
    private fun putShow(show: CutShow) { shows = shows.filter { it.key != show.key } + show; write("cut_shows.json", shows) }

    // ─── From a recording to a suggestion ────────────────────────────────────

    /** Where the guide puts the programme of [r] in its [length] seconds. */
    internal fun cutOf(r: Recording, length: Double): Cut {
        val from = (((r.aired ?: r.start) - r.start) / 1000.0).coerceIn(0.0, length)
        val to = (r.end - Recordings.LATE_MS - r.start) / 1000.0
        return Cut(r.id, r.channel, r.title, from, if (to <= from || to > length) length else to, length)
    }

    /** One recorded before there was cutting: a timer's starts on the minute, and its recording a little earlier. */
    internal fun cutOf(file: DownloadedFile, length: Double): Cut? {
        val at = file.episodeUrl.substringAfterLast(':').toLongOrNull() ?: return null
        val (channel, title) = Recordings.showOf(file.showName) ?: (null to file.title)
        val timer = at % 60_000 == 0L
        val key = channel?.key ?: file.showName.substringBefore(':')
        val late = Recordings.LATE_MS / 1000.0
        return Cut(file.episodeUrl, key, title, if (timer) Timers.EARLY_MS / 1000.0 else 0.0, if (length > 2 * late) length - late else length, length)
    }

    /** A recording is saved: a cut is looked for in the background. */
    fun recorded(context: Context, r: Recording, length: Double) {
        if (length < 60) return
        put(cutOf(r, length))
        CutWorker.start(context)
    }

    /** What there is to cut of [file], looked for when nothing is known yet. */
    fun ask(context: Context, file: DownloadedFile, length: Double): Cut? {
        change(file.episodeUrl) { if (it.looked && it.finder < Cut.FINDER && it.doneAt == null) it.copy(looked = false, ai = 0, by = null, sure = false, blank = false) else it }
        of(file.episodeUrl)?.let { if (!it.looked) CutWorker.start(context); return it }
        val cut = cutOf(file, length) ?: return null
        put(cut)
        CutWorker.start(context)
        return cut
    }

    /** Whether a sure suggestion for [cut] may be cut without asking. */
    internal fun trusted(cut: Cut, show: CutShow, allowed: Boolean) = allowed && cut.sure && !cut.kept && cut.doneAt == null && show.right >= TRUSTED

    /** The show after the user cut one of it from [start] to [end], where [cut] was suggested. */
    internal fun learned(show: CutShow, cut: Cut, start: Double, end: Double, opening: List<Int>, ending: List<Int>): CutShow {
        val right = cut.by != null && abs(cut.start - start) <= SLACK && abs(cut.end - end) <= SLACK
        return show.copy(opening = opening.ifEmpty { show.opening }, ending = ending.ifEmpty { show.ending }, right = if (right) show.right + 1 else 0)
    }

    // ─── Cutting ─────────────────────────────────────────────────────────────

    /** Cuts in the background; the screen can be left. [done] gets what went wrong, or null. */
    fun cut(context: Context, id: String, start: Double, end: Double, done: (String?) -> Unit = {}) {
        val app = context.applicationContext
        scope.launch {
            val was = of(id) ?: return@launch
            val failed = apply(app, id, start, end)
            if (failed == null) CutLog.right(app, was, start, end)
            withContext(Dispatchers.Main) { done(failed) }
            // learned after the cut is there: it isn't what the user waits for
            if (failed == null) of(id)?.original?.let { whole ->
                val again = was.doneAt != null
                val opening = CutWork.print(app, File(whole), start, minOf(start + PRINT_SECONDS, end))
                val ending = CutWork.print(app, File(whole), maxOf(end - PRINT_SECONDS, start), end)
                val show = learned(show(was.key), was, start, end, opening, ending)
                // corrected after it was cut without asking: that one was wrong
                putShow(if (again && show.right > 0) show.copy(right = show(was.key).right) else show)
                AppLogger.i(TAG, "${was.title}: learned ${opening.size}+${ending.size}, right in a row: ${show(was.key).right}")
            }
        }
    }

    /** Null when it is cut, else what to tell the user. */
    internal suspend fun apply(context: Context, id: String, start: Double, end: Double): String? = cutting.withLock {
        val cut = of(id) ?: return "Nahrávka sa nenašla"
        val manager = DownloadManager(context)
        val entry = manager.loadRegistry().find { it.episodeUrl == id } ?: return "Nahrávka sa nenašla"
        val place = File(entry.localPath)
        val whole = cut.original?.let(::File)?.takeIf { it.exists() } ?: place
        if (!whole.exists()) return "Nahrávka sa nenašla"
        val needs = (whole.length() * (end - start) / cut.length.coerceAtLeast(1.0)).toLong()
        if (place.parentFile!!.usableSpace < needs + Recordings.SPARE_BYTES) return "Na orezanie je v telefóne málo miesta"
        _busy.value += id
        var part: File? = null
        try {
            part = manager.cutFile(whole, place, start, end)
            val aside = if (whole == place) asideOf(place).also { it.parentFile!!.mkdirs() } else null
            // written down before it moves: whatever stops the app then, the whole one isn't lost
            if (aside != null) change(id) { it.copy(original = aside.absolutePath) }
            manager.replace(id, part, aside)
            change(id) { it.copy(start = start, end = end, doneAt = System.currentTimeMillis(), kept = false, looked = true) }
            moved(context, id, place, from = if (cut.doneAt != null) cut.start else 0.0, to = start, length = end - start)
            AppLogger.i(TAG, "${cut.title}: cut to $start..$end of ${cut.length}")
            null
        } catch (e: Exception) {
            AppLogger.e(TAG, "${cut.title} not cut: ${e.message}")
            part?.delete()
            of(id)?.original?.let(::File)?.takeIf { !it.exists() }?.let { change(id) { c -> c.copy(original = null) } }
            "Orezať sa nepodarilo"
        } finally { _busy.value -= id }
    }

    /** The file began at [from] of the whole recording and now does at [to]: the place it was watched to moves along, and lists read it anew. */
    private fun moved(context: Context, id: String, place: File, from: Double, to: Double, length: Double) {
        for (path in listOf(place.absolutePath, id)) com.ta3.downloader.player.PlaybackPositions.shift(context, path, ((from - to) * 1000).toLong(), (length * 1000).toLong())
        _changed.value++
    }

    /** Brings the whole recording back. */
    fun undo(context: Context, id: String, done: (String?) -> Unit = {}) {
        scope.launch {
            val failed = cutting.withLock {
                val cut = of(id)
                val whole = cut?.original?.let(::File)?.takeIf { it.exists() } ?: return@withLock "Celá nahrávka už nie je v telefóne"
                _busy.value += id
                try {
                    val place = DownloadManager(context).replace(id, whole)
                    change(id) { it.copy(original = null, doneAt = null, kept = true) }
                    putShow(show(cut.key).copy(right = 0))
                    moved(context, id, place, from = cut.start, to = 0.0, length = cut.length)
                    null
                } catch (e: Exception) { AppLogger.e(TAG, "${cut.title} not brought back: ${e.message}"); "Vrátiť sa ju nepodarilo" } finally { _busy.value -= id }
            }
            withContext(Dispatchers.Main) { done(failed) }
        }
    }

    /** Left whole: nothing more is suggested for it. */
    fun keep(context: Context, id: String) { change(id) { it.copy(kept = true) }?.let { CutLog.right(context, it, null, null) } }

    /** The recording was deleted from Stiahnuté. */
    @Synchronized
    internal fun forget(id: String) {
        val cut = of(id) ?: return
        cut.original?.let { File(it).delete() }
        _all.value = _all.value.filter { it.id != id }
        write("cuts.json", _all.value)
    }

    /** Whole recordings older than [KEEP_MS] go, and what is known about recordings that are no longer there. */
    internal suspend fun tidy(context: Context) {
        // stopped between the two moves of a cut: the whole one goes back where it was
        cutting.withLock {
            for (c in _all.value) if (c.original != null && c.doneAt == null) {
                val aside = File(c.original)
                val place = placeOf(aside)
                if (aside.exists() && !place.exists()) aside.renameTo(place)
                if (!aside.exists()) change(c.id) { it.copy(original = null) }
            }
        }
        val there = DownloadManager(context).loadRegistry().map { it.episodeUrl }.toSet()
        for (c in _all.value) when {
            c.id !in there && c.original == null -> forget(c.id)
            c.original != null && c.doneAt != null && System.currentTimeMillis() - c.doneAt > KEEP_MS -> {
                AppLogger.i(TAG, "${c.title}: the whole recording goes")
                File(c.original).delete()
                change(c.id) { it.copy(original = null) }
            }
        }
    }

    /** The folder of whole recordings, beside the channels' ones; hidden, so that no player or gallery lists them. */
    private const val ASIDE = ".cele"
    /** `Nahrávky/Markíza/x.mp4` is kept as `Nahrávky/.cele/Markíza/x.mp4`. */
    internal fun asideOf(place: File) = place.parentFile!!.let { File(File(File(it.parentFile, ASIDE), it.name), place.name) }
    internal fun placeOf(aside: File) = aside.parentFile!!.let { File(File(it.parentFile!!.parentFile, it.name), aside.name) }
}
