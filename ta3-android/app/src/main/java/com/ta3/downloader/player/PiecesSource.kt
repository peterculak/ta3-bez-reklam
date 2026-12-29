package com.ta3.downloader.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * Reads a YouTube track a piece at a time. Asked for the whole of it, YouTube sends it hardly faster than it plays, and the
 * picture halts; pieces come at full speed. A file whose size the address doesn't tell (clen) is read as it is.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PiecesSource(private val from: DataSource) : DataSource {
    private var spec: DataSpec? = null
    private var at = 0L
    private var end = 0L
    /** Of the open piece, still to be read. */
    private var left = 0L
    private var whole = false

    override fun open(dataSpec: DataSpec): Long {
        val size = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        whole = size == null || dataSpec.position >= size
        if (whole) return from.open(dataSpec)
        spec = dataSpec
        at = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) size!! else minOf(size!!, at + dataSpec.length)
        piece()
        return end - at
    }

    private fun piece() {
        val s = spec!!
        left = minOf(PIECE, end - at)
        from.open(s.buildUpon().setPosition(at).setLength(left).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (whole) return from.read(buffer, offset, length)
        if (length == 0) return 0
        if (at >= end) return C.RESULT_END_OF_INPUT
        if (left == 0L) { from.close(); piece() }
        val n = from.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (n == C.RESULT_END_OF_INPUT) throw java.io.EOFException("A piece ended $left bytes early at $at")
        at += n
        left -= n
        return n
    }

    override fun getUri(): Uri? = from.uri
    override fun getResponseHeaders(): Map<String, List<String>> = from.responseHeaders
    override fun close() = from.close()
    override fun addTransferListener(transferListener: TransferListener) = from.addTransferListener(transferListener)

    companion object {
        private const val PIECE = 1024 * 1024L
        val factory = DataSource.Factory {
            PiecesSource(DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36").createDataSource())
        }
    }
}
