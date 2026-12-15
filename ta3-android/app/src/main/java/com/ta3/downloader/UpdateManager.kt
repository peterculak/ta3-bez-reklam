package com.ta3.downloader

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.google.gson.JsonParser
import com.ta3.downloader.player.PlaybackService
import com.ta3.downloader.player.Tv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val sizeBytes: Long)

/** What a downloaded version waits for. */
enum class UpdateNeeds {
    /** Nothing: it goes in by itself when the app isn't in use. */
    NOTHING,
    /** Android's one-time permission to install updates of this app. */
    PERMISSION,
    /** A tap: Android doesn't let it in by itself. */
    TAP,
    /** The user tapped, and Android's window was closed without an answer or with a no. */
    CLOSED,
    /** Google Play Protect stopped it. */
    SCAN,
    /** Android refused it for another reason. */
    FAILED
}

/** Why it can't be installed at this moment. */
enum class Busy { NO, ON_SCREEN, WORKING }

sealed class UpdateStatus {
    object Idle : UpdateStatus()
    object Checking : UpdateStatus()
    object UpToDate : UpdateStatus()
    data class Available(val info: UpdateInfo) : UpdateStatus()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateStatus()
    /** Downloaded and checked. */
    data class Ready(val versionName: String, val needs: UpdateNeeds) : UpdateStatus()
    /** Handed to Android; [asked]: after a tap, so Android may be asking something. */
    data class Installing(val versionName: String, val asked: Boolean) : UpdateStatus()
    data class Error(val message: String) : UpdateStatus()
}

/**
 * Self-update from GitHub Releases.
 *
 * A new version is downloaded over Wi-Fi ([prepare]) and goes in when nobody uses the app ([installQuietly]). Where
 * Android wants a tap or a permission first, the app says so (ui/Notices.kt) and the user starts it ([updateNow]).
 * Never while something plays or downloads ([busy]), since installing closes the app.
 *
 * The APK is installed over the running app through [PackageInstaller] (an in-place update), so SharedPreferences,
 * the WorkManager queue and everything under Downloads/ survive. Safety nets, because a failed or mismatched
 * install would otherwise push the user towards uninstalling (which WOULD lose app data):
 *  - only releases with a higher versionCode than the installed one are considered,
 *  - the downloaded APK must carry the same signing certificate as the installed app, otherwise it is discarded.
 */
object UpdateManager {
    private const val TAG = "UpdateManager"
    /** Paused this recently, it is likely to be played on. */
    private val PAUSED_MS = TimeUnit.MINUTES.toMillis(30)
    private val LATER_MS = TimeUnit.HOURS.toMillis(6)
    private val NOTIFY_MS = TimeUnit.HOURS.toMillis(24)
    /** How long a tap (on install, on allowing) counts. */
    private val ASKED_MS = TimeUnit.MINUTES.toMillis(10)

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()
    /** "Neskôr" was tapped: no notice before this time. */
    private val _laterUntil = MutableStateFlow(0L)
    val laterUntil: StateFlow<Long> = _laterUntil.asStateFlow()

    /** How many of the app's screens are up (the floating window is one too). */
    @Volatile private var screens = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** When a version was last handed to Android. */
    @Volatile private var handedMs = 0L
    /** Android's confirm/verification window for the pending session, to bring back on a retry instead of starting the session over. */
    @Volatile private var pendingConfirm: Intent? = null
    /** Android has it; after a while without a word, its window was left unanswered. */
    private val installing get() = _status.value is UpdateStatus.Installing && System.currentTimeMillis() - handedMs < ASKED_MS
    /** One check, download or hand-over at a time. */
    private val work = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun installedVersionName(): String = BuildConfig.VERSION_NAME
    fun installedVersionCode(): Int = BuildConfig.VERSION_CODE

