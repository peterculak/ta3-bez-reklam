package com.ta3.downloader

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arthenica.ffmpegkit.FFmpegKit
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Gemma 4 on the phone itself: free, and nothing leaves the phone. It is shown pictures from both sides of the likeliest cuts and says
 * which are of a programme and which of adverts or a channel's logo clip; so it works for any show and channel. (Asked whether a picture
 * belongs to the programme, it knew a cartoon but not a film with actors.) Off until turned on in Nastavenia, because it takes [FULL_BYTES] and [MODEL_BYTES] of it have to be downloaded.
 */
object CutAi {
    private const val TAG = "CutAi"
    const val MODEL_BYTES = 2_481_831_936L
    /** With what it prepares for this phone's graphics chip at the first start. */
    const val FULL_BYTES = 3_400_000_000L
    private const val MODEL_SHA = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"
    private const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm"
    /** It takes almost 3 GB while it works (measured on a Pixel 6): a phone sold as one with 8 GB. */
    private const val PHONE_BYTES = 7_000_000_000L
    private const val FREE_MEMORY = 1_800_000_000L
    /** Given up on a recording after so many starts that didn't end: it can take the app down with it. */
    const val MAX_STARTS = 2

    sealed interface State {
        data object Off : State
        data class Coming(val share: Float, val waits: Boolean) : State
        data object Ready : State
    }
    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state
    /** The recording it looks at now, and how far it is. */
    private val _looking = MutableStateFlow<Pair<String, Float>?>(null)
    val looking: StateFlow<Pair<String, Float>?> = _looking
    private val one = Mutex()

    private fun dir(context: Context) = File(context.filesDir, "gemma").apply { mkdirs() }
    private fun model(context: Context) = File(dir(context), "model.litertlm")
    private fun part(context: Context) = File(dir(context), "model.part")

    /** Why this phone can't run it, or null. */
    fun unable(context: Context): String? {
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem
        return if (Build.VERSION.SDK_INT < 31 || memory < PHONE_BYTES) "Tento telefón naň nemá dosť pamäte (treba 8 GB)." else null
    }

    fun ready(context: Context) = AppSettings(context).cutAi && model(context).length() == MODEL_BYTES

    fun init(context: Context) {
        val on = AppSettings(context).cutAi
        _state.value = when { !on -> State.Off; ready(context) -> State.Ready; else -> State.Coming(part(context).length().toFloat() / MODEL_BYTES, waits = true) }
        if (on && !ready(context)) CutModelWorker.start(context)
    }

    /** The switch: on downloads the model on Wi-Fi, off deletes everything of it. Returns what to tell the user when it can't be. */
    fun set(context: Context, on: Boolean): String? {
        val app = context.applicationContext
        if (on) {
            unable(app)?.let { return it }
            if (app.filesDir.usableSpace < FULL_BYTES + Recordings.SPARE_BYTES - part(app).length()) return "V telefóne nie je dosť miesta, treba 4 GB"
            AppSettings(app).cutAi = true
            init(app)
        } else {
            AppSettings(app).cutAi = false
            WorkManager.getInstance(app).cancelUniqueWork(CutModelWorker.NAME)
            WorkManager.getInstance(app).cancelUniqueWork(CutAiWorker.NAME)
            _state.value = State.Off
            Thread { File(app.filesDir, "gemma").deleteRecursively() }.start()
        }
        return null
    }

