package com.ta3.downloader

import android.app.Application

class TA3App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        AppLogger.installCrashHandler(this)
        DataBackup.run(this) // before anything reads the state files
        BroadcastTimes.init(this)
        Thread { StaleTempCleaner.run(this); com.ta3.downloader.player.TvVideos.clear(this) }.start()
        Thread { CustomChannelManager.purgeRetiredChannels().let { if (it > 0) AppLogger.i("TA3App", "Removed $it retired channel(s) from the saved channel list") } }.start()
        AppLogger.isEnabled = AppSettings(this).loggingEnabled
        AppLogger.i("TA3App", "Process started pid=${android.os.Process.myPid()}")
        NetworkLogger.start(this)
        UpdateWorker.sync(this)
    }
}