    /** Once for each run of the app, before any of its screens. */
    fun start(app: Application) {
        _laterUntil.value = AppSettings(app).updateLaterUntilMs
        scope.launch(Dispatchers.IO) { if (_status.value == UpdateStatus.Idle) showReady(app) }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) {
                if (screens++ > 0) return
                UpdateWorker.appOpened(app)
                NotificationHelper.clearUpdates(app)
                UpdateWorker.runNow(app)
                backFromPermission(app)
            }
            override fun onActivityStopped(a: Activity) {
                if (--screens == 0 && AppSettings(app).autoUpdateEnabled && readyFile(app) != null) UpdateWorker.appLeft(app)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Something plays, was paused a moment ago, or downloads: an update has to wait. */
    private fun working(asked: Boolean): Boolean =
        PlaybackService.playing.value || Tv.device != null || Tv.connecting ||
            !asked && System.currentTimeMillis() - PlaybackService.stoppedMs < PAUSED_MS ||
            // looking for new episodes can start over; what it downloads is in the list too
            !asked && AutoDownloadWorker.isRunning || DownloadStateTracker.activeDownloads.value.values.any { it.running }

    fun busy(): Busy = if (screens > 0) Busy.ON_SCREEN else if (working(asked = false)) Busy.WORKING else Busy.NO

    // ─── Finding and downloading ───────────────────────────────────────────────

    /** Parses the trailing number of a tag such as "v1.0.123" -> 123. */
    fun versionCodeFromTag(tag: String): Int? = tag.trim().substringAfterLast('.').filter { it.isDigit() }.toIntOrNull()

    /** Query GitHub for the latest release. Returns the release if it is newer than the installed app, else null. */
    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        work.withLock {
            if (installing) return@withLock null
            _status.value = UpdateStatus.Checking
            try {
                val req = Request.Builder().url(BuildConfig.UPDATE_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "ta3-downloader/${BuildConfig.VERSION_NAME}")
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("GitHub HTTP ${resp.code}")
                    resp.body?.string() ?: error("empty response")
                }
                val info = parseRelease(body)
                AppSettings(context).lastUpdateCheckMs = System.currentTimeMillis()
                if (info != null && info.versionCode > installedVersionCode()) {
                    AppLogger.i(TAG, "Update available: ${info.versionName} (installed ${installedVersionName()})")
                    if (readyCode(context) != info.versionCode || !showReady(context)) _status.value = UpdateStatus.Available(info)
                    info
                } else {
                    AppLogger.i(TAG, "Up to date (installed ${installedVersionName()}, latest ${info?.versionName})")
                    _status.value = UpdateStatus.UpToDate
                    null
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Update check failed: ${e.message}")
                // one downloaded before can still go in
                if (!showReady(context)) _status.value = UpdateStatus.Error("Nepodarilo sa zistiť, či je nová verzia. Skús to o chvíľu znova.")
                null
            }
        }
    }

    internal fun parseRelease(json: String): UpdateInfo? {
        val obj = JsonParser.parseString(json).asJsonObject
        val tag = obj.get("tag_name")?.asString ?: return null
        val code = versionCodeFromTag(tag) ?: return null
        val apk = obj.getAsJsonArray("assets")?.map { it.asJsonObject }
            ?.firstOrNull { it.get("name")?.asString?.endsWith(".apk") == true } ?: return null
        return UpdateInfo(
            versionCode = code,
            versionName = tag.removePrefix("v"),
            apkUrl = apk.get("browser_download_url").asString,
            sizeBytes = apk.get("size")?.asLong ?: 0L
        )
    }

    /** Downloaded versions, named by their version; one still downloading ends in .part. */
    private fun dir(context: Context) = File(context.cacheDir, "updates")
    private fun readyFile(context: Context): File? = dir(context).listFiles()
        ?.filter { it.extension == "apk" && (codeOf(it) ?: 0) > installedVersionCode() }?.maxByOrNull { codeOf(it) ?: 0 }
    private fun codeOf(apk: File) = versionCodeFromTag(apk.nameWithoutExtension)
    private fun nameOf(apk: File) = apk.nameWithoutExtension.removePrefix("ta3-")
    private fun readyCode(context: Context) = readyFile(context)?.let(::codeOf)

    fun isReady(info: UpdateInfo) = (_status.value as? UpdateStatus.Ready)?.versionName == info.versionName

    /** Shows the version that is downloaded, if there is one. */
    private fun showReady(context: Context): Boolean {
        val file = readyFile(context) ?: return false
        _status.value = UpdateStatus.Ready(nameOf(file), needs(context, file))
        return true
    }

    private fun needs(context: Context, file: File): UpdateNeeds =
        if (!canInstall(context)) UpdateNeeds.PERMISSION
        else neededBefore(AppSettings(context).updateNeeds, codeOf(file) ?: 0, silent = Build.VERSION.SDK_INT >= 31)

    /** What [saved] ("versionCode:needs") says about version [code]; [silent]: this Android can do without a tap. */
    internal fun neededBefore(saved: String, code: Int, silent: Boolean): UpdateNeeds =
        UpdateNeeds.entries.find { saved == "$code:${it.name}" } ?: if (silent) UpdateNeeds.NOTHING else UpdateNeeds.TAP

