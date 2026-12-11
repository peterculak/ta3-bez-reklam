package com.ta3.downloader.player

/** Telling apart episode pictures from one repeated show template. */
object Pictures {
    /** Whether the pictures behind [uris] look different from each other (tiny grey thumbnails compared). */
    suspend fun differ(context: android.content.Context, uris: List<android.net.Uri>): Boolean {
        if (uris.size < 2) return false
        val loader = coil.Coil.imageLoader(context)
        val prints = uris.mapNotNull { uri ->
            val result = loader.execute(
                coil.request.ImageRequest.Builder(context).data(uri).size(16, 9)
                    .scale(coil.size.Scale.FILL).allowHardware(false).build()
            )
            val bmp = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@mapNotNull null
            val small = android.graphics.Bitmap.createScaledBitmap(bmp, 16, 9, true)
            IntArray(16 * 9) { i ->
                val p = small.getPixel(i % 16, i / 16)
                (android.graphics.Color.red(p) + android.graphics.Color.green(p) + android.graphics.Color.blue(p)) / 3
            }
        }
        if (prints.size < 2) return false
        val first = prints.first()
        // average brightness difference per point; identical pictures stay near 0 even when re-encoded
        // measured: one show template with other text/crops 0-25, real episode pictures 30-90
        val diffs = prints.drop(1).map { p -> p.indices.sumOf { kotlin.math.abs(p[it] - first[it]) } / p.size }
        com.ta3.downloader.AppLogger.d("Player", "picture diffs ${uris.size} uris, ${prints.size} loaded: $diffs")
        return diffs.any { it > 28 }
    }
}
