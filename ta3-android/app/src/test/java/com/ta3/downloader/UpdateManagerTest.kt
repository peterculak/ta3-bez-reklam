package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateManagerTest {
    @Test
    fun versionCodeComesFromTrailingNumberOfTag() {
        assertEquals(123, UpdateManager.versionCodeFromTag("v1.0.123"))
        assertEquals(7, UpdateManager.versionCodeFromTag("1.0.7"))
        assertNull(UpdateManager.versionCodeFromTag("latest"))
    }

    @Test
    fun parsesLatestReleasePickingTheApkAsset() {
        val json = """{"tag_name":"v1.0.130","assets":[
            {"name":"notes.txt","browser_download_url":"https://x/notes.txt","size":5},
            {"name":"ta3-downloader-v1.0.130.apk","browser_download_url":"https://x/a.apk","size":1234}]}"""
        val info = UpdateManager.parseRelease(json)!!
        assertEquals(130, info.versionCode)
        assertEquals("1.0.130", info.versionName)
        assertEquals("https://x/a.apk", info.apkUrl)
        assertEquals(1234L, info.sizeBytes)
    }

    @Test
    fun releaseWithoutApkIsIgnored() {
        assertNull(UpdateManager.parseRelease("""{"tag_name":"v1.0.5","assets":[]}"""))
    }
}

class UpdateScheduleTest {
    @Test
    fun checkIsDueOnlyAfter24Hours() {
        val h = 3_600_000L
        val now = 100 * h
        org.junit.Assert.assertTrue(UpdateWorker.isCheckDue(0L, now))
        org.junit.Assert.assertTrue(UpdateWorker.isCheckDue(now - 24 * h, now))
        org.junit.Assert.assertFalse(UpdateWorker.isCheckDue(now - 23 * h, now))
    }
}