    private fun setNeeds(context: Context, needs: UpdateNeeds) {
        AppSettings(context).updateNeeds = "${readyCode(context)}:${needs.name}"
        if (!showReady(context)) _status.value = UpdateStatus.Idle
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Downloads [info] and checks whose it is. True when it can be installed. */
    suspend fun prepare(context: Context, info: UpdateInfo): Boolean = withContext(Dispatchers.IO) {
        work.withLock {
            if (readyCode(context) == info.versionCode) return@withLock showReady(context)
            try {
                val dir = dir(context).apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val part = File(dir, "ta3-${info.versionName}.part")
                download(info, part)
                if (!signatureMatchesInstalled(context, part)) {
                    part.delete()
                    error("the update is signed with another key")
                }
                if (!part.renameTo(File(dir, "ta3-${info.versionName}.apk"))) error("could not keep the download")
                showReady(context)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Update download failed: ${e.message}")
                _status.value = UpdateStatus.Error("Novú verziu sa nepodarilo stiahnuť. Skús to znova.")
                false
            }
        }
    }

    private fun download(info: UpdateInfo, target: File) {
        _status.value = UpdateStatus.Downloading(info, 0)
        val req = Request.Builder().url(info.apkUrl).header("User-Agent", "ta3-downloader/${BuildConfig.VERSION_NAME}").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("download HTTP ${resp.code}")
            val body = resp.body ?: error("empty download")
            val total = body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
            var done = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != lastPct) { lastPct = pct; _status.value = UpdateStatus.Downloading(info, pct) }
                    }
                }
            }
            if (total > 0 && done != total) error("incomplete download ($done/$total B)")
        }
        AppLogger.i(TAG, "Downloaded ${target.length()} B to ${target.name}")
    }

    @Suppress("DEPRECATION")
    private fun signatureMatchesInstalled(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)?.signingInfo?.apkContentsSigners ?: return false
        val installed = pm.getPackageInfo(context.packageName, flags).signingInfo?.apkContentsSigners ?: return false
        val a = archive.map { it.toCharsString() }.toSet()
        val b = installed.map { it.toCharsString() }.toSet()
        return a.isNotEmpty() && a == b
    }

    // ─── Installing ────────────────────────────────────────────────────────────

    /** Installs the downloaded version if it needs nobody and nobody needs the app. Returns what stands in the way. */
    suspend fun installQuietly(context: Context): Busy = withContext(Dispatchers.IO) {
        work.withLock {
            val file = readyFile(context) ?: return@withLock Busy.NO
            if (installing) return@withLock Busy.NO
            when (val needs = needs(context, file)) {
                UpdateNeeds.NOTHING -> {
                    val busy = busy()
                    AppLogger.i(TAG, "Quiet update to ${nameOf(file)}: busy=$busy")
                    if (busy == Busy.NO) install(context, file, asked = false)
                    busy
                }
                else -> {
                    showReady(context)
                    if (needs == UpdateNeeds.PERMISSION || needs == UpdateNeeds.TAP) tellOutside(context)
                    Busy.NO
                }
            }
        }
    }

    /** The user tapped to update: downloads it if need be, then installs it. [context]: a screen of the app. */
    fun updateNow(context: Context) {
        val app = context.applicationContext
        AppLogger.i(TAG, "updateNow: installed=${installedVersionCode()} files=${dir(app).listFiles()?.joinToString(",") { "${it.name}(code=${codeOf(it)})" }}")
        scope.launch {
            val before = _status.value
            if (before is UpdateStatus.Checking || before is UpdateStatus.Downloading) return@launch
            if (before is UpdateStatus.Installing) {
                // Android's window for this very session (confirm, or Play Protect scanning) is what a retry wants,
                // not a new session that abandons it mid-scan
                pendingConfirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return@launch
            }
            if (withContext(Dispatchers.IO) { readyFile(app) } == null) {
                val info = (before as? UpdateStatus.Available)?.info ?: checkForUpdate(app) ?: return@launch
                if (!prepare(app, info)) return@launch
            }
            if (!canInstall(app)) {
                askPermission(context)
                return@launch
            }
            if (working(asked = true)) {
                // the button isn't offered then, but something may have begun during the download
                withContext(Dispatchers.IO) { showReady(app) }
                return@launch
            }
            withContext(Dispatchers.IO) { work.withLock { readyFile(app)?.let { install(app, it, asked = true) } } }
        }
    }

    /** Android's page with the switch that lets this app install its updates. */
    private fun askPermission(context: Context) {
        AppSettings(context).updatePermissionMs = System.currentTimeMillis()
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) { AppLogger.e(TAG, "No page for allowing installs: ${e.message}") }
    }

    /** Back from [askPermission] with the switch on: carries on with what was tapped. */
    private fun backFromPermission(app: Context) {
        val s = AppSettings(app)
        if (s.updatePermissionMs == 0L) return
        val recent = System.currentTimeMillis() - s.updatePermissionMs < ASKED_MS
        s.updatePermissionMs = 0L
        if (recent && canInstall(app)) updateNow(app)
    }

    private fun install(context: Context, apk: File, asked: Boolean) {
        val settings = AppSettings(context)
        // a downloaded version this phone has already moved past (a newer build installed by hand since it was
        // downloaded) must never reach Android: it rejects it as a downgrade the moment the user confirms, which
        // looks like the dialog simply swallowing the tap. The filename filter in readyFile is not relied on alone.
        val archiveCode = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.longVersionCode?.toInt() ?: 0
        if (archiveCode <= installedVersionCode()) {
            AppLogger.w(TAG, "Not installing ${apk.name}: version $archiveCode <= installed ${installedVersionCode()}; clearing stale downloads")
            pendingConfirm = null
            settings.updateSession = -1
            dir(context).deleteRecursively()
            _status.value = UpdateStatus.Idle
            return
        }
        val installer = context.packageManager.packageInstaller
        try {
            // earlier tries nobody answered
            settings.updateSession = -1
            installer.mySessions.forEach { try { installer.abandonSession(it.sessionId) } catch (_: Exception) { } }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("update.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                // writing it took a moment
                if (if (asked) working(asked = true) else busy() != Busy.NO) {
                    session.abandon()
                    showReady(context)
                    return
                }
                settings.updateSession = sessionId
                settings.updateAskedMs = if (asked) System.currentTimeMillis() else 0L
                handedMs = System.currentTimeMillis()
                _status.value = UpdateStatus.Installing(nameOf(apk), asked)
                val pi = PendingIntent.getBroadcast(
                    context, sessionId, Intent(context, UpdateInstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                AppLogger.i(TAG, "Committing install session $sessionId for ${nameOf(apk)} (asked=$asked)")
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Could not hand the update to Android: ${e.message}")
            setNeeds(context, UpdateNeeds.FAILED)
        }
    }

    /** Android wants the user to confirm [session] in its window: shown only if they have just tapped to update. */
    internal fun needsTap(context: Context, session: Int, confirm: Intent) {
        val asked = System.currentTimeMillis() - AppSettings(context).updateAskedMs < ASKED_MS
        if (asked && screens > 0) {
            pendingConfirm = confirm
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        AppSettings(context).updateSession = -1
        try { context.packageManager.packageInstaller.abandonSession(session) } catch (_: Exception) { }
        setNeeds(context, UpdateNeeds.TAP)
        tellOutside(context)
    }

    internal fun installFailed(context: Context, message: String) {
        val s = AppSettings(context)
        val asked = s.updateAskedMs != 0L
        pendingConfirm = null
        s.updateSession = -1
        s.updateAskedMs = 0L
        setNeeds(context, needsAfter(message, asked))
        if (!asked) tellOutside(context)
    }

    /** What an install that ended with [message] needs next; [asked]: the user was there. */
    internal fun needsAfter(message: String, asked: Boolean): UpdateNeeds = when {
        "VERIFICATION" in message -> if (asked) UpdateNeeds.SCAN else UpdateNeeds.TAP
        "ABORTED" in message -> if (asked) UpdateNeeds.CLOSED else UpdateNeeds.TAP
        else -> UpdateNeeds.FAILED
    }

    /** With the app closed, a notification says that a version waits for the user, at most once a day. */
    private fun tellOutside(context: Context) {
        val s = AppSettings(context)
        val now = System.currentTimeMillis()
        if (screens > 0 || now - s.updateNotifiedMs < NOTIFY_MS) return
        s.updateNotifiedMs = now
        NotificationHelper.notifyUpdateReady(context)
    }

    fun later(context: Context) {
        val until = System.currentTimeMillis() + LATER_MS
        AppSettings(context).updateLaterUntilMs = until
        _laterUntil.value = until
    }

    /** The new version runs. */
    internal fun updated(context: Context) {
        val s = AppSettings(context)
        pendingConfirm = null
        NotificationHelper.clearUpdates(context)
        if (System.currentTimeMillis() - s.updateAskedMs < ASKED_MS) NotificationHelper.notifyAppUpdated(context)
        s.updateAskedMs = 0L
        s.updateSession = -1
        s.updateNeeds = ""
        s.updateLaterUntilMs = 0L
        _laterUntil.value = 0L
        dir(context).deleteRecursively()
        _status.value = UpdateStatus.Idle
    }
}
