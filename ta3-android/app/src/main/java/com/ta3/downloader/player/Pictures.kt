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
        val prints = uris.mapNotNull { printOf(context, it.toString()) }
        if (prints.size < 2) return null
        val diffs = prints.indices.flatMap { a -> (a + 1 until prints.size).map { b -> distance(prints[a], prints[b]) } }.sorted()
        val median = diffs[diffs.size / 2]
        com.ta3.downloader.AppLogger.d("Player", "picture diffs ${uris.size} uris, ${prints.size} loaded: median $median of $diffs")
        return median > THRESHOLD
    }

    /** Whether the pictures at [a] and [b] look the same; false when one of them can't be loaded. */
    suspend fun alike(context: android.content.Context, a: String, b: String): Boolean {
        return distance(printOf(context, a) ?: return false, printOf(context, b) ?: return false) <= THRESHOLD
    }

    private val prints = java.util.concurrent.ConcurrentHashMap<String, IntArray>()

    /** What the picture at [address] is compared by. */
    internal suspend fun printOf(context: android.content.Context, address: String): IntArray? = prints[address] ?: run {
        val result = coil.Coil.imageLoader(context).execute(
            coil.request.ImageRequest.Builder(context).data(address).size(16, 9)
                .scale(coil.size.Scale.FILL).allowHardware(false)
                // these tiny copies must not stand in for the real picture on a page
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
        )
        (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let(::printOf)?.also { prints[address] = it }
    }

    internal fun printOf(picture: android.graphics.Bitmap) = print(android.graphics.Bitmap.createScaledBitmap(picture, 16, 9, true))

    /** How far the points are from their average: near 0 for a picture of one colour, such as black. */
    internal fun contrast(print: IntArray): Int = print.sumOf { kotlin.math.abs(it) } / print.size

    /** Measured on the phone: templates with other text or crops stay low, real episode pictures well above. */
    internal const val THRESHOLD = 22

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

    internal fun distance(a: IntArray, b: IntArray): Int = a.indices.sumOf { kotlin.math.abs(a[it] - b[it]) } / a.size
}
