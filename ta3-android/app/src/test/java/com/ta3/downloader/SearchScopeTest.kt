package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue 20b: the Shorts a search finds, and where back leads from each search. */
class SearchScopeTest {
    private fun saved(name: String) = com.google.gson.JsonParser.parseString(javaClass.getResource("/youtube/$name.json")!!.readText()).asJsonObject

    // search_shorts.json: a public search for "futbal" with YouTube's Shorts filter, trimmed to four Shorts and the continuation
    @Test fun searchShortsKeepsTheShortsOfTheAnswerAndItsContinuation() {
        val page = YouTubeLists.shortsFound(saved("search_shorts"))
        assertEquals(
            listOf("MdMRZqoQxcw", "jnAxaGIucwY", "d06lwix3tzg", "AOZVWGiOi5s").map { "https://www.youtube.com/watch?v=$it" },
            page.videos.map { it.episode.url }
        )
        assertTrue(page.videos.all { it.short && it.episode.title.isNotBlank() && it.tall != null })
        assertNotNull(page.more)
    }

    @Test fun anAnswerWithoutAContinuationEnds() {
        val answer = saved("search_shorts")
        val list = answer.getAsJsonObject("contents").getAsJsonObject("twoColumnSearchResultsRenderer").getAsJsonObject("primaryContents")
            .getAsJsonObject("sectionListRenderer").getAsJsonArray("contents")
        list.remove(1)
        assertNull(YouTubeLists.shortsFound(answer).more)
    }

    @Test fun backFromASearchReturnsToThePageItWasOpenedFrom() {
        for ((scope, from) in listOf(
            SearchScope.ALL to Dest.HOME, SearchScope.DOWNLOADS to Dest.DOWNLOADED, SearchScope.SHORTS to Dest.SHORTS,
            SearchScope.LIVE to Dest.NAZIVO, SearchScope.VY to Dest.VY, SearchScope.CHANNELS to Dest.CHANNELS
        )) {
            val back = searchBack(UiState(dest = Dest.SEARCH, searchScope = scope, searchFrom = from))
            assertEquals("$scope", from, back.dest)
        }
    }

    @Test fun backFromYouTubesSearchGoesToKanalyYouTube() {
        val back = searchBack(UiState(dest = Dest.SEARCH, searchScope = SearchScope.YOUTUBE, searchFrom = Dest.CHANNELS))
        assertEquals(Dest.CHANNELS, back.dest)
        assertEquals(Tab.YOUTUBE, back.openChannel)
    }

    @Test fun backFromPrehrajsSearchGoesToKanalyPrehraj() {
        val back = searchBack(UiState(dest = Dest.SEARCH, searchScope = SearchScope.PREHRAJ, searchFrom = Dest.CHANNELS))
        assertEquals(Dest.CHANNELS, back.dest)
        assertEquals(Tab.PREHRAJ, back.openChannel)
    }
}
