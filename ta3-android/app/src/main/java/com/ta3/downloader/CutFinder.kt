package com.ta3.downloader

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin

/** From..to in a recording, seconds. */
internal class Span(val from: Double, val to: Double) { val length get() = to - from }

/** A place where one programme can end ([from]) and another begin ([at], seconds), and how clearly ([weight]). */
internal class Seam(val at: Double, val weight: Double, val from: Double = at) { fun edge(start: Boolean) = if (start) at else from }

/**
 * Where a programme starts and ends in what was recorded around it. All of it works on plain numbers: the sound as 8 kHz mono
 * samples, the picture as small grey frames ([CutWork] takes both out of the file).
 */
internal object CutFinder {
    const val RATE = 8000
    /** The grey frames: [W] x [H], [FPS] a second. */
    const val W = 32
    const val H = 18
    const val FPS = 25

    /** Silence of at least [least] seconds: no sample over -50 dB. */
    fun silences(sound: ShortArray, offset: Double, least: Double = 0.15): List<Span> {
        val block = RATE / 100
        val found = mutableListOf<Span>()
        var since = -1
        val blocks = sound.size / block
        for (b in 0..blocks) {
            val quiet = b < blocks && (b * block until (b + 1) * block).all { abs(sound[it].toInt()) < 104 }
            if (quiet && since < 0) since = b
            if (!quiet && since >= 0) {
                if ((b - since) / 100.0 >= least) found += Span(offset + since / 100.0, offset + b / 100.0)
                since = -1
            }
        }
        return found
    }

    /** Nothing but a notice: no sound, and a picture that stays the same. */
    fun still(sound: ShortArray, frames: ByteArray): Boolean {
        val size = W * H
        val seconds = sound.size.toDouble() / RATE
        if (seconds < 3 || frames.size < size * FPS * 3 || silences(sound, 0.0).sumOf { it.length } < seconds * 0.95) return false
        val last = frames.size / size - 1
        return listOf(last / 3, last * 2 / 3, last).all { f -> (0 until size).sumOf { abs((frames[f * size + it].toInt() and 0xFF) - (frames[it].toInt() and 0xFF)) } < size * 2 }
    }

    /** Black pictures; a channel's logo in the corner doesn't count against it. */
    fun blacks(frames: ByteArray, offset: Double, least: Double = 0.07): List<Span> {
        val size = W * H
        val count = frames.size / size
        val found = mutableListOf<Span>()
        var since = -1
        for (f in 0..count) {
            val black = f < count && (f * size until (f + 1) * size).count { (frames[it].toInt() and 0xFF) < 38 } >= size * 0.97
            if (black && since < 0) since = f
            if (!black && since >= 0) {
                if ((f - since).toDouble() / FPS >= least) found += Span(offset + since.toDouble() / FPS, offset + f.toDouble() / FPS)
                since = -1
            }
        }
        return found
    }

    /** Sudden changes of the whole picture. */
    fun jumps(frames: ByteArray, offset: Double): List<Double> {
        val size = W * H
        return (1 until frames.size / size).filter { f ->
            var sum = 0
            for (i in 0 until size) sum += abs((frames[f * size + i].toInt() and 0xFF) - (frames[(f - 1) * size + i].toInt() and 0xFF))
            sum / size > 22
        }.map { offset + it.toDouble() / FPS }
    }

    /** The silence [s] as a seam: a black picture or a jump in it make it a clear one. */
    fun seam(s: Span, blacks: List<Span>, jumps: List<Double>): Seam {
        val black = blacks.filter { it.to > s.from - 0.4 && it.from < s.to + 0.4 }.maxByOrNull { it.length }
        val jump = jumps.filter { it in s.from - 0.2..s.to + 0.2 }.minByOrNull { abs(it - s.to) }
        // the new programme begins where the black or the silence ends; the picture says it more exactly
        val at = black?.to?.coerceAtMost(s.to + 0.4) ?: jump ?: (s.from + s.to) / 2
        return Seam(at, min(s.length, 1.5) / 1.5 + (if (black != null) 1.0 else 0.0) + (if (jump != null) 0.5 else 0.0), from = min(s.from + 0.1, at))
    }