    // ─── The model ───────────────────────────────────────────────────────────

    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }

    /** Downloads the model, on from where it stopped. Throws when it breaks off. */
    internal suspend fun download(context: Context) = withContext(Dispatchers.IO) {
        if (model(context).length() == MODEL_BYTES) { _state.value = State.Ready; return@withContext }
        val part = part(context)
        if (part.length() > MODEL_BYTES) part.delete()
        if (part.length() < MODEL_BYTES) OnWifi.open(context, http).use { net ->
            val from = part.length()
            net.http.newCall(Request.Builder().url(MODEL_URL).header("Range", "bytes=$from-").build()).execute().use { r ->
                if (r.code != 206 && !(r.code == 200 && from == 0L)) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("Nothing came")
                var have = from; var told = 0L
                FileOutputStream(part, true).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    val input = body.byteStream()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        have += n
                        if (have - told > 5_000_000) { told = have; net.check(); if (AppSettings(context).cutAi) _state.value = State.Coming(have.toFloat() / MODEL_BYTES, waits = false) }
                    }
                }
            }
        }
        if (part.length() != MODEL_BYTES) throw IOException("${part.length()} of $MODEL_BYTES bytes")
        val sum = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { i -> val b = ByteArray(1 shl 20); while (true) { currentCoroutineContext().ensureActive(); val n = i.read(b); if (n < 0) break; sum.update(b, 0, n) } }
        if (sum.digest().joinToString("") { "%02x".format(it) } != MODEL_SHA) { part.delete(); throw IOException("The model came damaged") }
        if (!AppSettings(context).cutAi) { part.delete(); return@withContext }
        part.renameTo(model(context))
        AppLogger.i(TAG, "The model is here")
        _state.value = State.Ready
    }

    internal fun waits(context: Context) { if (AppSettings(context).cutAi) _state.value = State.Coming(part(context).length().toFloat() / MODEL_BYTES, waits = true) }

    // ─── Looking at a recording ──────────────────────────────────────────────

    /** What it is to look at: suggestions the phone made by guessing, of recordings that are still whole. */
    internal fun next(all: List<Cut>): Cut? = all.lastOrNull { it.looked && it.by != null && it.doneAt == null && !it.kept && !it.sure && it.ai < MAX_STARTS }
    fun wanted(context: Context) = ready(context) && next(Cuts.all.value) != null

    /** Looks at [id] now, asked for by the user on its page. [done] gets what to tell when it didn't work out. */
    fun now(context: Context, id: String, done: (String?) -> Unit) {
        val app = context.applicationContext
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            val cut = Cuts.of(id)
            val file = cut?.let { c -> (c.original ?: DownloadManager(app).loadRegistry().find { it.episodeUrl == id }?.localPath)?.let(::File)?.takeIf { it.exists() } }
            val said = when {
                cut == null || file == null -> "Nahrávka sa nenašla"
                Recordings.active.value.isNotEmpty() -> "Počas nahrávania AI nepracuje"
                look(app, cut, file, quick = true) == null -> "Teraz to nejde, v telefóne je málo voľnej pamäte"
                Cuts.of(id)?.by != CutBy.AI -> "AI strih nenašla"
                else -> null
            }
            withContext(Dispatchers.Main) { done(said) }
        }
    }

    private val question = """
        The picture was recorded from TV. What is it?
        A = a scene of a film, series, cartoon or show, or its title or credits
        B = an advert or sponsor message: a product, a brand, a price, a phone number
        C = the TV channel's own logo clip or an announcement of other programmes
        Answer with the letter only.
    """.trimIndent()

    /**
     * Finds the cut of [cut] in [file]. Null when it can't be done now (recording, too little memory, already looking). Takes minutes.
     */
    internal suspend fun look(context: Context, cut: Cut, file: File, quick: Boolean = false): Cut? = withContext(Dispatchers.IO) {
        if (!ready(context) || Recordings.active.value.isNotEmpty() || !one.tryLock()) return@withContext null
        val dir = File(context.cacheDir, "cut/ai").apply { deleteRecursively(); mkdirs() }
        val pool = kotlinx.coroutines.CoroutineScope(Dispatchers.IO.limitedParallelism(4) + kotlinx.coroutines.SupervisorJob())
        try {
            val free = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem
            if (free < FREE_MEMORY) { AppLogger.i(TAG, "Only ${free / 1_000_000} MB of memory free"); return@withContext null }
            _looking.value = cut.id to 0f
            // counted before: a start that takes the app down counts as well
            Cuts.change(cut.id) { it.copy(ai = it.ai + 1) }
            val began = System.currentTimeMillis()
            val edges = listOf(true, false).filter { if (it) cut.guideStart >= 1 else cut.length - cut.guideEnd >= 1 }
            fun guide(start: Boolean) = if (start) cut.guideStart else cut.guideEnd
            /** The picture at a time, taken once; asked for ahead, it is there when the model gets to it. */
            val pictures = java.util.concurrent.ConcurrentHashMap<Double, kotlinx.coroutines.Deferred<File?>>()
            fun picture(at: Double) = pictures.getOrPut(at) {
                pool.async {
                    File(dir, "$at.jpg").also { FFmpegKit.execute("-y -ss $at -i \"${file.absolutePath}\" -an -frames:v 1 -vf scale=512:-2 -q:v 3 \"${it.absolutePath}\"") }.takeIf { it.length() > 0 }
                }
            }
            fun ahead(seam: Seam) = BESIDE.take(if (quick) 2 else 3).forEach { d -> for (at in listOf(seam.at - d, seam.at + d)) if (at >= 0 && at <= cut.length - 1) picture(at) }
            // the places are looked for while the model loads
            val finding = pool.async { edges.map { e -> pool.async { e to CutWork.candidates(context, cut, file, e, if (quick) 3 else 6).also { it.firstOrNull()?.let(::ahead) } } }.awaitAll().toMap() }
            var total = 1f
            var asked = 0
            val found = HashMap<Boolean, Pair<Double, Boolean>>()
            if (edges.isNotEmpty()) Engine(EngineConfig(modelPath = model(context).path, backend = Backend.GPU(), visionBackend = Backend.GPU(), cacheDir = File(dir(context), "cache").apply { mkdirs() }.path)).use { engine ->
                @OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
                com.google.ai.edge.litertlm.ExperimentalFlags.visualTokenBudget = PIECES
                engine.initialize()
                val places = finding.await()
                total = places.values.sumOf { it.size } * BESIDE.size * 2f + 1
                AppLogger.i(TAG, "Ready after ${(System.currentTimeMillis() - began) / 1000} s, ${places.values.sumOf { it.size }} places")
                /** Whether the picture at [at] is of a programme; null when there is none or no clear answer. */
                suspend fun programme(at: Double): Boolean? {
                    currentCoroutineContext().ensureActive()
                    if (Recordings.active.value.isNotEmpty()) throw Interrupted()
                    _looking.value = cut.id to (++asked / total).coerceAtMost(0.99f)
                    if (at < 0 || at > cut.length - 1) return null
                    val picture = picture(at).await() ?: return null
                    val answer = engine.createConversation(ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))).use {
                        it.sendMessage(Contents.of(Content.ImageFile(picture.path), Content.Text(question))).toString().trim()
                    }
                    return when (answer.firstOrNull()) { 'A' -> true; 'B', 'C' -> false; else -> null }
                }
                for (start in edges) {
                    val said = StringBuilder()
                    CutFinder.bySides(places.getValue(start), guide(start), start, quick) { seam ->
                        val inner = if (start) 1 else -1
                        val within = mutableListOf<Boolean>(); val out = mutableListOf<Boolean>()
                        for (d in BESIDE) {
                            programme(seam.at + d * inner)?.let { within += it }
                            // no programme on its side: this isn't its edge
                            if (within.size - within.count { it } >= (if (quick) 1 else 2)) break
                            programme(seam.at - d * inner)?.let { out += it }
                            // a break on one side and the programme on the other: clear enough for a suggestion the user looks at
                            if (quick && false in out && true in within) break
                        }
                        fun share(of: List<Boolean>, what: Boolean) = if (of.isEmpty()) 0.0 else of.count { it == what }.toDouble() / of.size
                        CutFinder.Sides(seam, inside = share(within, true), outside = share(out, false))
                            .also { said.append(" %.0f(%.1f) %.1f/%.1f".format(seam.at, seam.weight, it.inside, it.outside)) }
                    }?.let { found[start] = it }
                    AppLogger.i(TAG, "${cut.title} ${if (start) "start" else "end"}:$said")
                }
            }
            val start = if (true in edges) found[true]?.first else 0.0
            val end = if (false in edges) found[false]?.first else cut.length
            val sure = edges.isNotEmpty() && edges.all { found[it]?.second == true }
            AppLogger.i(TAG, "${cut.title}: $start..$end sure=$sure, $asked pictures in ${(System.currentTimeMillis() - began) / 1000} s")
            Cuts.change(cut.id) { now ->
                // cut or changed by the user meanwhile: theirs stays
                if (now.doneAt != null || now.kept) now.copy(ai = Cut.AI_DONE)
                else now.copy(start = start ?: now.start, end = end ?: now.end, by = if (start != null && end != null) CutBy.AI else now.by, sure = sure && start != null && end != null, ai = Cut.AI_DONE)
                    .takeIf { it.end - it.start >= 60 } ?: now.copy(ai = Cut.AI_DONE)
            }
        } catch (e: CancellationException) {
            // stopped from outside: that wasn't its fault
            Cuts.change(cut.id) { it.copy(ai = (it.ai - 1).coerceAtLeast(0)) }
            throw e
        } catch (e: Interrupted) {
            Cuts.change(cut.id) { it.copy(ai = (it.ai - 1).coerceAtLeast(0)) }
            null
        } catch (e: Throwable) {
            AppLogger.e(TAG, "${cut.title}: $e")
            null
        } finally {
            pool.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            _looking.value = null
            dir.deleteRecursively()
            one.unlock()
        }
    }

    /** A recording begins: it needs the memory more. */
    private class Interrupted : Exception()
    /** A picture is split into so many pieces at most: half as many as usual takes half the time and gave the same answers to 43 pictures; a quarter didn't. */
    private const val PIECES = 140
    /** So many seconds from a seam the pictures on either side of it are. */
    private val BESIDE = listOf(3.0, 8.0, 15.0)
}

