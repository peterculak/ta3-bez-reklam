package com.ta3.downloader

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant

/** A live channel being recorded, or recorded and not yet saved to Stiahnuté. PERSISTED (recordings/<id>.json) while it lasts. */
data class Recording(
    /** `rec:<channel>:<start>`; the download's address once it is saved. */
    @field:SerializedName("id") val id: String,
    /** [LiveChannel.key] */
    @field:SerializedName("channel") val channel: String,
    @field:SerializedName("title") val title: String,
    @field:SerializedName("picture") val picture: String? = null,
    @field:SerializedName("start") val start: Long,
    /** When it stops by itself (epoch ms). */
    @field:SerializedName("end") val end: Long,
    /** How much is on the phone. */
    @field:SerializedName("seconds") val seconds: Double = 0.0,
    /** Nothing more is recorded: it only has to be saved. */
    @field:SerializedName("over") val over: Boolean = false,
    /** Times saving it has failed. */
    @field:SerializedName("tries") val tries: Int = 0,
    /** When the programme starts by the guide, for one from a timer: its recording began a little earlier. */
    @field:SerializedName("aired") val aired: Long? = null,
    /** The subscription it is recorded for ([TvSubscription.key]). */
    @field:SerializedName("show") val show: String? = null
) {
    val live: LiveChannel? get() = LIVE_CHANNELS.find { it.key == channel }

    fun episode(): Episode {
        val at = Instant.ofEpochMilli(aired ?: start).atZone(java.time.ZoneId.systemDefault())
        return Episode(
            title = title, date = at.toLocalDate().toString(), time = "%02d:%02d".format(at.hour, at.minute),
            url = id, showName = Recordings.showNameOf(channel, title), thumbnailUrl = picture
        )
    }
}

/**
 * Recording live TV, as on tape: [start] records a channel until a time, [RecordingService] does it in the background, and what is
 * recorded becomes a download in Stiahnuté. Several channels can be recorded at once, each of them once.
 */
object Recordings {
    private const val TAG = "Recordings"
    private const val PREFIX = "rec:"
    /** Broadcasts run late: a programme is recorded this long past the end the guide gives. */
    const val LATE_MS = 10 * 60_000L
    /** "Kým nezastavím" stops by itself after this, so a forgotten one doesn't fill the phone. */
    const val LONGEST_MS = 6 * 3_600_000L
    /** Left free on the phone, besides the room for saving what is recorded. */
    const val SPARE_BYTES = 500_000_000L
    /** Saving is given up after so many failures. */
    const val MAX_TRIES = 3
    /** One that can't be saved is thrown away after this. */
    private const val GIVEN_UP_MS = 7 * 24 * 3_600_000L

    private val gson = Gson()
    private val _active = MutableStateFlow<Map<String, Recording>>(emptyMap())
    /** By [Recording.id]. */
    val active: StateFlow<Map<String, Recording>> = _active

    fun isRecording(id: String) = id.startsWith(PREFIX)

    /** The one of [channel] under way. */
    fun of(all: Map<String, Recording>, channel: LiveChannel): Recording? = all.values.find { it.channel == channel.key && !it.over }

    /** The show a programme is saved under: the channel and the title, as the shows of Markíza and STVR are known already. */
    internal fun showNameOf(channel: String, title: String) = "$channel:$title"

    /** The TV channel and the programme of a recording's show name on a channel without shows of that form (TA3, JOJ); else null. */
    fun showOf(showName: String): Pair<LiveChannel, String>? {
        val key = showName.substringBefore(':', "")
        return LIVE_CHANNELS.find { it.key == key }?.let { it to showName.substringAfter(':') }
    }

    /** When recording [now] is over by the guide, late end included; null when the guide doesn't say or it has ended. */
    internal fun endOf(now: Programme?, at: Long): Long? = now?.takeIf { it.end > at }?.let { it.end + LATE_MS }

    /** Whether there is room to go on: saving needs what is recorded ([recorded] bytes) once more. */
    internal fun roomy(free: Long, recorded: Long) = free > recorded + SPARE_BYTES

    // ─── The files of the recordings under way ───────────────────────────────

    private fun dir(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, "recordings").apply { mkdirs() }
    private fun file(context: Context, id: String, ending: String) = File(dir(context), id.replace(':', '_') + ending)
    internal fun picture(context: Context, id: String) = file(context, id, ".v")
    internal fun sound(context: Context, id: String) = file(context, id, ".a")
    internal fun bytes(context: Context, id: String) = picture(context, id).length() + sound(context, id).length()
    internal fun free(context: Context): Long = dir(context).usableSpace

    /** A frame of the recording, for a programme the guide has no picture of (all of TA3's). Kept as long as the recording. */
    private fun frame(context: Context, id: String) = File(File(context.filesDir, "recording_pics").apply { mkdirs() }, id.replace(':', '_') + ".jpg")

    /** Takes [frame] from what is recorded so far; its address, or null when it can't be had. */
    internal fun takeFrame(context: Context, id: String): String? {
        val out = frame(context, id)
        com.arthenica.ffmpegkit.FFmpegKit.execute("-y -ss 8 -i \"${picture(context, id).absolutePath}\" -an -frames:v 1 -vf scale=1280:-2 -q:v 4 \"${out.absolutePath}\"")
        return if (out.length() > 0) android.net.Uri.fromFile(out).toString() else null.also { AppLogger.w(TAG, "No frame of $id") }
    }

