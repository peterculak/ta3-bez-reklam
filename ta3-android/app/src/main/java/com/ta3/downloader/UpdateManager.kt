package com.ta3.downloader

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val sizeBytes: Long)

sealed class UpdateStatus {
    object Idle : UpdateStatus()
    object Checking : UpdateStatus()
    object UpToDate : UpdateStatus()
    data class Available(val info: UpdateInfo) : UpdateStatus()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateStatus()
    data class Installing(val info: UpdateInfo) : UpdateStatus()
    /** The user has not allowed this app to install packages yet (one-time Android setting). */
    data class NeedsPermission(val info: UpdateInfo) : UpdateStatus()
    data class Error(val message: String) : UpdateStatus()
}

/**
 * Self-update from GitHub Releases.
 *
 * The APK is installed over the running app through [PackageInstaller] (an in-place update), so SharedPreferences,
 * the WorkManager queue and everything under Downloads/ survive. Safety nets, because a failed or mismatched
 * install would otherwise push the user towards uninstalling (which WOULD lose app data):
 *  - only releases with a higher versionCode than the installed one are considered,
 *  - the downloaded APK must carry the same signing certificate as the installed app, otherwise it is discarded.
 */
object UpdateManager {
    private const val TAG = "UpdateManager"
    const val REPO = "peterculak/ta3-bez-reklam"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    /** Set by MainActivity so the install receiver knows whether it may open the system confirm dialog directly. */
    @Volatile var appVisible: Boolean = false

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun installedVersionName(): String = BuildConfig.VERSION_NAME
    fun installedVersionCode(): Int = BuildConfig.VERSION_CODE

    /** Parses the trailing number of a tag such as "v1.0.123" -> 123. */
    fun versionCodeFromTag(tag: String): Int? = tag.trim().substringAfterLast('.').filter { it.isDigit() }.toIntOrNull()

    /** Query GitHub for the latest release. Returns the release if it is newer than the installed app, else null. */
    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        _status.value = UpdateStatus.Checking
        try {
            val req = Request.Builder().url(LATEST_URL)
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
                _status.value = UpdateStatus.Available(info)
                info
            } else {
                AppLogger.i(TAG, "Up to date (installed ${installedVersionName()}, latest ${info?.versionName})")
                _status.value = UpdateStatus.UpToDate
                null
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Update check failed: ${e.message}")
            _status.value = UpdateStatus.Error("Kontrola zlyhala: ${e.message}")
            null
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

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Download [info], verify its signature and hand it to the system installer. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) = withContext(Dispatchers.IO) {
        if (!canInstall(context)) {
            _status.value = UpdateStatus.NeedsPermission(info)
            return@withContext
        }
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "ta3-${info.versionName}.apk")
            download(info, file)
            if (!signatureMatchesInstalled(context, file)) {
                file.delete()
                error("podpis aktualizácie nesedí s nainštalovanou aplikáciou")
            }
            _status.value = UpdateStatus.Installing(info)
            install(context, file, info)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Update failed: ${e.message}")
            _status.value = UpdateStatus.Error("Aktualizácia zlyhala: ${e.message}")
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

    private fun install(context: Context, apk: File, info: UpdateInfo) {
        val installer = context.packageManager.packageInstaller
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
            val intent = Intent(context, UpdateInstallReceiver::class.java).putExtra("version_name", info.versionName)
            val pi = PendingIntent.getBroadcast(
                context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            AppLogger.i(TAG, "Committing install session $sessionId for ${info.versionName}")
            session.commit(pi.intentSender)
        }
    }

    internal fun reportInstallFailure(message: String) {
        _status.value = UpdateStatus.Error("Inštalácia zlyhala: $message")
    }

    /** Check and, if a newer release exists, install it. Used by the background worker and on app start. */
    suspend fun checkAndInstall(context: Context) {
        val info = checkForUpdate(context) ?: return
        downloadAndInstall(context, info)
    }
}