/** Downloads Gemma on Wi-Fi, with a notification while the app isn't open. */
class CutModelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val tray = trayWatch("Sťahuje sa AI na strihanie")
        return try {
            CutAi.download(applicationContext)
            if (CutAi.wanted(applicationContext)) CutAiWorker.start(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            CutAi.waits(applicationContext)
            throw e
        } catch (e: Exception) {
            AppLogger.w("CutModelWorker", "The model: ${e.message}")
            CutAi.waits(applicationContext)
            Result.retry()
        } finally { tray.cancel() }
    }

    companion object {
        const val NAME = "cut_model"
        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<CutModelWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build()
            )
        }
    }
}

/** The AI looks at recordings it couldn't look at when they ended (another one was being recorded, too little memory), while the phone charges. */
class CutAiWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        // nothing of it while the phone is used: it takes most of the memory
        if (app.getSystemService(android.os.PowerManager::class.java).isInteractive) return Result.retry()
        val tray = trayWatch("Hľadá sa strih nahrávky")
        try {
            while (CutAi.wanted(app)) {
                val cut = CutAi.next(Cuts.all.value) ?: break
                val file = DownloadManager(app).loadRegistry().find { it.episodeUrl == cut.id }?.localPath?.let(::File)?.takeIf { it.exists() }
                if (file == null) { Cuts.forget(cut.id); continue }
                CutAi.look(app, cut, file) ?: return Result.retry()
                CutWorker.settle(app, cut.id)
            }
            return Result.success()
        } finally { tray.cancel() }
    }

    companion object {
        const val NAME = "cut_ai"
        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<CutAiWorker>().setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true).build())
                    .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES).build()
            )
        }
    }
}
