package com.ta3.downloader

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLogger {
    private var logFile: File? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    
    private const val MAX_BYTES = 1_000_000

    var isEnabled: Boolean = false

    fun init(context: Context) {
        logFile = File(context.getExternalFilesDir(null), "app_logs.txt")
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        writeToFile("DEBUG", tag, message, null)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        writeToFile("INFO", tag, message, null)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        Log.w(tag, message, throwable)
        writeToFile("WARN", tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        Log.e(tag, message, throwable)
        writeToFile("ERROR", tag, message, throwable)
    }

    @Synchronized
    private fun writeToFile(level: String, tag: String, message: String, throwable: Throwable?) {
        if (!isEnabled) return
        val file = logFile ?: return
        try {
            if (file.length() > MAX_BYTES) {
                file.writeText(file.readText().takeLast(MAX_BYTES / 2).substringAfter("\n"))
            }
            FileWriter(file, true).use { writer ->
                val time = dateFormat.format(Date())
                writer.append("[$time] $level/$tag: $message\n")
                throwable?.let {
                    writer.append(Log.getStackTraceString(it))
                    writer.append("\n")
                }
            }
        } catch (e: IOException) {
            Log.e("AppLogger", "Failed to write to log file", e)
        }
    }

    // ─── Crashes and sharing ──────────────────────────────────────────────────

    private var crashFile: File? = null
    private const val CRASH_PREFS = "crash"
    private const val KEY_PENDING = "pending"

    /**
     * Writes every crash to crash.txt (whether or not logging is on) and remembers it, so the next start can offer
     * to send it ([takeCrashPending]); then lets Android close the app as usual.
     */
    fun installCrashHandler(context: Context) {
        val app = context.applicationContext
        crashFile = File(app.getExternalFilesDir(null), "crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val file = crashFile
                if (file != null) {
                    if (file.length() > 200_000) file.writeText(file.readText().takeLast(100_000))
                    FileWriter(file, true).use {
                        it.append("[${dateFormat.format(Date())}] CRASH v${versionOf(app)} thread=${thread.name}\n")
                        it.append(Log.getStackTraceString(error)).append("\n")
                    }
                }
                app.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PENDING, true).commit()
            } catch (_: Throwable) {}
            previous?.uncaughtException(thread, error)
        }
    }

    /** True once after a crash (and clears it): the app offers to share the logs. */
    fun takeCrashPending(context: Context): Boolean {
        val prefs = context.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_PENDING, false).also { if (it) prefs.edit().putBoolean(KEY_PENDING, false).apply() }
    }

    private fun versionOf(context: Context): String = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
    } catch (_: Exception) { "?" }

    /**
     * Opens the share sheet with one text file: app and phone version, crashes, the log file (when logging is on)
     * and the app's recent system log, so a problem can be sent from any phone with two taps.
     */
    fun share(context: Context) {
        try {
            val dir = File(context.cacheDir, "logs").apply { mkdirs() }
            val out = File(dir, "ta3-logy.txt")
            val logcat = try {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "3000", "--pid=${android.os.Process.myPid()}"))
                p.inputStream.bufferedReader().readText()
            } catch (e: Exception) { "(logcat unavailable: ${e.message})" }
            out.writeText(buildString {
                append("TA3 Downloader v${versionOf(context)}\n")
                append("Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n")
                append("Shared ${dateFormat.format(Date())}\n\n")
                append("===== Crashes =====\n")
                append(crashFile?.takeIf { it.exists() }?.readText()?.takeLast(100_000)?.ifBlank { null } ?: "(none)\n")
                append("\n===== App log =====\n")
                append(logFile?.takeIf { it.exists() }?.readText()?.takeLast(400_000)?.ifBlank { null } ?: "(logging off or empty)\n")
                append("\n===== System log (this run) =====\n")
                append(logcat.takeLast(400_000))
            })
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                putExtra(android.content.Intent.EXTRA_SUBJECT, "TA3 Downloader – logy")
                clipData = android.content.ClipData.newUri(context.contentResolver, "ta3-logy.txt", uri) // lets the share sheet read it
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(android.content.Intent.createChooser(send, "Zdieľať logy").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.e("AppLogger", "Share logs failed", e)
            android.widget.Toast.makeText(context, "Logy sa nepodarilo pripraviť: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun getLogFile(): File? {
        return logFile
    }

    fun clearLogs() {
        logFile?.let {
            if (it.exists()) {
                it.delete()
            }
            it.createNewFile()
        }
    }
}