    /** The recording was deleted from Stiahnuté. */
    internal fun forgetFrame(context: Context, id: String) { if (isRecording(id)) frame(context, id).delete() }

    private fun keep(context: Context, r: Recording) {
        val fresh = file(context, r.id, ".new")
        fresh.writeText(gson.toJson(r))
        fresh.renameTo(file(context, r.id, ".json"))
    }

    @Synchronized
    internal fun change(context: Context, id: String, how: (Recording) -> Recording): Recording? {
        val r = _active.value[id]?.let(how) ?: return null
        _active.update { it + (id to r) }
        runCatching { keep(context, r) }.onFailure { AppLogger.w(TAG, "Not kept: ${it.message}") }
        return r
    }

    /** It is saved, or nothing came of it. */
    @Synchronized
    internal fun forget(context: Context, id: String) {
        _active.update { it - id }
        for (ending in listOf(".json", ".new", ".v", ".a", ".v.seen")) file(context, id, ending).delete()
    }

    /** Saving failed: its files stay for [restore]. */
    internal fun drop(id: String) = _active.update { it - id }

    // ─── What the screens ask for ────────────────────────────────────────────

    /** Records [channel] from now until [end]. Returns what to tell the user when it can't be done. */
    fun start(context: Context, channel: LiveChannel, now: Programme?, end: Long): String? {
        val app = context.applicationContext
        if (of(_active.value, channel) != null) return null
        if (!OnWifi.isThere(app)) return "Nahrávať sa dá len cez Wi-Fi"
        if (!roomy(free(app), 1_000_000_000L)) return "Na nahrávanie je v telefóne málo miesta"
        val at = System.currentTimeMillis()
        val r = Recording("$PREFIX${channel.key}:$at", channel.key, now?.title ?: channel.label, now?.picture, at, minOf(end, at + LONGEST_MS))
        synchronized(this) { _active.update { it + (r.id to r) }; keep(app, r) }
        AppLogger.i(TAG, "Start: ${r.title} on ${channel.label} until ${Instant.ofEpochMilli(r.end)}")
        serve(app)
        return null
    }

    /**
     * Records what [t] was set for, also beside another recording of the channel (the one before runs late). Without Wi-Fi it waits for
     * it. The guide is read again: a programme that was moved is recorded to its new end. False when it can't start now.
     */
    fun startTimer(context: Context, t: Timer): Boolean {
        val app = context.applicationContext
        val channel = t.live ?: return true
        val at = System.currentTimeMillis()
        val r = Recording("$PREFIX${t.id}", t.channel, t.title, t.picture, at, minOf(t.end + LATE_MS, at + LONGEST_MS), aired = t.start, show = t.show)
        if (r.id in _active.value) return true
        synchronized(this) { _active.update { it + (r.id to r) }; keep(app, r) }
        AppLogger.i(TAG, "Timer: ${r.title} on ${channel.label} until ${Instant.ofEpochMilli(r.end)}")
        if (!serve(app)) { forget(app, r.id); return false }
        scope.launch {
            val end = runCatching { TvGuide.day(channel, TvGuide.dayOf(t.start), fresh = true) }.getOrNull()?.let { movedEnd(t, it) } ?: return@launch
            if (end != t.end) { AppLogger.i(TAG, "${t.title} now ends ${Instant.ofEpochMilli(end)}"); setEnd(app, r.id, end + LATE_MS) }
        }
        return true
    }

    /** When [t]'s programme ends by the guide of [day] as it is now; never sooner than it was set for. Null when it isn't there. */
    internal fun movedEnd(t: Timer, day: List<Programme>): Long? =
        day.filter { TvSubscriptions.bare(it.title) == TvSubscriptions.bare(t.title) && kotlin.math.abs(it.start - t.start) <= 3 * 3_600_000L }.minByOrNull { kotlin.math.abs(it.start - t.start) }?.let { maxOf(it.end, t.end) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Ends it now; what is recorded is saved. */
    fun stop(context: Context, id: String) {
        AppLogger.i(TAG, "Stop asked: $id")
        change(context.applicationContext, id) { it.copy(over = true) }
    }

    fun setEnd(context: Context, id: String, end: Long) { change(context.applicationContext, id) { it.copy(end = minOf(end, it.start + LONGEST_MS)) } }

    /** Takes up what the app was closed in the middle of: records on, or saves what there is. */
    @Synchronized
    fun restore(context: Context) {
        val app = context.applicationContext
        val left = dir(app).listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { f -> runCatching { gson.fromJson(f.readText(), Recording::class.java) }.getOrNull() }
            .filter { it.id !in _active.value }
            .filter { r ->
                if (r.tries >= MAX_TRIES && System.currentTimeMillis() - r.end > GIVEN_UP_MS) forget(app, r.id)
                r.tries < MAX_TRIES
            }
        if (left.isEmpty()) return
        AppLogger.i(TAG, "Left from last time: ${left.joinToString { it.title }}")
        _active.update { it + left.associateBy { r -> r.id } }
        serve(app)
    }

    private fun serve(app: Context): Boolean = try {
        ContextCompat.startForegroundService(app, Intent(app, RecordingService::class.java))
        true
    } catch (e: Exception) { AppLogger.e(TAG, "The service didn't start: ${e.message}"); false }
}
