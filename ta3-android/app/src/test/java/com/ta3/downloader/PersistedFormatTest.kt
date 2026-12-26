package com.ta3.downloader

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The state files are written by release builds, where R8 used to rename fields to a, b, c, ... Those files must keep
 * loading forever, and new files must not depend on R8 at all. Do not "fix" these tests by editing the JSON: if one
 * fails, a persisted field was renamed/reordered and users would lose their download history.
 */
class PersistedFormatTest {
    private val gson = Gson()

    // Shape of a real registry written by an older (R8-lettered) build, incl. an entry without "source" (h)
    private val legacyRegistry = """[
      {"a":"https://www.youtube.com/watch?v=utA4JiWENuI","b":"O vtákoch a ženách (SEDEM)","c":"2026-12-05","d":"tvjojofficial",
       "e":"/storage/emulated/0/Download/YouTube/tvjojofficial/x.m4a","f":4925612,"g":1796490326313,"h":"auto"},
      {"a":"https://ta3.com/e/1","b":"Hlavné správy","c":"2026-12-03","d":"hlavne-spravy","e":"/storage/emulated/0/Download/TA3/a.mp4","f":123,"g":1700000000000}
    ]"""

    private fun registry(json: String): List<DownloadedFile> =
        gson.fromJson(json, object : TypeToken<List<DownloadedFile>>() {}.type)

    @Test
    fun legacyLetteredRegistryStillLoadsEveryField() {
        val list = registry(legacyRegistry)
        assertEquals(2, list.size)
        with(list[0]) {
            assertEquals("https://www.youtube.com/watch?v=utA4JiWENuI", episodeUrl)
            assertEquals("O vtákoch a ženách (SEDEM)", title)
            assertEquals("2026-12-05", date)
            assertEquals("tvjojofficial", showName)
            assertEquals("/storage/emulated/0/Download/YouTube/tvjojofficial/x.m4a", localPath)
            assertEquals(4925612L, fileSizeBytes)
            assertEquals(1796490326313L, downloadedAt)
            assertEquals("auto", source)
        }
        assertNull(list[1].source)
        assertEquals(123L, list[1].fileSizeBytes)
    }

    @Test
    fun newFilesUseRealNamesAndRoundTrip() {
        val original = registry(legacyRegistry)
        val written = gson.toJson(original)
        val keys = JsonParser.parseString(written).asJsonArray[0].asJsonObject.keySet()
        assertTrue(keys.containsAll(listOf("episodeUrl", "title", "date", "showName", "localPath", "fileSizeBytes", "downloadedAt", "source")))
        assertTrue("no lettered keys may be written", keys.none { it.length == 1 })
        assertEquals(original, registry(written))
    }

    @Test
    fun registriesWithoutWantsVideoLoadAndTheFlagRoundTrips() {
        val list = registry(legacyRegistry)
        assertNull(list[0].wantsVideo)
        val flagged = list[0].copy(wantsVideo = true)
        val written = gson.toJson(listOf(flagged, list[1]))
        assertTrue(JsonParser.parseString(written).asJsonArray[0].asJsonObject.get("wantsVideo").asBoolean)
        assertEquals(listOf(true, null), registry(written).map { it.wantsVideo })
        val pending = gson.fromJson<List<PendingDownload>>("""[{"a":"u","b":"t","c":"2026-12-05","e":"show"}]""", object : TypeToken<List<PendingDownload>>() {}.type).single()
        assertEquals(false, pending.wantsVideo)
    }

    @Test
    fun mixedOldAndNewEntriesInOneFileLoad() {
        val mixed = """[{"a":"u1","b":"t1","c":"d","d":"s","e":"/p1","f":1,"g":2},
                        {"episodeUrl":"u2","title":"t2","date":"d","showName":"s","localPath":"/p2","fileSizeBytes":3,"downloadedAt":4}]"""
        assertEquals(listOf("u1", "u2"), registry(mixed).map { it.episodeUrl })
    }

    @Test
    fun legacyPendingDownloadsLoad() {
        val json = """[{"a":"u","b":"t","c":"2026-12-05","d":"10:30","e":"show","f":"https://direct","g":99,"h":2}]"""
        val p = gson.fromJson<List<PendingDownload>>(json, object : TypeToken<List<PendingDownload>>() {}.type).single()
        assertEquals(PendingDownload("u", "t", "2026-12-05", "10:30", "show", "https://direct", 99L, 2), p)
        assertTrue(JsonParser.parseString(gson.toJson(p)).asJsonObject.has("attemptCount"))
    }

    @Test
    fun legacyCustomChannelsFileFromThePhoneLoads() {
        // exactly what was on the phone: only the 5 oldest fields (a..e) exist in the file
        val json = """[{"a":"tvjojofficial","b":"JOJ","c":"","d":"https://youtube.com/@tvjojofficial/videos","e":"videos"}]"""
        val c = gson.fromJson<List<YouTubeChannel>>(json, object : TypeToken<List<YouTubeChannel>>() {}.type).single()
        assertEquals("tvjojofficial", c.name)
        assertEquals("JOJ", c.displayName)
        assertEquals("https://youtube.com/@tvjojofficial/videos", c.channelUrl)
        assertEquals("videos", c.tab)
        assertNull(c.titleFilter)
        val keys = JsonParser.parseString(gson.toJson(c)).asJsonObject.keySet()
        assertTrue(keys.containsAll(listOf("name", "displayName", "channelUrl", "tab")))
    }

    @Test
    fun legacyJojShowCacheLoads() {
        val json = """{"a":[{"a":"101-nevinni","b":"Nevinní","c":"https://joj.sk/x","d":null}],"b":1700000000000}"""
        val c = gson.fromJson(json, JojShowCache.Cached::class.java)
        assertEquals("101-nevinni", c.shows.single().id)
        assertEquals(1700000000000L, c.savedAt)
    }
}
