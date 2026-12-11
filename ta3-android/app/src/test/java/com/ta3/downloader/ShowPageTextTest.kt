package com.ta3.downloader

import com.ta3.downloader.ui.episodeTitle
import com.ta3.downloader.ui.formatWhen
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ShowPageTextTest {
    private val today = LocalDate.of(2026, 12, 11) // a Friday

    @Test
    fun datesReadLikeSpeech() {
        assertEquals("Dnes 19:21", formatWhen("2026-12-11", "19:21", today))
        assertEquals("Včera", formatWhen("2026-12-10", "", today))
        assertEquals("St 9. dec 19:30", formatWhen("2026-12-09", "19:30", today))
        assertEquals("Po 2. feb", formatWhen("2026-02-02", "", today))
        assertEquals("7. dec 2025", formatWhen("2025-12-07", "", today))
        assertEquals("10.12.2026 8:00", formatWhen("10.12.2026", "8:00", today))
        assertEquals("", formatWhen("", "", today))
    }

    @Test
    fun showNameDroppedOnlyBeforeSeparator() {
        assertEquals("Izrael môže mať nového premiéra", episodeTitle("Štúdio 24: Izrael môže mať nového premiéra", "Štúdio 24"))
        assertEquals("Fed zvýšil úroky", episodeTitle("Analýzy 24 - fed zvýšil úroky", "Analýzy 24"))
        assertEquals("Hlavné správy z 10. decembra", episodeTitle("Hlavné správy z 10. decembra", "Hlavné správy"))
        assertEquals("Štúdio 24", episodeTitle("Štúdio 24", "Štúdio 24"))
        assertEquals("Epizóda 7", episodeTitle("Epizóda 7", "V siedmom nebi"))
        assertEquals("Štvrtok 10. decembra", episodeTitle("2026-12-10", "Komentáre dňa", today))
        assertEquals("Nedeľa 7. decembra 2025", episodeTitle("2025-12-07", "Komentáre dňa", today))
        assertEquals("Štvrtok 10. decembra", episodeTitle("Komentáre dňa – 2026-12-10", "Komentáre dňa", today))
    }
}
