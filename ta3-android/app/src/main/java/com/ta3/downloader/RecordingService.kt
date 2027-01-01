package com.ta3.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Records [Recordings.active] with the screen off and the app closed, one job each, and saves them to Stiahnuté. */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashSet<String>()
    /** Stopping by this leaves alone a recording asked for in the same moment. */
    @Volatile private var lastStart = 0
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
    private val wake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ta3:record").apply { setReferenceCounted(false) }
    }
    @Suppress("DEPRECATION")
    private val wifi by lazy {
        applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ta3:record").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Nahrávanie", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
        scope.launch {
            while (isActive) {
                delay(10_000)
                if (Recordings.active.value.isNotEmpty()) getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIF_ID, notification())
        } catch (e: Exception) {
            // started again by the system while the app may not: it goes on when the app is opened
            AppLogger.w(TAG, "Not in the foreground: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.getStringExtra(EXTRA_STOP)?.let { Recordings.stop(this, it) }
        // the system closed the app in the middle and starts the service again
        if (intent == null) Recordings.restore(this)
        synchronized(jobs) {
            for (id in Recordings.active.value.keys) if (jobs.add(id)) scope.launch {
                try { record(id) } finally { ended(id) }
            }
            if (jobs.isEmpty()) stopSelf(lastStart)
        }
        return START_STICKY
    }

    private fun ended(id: String) = synchronized(jobs) {
        jobs -= id
        if (jobs.isEmpty()) { if (wake.isHeld) wake.release(); if (wifi.isHeld) wifi.release(); stopSelf(lastStart) }
        Unit
    }

    private fun going(id: String): Boolean = Recordings.active.value[id]?.let { !it.over && System.currentTimeMillis() < it.end } == true

    private suspend fun record(id: String) {
        val first = Recordings.active.value[id] ?: return
        val channel = first.live
        wake.acquire(Recordings.LONGEST_MS + 3_600_000L)
        wifi.acquire()
        DownloadStateTracker.recording(first.episode(), 0f, "Nahráva sa")
        val tape = LiveTape(Recordings.picture(this, id), Recordings.sound(this, id), MAX_HEIGHT)
        var failed = 0
        var framed = first.picture != null
        while (channel != null && going(id)) {
            try {
                OnWifi.open(this, http).use { net ->
                    val address = LiveTv.address(channel, fresh = failed > 0)
                    // stopping doesn't wait for the piece under way
                    coroutineScope {
                        val job = launch {
                            tape.run(address, net.http, { going(id) }, net::check) { seconds ->
                                failed = 0
                                Recordings.change(this@RecordingService, id) { it.copy(seconds = it.seconds + seconds) }?.let { r ->
                                    show(r)
                                    if (!framed && r.seconds > 15) {
                                        framed = true
                                        Recordings.takeFrame(this@RecordingService, id)?.let { pic -> Recordings.change(this@RecordingService, id) { it.copy(picture = pic) }?.let(::show) }
                                    }
                                }
                                if (!Recordings.roomy(Recordings.free(this@RecordingService), Recordings.bytes(this@RecordingService, id))) {
                                    AppLogger.w(TAG, "No more room: ${first.title}")
                                    Recordings.stop(this@RecordingService, id)
                                }
                            }
                        }
                        while (job.isActive && going(id)) delay(300)
                        job.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!going(id)) break
                val wait = if (e is NoWifiException) 3_000L else LiveTv.retryDelay(failed++)
                AppLogger.w(TAG, "${first.title}: ${e.message}, again in $wait ms")
                Recordings.active.value[id]?.let { DownloadStateTracker.recording(it.episode(), progress(it), if (e is NoWifiException) "Nahrávanie čaká na Wi-Fi" else "Nahrávanie čaká na signál") }
                delay(wait)
            }
        }
        save(id)
    }

    private fun progress(r: Recording) = ((System.currentTimeMillis() - r.start).toFloat() / (r.end - r.start).coerceAtLeast(1)).coerceIn(0f, 1f)
    private fun show(r: Recording) = DownloadStateTracker.recording(r.episode(), progress(r), "Nahráva sa · ${minutes(r)}")

    private suspend fun save(id: String) {
        val r = Recordings.change(this, id) { it.copy(over = true) } ?: return
        val episode = r.episode()
        val picture = Recordings.picture(this, id)
        if (picture.length() < 100_000) {
            AppLogger.w(TAG, "Nothing recorded: ${r.title}")
            Recordings.forget(this, id)
            DownloadStateTracker.removeDownload(id)
            tell(this, id, "Nenahralo sa: ${r.title}", "Z kanála ${r.live?.label.orEmpty()} neprišiel obraz.", null)
            return
        }
        DownloadStateTracker.recording(episode, 1f, "Ukladá sa…")
        try {
            val file = DownloadManager(this).saveRecording(episode, picture, Recordings.sound(this, id).takeIf { it.length() > 0 })
            AppLogger.i(TAG, "Saved: ${file.localPath}, ${r.seconds.toInt()} s, ${file.fileSizeBytes / 1_000_000} MB")
            Recordings.forget(this, id)
            TvSubscriptions.saved(this, r)
            com.ta3.downloader.ui.MediaDuration.of(file.localPath, file.fileSizeBytes)?.let { Cuts.recorded(this, r, it.toDouble()) }
            DownloadStateTracker.updateProgress(id, 1f, DownloadStatus.DONE)
            tell(this, id, "Nahraté: ${r.title}", "${r.live?.label.orEmpty()} · ${minutes(r)}", file.localPath)
            delay(1500)
            DownloadStateTracker.removeFinished(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Not saved: ${r.title}: ${e.message}")
            Recordings.change(this, id) { it.copy(tries = it.tries + 1) }
            Recordings.drop(id)
            DownloadStateTracker.removeDownload(id)
            tell(this, id, "Nahrávku sa nepodarilo uložiť", "${r.title}. Skúsi sa to znova pri otvorení aplikácie.", null)
        }
    }

    private fun minutes(r: Recording) = if (r.seconds < 60) "${r.seconds.toInt()} s" else "${(r.seconds / 60).toInt()} min"

    private fun notification(): Notification {
        val all = Recordings.active.value.values.sortedBy { it.start }
        val one = all.singleOrNull()
        fun line(r: Recording) = "${r.live?.label.orEmpty()} · ${r.title}"
        val b = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_record)
            .setContentTitle(when { one == null -> "Nahráva sa: ${all.size}"; one.over -> "Ukladá sa nahrávka"; else -> "Nahráva sa ${line(one)}" })
            .setContentText(if (one != null) (if (one.over) line(one) else "${minutes(one)} · do ${clock(one.end)}") else all.joinToString { it.title })
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(open(this, null, NOTIF_ID))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (one != null && !one.over) b.addAction(0, "Zastaviť a uložiť", PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).putExtra(EXTRA_STOP, one.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        ))
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wake.isHeld) wake.release()
        if (wifi.isHeld) wifi.release()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val CHANNEL = "recording"
        private const val NOTIF_ID = 8770
        private const val EXTRA_STOP = "stop"
        private const val MAX_HEIGHT = 1080

        private fun open(context: Context, path: String?, code: Int): PendingIntent = PendingIntent.getActivity(
            context, code, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply {
                if (path != null) setAction(MainActivity.ACTION_OPEN_DOWNLOAD).putExtra(com.ta3.downloader.widget.WidgetActionActivity.EXTRA_PATH, path)
            }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        /** Says how a recording ended; a tap opens the app, the recording at [path], or with [cut] the page that cuts it. */
        internal fun tell(context: Context, id: String, title: String, text: String, path: String?, cut: Boolean = false) {
            NotificationHelper.createChannel(context)
            context.getSystemService(NotificationManager::class.java).notify(
                id.hashCode(),
                NotificationCompat.Builder(context, NotificationHelper.CHANNEL_ID).setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title).setContentText(text).setAutoCancel(true).setOnlyAlertOnce(true).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(if (cut) com.ta3.downloader.ui.CutActivity.pending(context, id) else open(context, path, id.hashCode())).build()
            )
        }

        internal fun clock(at: Long): String =
            java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))
    }
}
