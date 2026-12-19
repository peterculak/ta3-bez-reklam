package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FreeSpaceTest {
    private val zone = ZoneId.of("Europe/Bratislava")
    private fun at(s: String) = ZonedDateTime.parse("$s[Europe/Bratislava]").toInstant().toEpochMilli()
    private val now = at("2026-12-19T10:00:00+01:00")
    private val day = 24L * 3600 * 1000
    private fun f(
        name: String, size: Long = 100, ago: Long? = day, source: String? = "auto", ext: String = "mp4",
        show: String = "ta3", url: String = "https://x/$name", downloadedAt: Long? = null
    ) = DownloadedFile(url, name, "", show, "/d/$show/$name.$ext", size, downloadedAt ?: (ago?.let { now - it } ?: 0L), source)
    private val channelOf = { x: DownloadedFile -> x.showName.uppercase() }
    private fun plan(files: List<DownloadedFile>, rule: FreeRule, keepYoutube: Boolean = false, mod: (DownloadedFile) -> Long = { 0L }) =
        FreeSpace.plan(files, rule, now, keepYoutube, channelOf, zone, mod)
    private fun names(p: FreePlan) = p.remove.map { it.title }

    @Test fun olderThanDaysTakesOnlyOlderVideos() {
        val files = listOf(f("old", ago = 3 * day + 1), f("edge", ago = 3 * day), f("new", ago = day))
        assertEquals(listOf("old"), names(plan(files, FreeRule.OlderThan(3))))
    }

    @Test fun twoDaysRuleTakesWhatIsOlderThanTwoDays() {
        val files = listOf(f("a", ago = 2 * day + 1), f("b", ago = 2 * day - 1))
        assertEquals(listOf("a"), names(plan(files, FreeRule.OlderThan(2))))
    }

    @Test fun soundIsAlwaysKeptAndCounted() {
        val files = listOf(f("v", size = 500, ago = 5 * day), f("s", size = 70, ago = 5 * day, ext = "m4a"), f("s2", size = 30, ago = 5 * day, ext = "mp3"))
        val p = plan(files, FreeRule.OlderThan(3))
        assertEquals(listOf("v"), names(p)); assertEquals(500, p.removeBytes); assertEquals(100, p.keptSoundBytes)
    }

    @Test fun manualAndUnknownOriginStayAndAreCounted() {
        val files = listOf(f("m", size = 40, ago = 9 * day, source = "manual"), f("u", size = 60, ago = 9 * day, source = null), f("a", ago = 9 * day), f("sc", ago = 9 * day, source = "scroll"))
        val p = plan(files, FreeRule.OlderThan(3))
        assertEquals(listOf("a", "sc"), names(p)); assertEquals(100, p.keptOtherBytes)
    }

    @Test fun wholeChannelKeepsSoundAndHandMadeToo() {
        val files = listOf(f("v1", show = "ta3"), f("v2", show = "joj"), f("m", show = "ta3", source = "manual", size = 10), f("s", show = "ta3", ext = "m4a", size = 7))
        val p = plan(files, FreeRule.Channel("TA3"))
        assertEquals(listOf("v1"), names(p)); assertEquals(7, p.keptSoundBytes); assertEquals(10, p.keptOtherBytes)
    }

    @Test fun keepYoutubeSparesYoutubeInAgeRulesOnly() {
        val yt = f("yt", ago = 9 * day, show = "yt", url = "https://www.youtube.com/watch?v=abcdefghijk")
        val other = f("o", ago = 9 * day)
        assertEquals(listOf("o"), names(plan(listOf(yt, other), FreeRule.OlderThan(3), keepYoutube = true)))
        assertEquals(listOf("yt", "o"), names(plan(listOf(yt, other), FreeRule.OlderThan(3), keepYoutube = false)))
        assertEquals(listOf("yt"), names(plan(listOf(yt, other), FreeRule.Channel("YT"), keepYoutube = true)))
        assertEquals(listOf("o"), names(plan(listOf(yt, other), FreeRule.BeforeToday, keepYoutube = true)))
    }

    @Test fun filesWithoutADateStay() {
        val none = f("none", ago = null)
        assertTrue(plan(listOf(none), FreeRule.OlderThan(1)).remove.isEmpty())
        assertTrue(plan(listOf(none), FreeRule.BeforeToday).remove.isEmpty())
        assertEquals(listOf("none"), names(plan(listOf(none), FreeRule.OlderThan(1)) { now - 5 * day }))
    }

    @Test fun todayVersusYesterdayAroundMidnight() {
        val justBefore = f("before", downloadedAt = at("2026-12-18T23:59:59+01:00"))
        val justAfter = f("after", downloadedAt = at("2026-12-19T00:00:00+01:00"))
        val earlyToday = f("early", downloadedAt = at("2026-12-19T00:00:01+01:00"))
        assertEquals(listOf("before"), names(plan(listOf(justBefore, justAfter, earlyToday), FreeRule.BeforeToday)))
    }

    @Test fun midnightFollowsTheClockJustAfterMidnight() {
        val later = FreeSpace.plan(listOf(f("y", downloadedAt = at("2026-12-18T23:00:00+01:00"))), FreeRule.BeforeToday, at("2026-12-19T00:05:00+01:00"), false, channelOf, zone)
        assertEquals(1, later.remove.size)
        val same = FreeSpace.plan(listOf(f("y", downloadedAt = at("2026-12-19T00:01:00+01:00"))), FreeRule.BeforeToday, at("2026-12-19T00:05:00+01:00"), false, channelOf, zone)
        assertTrue(same.remove.isEmpty())
    }

    @Test fun storageSplitsVideoAndSoundPerChannel() {
        val files = listOf(f("a", size = 100, show = "ta3"), f("b", size = 5, show = "ta3", ext = "m4a"), f("c", size = 20, show = "joj", ext = "m4a"))
        val s = FreeSpace.storage(files, channelOf)
        assertEquals(listOf(ChannelUse("TA3", 100, 5), ChannelUse("JOJ", 0, 20)), s)
    }
}
