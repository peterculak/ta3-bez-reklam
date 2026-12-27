package com.ta3.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arthenica.ffmpegkit.FFmpegKit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import java.io.File

/** Takes sound and pictures out of a recording for [CutFinder], and finds the cut without the AI. */
internal object CutWork {
    private const val TAG = "CutWork"

    private fun run(command: String, out: File): Boolean { out.delete(); FFmpegKit.execute(command); return out.length() > 0 }
    private fun temp(context: Context, name: String) = File(File(context.cacheDir, "cut").apply { mkdirs() }, "${Thread.currentThread().id}_$name")

    private fun sound(context: Context, file: File, from: Double, to: Double): ShortArray {
        val out = temp(context, "sound")
        try {
            if (!run("-y -ss $from -t ${to - from} -i \"${file.absolutePath}\" -vn -ac 1 -ar ${CutFinder.RATE} -f s16le \"${out.absolutePath}\"", out)) return ShortArray(0)
            val b = java.nio.ByteBuffer.wrap(out.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return ShortArray(b.remaining()).also(b::get)
        } finally { out.delete() }
    }

    private fun frames(context: Context, file: File, from: Double, to: Double): ByteArray {
        val out = temp(context, "grey")
        try {
            // two threads: another channel may be recording, or a video playing
            run("-y -threads 2 -skip_loop_filter all -ss $from -t ${to - from} -i \"${file.absolutePath}\" -an -vf fps=${CutFinder.FPS},scale=${CutFinder.W}:${CutFinder.H}:flags=area,format=gray -f rawvideo \"${out.absolutePath}\"", out)
            return if (out.exists()) out.readBytes() else ByteArray(0)
        } finally { out.delete() }
    }

    fun print(context: Context, file: File, from: Double, to: Double): List<Int> =
        runCatching { SoundPrint.of(sound(context, file, from, to)).toList() }.getOrDefault(emptyList())

    /** Where an edge can be: around the guide's, the late side longer, never past the middle of the programme. */
    internal fun window(cut: Cut, start: Boolean): Span {
        val middle = (cut.guideStart + cut.guideEnd) / 2
        return if (start) Span(0.0, minOf(cut.guideStart + 15 * 60, middle)) else Span(maxOf(cut.guideEnd - 8 * 60, middle), cut.length)
    }

    /** The silence [s] with the picture around it; of a long one only its end, where the next programme begins. */
    fun seam(context: Context, file: File, s: Span): Seam {
        val from = maxOf(0.0, s.from - 0.5, s.to - 3)
        val grey = frames(context, file, from, s.to + 0.5)
        return CutFinder.seam(s, CutFinder.blacks(grey, from), CutFinder.jumps(grey, from))
    }

    /** Where an edge nearly always is, looked at first: a few minutes around the guide's time instead of up to a quarter of an hour. */
    internal fun near(cut: Cut, start: Boolean): Span = window(cut, start).let {
        if (start) Span(it.from, minOf(it.to, cut.guideStart + 4 * 60)) else Span(maxOf(it.from, cut.guideEnd - 90), it.to)
    }

    /** The likeliest cuts of an edge, for the AI to choose from. */
    fun candidates(context: Context, cut: Cut, file: File, start: Boolean, most: Int): List<Seam> {
        val w = near(cut, start)
        return CutFinder.best(CutFinder.silences(sound(context, file, w.from, w.to), w.from), if (start) cut.guideStart else cut.guideEnd, start, most, 0.6) { seam(context, file, it) }
    }

    /** Whether [file] holds only the channel's notice where the programme should be. */
    private fun blank(context: Context, cut: Cut, file: File): Boolean = listOf(0.3, 0.5, 0.7).count {
        val at = cut.guideStart + (cut.guideEnd - cut.guideStart) * it
        val sound = sound(context, file, at, at + 6)
        CutFinder.silences(sound, at, least = 5.0).isNotEmpty() && CutFinder.still(sound, frames(context, file, at, at + 6))
    } >= 2

    /** [cut] with what this phone can tell by itself: the show's own opening and ending, else the seams around the guide's times. */
    suspend fun look(context: Context, cut: Cut, file: File): Cut = kotlinx.coroutines.coroutineScope {
        val show = Cuts.show(cut.key)
        val began = System.currentTimeMillis()
        val looks = java.util.concurrent.atomic.AtomicInteger()
        /** Where the edge is, and whether the show's own sound says so. */
        fun edge(start: Boolean): Pair<Double, Boolean> {
            val print = (if (start) show.opening else show.ending).toIntArray()
            val guide = if (start) cut.guideStart else cut.guideEnd
            for (w in listOf(near(cut, start), window(cut, start)).distinctBy { it.from to it.to }) {
                val sound = sound(context, file, w.from, w.to)
                if (print.isNotEmpty()) SoundPrint.find(print, SoundPrint.of(sound))
                    ?.let { return (w.from + it + if (start) 0.0 else print.size / SoundPrint.PER_SECOND + 0.2).coerceIn(0.0, cut.length) to true }
                CutFinder.byGuide(CutFinder.silences(sound, w.from), guide, start) { looks.incrementAndGet(); seam(context, file, it) }?.let { return it to false }
            }
            return (if (start) 0.0 else cut.length) to false
        }
        // started by hand in the middle of the programme there is nothing before it, stopped by hand nothing after
        val before = cut.guideStart >= 1; val after = cut.length - cut.guideEnd >= 1
        val first = async(Dispatchers.IO) { if (before) edge(true) else null }
        val last = async(Dispatchers.IO) { if (after) edge(false) else null }
        val notice = async(Dispatchers.IO) { blank(context, cut, file) }
        val (from, known) = first.await() ?: (0.0 to true); val (to, knownEnd) = last.await() ?: (cut.length to true)
        val learned = (before || after) && known && knownEnd
        AppLogger.i(TAG, "${cut.title}: $from..$to learned=$learned, ${looks.get()} looks, ${System.currentTimeMillis() - began} ms")
        when {
            notice.await() -> { AppLogger.i(TAG, "${cut.title}: only a notice"); cut.copy(looked = true, blank = true) }
            to - from < 60 || !before && !after -> cut.copy(looked = true)
            else -> cut.copy(start = from, end = to, looked = true, by = if (learned) CutBy.LEARNED else CutBy.GUESS, sure = learned)
        }
    }
}

/** Looks for the cuts of new recordings; one that is sure, of a show whose suggestions have been right, is cut at once. */
class CutWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        while (true) {
            val cut = Cuts.all.value.firstOrNull { !it.looked && it.doneAt == null } ?: break
            val file = DownloadManager(app).loadRegistry().find { it.episodeUrl == cut.id }?.localPath?.let(::File)?.takeIf { it.exists() }
            if (file == null) { Cuts.forget(cut.id); continue }
            val found = try { CutWork.look(app, cut, file) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                AppLogger.e("CutWorker", "${cut.title}: ${e.message}")
                cut.copy(looked = true)
            }
            // the user may have cut it or kept it whole meanwhile
            val guess = if (found.by == null) null else Cut.Guess(found.start, found.end, found.by)
            Cuts.change(cut.id) { if (it.looked) it else found.copy(kept = it.kept, finder = Cut.FINDER, guess = guess) }
            CutLog.guessed(app, found.copy(guess = guess))
            // at once, so that there is one notification and nothing to wait for; with its page open the user asks for it there
            if (com.ta3.downloader.ui.CutActivity.shown != cut.id && CutAi.next(listOfNotNull(Cuts.of(cut.id))) != null) {
                val tray = trayWatch("Hľadá sa strih nahrávky")
                try { CutAi.look(app, cut, file, quick = true) } finally { tray.cancel() }
            }
            settle(app, cut.id)
        }
        if (CutAi.wanted(app)) CutAiWorker.start(app)
        return Result.success()
    }

    companion object {
        /** A new suggestion is there: it is cut to it, or the user is told. */
        internal suspend fun settle(app: Context, id: String) {
            val cut = Cuts.of(id) ?: return
            // its page is open and says it itself; without asking nothing is cut under the user's hands either
            if (com.ta3.downloader.ui.CutActivity.shown == id) return
            if (cut.blank) RecordingService.tell(app, id, "Bez obrazu: ${cut.title}", "Stanica túto reláciu cez internet nevysiela, nahral sa len oznam.", null)
            if (cut.doneAt != null || cut.kept || cut.by == null) return
            if (Cuts.trusted(cut, Cuts.show(cut.key), AppSettings(app).autoCut) && Cuts.apply(app, id, cut.start, cut.end) == null)
                RecordingService.tell(app, id, "Orezané: ${cut.title}", "Ťuknutím strih skontrolujete alebo vrátite celú nahrávku.", null, cut = true)
            else RecordingService.tell(app, id, "Nahraté: ${cut.title}", "Strih je navrhnutý. Ťuknutím ho skontrolujete.", null, cut = true)
        }

        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("cut", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<CutWorker>().setConstraints(Constraints.NONE).build())
        }
    }
}
