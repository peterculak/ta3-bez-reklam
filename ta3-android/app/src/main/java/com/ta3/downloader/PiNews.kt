package com.ta3.downloader

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Tells when a film this phone sent to the Raspberry Pi is downloaded, or can't be. The Pi can't reach the phone, so the
 * phone asks: whenever the app looks at the Pi anyway, and [PiNewsWorker] every few seconds for as long as a film is on
 * its way, with its bar on the locked screen ([LiveProgress]). Where Android doesn't let that run, it looks every few minutes.
 */
object PiNews {
    private const val PREFS = "raspberry_news"
    private const val WAITING = "waiting"
    private const val SINCE = "since"
    private const val WORK = "raspberry-news"
    private const val TAG = "PiNews"
    /** After so long without the Pi it stops asking (the next look in the app still tells). */
    private const val GIVE_UP_MS = 3 * 24 * 3600_000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What came of the films waited for. */
    internal class News(val finished: List<PiLink.Film>, val failed: List<PiLink.Film>, val still: Set<String>)

    /** One that is no longer on the Pi was deleted: nothing to tell. */
    internal fun of(waiting: Set<String>, films: List<PiLink.Film>): News {
        val mine = films.filter { it.id in waiting }
        return News(mine.filter { it.state == "done" }, mine.filter { it.state == "error" }, mine.filter { it.running }.map { it.id }.toSet())
    }

    /** Minutes until the next look: near the end of the film, but not too often. */
    internal fun nextMinutes(films: List<PiLink.Film>, waiting: Set<String>, bytesPerSecond: Long = 700_000): Long {
        val left = films.filter { it.id in waiting && it.state == "downloading" && it.size > 0 }.minOfOrNull { it.size - it.received } ?: return 10
        return (left / bytesPerSecond / 60).coerceIn(2, 15)
    }

    /** The phone has just sent this film. */
    @Synchronized
    fun waitFor(context: Context, id: String) {
        val p = prefs(context)
        p.edit().putStringSet(WAITING, p.getStringSet(WAITING, emptySet())!! + id).putLong(SINCE, System.currentTimeMillis()).apply()
        watch(context)
    }

    /** The worker is at it. */
    @Volatile internal var watching = false
    private var asked = 0L

    private fun watch(context: Context) {
        val now = System.currentTimeMillis()
        if (watching || now - asked < 30_000) return
        asked = now
        schedule(context, 0)
    }

    /** The Pi has said what it has. Returns whether anything is still waited for. */
    @Synchronized
    fun look(context: Context, disk: PiLink.Disk): Boolean {
        if (!disk.available) return waiting(context)
        if (disk.films.any { it.running } && AppSettings(context).liveProgress) watch(context)   // the TV's too
        val p = prefs(context)
        val waiting = p.getStringSet(WAITING, emptySet())!!
        if (waiting.isEmpty()) return false
        val news = of(waiting, disk.films)
        if (news.still != waiting) p.edit().putStringSet(WAITING, news.still).apply()
        news.finished.forEach { tell(context, it, true) }
        news.failed.forEach { tell(context, it, false) }
        return news.still.isNotEmpty()
    }

    @Synchronized
    fun forget(context: Context) {
        prefs(context).edit().remove(WAITING).apply()
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    internal fun waiting(context: Context) = prefs(context).getStringSet(WAITING, emptySet())!!.isNotEmpty()
    internal fun tooLong(context: Context) = System.currentTimeMillis() - prefs(context).getLong(SINCE, 0) > GIVE_UP_MS
    internal fun waitingIds(context: Context): Set<String> = prefs(context).getStringSet(WAITING, emptySet())!!.toSet()

    internal fun schedule(context: Context, minutes: Long, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        val request = OneTimeWorkRequestBuilder<PiNewsWorker>().setInitialDelay(minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }

    private fun tell(context: Context, f: PiLink.Film, ok: Boolean) {
        NotificationHelper.createChannel(context)
        val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_RASPBERRY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val id = 0x50000000 or (f.id.hashCode() and 0xFFFFFF)
        val text = if (ok) "Je na Raspberry, môžete ho pozerať." else f.error ?: "Raspberry ho nedokázalo stiahnuť."
        val n = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_ID)
            .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle((if (ok) "Stiahnuté: " else "Nestiahnuté: ") + com.ta3.downloader.ui.filmTitle(f))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true).build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) { }
        AppLogger.i(TAG, "Told: ${f.id} ${f.state}")
    }
}

class PiNewsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (PiLink.load(context) == null) return Result.success()
        val eta = LiveProgress.Eta()
        var bar: LiveProgress.Bar? = null
        var promoted = false
        var shown = false
        var misses = 0
        PiNews.watching = true
        try {
            while (true) {
                var films: List<PiLink.Film>? = null
                try {
                    val disk = PiLink.refresh(context)   // tells what is new
                    if (disk.available) films = disk.films
                } catch (e: PiLink.PiException) {
                    if (e.removed) return Result.success()
                }
                if (films != null) {
                    misses = 0
                    bar = LiveProgress.pi(films, eta) ?: return Result.success()
                } else misses++
                // not at home and Tailscale is off, or the Pi is: it doesn't keep the phone awake for long
                if (misses >= (if (promoted) 20 else 2)) return later(15)
                // turned off in Nastavenia: only a look now and then, for the news
                if (!AppSettings(context).liveProgress) return later(films?.let { PiNews.nextMinutes(it, PiNews.waitingIds(context)) } ?: 15)
                if (AppVisible.isVisible) shown = false
                else bar?.let { b ->
                    val n = LiveProgress.notification(context, LiveProgress.ID_PI, if (misses > 2) b.copy(text = "Raspberry neodpovedá") else b)
                    if (promoted) LiveProgress.post(context, LiveProgress.ID_PI, n)
                    else try {
                        setForeground(LiveProgress.info(LiveProgress.ID_PI, n))
                        promoted = true
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.w("PiNews", "Android doesn't let it run: ${e.message}")
                        return later(films?.let { PiNews.nextMinutes(it, PiNews.waitingIds(context)) } ?: 15)
                    }
                    shown = true
                }
                // the app was left: its bar comes at once
                for (i in 1..10) { kotlinx.coroutines.delay(1_000); if (!shown && !AppVisible.isVisible) break }
            }
        } finally {
            PiNews.watching = false
            LiveProgress.cancel(context, LiveProgress.ID_PI)
        }
    }

    /** This very work is replaced once it is done. */
    private fun later(minutes: Long): Result {
        if (PiNews.waiting(applicationContext) && !PiNews.tooLong(applicationContext)) PiNews.schedule(applicationContext, minutes, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
