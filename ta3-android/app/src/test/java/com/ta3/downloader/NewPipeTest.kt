package com.ta3.downloader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * Live integration test: extracts streams through the same OkHttp downloader the app uses.
 * Hits real YouTube, which blocks many datacenter IPs (e.g. CI runners), so it only runs when LIVE_TESTS=1:
 *   LIVE_TESTS=1 ./gradlew testDebugUnitTest --tests '*NewPipeTest*'
 */
class NewPipeTest {
    @Test
    fun extractsAudioStreamsUsingTheAppsDownloader() {
        assumeTrue("set LIVE_TESTS=1 to run", System.getenv("LIVE_TESTS") == "1")
        NewPipe.init(DownloaderImpl.getInstance())
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=pjZDRjg77JI")
        assertFalse("no audio streams extracted", info.audioStreams.isEmpty())
        val best = info.audioStreams.maxByOrNull { it.averageBitrate }
        assertNotNull(best?.content)
    }
}
