@file:Suppress("DEPRECATION")

package com.ta3.downloader

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Runs the cfsolve binary (cross-compiled for aarch64-linux-android) on-device to solve Cloudflare Turnstile
 * challenges for markiza.sk. Returns the cf_clearance cookie value.
 */
object Cfsolve {
    private const val TAG = "Cfsolve"
    private const val BINARY_NAME = "cfsolve"
    private const val PROFILE_DIR = "cfsolve_profile"
    private const val MARKIZA_SITEKEY = "9bc446e81c12" // observed from Playwright investigation

    @Volatile private var binaryPath: String? = null
    @Volatile private var profileDir: String? = null
    @Volatile private var initialised = false
    @Volatile private var appContext: Context? = null

    /** Gets the cfsolve binary from native library directory (extracted by PackageManager). */
    @Suppress("UNUSED_PARAMETER")
    suspend fun init(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (initialised) return@withContext true
        try {
            appContext = context.applicationContext
            // Binary is extracted by PackageManager to nativeLibraryDir (lib/arm64/ for arm64-v8a)
            val nativeLibDir = context.applicationInfo.nativeLibraryDir
            val binPath = File(nativeLibDir, "libcfsolve.so").absolutePath
            val binFile = File(binPath)
            if (!binFile.exists() || binFile.length() == 0L) {
                AppLogger.e(TAG, "libcfsolve.so not found in native library dir: $nativeLibDir")
                return@withContext false
            }
            binaryPath = binPath

            // Extract browser profile directory (Safari iOS) - copy to cache dir (profile doesn't need exec)
            val cacheDir = context.cacheDir
            val profileOutDir = File(cacheDir, PROFILE_DIR)
            if (!profileOutDir.exists() || profileOutDir.list()?.isEmpty() != false) {
                copyAssetDir(context, PROFILE_DIR, profileOutDir)
                // Restructure for cfsolve: it expects fingerprint file (safari-26-ios.json) and a sibling
                // directory with same name (safari-26-ios/) containing answers.json + challenge-page-answers.json
                restructureProfile(profileOutDir)
            }
            profileDir = profileOutDir.absolutePath

            // DEBUG: inject captured cf_clearance from assets (2026-12-14)
            try {
                val clearance = context.assets.open("test_clearance.txt").bufferedReader().readText().trim()
                if (clearance.isNotEmpty()) {
                    setClearanceCookie(clearance)
                    AppLogger.i(TAG, "Injected test cf_clearance from assets")
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "No test clearance in assets: ${e.message}")
            }

            initialised = true
            AppLogger.i(TAG, "cfsolve ready at $binaryPath with profile $profileDir")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to init cfsolve: ${e.message}")
            false
        }
    }

    private fun restructureProfile(profileDir: File) {
        val fingerprintFile = File(profileDir, "safari-26-ios.json")
        val subDir = File(profileDir, "safari-26-ios")
        if (fingerprintFile.exists() && !subDir.exists()) {
            subDir.mkdirs()
            File(profileDir, "answers.json").renameTo(File(subDir, "answers.json"))
            File(profileDir, "challenge-page-answers.json").renameTo(File(subDir, "challenge-page-answers.json"))
        }
    }

    private fun copyAssetDir(context: Context, assetDir: String, outDir: File) {
        outDir.mkdirs()
        val assets = context.assets
        val list = assets.list(assetDir) ?: return
        for (name in list) {
            val inFile = "$assetDir/$name"
            val outFile = File(outDir, name)
            if (assets.list(inFile)?.isNotEmpty() == true) {
                copyAssetDir(context, inFile, outFile)
            } else {
                assets.open(inFile).use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
            }
        }
    }

