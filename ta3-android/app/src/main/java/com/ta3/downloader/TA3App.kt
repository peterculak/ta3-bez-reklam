package com.ta3.downloader

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TA3App : Application(), coil.ImageLoaderFactory {
    override fun newImageLoader() = com.ta3.downloader.ui.pictureLoader(this)

    override fun onCreate() {
        super.onCreate()
        YouTubeAccount.init(this)
        AppLogger.init(this)
        AppLogger.installCrashHandler(this)
        DataBackup.run(this) // before anything reads the state files
        com.ta3.downloader.ui.MediaDuration.init(this)
        FirstFrame.start(this)
        BroadcastTimes.init(this)
        Ta3Shows.init(this)
        StvrShows.init(this)
        MarkizaShows.init(this)
        JojShows.init(this)
        YtSubsFeed.init(this)
        Thread { JojShows.all() }.start()   // a bell asks for them on the main thread
        MarkizaProgramme.init(this)
        MarkizaScraper.init(this)
        TvGuide.init(this)
        TvSubscriptions.init(this)
        Cuts.init(this)
        CutAi.init(this)
        PlanWorker.sync(this)
        CoroutineScope(Dispatchers.IO).launch { Timers.run(this@TA3App) }
        StvScraper.init(this)
        CloudflareFetcher.init(this)
        CoroutineScope(Dispatchers.IO).launch { Cfsolve.init(this@TA3App) }
        com.ta3.downloader.player.OnlineVideo.start(this)
        com.ta3.downloader.ui.HomeSections.start(this)
        com.ta3.downloader.ui.LiveProgressSettings.start(this)
        Thread { StaleTempCleaner.run(this); com.ta3.downloader.player.TvVideos.clear(this); com.ta3.downloader.player.Repack.clear(this.cacheDir) }.start()
        CoroutineScope(Dispatchers.IO).launch { Subtitles.clean(this@TA3App, DownloadManager(this@TA3App).loadRegistry().map { it.episodeUrl }) }
        Thread { CustomChannelManager.handOver() }.start()
        AppLogger.isEnabled = AppSettings(this).loggingEnabled
        PrehrajLogin.init(this)
        AppLogger.i("TA3App", "Process started pid=${android.os.Process.myPid()}")
        NetworkLogger.start(this)
        UpdateManager.start(this)
        UpdateWorker.sync(this)
        FeedQuickWorker.sync(this)
    }
}
