package com.ta3.downloader

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CutFinderTest {
    private val rate = CutFinder.RATE
    /** Something like music: a new set of tones every fifth of a second. */
    private fun music(seconds: Double, seed: Int): ShortArray {
        val r = Random(seed)
        val out = ShortArray((seconds * rate).toInt())
        var tones = DoubleArray(40)
        for (i in out.indices) {
            if (i % (rate / 5) == 0) tones = DoubleArray(40) { 300 + r.nextDouble() * 2400 }
            out[i] = tones.sumOf { Math.sin(2 * Math.PI * it * i / rate) * 500 }.toInt().toShort()
        }
        return out
    }
    private fun frames(vararg parts: Pair<Int, Int>): ByteArray =
        parts.flatMap { (n, v) -> List(n * CutFinder.W * CutFinder.H) { v.toByte() } }.toByteArray()

    @Test fun silenceAndBlackMakeAClearSeam() {
        val sound = music(5.0, 1) + ShortArray(rate) + music(5.0, 2)
        val picture = frames(5 * 25 + 10 to 120, 15 to 16, 125 to 200)
        val silent = CutFinder.silences(sound, 100.0)
        assertEquals(1, silent.size)
        assertEquals(105.0, silent[0].from, 0.05); assertEquals(106.0, silent[0].to, 0.05)
        val black = CutFinder.blacks(picture, 100.0)
        assertEquals(106.0, black.single().to, 0.05)
        val seam = CutFinder.seam(silent.single(), black, CutFinder.jumps(picture, 100.0))
        assertEquals(105.1, seam.edge(start = false), 0.1)
        assertEquals(106.0, seam.at, 0.1)
        assertTrue(seam.weight > 1.5)
    }

    @Test fun aNoticeIsStillAndSilent() {
        val notice = frames(150 to 30)
        assertTrue(CutFinder.still(ShortArray(6 * rate), notice))
        assertFalse(CutFinder.still(music(6.0, 1), notice))
        assertFalse(CutFinder.still(ShortArray(6 * rate), frames(75 to 30, 75 to 90)))
    }

    /** [all] as silences that turn out to be these seams when looked at; and how many were. */
    private fun byGuide(all: List<Seam>, guide: Double, start: Boolean): Pair<Double?, Int> {
        var looks = 0
        // as long a silence as each can have at most
        return CutFinder.byGuide(all.map { Span(it.at - 1.5, it.at) }, guide, start) { s -> looks++; all.first { it.at == s.to } } to looks
    }

    @Test fun theGuideChoosesAmongSeams() {
        assertEquals(270.0, byGuide(listOf(Seam(20.0, 1.0), Seam(270.0, 1.8), Seam(400.0, 1.2)), 120.0, start = true).first!!, 0.01)
        // an end before the guide's would cost some of the programme
        assertEquals(1018.0, byGuide(listOf(Seam(640.0, 1.5), Seam(1018.0, 1.7)), 720.0, start = false).first!!, 0.01)
        assertEquals(63.3, byGuide(listOf(Seam(63.3, 1.94), Seam(144.0, 2.5)), 60.0, start = true).first!!, 0.01)
        // nothing clear: everything is kept
        assertNull(byGuide(listOf(Seam(760.7, 0.72)), 720.0, start = false).first)
        assertNull(byGuide(emptyList(), 120.0, true).first)
    }

    @Test fun picturesAreReadOnlyWhileTheyCanChangeAnything() {
        val far = (1..30).map { Seam(300.0 + it * 20, 2.5) }
        assertEquals(125.0 to 1, byGuide(listOf(Seam(125.0, 2.5)) + far, 120.0, start = true))
    }

    @Test fun theBreakOnOneSideDecides() = kotlinx.coroutines.runBlocking {
        val inTheProgramme = Seam(130.0, 2.0); val afterTheBreak = Seam(170.0, 1.5); val another = Seam(150.0, 1.5); val far = Seam(700.0, 2.5)
        var asked = 0
        suspend fun by(vararg s: Seam) = CutFinder.bySides(s.toList(), 120.0, start = true) { asked++; CutFinder.Sides(it, 1.0, if (it === inTheProgramme) 0.0 else 1.0) }
        assertEquals(170.0 to true, by(inTheProgramme, afterTheBreak, far))
        assertEquals("the far one can't win", 2, asked)
        assertNull(by(inTheProgramme))
        // two such breaks: not sure which
        assertEquals(false, by(another, afterTheBreak)!!.second)
    }

    @Test fun anOpeningIsFoundAgainAlsoQuieterAndSpokenOver() {
        val opening = music(30.0, 7)
        val known = SoundPrint.of(opening)
        val r = Random(3)
        val later = ShortArray(opening.size) { i -> (opening[i] * 0.5 + (r.nextDouble() - 0.5) * 900 + if (i in 8 * rate..14 * rate) r.nextInt(-9000, 9000) else 0).toInt().toShort() }
        val heard = SoundPrint.of(music(47.3, 11) + later + music(20.0, 12))
        assertEquals(47.3, SoundPrint.find(known, heard)!!, 0.15)
    }

    @Test fun anotherShowsOpeningIsNotFound() {
        assertNull(SoundPrint.find(SoundPrint.of(music(30.0, 7)), SoundPrint.of(music(120.0, 21))))
        assertNull(SoundPrint.find(SoundPrint.of(ShortArray(30 * rate)), SoundPrint.of(ShortArray(60 * rate))))
    }
}
