package com.ta3.downloader

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uložiť do playlistu: youtube.com's answers (real ones of 2026-12-21, trimmed) and what the sheet shows after a change. */
class YtSaveTest {
    private fun answer(name: String) = JsonParser.parseString(javaClass.getResource("/youtube/$name")!!.readText())

    @Test fun readsTheVideosPlaylists() {
        val targets = YouTubeLists.saveTargetsIn(answer("add_to_playlist.json"))
        assertEquals(listOf("WL", "PLLB19VzEMwN4", "PLshare0000000000000000000000000000"), targets.map { it.id })
        // Watch later in Slovak, the others as named
        assertEquals(listOf("Pozrieť neskôr", "ta3 test", "Share"), targets.map { it.title })
        assertEquals(listOf(false, true, false), targets.map { it.has })
        assertEquals(setOf("PRIVATE"), targets.map { it.privacy }.toSet())
    }

    @Test fun anEditCountsOnlyWhenYouTubeSaysItWasDone() {
        assertTrue(YouTubeLists.editedIn(answer("edit_playlist_add.json")))
        assertTrue(YouTubeLists.editedIn(answer("edit_playlist_remove.json")))
        assertFalse(YouTubeLists.editedIn(JsonParser.parseString("""{"status":"STATUS_FAILED"}""")))
        assertFalse(YouTubeLists.editedIn(JsonParser.parseString("{}")))
    }

    @Test fun aNewPlaylistsId() {
        assertEquals("PLLB19VzEMwN4", YouTubeLists.createdIn(answer("create_playlist.json")))
        assertNull(YouTubeLists.createdIn(JsonParser.parseString("{}")))
    }

    @Test fun privacyWords() {
        assertEquals("Súkromné", YtPrivacy.of("PRIVATE").label)
        assertEquals("Nezaradené", YtPrivacy.of("UNLISTED").label)
        assertEquals("Verejné", YtPrivacy.of("PUBLIC").label)
        assertEquals(YtPrivacy.PRIVATE, YtPrivacy.of("SOMETHING_NEW"))
    }

    private val wl = YtSaveTarget("WL", "Pozrieť neskôr", "PRIVATE", false)
    private val share = YtSaveTarget("PLs", "Share", "PRIVATE", false)
    private val fresh = YtSaveTarget("PLn", "ta3 test", "PRIVATE", true)

    @Test fun aRecentChangeWinsOverTheLateAnswer() {
        // youtube.com still says it isn't in Share, a minute after it was put there
        val shown = withChanges(listOf(wl, share), listOf(YtSaveChange(share.copy(has = true), 1_000)), 61_000)
        assertEquals(listOf(false, true), shown.map { it.has })
    }

    @Test fun anOldChangeLeavesTheAnswerAsItIs() {
        val shown = withChanges(listOf(wl, share), listOf(YtSaveChange(share.copy(has = true), 1_000)), 1_000 + SAVE_RECENT_MS)
        assertEquals(listOf(false, false), shown.map { it.has })
    }

    @Test fun aPlaylistJustMadeComesAfterWatchLater() {
        assertEquals(listOf(wl, fresh, share), withChanges(listOf(wl, share), listOf(YtSaveChange(fresh, 0)), 10))
        // once youtube.com lists it, it stays where youtube.com puts it, and only once
        assertEquals(listOf(wl, fresh, share), withChanges(listOf(wl, fresh, share), listOf(YtSaveChange(fresh, 0)), 10))
    }

    @Test fun savedInChangesARowOrAddsANewOne() {
        assertEquals(listOf(wl.copy(has = true), share), savedIn(listOf(wl, share), wl.copy(has = true)))
        assertEquals(listOf(wl, fresh, share), savedIn(listOf(wl, share), fresh))
        assertEquals(listOf(fresh), savedIn(emptyList(), fresh))
    }
}
