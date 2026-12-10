package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PendingRetryAndTempTest {
    private fun pending(source: String?, date: String = "2026-12-01", attempts: Int = 1) =
        PendingDownload(episodeUrl = "u", title = "t", date = date, showName = "s", attemptCount = attempts, source = source)

    @Test fun manualDownloadsAreRetriedOnAnyDayUpToTheAttemptLimit() {
        assertTrue(DownloadManager.shouldRetryPending(pending("manual", "2026-07-24"), acceptedDates = setOf("2026-12-05")))
        assertTrue(DownloadManager.shouldRetryPending(pending("manual", attempts = DownloadManager.MAX_MANUAL_ATTEMPTS - 1), setOf("2026-12-05")))
        assertFalse(DownloadManager.shouldRetryPending(pending("manual", attempts = DownloadManager.MAX_MANUAL_ATTEMPTS), setOf("2026-12-05")))
    }

    @Test fun backgroundDownloadsOnlyRetryOnTheSameDay() {
        assertTrue(DownloadManager.shouldRetryPending(pending("auto", "2026-12-05"), setOf("2026-12-05")))
        assertFalse(DownloadManager.shouldRetryPending(pending("auto", "2026-12-04"), setOf("2026-12-05")))
        assertFalse(DownloadManager.shouldRetryPending(pending(null, "2026-12-04"), setOf("2026-12-05")))
    }

    @Test fun backgroundDownloadsRetryAcrossTheWholeCatchUpWindow() {
        val window = setOf("2026-12-04", "2026-12-05")
        assertTrue(DownloadManager.shouldRetryPending(pending("auto", "2026-12-04"), window))
        assertFalse(DownloadManager.shouldRetryPending(pending("auto", "2026-12-03"), window))
    }

    @Test fun oldPendingFilesWithoutTheNewFieldsStillLoad() {
        val json = """[{"a":"u","b":"t","c":"2026-12-05","d":"10:30","e":"show","f":null,"g":99,"h":2}]"""
        val p = com.google.gson.Gson().fromJson<List<PendingDownload>>(json, object : com.google.gson.reflect.TypeToken<List<PendingDownload>>() {}.type).single()
        assertEquals(null, p.source); assertFalse(p.video); assertEquals(2, p.attemptCount)
    }

    @Test fun onlyOldTmpFilesAreStale() {
        val h = 3_600_000L; val now = 100 * h
        assertTrue(StaleTempCleaner.isStale("x.m4a.tmp", now - 3 * h, now))
        assertTrue(StaleTempCleaner.isStale("x_v.tmp", now - 2 * h, now))
        assertFalse(StaleTempCleaner.isStale("x.m4a.tmp", now - 1 * h, now)) // could be an active download
        assertFalse(StaleTempCleaner.isStale("x.m4a", now - 500 * h, now))   // finished files are never touched
    }

    @Test fun cleanerRemovesOnlyStaleTmpFilesInDownloadFolders() {
        val root = Files.createTempDirectory("yt").toFile()
        val ch = File(root, "tvjojofficial").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val dead = File(ch, "dead.m4a.tmp").apply { writeText("x"); setLastModified(now - 5 * 3_600_000L) }
        val live = File(ch, "live.m4a.tmp").apply { writeText("x"); setLastModified(now - 60_000L) }
        val done = File(ch, "done.m4a").apply { writeText("x"); setLastModified(now - 500 * 3_600_000L) }
        assertEquals(1, StaleTempCleaner.cleanFolders(listOf(ch), now) { })
        assertFalse(dead.exists()); assertTrue(live.exists()); assertTrue(done.exists())
        root.deleteRecursively()
    }
}