    /** How well [s] fits the edge the guide puts at [guide]. Broadcasts run late rather than early. */
    private fun fit(s: Seam, guide: Double, start: Boolean): Double {
        val late = s.at - guide
        return s.weight - if (start) (if (late < 0) -late / 60 else late / 100) else (if (late < 0) -late / 40 else late / 300)
    }

    /**
     * The best [most] seams for the edge the guide puts at [guide], best first. Sound is cheap to read and pictures are not, so [look]
     * reads the pictures of one silence at a time, the most promising first, and it stops once none of the rest can be better.
     */
    fun best(silences: List<Span>, guide: Double, start: Boolean, most: Int, least: Double, look: (Span) -> Seam): List<Seam> {
        // what a silence would be worth with a black picture and a jump in it
        fun hope(s: Span) = fit(Seam(s.to, min(s.length, 1.5) / 1.5 + 1.5, s.from), guide, start) + 0.02
        val out = mutableListOf<Seam>()
        // half a minute without sound is a notice or a fault, not the gap between two programmes
        for ((n, s) in silences.filter { it.length < 30 }.sortedByDescending(::hope).withIndex()) {
            if (n >= MOST_LOOKS || out.size >= most && fit(out[most - 1], guide, start) >= hope(s)) break
            val seam = look(s)
            if (seam.weight < least || out.any { abs(it.at - seam.at) < 4 && fit(it, guide, start) >= fit(seam, guide, start) }) continue
            out.removeAll { abs(it.at - seam.at) < 4 }
            out += seam
            out.sortByDescending { fit(it, guide, start) }
        }
        return out.take(most)
    }

    /**
     * The seam that best fits where the guide puts an edge. Only a clear one: a cut that takes some of the programme is worse than one
     * that leaves a trailer, so without one it is null and everything is kept.
     */
    fun byGuide(silences: List<Span>, guide: Double, start: Boolean, look: (Span) -> Seam): Double? =
        best(silences, guide, start, 1, CLEAR, look).firstOrNull()?.edge(start)

    /** What the pictures around a seam are of: the share of a programme's on the inner side, and of adverts, sponsors and logo clips on the outer. */
    class Sides(val seam: Seam, val inside: Double, val outside: Double)

    /**
     * The seam with the programme on one side of it and a break on the other, and whether that is beyond doubt. [ask] looks at the
     * pictures beside one; the [seams] come best first, and it stops once none of the rest can be better. [quick] doesn't look at
     * those that could only come near: the answer is the same, but it is less often beyond doubt.
     */
    suspend fun bySides(seams: List<Seam>, guide: Double, start: Boolean, quick: Boolean = false, ask: suspend (Seam) -> Sides): Pair<Double, Boolean>? {
        fun score(s: Sides) = fit(s.seam, guide, start) + 1.5 * s.inside + 1.5 * s.outside
        var first: Sides? = null
        var rival = Double.NEGATIVE_INFINITY
        for (seam in seams) {
            // neither it nor what comes after it can win any more, or even come near
            val hope = fit(seam, guide, start) + 3
            if (first != null && score(first) >= hope + if (quick) 0.0 else APART) { rival = maxOf(rival, hope); break }
            val s = ask(seam)
            if (s.inside <= 0.5 || s.outside <= 0.3) continue
            if (first == null || score(s) > score(first)) { rival = first?.let(::score) ?: rival; first = s } else rival = maxOf(rival, score(s))
        }
        val f = first ?: return null
        return f.seam.edge(start) to (f.seam.weight >= CLEAR && f.inside > 0.9 && f.outside > 0.6 && score(f) - rival > APART)
    }
    /** The best one is beyond doubt when it is better than the next by this much. */
    private const val APART = 0.5
    /** So many silences are looked at, at most, for one edge. */
    private const val MOST_LOOKS = 40
    private const val CLEAR = 0.95
}

