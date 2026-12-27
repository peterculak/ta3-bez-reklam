package com.ta3.downloader

import android.content.Context
import com.google.gson.Gson
import java.io.File

/**
 * How good the cuts found without the AI are: one line for every suggestion and one for what the user cut it to, in a file of its own
 * (Android/data/<app>/files/cut_log.jsonl), so that it stays when the recording is deleted. Never leaves the phone by itself.
 */
internal object CutLog {
    private val gson = Gson()

    /** What was suggested for [cut], beside the guide's times. An edge left at the start or the end of the recording wasn't found. */
    fun guessed(context: Context, cut: Cut) = write(context, line("guess", cut) + mapOf("start" to cut.guess?.start, "end" to cut.guess?.end, "by" to cut.guess?.by?.name, "blank" to cut.blank))

    /** What the user cut it to; nulls: it was left whole. */
    fun right(context: Context, cut: Cut, start: Double?, end: Double?) =
        write(context, line("user", cut) + mapOf("start" to start, "end" to end, "startOff" to off(cut.guess?.start, start), "endOff" to off(cut.guess?.end, end)))

    /** Seconds the suggestion was too late (+) or too early (-). */
    internal fun off(guess: Double?, right: Double?): Double? = if (guess == null || right == null) null else guess - right

    private fun line(what: String, cut: Cut): Map<String, Any?> = mapOf(
        "at" to System.currentTimeMillis(), "what" to what, "id" to cut.id, "channel" to cut.channel, "title" to cut.title, "finder" to Cut.FINDER,
        "guideStart" to cut.guideStart, "guideEnd" to cut.guideEnd, "length" to cut.length
    )

    @Synchronized
    private fun write(context: Context, line: Map<String, Any?>) {
        runCatching { File(context.getExternalFilesDir(null), "cut_log.jsonl").appendText(gson.toJson(line) + "\n") }
            .onFailure { AppLogger.w("CutLog", "Not written: ${it.message}") }
    }
}
