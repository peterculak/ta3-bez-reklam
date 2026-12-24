package com.ta3.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.ta3.downloader.player.LanHttp

/**
 * Keeps [LanShare] serving while its switch is on, the screen locked included: follows the Wi-Fi (serves on its address,
 * stops off it), and keeps Wi-Fi and the CPU awake only while a TV is fetching, plus a few minutes after.
 */
class LanShareService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var shownAddress: String? = "-"

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) = refresh()
        override fun onLost(n: Network) = refresh()
        override fun onLinkPropertiesChanged(n: Network, lp: LinkProperties) = refresh()
    }

    /** Every few seconds: holds or lets go of the locks by whether a TV fetches now or did lately. */
    private val watch = object : Runnable {
        override fun run() {
            val active = LanShare.busy.get() > 0 || System.currentTimeMillis() - LanShare.lastRequestAt < AWAKE_AFTER_MS
            if (active) hold() else release()
            // the network callbacks come while a lost Wi-Fi is still listed: its address is looked at again here
            follow()
            main.postDelayed(this, 5_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Zdieľanie s TV", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        goForeground(null)
        val cm = getSystemService(ConnectivityManager::class.java)
        cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), network)
        LanShare.onRequest = { hold() }
        main.post(watch)
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!LanShare.isOn(this)) { stopSelf(); return START_NOT_STICKY }
        goForeground(LanShare.status.value.address)
        refresh()
        return START_STICKY
    }

    private fun goForeground(address: String?) {
        val n = notification(address)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(NOTIF_ID, n)
    }

    private fun refresh() { main.post { follow() } }

    /** Serves on the Wi-Fi's address as it is now, none off Wi-Fi; the notification says which. */
    private fun follow() {
        LanShare.serve(this, LanHttp.wifiAddress(this))
        val address = LanShare.status.value.address
        if (address != shownAddress) {
            shownAddress = address
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(address))
        }
    }

    private fun notification(address: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Zdieľa stiahnuté s TV")
            .setContentText(if (address != null) "${LanShare.name(this)} · $address" else "Čaká na Wi-Fi")
            .setOngoing(true).setSilent(true).setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(open)
            .build()
    }

    @Suppress("DEPRECATION")
    @Synchronized
    private fun hold() {
        if (wifiLock == null) wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ta3:lan-share")
            .apply { setReferenceCounted(false) }
        if (wakeLock == null) wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ta3:lan-share").apply { setReferenceCounted(false) }
        if (wifiLock?.isHeld == false) { wifiLock?.acquire(); AppLogger.i("LanShare", "A TV is fetching: Wi-Fi and CPU kept awake") }
        if (wakeLock?.isHeld == false) wakeLock?.acquire(60 * 60 * 1000L)
    }

    @Synchronized
    private fun release() {
        if (wifiLock?.isHeld == true) { wifiLock?.release(); AppLogger.i("LanShare", "No TV fetching: let go of Wi-Fi and CPU") }
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    override fun onDestroy() {
        LanShare.onRequest = null
        main.removeCallbacksAndMessages(null)
        try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) } catch (_: Exception) {}
        release()
        LanShare.stop()
        super.onDestroy()
    }

    /** Starts the service again after the phone restarts or the app is updated, when sharing is on. */
    class Restart : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) LanShare.ensure(context)
        }
    }

    /** Povoliť / Odmietnuť tapped in the notification of a TV asking to connect. */
    class AskAnswer : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            LanShare.answerAsk(context, intent.getBooleanExtra("allow", false))
        }
    }

    companion object {
        private const val ASK_CHANNEL = "lan_share_ask"
        private const val ASK_ID = 8766

        /** A TV asks to connect: a heads-up notification with Povoliť / Odmietnuť, unless the app is open (it shows a dialog). */
        fun showAsk(context: Context, ask: LanShare.Ask) {
            if (AppVisible.isVisible) return
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(ASK_CHANNEL, "Pripojenie televízora", NotificationManager.IMPORTANCE_HIGH))
            fun answer(allow: Boolean) = PendingIntent.getBroadcast(
                context, if (allow) 1 else 2, Intent(context, AskAnswer::class.java).putExtra("allow", allow),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val open = PendingIntent.getActivity(
                context, 3, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE
            )
            nm.notify(ASK_ID, NotificationCompat.Builder(context, ASK_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("${ask.name} sa chce pripojiť")
                .setContentText("Uvidí a prehrá stiahnuté epizódy z tohto telefónu.")
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setTimeoutAfter(2 * 60 * 1000L).setAutoCancel(true)
                .setContentIntent(open)
                .addAction(0, "Odmietnuť", answer(false))
                .addAction(0, "Povoliť", answer(true))
                .build())
        }

        fun cancelAsk(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ASK_ID)

        private const val CHANNEL = "lan_share"
        private const val NOTIF_ID = 8765
        /** How long after a TV's last request Wi-Fi and the CPU stay awake: a paused video is picked up again at once. */
        private const val AWAKE_AFTER_MS = 5 * 60 * 1000L
    }
}
