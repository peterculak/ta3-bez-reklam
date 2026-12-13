package com.ta3.downloader.player

/** Telling apart episode pictures from one repeated show template. */
object Pictures {
    /**
     * Whether the pictures behind [uris] look different from each other. Each is shrunk to 16×9 colour points with its
     * own average taken off (so a lighter or darker copy of one template still matches), then every pair is compared.
     * Null when too few of them could be loaded to tell.
     */
    suspend fun differ(context: android.content.Context, uris: List<android.net.Uri>): Boolean? {
        if (uris.size < 2) return false
        val loader = coil.Coil.imageLoader(context)
        val prints = uris.mapNotNull { uri ->
            val result = loader.execute(
                coil.request.ImageRequest.Builder(context).data(uri).size(16, 9)
                    .scale(coil.size.Scale.FILL).allowHardware(false)
                    // these tiny copies must not stand in for the real picture on a page
                    .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
            )
            val bmp = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@mapNotNull null
            print(android.graphics.Bitmap.createScaledBitmap(bmp, 16, 9, true))
        }
        if (prints.size < 2) return null
        val diffs = prints.indices.flatMap { a -> (a + 1 until prints.size).map { b -> distance(prints[a], prints[b]) } }.sorted()
        val median = diffs[diffs.size / 2]
        com.ta3.downloader.AppLogger.d("Player", "picture diffs ${uris.size} uris, ${prints.size} loaded: median $median of $diffs")
        return median > THRESHOLD
    }

    /** Measured on the phone: templates with other text or crops stay low, real episode pictures well above. */
    private const val THRESHOLD = 22

    /** R, G, B of each point, minus the picture's own average per colour. */
    private fun print(small: android.graphics.Bitmap): IntArray {
        val px = IntArray(16 * 9) { small.getPixel(it % 16, it / 16) }
        val channels = listOf<(Int) -> Int>(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
        return channels.flatMap { ch ->
            val values = px.map(ch)
            val mean = values.average().toInt()
            values.map { it - mean }
        }.toIntArray()
    }

    private fun distance(a: IntArray, b: IntArray): Int = a.indices.sumOf { kotlin.math.abs(a[it] - b[it]) } / a.size
}
