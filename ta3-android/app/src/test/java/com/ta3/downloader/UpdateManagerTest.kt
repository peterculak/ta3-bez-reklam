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
    fun openingTheAppChecksAtMostEvery15Minutes() {
        val min = 60_000L
        val now = 100_000 * min
        org.junit.Assert.assertTrue(UpdateWorker.isCheckDue(0L, now))
        org.junit.Assert.assertTrue(UpdateWorker.isCheckDue(now - 15 * min, now))
        org.junit.Assert.assertFalse(UpdateWorker.isCheckDue(now - 14 * min, now))
    }
}

class UpdateNeedsTest {
    private val scan = "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed for file:///data/app/vmdl1.tmp"

    @Test
    fun aStoppedInstallSaysWhatItNeeds() {
        assertEquals(UpdateNeeds.SCAN, UpdateManager.needsAfter(scan, asked = true))
        assertEquals(UpdateNeeds.CLOSED, UpdateManager.needsAfter("INSTALL_FAILED_ABORTED: User rejected permissions", asked = true))
        assertEquals(UpdateNeeds.FAILED, UpdateManager.needsAfter("INSTALL_FAILED_INSUFFICIENT_STORAGE", asked = true))
    }

    @Test
    fun oneStoppedWhileNobodyWasThereJustNeedsATap() {
        assertEquals(UpdateNeeds.TAP, UpdateManager.needsAfter(scan, asked = false))
    }

    @Test
    fun whatAVersionNeededDoesNotHoldForTheNextOne() {
        assertEquals(UpdateNeeds.SCAN, UpdateManager.neededBefore("150:SCAN", 150, silent = true))
        assertEquals(UpdateNeeds.NOTHING, UpdateManager.neededBefore("150:SCAN", 151, silent = true))
        assertEquals(UpdateNeeds.TAP, UpdateManager.neededBefore("", 151, silent = false))
    }
}
