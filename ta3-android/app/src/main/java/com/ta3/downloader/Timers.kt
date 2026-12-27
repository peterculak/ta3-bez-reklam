package com.ta3.downloader

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** A programme to be recorded when it is on. PERSISTED (timers.json). [start] and [end] as the guide gives them. */
data class Timer(
    /** [LiveChannel.key] */
    @field:SerializedName("channel") val channel: String,
    @field:SerializedName("title") val title: String,
    @field:SerializedName("picture") val picture: String? = null,
    @field:SerializedName("start") val start: Long,
    @field:SerializedName("end") val end: Long,
    /** Set for a show subscribed to ([TvSubscription.key]); null: by hand. */
    @field:SerializedName("show") val show: String? = null
) {
    val id get() = "$channel:$start"
    val live: LiveChannel? get() = LIVE_CHANNELS.find { it.key == channel }
}

/**
 * Programmes chosen in the guide to be recorded later, as with a video recorder's timer: an alarm wakes the phone [EARLY_MS]
 * before each and [Recordings] takes over. The alarms are set again after the phone restarts and the app is updated.
 */
object Timers {
    private const val TAG = "Timers"
    /** Broadcasts can start early. */
    const val EARLY_MS = 2 * 60_000L
    private val gson = Gson()
    private val _all = MutableStateFlow<List<Timer>>(emptyList())
    /** By start. */
    val all: StateFlow<List<Timer>> = _all
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "timers.json")

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val f = file(context)
        if (f.exists()) _all.value = runCatching { gson.fromJson<List<Timer>>(f.readText(), object : TypeToken<List<Timer>>() {}.type) }.getOrNull().orEmpty()
    }

    @Synchronized
    private fun keep(context: Context, list: List<Timer>) {
        _all.value = list.sortedBy { it.start }
        val fresh = File(context.filesDir, "timers.new")
        fresh.writeText(gson.toJson(_all.value))
        fresh.renameTo(file(context))
    }

    /** What to do with [timers] at [now]: those to record at once (late ones included), and those that were missed altogether. */
    internal fun due(timers: List<Timer>, now: Long): Pair<List<Timer>, List<Timer>> {
        val (over, rest) = timers.partition { it.end <= now }
        return rest.filter { it.start - EARLY_MS <= now } to over
    }

    fun isSet(all: List<Timer>, channel: LiveChannel, p: Programme) = all.any { it.channel == channel.key && it.start == p.start }

    fun add(context: Context, channel: LiveChannel, p: Programme) {
        val app = context.applicationContext
        load(app)
        val t = Timer(channel.key, p.title, p.picture, p.start, p.end)
        keep(app, _all.value.filter { it.id != t.id } + t)
        AppLogger.i(TAG, "Set: ${t.title} on ${channel.label} at ${java.time.Instant.ofEpochMilli(t.start)}")
        run(app)
    }

    fun remove(context: Context, id: String) {
        val app = context.applicationContext
        load(app)
        val t = _all.value.find { it.id == id } ?: return
        alarms(app).cancel(intentOf(app, t))
        synchronized(this) { keep(app, _all.value.filter { it.id != id }) }
        AppLogger.i(TAG, "Taken back: $id")
        TvSubscriptions.skip(t)
    }

    /** What the show [key] has set from now on is [wanted], for the days that are [known]; one set by hand stays as it is. */
    @Synchronized
    internal fun plan(context: Context, key: String, wanted: List<Timer>, known: (Timer) -> Boolean) {
        val app = context.applicationContext
        load(app)
        val (all, gone) = planned(_all.value, key, wanted, known)
        if (all == _all.value) return
        gone.forEach { alarms(app).cancel(intentOf(app, it)) }
        AppLogger.i(TAG, "Planned $key: ${wanted.joinToString { java.time.Instant.ofEpochMilli(it.start).toString() }}")
        keep(app, all)
        run(app)
    }

    /** [all] with the timers of [key] made [wanted], and those that went. */
    internal fun planned(all: List<Timer>, key: String, wanted: List<Timer>, known: (Timer) -> Boolean): Pair<List<Timer>, List<Timer>> {
        val ids = wanted.map { it.id }.toSet()
        val gone = all.filter { it.show == key && it.id !in ids && known(it) }
        val others = all.filter { it !in gone && !(it.show == key && it.id in ids) }
        val taken = others.map { it.id }.toSet()
        return (others + wanted.filter { it.id !in taken }).sortedBy { it.start } to gone
    }

    /** Starts what is due, says what was missed, and sets an alarm for each of the rest. */
    @Synchronized
    fun run(context: Context) {
        val app = context.applicationContext
        load(app)
        val (now, missed) = due(_all.value, System.currentTimeMillis())
        for (t in now) {
            // kept when it can't be started: the next run (the app opening) tries again
            if (Recordings.startTimer(app, t)) keep(app, _all.value - t)
        }
        if (missed.isNotEmpty()) {
            keep(app, _all.value - missed.toSet())
            missed.forEach { AppLogger.w(TAG, "Missed: ${it.title}"); RecordingService.tell(app, it.id, "Nenahralo sa: ${it.title}", "Nahrávanie sa v čase vysielania nespustilo, telefón bol možno vypnutý.", null) }
        }
        for (t in _all.value - now.toSet()) {
            val at = t.start - EARLY_MS
            val exact = Build.VERSION.SDK_INT < 31 || alarms(app).canScheduleExactAlarms()
            if (exact) alarms(app).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intentOf(app, t))
            else alarms(app).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intentOf(app, t))
        }
    }

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)
    private fun intentOf(context: Context, t: Timer): PendingIntent = PendingIntent.getBroadcast(
        context, t.id.hashCode(), Intent(context, Ring::class.java).setAction("ring:${t.id}"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** An alarm, or the phone has restarted or the app was updated (which both drop the alarms). */
    class Ring : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            AppLogger.i(TAG, "Woken: ${intent.action}")
            Recordings.restore(context)
            run(context)
        }
    }
}