/**
 * What a piece of sound is like, 32 bits for every 32 ms: whether the energy between neighbouring tones rises or falls. The same
 * music gives nearly the same bits, whatever its loudness; two different sounds share about half of them by chance.
 */
internal object SoundPrint {
    const val PER_SECOND = 31.25
    private const val SIZE = 2048
    private const val HOP = 256
    /** Bits that differ, of all, for two sounds to be the same one. */
    const val SAME = 0.27
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * Math.PI * it / (SIZE - 1))).toFloat() }
    /** 33 bands between 300 and 3000 Hz, evenly by pitch. */
    private val edges = IntArray(34) { (300 * Math.pow(10.0, it / 33.0) * SIZE / CutFinder.RATE).toInt() }

    /** 0 stands for silence: it matches nothing. */
    fun of(sound: ShortArray): IntArray {
        val frames = (sound.size - SIZE) / HOP + 1
        if (frames <= 0) return IntArray(0)
        val out = IntArray(frames)
        var before = FloatArray(33)
        val re = FloatArray(SIZE); val im = FloatArray(SIZE)
        for (f in 0 until frames) {
            var loud = 0
            for (i in 0 until SIZE) {
                val v = sound[f * HOP + i].toInt()
                loud = maxOf(loud, abs(v))
                re[i] = v * window[i]; im[i] = 0f
            }
            fft(re, im)
            val bands = FloatArray(33) { b -> var e = 0f; for (k in edges[b]..maxOf(edges[b], edges[b + 1] - 1)) e += re[k] * re[k] + im[k] * im[k]; ln(e + 1f) }
            var bits = 0
            if (f > 0 && loud > 200) {
                for (b in 0 until 32) if ((bands[b] - bands[b + 1]) - (before[b] - before[b + 1]) > 0) bits = bits or (1 shl b)
                if (bits == 0) bits = 1
            }
            out[f] = bits
            before = bands
        }
        return out
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val r = re[i]; re[i] = re[j]; re[j] = r; val m = im[i]; im[i] = im[j]; im[j] = m }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            for (k in 0 until half) {
                val a = -2 * Math.PI * k / len
                val wr = cos(a).toFloat(); val wi = sin(a).toFloat()
                var i = k
                while (i < n) {
                    val o = i + half
                    val xr = re[o] * wr - im[o] * wi; val xi = re[o] * wi + im[o] * wr
                    re[o] = re[i] - xr; im[o] = im[i] - xi; re[i] += xr; im[i] += xi
                    i += len
                }
            }
            len = len shl 1
        }
    }

    /**
     * Where [known] would begin in [heard], seconds from its beginning (it can lie before it). Known pieces of [PIECE] seconds are
     * looked for one by one, and at least three have to agree on the place: the rest of an opening may be spoken over. Null when it isn't there.
     */
    fun find(known: IntArray, heard: IntArray): Double? {
        val piece = (PIECE * PER_SECOND).toInt()
        val places = mutableListOf<Int>()
        for (from in 0..known.size - piece step (PER_SECOND.toInt() * 2)) {
            if ((from until from + piece).count { known[it] == 0 } > piece / 4) continue
            var best = Int.MAX_VALUE; var at = -1
            for (p in 0..heard.size - piece) {
                var wrong = 0
                var i = 0
                while (i < piece && wrong < best) {
                    val a = known[from + i]; val b = heard[p + i]
                    wrong += if (a == 0 || b == 0) 16 else Integer.bitCount(a xor b)
                    i++
                }
                if (i == piece && wrong < best) { best = wrong; at = p }
            }
            if (at >= 0 && best < SAME * 32 * piece) places += at - from
        }
        // the place most of them agree on, a tenth of a second here or there
        val most = places.maxByOrNull { p -> places.count { abs(it - p) <= 3 } } ?: return null
        val agree = places.filter { abs(it - most) <= 3 }
        return if (agree.size >= 3) agree.average() / PER_SECOND else null
    }
    private const val PIECE = 4.0
}
