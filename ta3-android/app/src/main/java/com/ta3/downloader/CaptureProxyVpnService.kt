package com.ta3.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * VpnService that routes traffic to a local capture-proxy (MITM proxy) on localhost:8080.
 * Used to record Cloudflare challenge payloads from Chrome on the phone.
 */
class CaptureProxyVpnService : VpnService() {
    companion object {
        const val PROXY_HOST = "127.0.0.1"
        const val PROXY_PORT = 8080
        const val MTU = 1400

        @Volatile var onStatusChange: ((String) -> Unit)? = null
        @Volatile var onCaptureComplete: ((File) -> Unit)? = null
    }

    @Volatile private var running = false
    private val lock = Mutex()
    private var vpnInterface: ParcelFileDescriptor? = null
    private var proxyThread: Thread? = null
    private var captureProxyProcess: Process? = null
    private var outputDir: File? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            "START_CAPTURE" -> startCapture()
            "STOP_CAPTURE" -> stopCapture()
        }
        return START_STICKY
    }

    private fun startCapture() {
        CoroutineScope(Dispatchers.IO).launch {
            lock.withLock {
                if (running) return@withLock
                running = true
                onStatusChange?.invoke("Starting capture-proxy...")
                try {
                    // Start as foreground service (required for VpnService on Android 8+)
                    startForegroundServiceWithNotification()
                    startCaptureProxy()
                    startVpn()
                    startProxyLoop()
                    // Launch Chrome on main thread
                    Handler(Looper.getMainLooper()).post { launchChrome() }
                    onStatusChange?.invoke("Recording... Chrome opened at markiza.sk")
                } catch (e: Exception) {
                    AppLogger.e("CaptureProxyVpn", "Failed to start capture: ${e.message}")
                    onStatusChange?.invoke("Error: ${e.message}")
                    cleanup()
                }
            }
        }
    }

    private fun startForegroundServiceWithNotification() {
        val channelId = "capture_proxy_vpn"
        val channelName = "Capture Proxy VPN"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_LOW)
            channel.description = "Capturing Cloudflare challenge for Markíza"
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Markíza Cloudflare Capture")
            .setContentText("Recording Cloudflare challenge...")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+ requires foreground service type: FOREGROUND_SERVICE_TYPE_SPECIAL_USE = 0x40000000
            startForeground(1, notification, 0x40000000)
        } else {
            startForeground(1, notification)
        }
    }

    private fun launchChrome() {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.markiza.sk/videa/cele-epizody"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Prefer Chrome
            intent.setPackage("com.android.chrome")
            startActivity(intent)
            AppLogger.i("CaptureProxyVpn", "Launched Chrome to markiza.sk")
        } catch (e: Exception) {
            AppLogger.w("CaptureProxyVpn", "Failed to launch Chrome: ${e.message}")
            // Fallback: try without package restriction
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.markiza.sk/videa/cele-epizody"))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            } catch (e2: Exception) {
                AppLogger.e("CaptureProxyVpn", "Failed to launch any browser: ${e2.message}")
            }
        }
    }

    private fun startCaptureProxy() {
        // Use native library directory which allows execution
        val nativeLibDir = applicationInfo.nativeLibraryDir
        val binFile = findCaptureProxyBinary(nativeLibDir)
            ?: throw Exception("libcapture_proxy.so not found in native library directory: $nativeLibDir")

        val cacheDir = cacheDir.absolutePath
        val profileJson = File(cacheDir, "cfsolve_profile/safari-26-ios.json")
        if (!profileJson.exists()) {
            throw Exception("Base fingerprint profile not found")
        }

        // Build command: capture-proxy --fingerprint <profile> --port 8080 --out <output-dir>
        val outDir = File(cacheDir, "capture_markiza_${System.currentTimeMillis()}")
        outDir.mkdirs()
        outputDir = outDir

        val cmd = listOf(
            binFile.absolutePath,
            "--fingerprint", profileJson.absolutePath,
            "--port", PROXY_PORT.toString(),
            "--out", outDir.absolutePath,
            "--ca", File(outDir, "ca.pem").absolutePath
        )

        AppLogger.i("CaptureProxyVpn", "Starting capture-proxy: ${cmd.joinToString(" ")}")
        captureProxyProcess = Runtime.getRuntime().exec(cmd.toTypedArray())

        // Read stderr for debugging
        Thread {
            captureProxyProcess?.errorStream?.bufferedReader()?.use { reader ->
                reader.forEachLine { line ->
                    AppLogger.d("CaptureProxyVpn", "capture-proxy: $line")
                }
            }
        }.start()

        // Wait for proxy to start
        Thread.sleep(2000)
    }

    private fun findCaptureProxyBinary(nativeLibDir: String): File? {
        val base = File(nativeLibDir)
        val candidates = listOf(
            File(base, "libcapture_proxy.so"),
            File(base, "../arm64/libcapture_proxy.so"),
            File(base, "../../lib/arm64/libcapture_proxy.so"),
            File(base.parentFile, "libcapture_proxy.so"),
            File(base.parentFile?.parentFile, "arm64/libcapture_proxy.so"),
        )
        return candidates.firstOrNull { it.exists() }
    }

    private fun startVpn() {
        val builder = Builder()
            .setSession("MarkizaCapture")
            .addAddress("10.0.0.1", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("1.1.1.1")
            .setMtu(MTU)

        // Allow all apps (including Chrome) to use VPN
        vpnInterface = builder.establish()
        AppLogger.i("CaptureProxyVpn", "VPN established: ${vpnInterface?.fd}")
    }

    private fun startProxyLoop() {
        proxyThread = Thread {
            val fileDescriptor = vpnInterface?.fileDescriptor ?: return@Thread
            val input = FileInputStream(fileDescriptor)
            val output = FileOutputStream(fileDescriptor)

            val packet = ByteArray(MTU)
            while (running && !Thread.currentThread().isInterrupted) {
                try {
                    val len = input.read(packet)
                    if (len > 0) {
                        // Forward packet to capture-proxy via local socket
                        forwardToProxy(packet, len)
                    }
                } catch (e: IOException) {
                    if (running) AppLogger.w("CaptureProxyVpn", "VPN read error: ${e.message}")
                    break
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { start() }
    }

    private fun forwardToProxy(packet: ByteArray, len: Int) {
        // Simplified: connect to capture-proxy on localhost:8080
        // In production, use proper TCP/IP stack (e.g., Netty or raw sockets)
        // This is a placeholder - real implementation needs full TCP handling
        try {
            val socket = Socket()
            socket.connect(InetSocketAddress(PROXY_HOST, PROXY_PORT), 1000)
            socket.setSoTimeout(5000)
            val out = socket.getOutputStream()
            out.write(packet, 0, len)
            out.flush()
            // Read response and write back to VPN
            val `in` = socket.getInputStream()
            val response = ByteArray(MTU)
            val rlen = `in`.read(response)
            if (rlen > 0) {
                vpnInterface?.fileDescriptor?.also { fd ->
                    FileOutputStream(fd).write(response, 0, rlen)
                }
            }
            socket.close()
        } catch (e: Exception) {
            AppLogger.w("CaptureProxyVpn", "Proxy forward error: ${e.message}")
        }
    }

    private fun stopCapture() {
        CoroutineScope(Dispatchers.IO).launch {
            lock.withLock {
                if (!running) return@withLock
                running = false
                onStatusChange?.invoke("Stopping capture...")

                proxyThread?.interrupt()
                captureProxyProcess?.destroyForcibly()
                captureProxyProcess = null

                try {
                    vpnInterface?.close()
                } catch (e: Exception) {
                    AppLogger.w("CaptureProxyVpn", "VPN close error: ${e.message}")
                }
                vpnInterface = null

                // Find capture.json
                val outDir = outputDir
                val captureFile: File? = outDir?.listFiles()?.firstOrNull { it.name == "capture.json" }

                if (captureFile != null && captureFile.exists()) {
                    AppLogger.i("CaptureProxyVpn", "Capture saved: ${captureFile.absolutePath}")
                    onCaptureComplete?.invoke(captureFile)
                    onStatusChange?.invoke("Capture complete! Profile saved.")
                } else {
                    onStatusChange?.invoke("Capture failed: no output file")
                }

                stopForeground(true)
                cleanup()
            }
        }
    }

    private fun cleanup() {
        running = false
        proxyThread = null
        captureProxyProcess = null
        vpnInterface = null
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }
}