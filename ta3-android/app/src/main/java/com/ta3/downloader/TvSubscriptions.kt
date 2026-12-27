package com.ta3.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** A show subscribed to from the TV programme. PERSISTED (tv_subscriptions.json). */
data class TvSubscription(
    /** [LiveChannel.key] */
    @field:SerializedName("channel") val channel: String,
    @field:SerializedName("title") val title: String,
    /** When it is on: minutes after midnight, of the programme it was subscribed from; [TvSubscriptions.NO_TIME] for one subscribed to by its name. */
    @field:SerializedName("at") val at: Int,
    /** Every time it is on, not only around [at]. */
    @field:SerializedName("always") val always: Boolean = false,
    /** Its name in the archive ([Subscriptions.Subscribable.name]); null: the archive hasn't got it. */
    @field:SerializedName("archive") val archive: String? = null,
    /** Recorded when it is on; false: downloaded from the archive. */
    @field:SerializedName("record") val record: Boolean = true,
    /** The user chose [record], so the app leaves it. */
    @field:SerializedName("chosen") val chosen: Boolean = false,
    /** So many of its recordings are kept; 0: all. */
    @field:SerializedName("keep") val keep: Int = 0,
    /** Starts of programmes the user left out. */
    @field:SerializedName("skipped") val skipped: List<Long> = emptyList(),
    /** Its recordings, oldest first ([Recording.id]). */
    @field:SerializedName("saved") val saved: List<String> = emptyList(),
    /** Times in a row it was on and the archive didn't get it, and the day last looked at. */
    @field:SerializedName("misses") val misses: Int = 0,
    @field:SerializedName("checked") val checked: String = ""
) {
    val key get() = TvSubscriptions.keyOf(channel, title)
    val live: LiveChannel? get() = LIVE_CHANNELS.find { it.key == channel }
}

/**
 * Subscribing to a show of the TV programme, whether or not the channel has an archive of it: where it has, its episodes are downloaded
 * from there ([Subscriptions]); where it hasn't, they are recorded when they are on ([Timers], set for the days the guide tells).
 */
