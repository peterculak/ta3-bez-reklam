package com.ta3.downloader

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** (YouTube writes its numbers with a no-break space.)
 * youtube.com's `next` for a video, in Slovak (trimmed to what is read). */
class WatchFactsTest {
    private val facts = YouTubeLists.watchFactsIn(JsonParser.parseString(javaClass.getResource("/youtube/next-sk.json")!!.readText()))

    @Test fun readsTheLineUnderTheTitle() {
        assertEquals("@JacobKatieSchwarz", facts.handle)
        assertEquals("UCYq-iAOSZBvoUxvfzwKIZWA", facts.channelId)
        assertEquals("336\u00a0mil. zhliadnutí", facts.views)
        assertEquals("1,1\u00a0mil.", facts.likes)
        assertEquals("pred 8 rokmi", facts.ago)
        assertTrue(facts.avatar!!.contains("=s176"))
    }

    @Test fun greyTextWithAndWithoutLikes() {
        assertEquals("336\u00a0mil. zhliadnutí 1,1\u00a0mil. páči sa mi pred 8 rokmi", facts.grey())
        assertEquals("336\u00a0mil. zhliadnutí pred 8 rokmi", facts.copy(likes = null).grey())
    }

    @Test fun listsWhatIsNextToIt() {
        assertEquals(4, facts.related.size)
        assertTrue(facts.related.all { it.from?.id?.startsWith("UC") == true && !it.short })
        assertEquals("pred 4 mes.", facts.related.first().facts)
    }

    @Test fun aNewVideoHasOnlyTheWholeCount() {
        val answer = JsonParser.parseString("""{"videoViewCountRenderer":{"viewCount":{"simpleText":"1 312 zhliadnutí"},"extraShortViewCount":{"simpleText":"1,3 tis."}}}""")
        assertEquals("1 312 zhliadnutí", YouTubeLists.watchFactsIn(answer).views)
    }

    @Test fun noHandleWhenTheChannelHasNone() {
        assertNull(YouTubeLists.watchFactsIn(JsonParser.parseString("{}")).handle)
    }
}