    /**
     * Solves the Cloudflare challenge for [url] (markiza.sk list or episode page).
     * Returns the cf_clearance cookie value, or null on failure.
     */
    suspend fun solve(url: String): String? = withContext(Dispatchers.IO) {
        if (!initialised) return@withContext null
        val bin = binaryPath ?: return@withContext null
        val profile = profileDir ?: return@withContext null
        val ctx = appContext ?: return@withContext null
        // Use cache dir for output (writable), not native lib dir (read-only)
        val outDir = File(ctx.cacheDir, "cfsolve_out_${System.currentTimeMillis()}")
        outDir.mkdirs()

        // cfsolve CLI: challenge --page <url> <out-dir> --solve --fingerprint <profile-json> --sitekey <sitekey> --blank-page
        // --blank-page: render widget on blank page at page's address, avoiding challenge page
        // Proxy disabled for now - test direct connection first
        // Profile dir contains safari-26-ios.json + safari-26-ios/{answers.json,challenge-page-answers.json}
        val fingerprintJson = File(profile, "safari-26-ios.json").absolutePath
        val cmd = listOf(
            bin,
            "--page", url,
            outDir.absolutePath,
            "--solve",
            "--fingerprint", fingerprintJson,
            "--sitekey", MARKIZA_SITEKEY,
            "--blank-page"
        )

        AppLogger.i(TAG, "Running cfsolve for $url")
        val start = System.currentTimeMillis()
        try {
            // Set LD_LIBRARY_PATH so the binary can find libc++_shared.so in nativeLibraryDir
            val nativeLibDir = File(bin).parentFile!!.absolutePath
            val pb = ProcessBuilder(*cmd.toTypedArray())
            pb.environment().put("LD_LIBRARY_PATH", nativeLibDir)
            val proc = pb.start()
            val stdout = String(proc.inputStream.readAllBytes())
            val stderr = String(proc.errorStream.readAllBytes())
            val exit = proc.waitFor(120, TimeUnit.SECONDS)
            val elapsed = System.currentTimeMillis() - start

            if (!exit) {
                proc.destroyForcibly()
                AppLogger.w(TAG, "cfsolve timeout after ${elapsed}ms")
                return@withContext null
            }

            AppLogger.d(TAG, "cfsolve exit=$proc.exitValue() in ${elapsed}ms")
            AppLogger.d(TAG, "stdout: $stdout")
            AppLogger.d(TAG, "stderr: $stderr")

            if (proc.exitValue() != 0) {
                AppLogger.w(TAG, "cfsolve failed: $stderr")
                return@withContext null
            }

            // Parse cf_clearance from stdout (format: "cf_clearance=...; Path=/; ...")
            val clearance = stdout.trim().split('\n').lastOrNull { it.startsWith("cf_clearance=") }
                ?.substringAfter("cf_clearance=")
                ?.substringBefore(';')
                ?.trim()

            if (clearance.isNullOrEmpty()) {
                AppLogger.w(TAG, "No cf_clearance in output")
                return@withContext null
            }

            AppLogger.i(TAG, "Got cf_clearance (${clearance.length} chars)")
            clearance
        } catch (e: Exception) {
            AppLogger.e(TAG, "cfsolve error: ${e.message}")
            null
        } finally {
            // Cleanup work dir
            try { outDir.deleteRecursively() } catch (_: Exception) {}
        }
    }

    /** Sets the cf_clearance cookie for markiza.sk in OkHttp's cookie jar. */
    suspend fun setClearanceCookie(clearance: String): Boolean = withContext(Dispatchers.IO) {
        try {
            // Build HttpUrl without using deprecated parse() - use HttpUrl.Builder
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("www.markiza.sk")
                .build()
            val cookie = okhttp3.Cookie.parse(
                url,
                "cf_clearance=$clearance; Domain=.markiza.sk; Path=/; Secure; HttpOnly; SameSite=Lax"
            ) ?: return@withContext false

            CloudflareFetcher.cookieJar.saveFromResponse(url, listOf(cookie))
            AppLogger.i(TAG, "Injected cf_clearance into cookie jar")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to set cookie: ${e.message}")
            false
        }
    }
}