object TvSubscriptions {
    private const val TAG = "TvSubscriptions"
    /** A show is taken to be on at its time if it starts this near to it. */
    private const val NEAR_MIN = 90
    /** Of a show without a known time the broadcast nearest to the evening's main one is taken, once a day. */
    const val NO_TIME = -1
    private const val EVENING_MIN = 20 * 60 + 30
    /** An archive whose newest episode is older doesn't get the show any more. */
    private const val ALIVE_DAYS = 35L
    /** How far ahead timers are set, besides today. */
    private const val AHEAD_DAYS = 2L
    /** After so many broadcasts in a row that didn't get to the archive the show is recorded. */
    internal const val MISSES = 2

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val planning = Mutex()
    private val _all = MutableStateFlow<List<TvSubscription>>(emptyList())
    val all: StateFlow<List<TvSubscription>> = _all
    private var file: File? = null

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "tv_subscriptions.json")
        file = f
        if (f.exists()) _all.value = runCatching { gson.fromJson<List<TvSubscription>>(f.readText(), object : TypeToken<List<TvSubscription>>() {}.type) }.getOrNull().orEmpty()
    }

    @Synchronized
    private fun keep(list: List<TvSubscription>) {
        _all.value = list.sortedBy { it.title.lowercase() }
        val f = file ?: return
        val fresh = File(f.parentFile, "tv_subscriptions.new")
        fresh.writeText(gson.toJson(_all.value))
        fresh.renameTo(f)
    }

    @Synchronized
    private fun change(key: String, how: (TvSubscription) -> TvSubscription) = keep(_all.value.map { if (it.key == key) how(it) else it })

    // ─── Which programmes are the show ───────────────────────────────────────

    private val MARKS = Regex("""\p{Mn}+""")
    private val BRACKETS = Regex("""\([^)]*\)""")
    private val SERIES = Regex("""(?<=\s)[ivx]+\b\.?""")
    private val AIRING = Regex("""\b(premiera|repriza)\b""")
    private val WORD = Regex("""[\p{L}\p{N}]+""")

    /** A title as it is compared: "Kutyil s.r.o. II. (12)" and "Kutyil s.r.o." are one show. */
    internal fun bare(title: String): String {
        val plain = java.text.Normalizer.normalize(title.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "")
        fun words(s: String) = WORD.findAll(s).joinToString(" ") { it.value }
        return words(plain.replace(BRACKETS, " ").replace(SERIES, " ").replace(AIRING, " ")).ifEmpty { words(plain) }
    }

    internal fun keyOf(channel: String, title: String) = "$channel:${bare(title)}"
    fun of(all: List<TvSubscription>, channel: String, title: String): TvSubscription? = keyOf(channel, title).let { k -> all.find { it.key == k } }

    internal fun minuteOf(at: Long): Int = Instant.ofEpochMilli(at).atZone(TvGuide.zone).let { it.hour * 60 + it.minute }

    /** The programmes of a [day] of its channel that [sub] means: all of them, or the one nearest to its time. */
    internal fun airings(day: List<Programme>, sub: TvSubscription): List<Programme> {
        val same = day.filter { bare(it.title) == bare(sub.title) }
        if (sub.always) return same
        val at = if (sub.at == NO_TIME) EVENING_MIN else sub.at
        fun off(p: Programme) = kotlin.math.abs(minuteOf(p.start) - at).let { minOf(it, 24 * 60 - it) }
        return listOfNotNull(same.filter { sub.at == NO_TIME || off(it) <= NEAR_MIN }.minByOrNull(::off))
    }

    // ─── Archive or recording ────────────────────────────────────────────────

    /** The newest day an archive has an episode of. */
    internal fun alive(episodes: List<Episode>, today: LocalDate) =
        episodes.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.maxOrNull()?.let { !it.isBefore(today.minusDays(ALIVE_DAYS)) } == true

    /**
     * The show called [title] in [channel]'s archive, if new episodes still come there; null: it can only be recorded. Throws when the archive can't be read.
     */
    suspend fun archiveOf(context: Context, channel: LiveChannel, title: String): Subscriptions.Subscribable? {
        val name = bare(title)
        if (!AppSettings(context).autoDownloadEnabled) return null   // nothing would be downloaded by itself
        val source = SHOW_CHANNELS.find { it.key == channel.key }
        val shows = if (channel.key == JojChannel.key || channel.key == Joj24Channel.key) {
            // the first time, before JOJ's page was ever opened, the list is read from the site
            val joj = JojShows.all().ifEmpty {
                JojScraper.fetchShows { show, newest -> JojPages.save(context, show, newest) }.also { if (it.isNotEmpty()) { JojShowCache.save(context, it); JojShows.remember(it) } }
            }
            // JOJ24 also repeats JOJ's news
            (if (channel.key == Joj24Channel.key) Joj24Channel.whole(Joj24Channel.all()).filter { bare(it.displayName) == name }.map { it.name } else emptyList()) +
                joj.filter { bare(it.title) == name }.map { it.title }
        } else if (source == null) return null
        else if (source === Ta3Channel) {
            val list = Ta3ArchiveCache.load(context)?.takeIf { !Ta3ArchiveCache.isStale(it) }?.shows
                ?: Scraper.fetchArchiveShows().also { if (it.isNotEmpty()) Ta3ArchiveCache.save(context, it) }
            Ta3Shows.rememberAll(list)
            list.filter { it.current && bare(it.title) == name }.map { it.slug }
        } else {
            val feed = source.feed ?: return null
            feed.load().map { it.showName }.distinct().filter { it.startsWith("${source.key}:") && bare(it.substringAfter(':')) == name }
        }
        val today = LocalDate.now(TvGuide.zone)
        return shows.mapNotNull(Subscriptions::of).firstOrNull { alive(it.channel.fetch(it.legacy ?: it.show), today) }
    }

    /**
     * The shows new episodes of which get to [channel]'s archive, by their bare title, with the name the app knows each by: from the lists
     * the app has already ([UiState.newest], [UiState.ta3Shows]), so without asking anyone. What is in it needs no recording.
     */
    fun archived(
        channel: LiveChannel, newest: List<Episode>, ta3: List<Ta3ArchiveShow>, today: LocalDate,
        /** [JojShows.current] */
        joj: Map<String, String> = emptyMap(), joj24: List<YouTubeChannel> = emptyList()
    ): Map<String, String> =
        if (channel.key == Ta3Channel.key) ta3.filter { it.current }.associate { bare(it.title) to it.slug }
        else if (channel.key == JojChannel.key) joj
        else if (channel.key == Joj24Channel.key) joj + Joj24Channel.whole(joj24).associate { bare(it.displayName) to it.name }
        else newest.groupBy { it.showName }.filter { (name, episodes) -> name.startsWith("${channel.key}:") && alive(episodes, today) }.keys.associateBy { bare(it.substringAfter(':')) }

    // ─── What the user does ──────────────────────────────────────────────────

    /** Subscribes to the show [p] is of. [archive]: what [archiveOf] found. */
    fun add(context: Context, channel: LiveChannel, p: Programme, archive: Subscriptions.Subscribable?) {
        val app = context.applicationContext
        val sub = TvSubscription(channel.key, p.title, minuteOf(p.start), archive = archive?.name, record = archive == null)
        AppLogger.i(TAG, "Subscribed: ${sub.key}, ${if (sub.record) "recorded" else "from the archive as ${sub.archive}"}")
        synchronized(this) { keep(_all.value.filter { it.key != sub.key } + sub) }
        if (!sub.record && archive != null) Subscriptions.set(app, archive, true)
        PlanWorker.sync(app)
        scope.launch { plan(app) }
    }

    /**
     * Subscribes to a show by its name, whether or not it is in the guide now: a series that comes back is recorded when it does. The
     * archive is looked through after that. [at]: when it is on, where that is known.
     */
    fun add(context: Context, channel: LiveChannel, title: String, at: Int = NO_TIME) {
        val app = context.applicationContext
        val key = keyOf(channel.key, title)
        if (bare(title).isEmpty() || _all.value.any { it.key == key }) return
        synchronized(this) { keep(_all.value + TvSubscription(channel.key, title.trim(), at)) }
        AppLogger.i(TAG, "Subscribed by name: $key")
        PlanWorker.sync(app)
        scope.launch {
            val archive = try { archiveOf(app, channel, title) } catch (e: CancellationException) { throw e } catch (e: Exception) { AppLogger.w(TAG, "Archive not read: ${e.message}"); null }
            if (archive != null && _all.value.any { it.key == key && !it.chosen }) {
                change(key) { it.copy(archive = archive.name, record = false) }
                Subscriptions.set(app, archive, true)
            }
            plan(app)
        }
    }

    /** Its timers go too; what is recorded or downloaded stays. */
    fun remove(context: Context, key: String) {
        val app = context.applicationContext
        val sub = _all.value.find { it.key == key } ?: return
        AppLogger.i(TAG, "Unsubscribed: $key")
        synchronized(this) { keep(_all.value.filter { it.key != key }) }
        if (!sub.record) archived(app, sub, false)
        Timers.plan(app, key, emptyList()) { true }
        PlanWorker.sync(app)
    }

    /** The show the app knows as [archive] was unsubscribed from on its own page: what follows it there goes too. */
    internal fun unfollowed(archive: String) = synchronized(this) {
        if (_all.value.any { it.archive == archive && !it.record }) keep(_all.value.filter { it.archive != archive || it.record })
    }

    /** What the settings of a show change. */
    fun set(context: Context, key: String, always: Boolean? = null, record: Boolean? = null, keep: Int? = null) {
        val app = context.applicationContext
        val was = _all.value.find { it.key == key } ?: return
        change(key) { it.copy(always = always ?: it.always, record = record ?: it.record, chosen = it.chosen || record != null, keep = keep ?: it.keep) }
        if (record != null && record != was.record) archived(app, was, !record)
        scope.launch { if (keep != null) tidy(app, key); plan(app) }
    }

    private fun archived(context: Context, sub: TvSubscription, on: Boolean) { sub.archive?.let(Subscriptions::of)?.let { Subscriptions.set(context, it, on) } }

    /** A planned programme was taken back by hand: it isn't planned again. */
    internal fun skip(t: Timer) { t.show?.let { key -> change(key) { it.copy(skipped = it.skipped + t.start) } } }

    // ─── By itself ───────────────────────────────────────────────────────────

    /** Sets timers for the broadcasts of recorded shows the guide knows of, and sees whether archives still get the others. */
    suspend fun plan(context: Context) = planning.withLock {
        val now = System.currentTimeMillis()
        val today = TvGuide.dayOf(now)
        for (sub in _all.value) {
            val channel = sub.live ?: continue
            if (!sub.record) { check(context, sub, channel, now); Timers.plan(context, sub.key, emptyList()) { true }; continue }
            val read = HashSet<LocalDate>()
            val found = (0..AHEAD_DAYS).map { today.plusDays(it) }.flatMap { d ->
                val day = try { TvGuide.day(channel, d) } catch (e: CancellationException) { throw e } catch (e: Exception) { AppLogger.w(TAG, "${channel.label} $d: ${e.message}"); emptyList() }
                if (day.isNotEmpty()) read += d
                airings(day, sub)
            }
            // unsubscribed or changed meanwhile: the plan that follows that does it
            if (_all.value.none { it === sub }) continue
            // the first two minutes of what has just begun are lost, the rest isn't
            val wanted = found.filter { it.start > now - Timers.EARLY_MS && it.start !in sub.skipped }
            Timers.plan(context, sub.key, wanted.map { Timer(sub.channel, sub.title, it.picture, it.start, it.end, sub.key) }) { TvGuide.dayOf(it.start) in read }
            if (sub.skipped.any { it < now - 24 * 3_600_000L }) change(sub.key) { s -> s.copy(skipped = s.skipped.filter { it >= now - 24 * 3_600_000L }) }
        }
    }

    /**
     * Whether what was on yesterday has got to the archive: looked at once a day, in the afternoon. Two broadcasts in a row that didn't
     * turn the show over to recording, unless the user has chosen the archive.
     */
    private suspend fun check(context: Context, sub: TvSubscription, channel: LiveChannel, now: Long) {
        val day = TvGuide.dayOf(now).minusDays(1)
        if (sub.chosen || sub.checked == day.toString() || Instant.ofEpochMilli(now).atZone(TvGuide.zone).hour < 14) return
        try {
            val show = sub.archive?.let(Subscriptions::of) ?: return
            val aired = airings(TvGuide.day(channel, day), sub).isNotEmpty()
            val there = aired && show.channel.fetch(show.legacy ?: show.show).any { e -> isOf(e.date, day) }
            val misses = missesAfter(sub.misses, aired, there)
            AppLogger.i(TAG, "${sub.key} on $day: aired=$aired archived=$there misses=$misses")
            if (misses < MISSES) { change(sub.key) { it.copy(checked = day.toString(), misses = misses) }; return }
            change(sub.key) { it.copy(checked = day.toString(), misses = 0, record = true) }
            archived(context, sub, false)
            RecordingService.tell(context, sub.key, "${sub.title} sa bude nahrávať", "Nové časti už nepribúdajú v archíve.", null)
            scope.launch { plan(context) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { AppLogger.w(TAG, "${sub.key} not looked at: ${e.message}") }
    }

    /** An archive dates an episode by its broadcast or the day around it. */
    internal fun isOf(date: String, day: LocalDate): Boolean = runCatching { LocalDate.parse(date) }.getOrNull()?.let { it in day.minusDays(1)..day.plusDays(1) } == true
    internal fun missesAfter(misses: Int, aired: Boolean, there: Boolean) = if (!aired) misses else if (there) 0 else misses + 1

    /** A recording is saved: with the show's others it may be more than are to be kept. */
    internal suspend fun saved(context: Context, r: Recording) {
        val key = r.show ?: return
        change(key) { it.copy(saved = it.saved - r.id + r.id) }
        tidy(context, key)
    }

    /** Deletes the oldest of the show's recordings over the number to keep. Only its own: not one recorded by hand. */
    private suspend fun tidy(context: Context, key: String) {
        val sub = _all.value.find { it.key == key } ?: return
        val manager = DownloadManager(context)
        val there = manager.loadRegistry().map { it.episodeUrl }.toSet()
        val old = tooMany(sub.saved.filter { it in there }, sub.keep)
        for (id in old) { AppLogger.i(TAG, "Over ${sub.keep}, deleted: $id"); manager.deleteDownload(id) }
        change(key) { s -> s.copy(saved = s.saved.filter { it !in old }) }
    }

    internal fun tooMany(saved: List<String>, keep: Int) = if (keep <= 0) emptyList() else saved.dropLast(keep)
}

/** Looks in the guide for what is on in the days ahead ([TvSubscriptions.plan]), a few times a day; only while a show is subscribed to. */
class PlanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        TvSubscriptions.plan(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "tv_subscriptions"
        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (TvSubscriptions.all.value.isEmpty()) { wm.cancelUniqueWork(NAME); return }
            wm.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<PlanWorker>(6, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build()
            )
        }
    }
}
