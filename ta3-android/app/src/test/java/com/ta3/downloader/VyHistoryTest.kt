package com.ta3.downloader

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class VyHistoryTest {
    private val zone = ZoneId.of("UTC")
    private fun v(id: String) = FoundVideo(Episode(title = id, date = "", url = "https://www.youtube.com/watch?v=$id", showName = "YouTube"), channel = "c")
    private fun at(day: String, hour: Int = 12) = LocalDate.parse(day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun day(d: String, vararg ids: String) = YtDay(LocalDate.parse(d), ids.map { v(it) }, emptyList())

    @Test fun `a play here comes first on its day`() {
        val days = listOf(day("2026-12-20", "AAAAAAAAAAA", "BBBBBBBBBBB"), day("2026-12-19", "CCCCCCCCCCC"))
        val merged = VyHistory.merge(days, listOf(v("ZZZZZZZZZZZ") to at("2026-12-20")), zone)
        assertEquals(listOf("ZZZZZZZZZZZ", "AAAAAAAAAAA", "BBBBBBBBBBB"), merged[0].videos.map { it.episode.title })
        assertEquals(2, merged.size)
    }

    @Test fun `a video on both lists is shown once`() {
        val days = listOf(day("2026-12-20", "AAAAAAAAAAA"))
        val merged = VyHistory.merge(days, listOf(v("AAAAAAAAAAA") to at("2026-12-20")), zone)
        assertEquals(1, merged.sumOf { it.videos.size })
    }

    @Test fun `a day YouTube does not have is added in its place, undated plays end the list`() {
        val days = listOf(day("2026-12-20", "AAAAAAAAAAA"), day("2026-12-18", "CCCCCCCCCCC"))
        val merged = VyHistory.merge(days, listOf(v("DDDDDDDDDDD") to at("2026-12-19"), v("EEEEEEEEEEE") to 0L), zone)
        assertEquals(listOf<LocalDate?>(LocalDate.parse("2026-12-20"), LocalDate.parse("2026-12-19"), LocalDate.parse("2026-12-18"), null), merged.map { it.day })
    }

    @Test fun `a day that goes on in the next page is one day`() {
        val joined = VyHistory.join(listOf(day("2026-12-20", "AAAAAAAAAAA")), listOf(day("2026-12-20", "AAAAAAAAAAA", "BBBBBBBBBBB"), day("2026-12-19", "CCCCCCCCCCC")))
        assertEquals(2, joined.size)
        assertEquals(2, joined[0].videos.size)
    }

    @Test fun `short links give the same id`() {
        val a = FoundVideo(Episode(title = "a", date = "", url = "https://youtu.be/AAAAAAAAAAA", showName = ""), channel = "c")
        assertEquals(VyHistory.keyOf(v("AAAAAAAAAAA")), VyHistory.keyOf(a))
    }
}
