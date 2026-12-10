package com.ta3.downloader

import android.content.Context

/**
 * Small logo of the source an episode came from, shown on the thumbnail in the Downloaded list.
 * Most are bundled with the app (res/drawable-nodpi/logo_*); .týždeň uses its site icon.
 * Every YouTube channel shares the YouTube logo.
 */
object ChannelLogos {
    /** Shows whose pictures already carry the channel logo. */
    val OWN_LOGO_IN_PICTURE = setOf("na-telo-plus", "tn-live-politika")

    const val TYZDEN = "https://www.tyzden.sk/favicon-180.png"

    /** A drawable resource id (Int), an image address (String), or null when the show is unknown. */
    fun fixedLogo(showName: String): Any? = when {
        showName == "prehraj" -> R.drawable.logo_prehraj
        TA3_SHOWS.any { it.name == showName } -> R.drawable.logo_ta3
        STVR_SHOWS.any { it.name == showName } -> R.drawable.logo_stvr
        TYZDEN_SHOWS.any { it.name == showName } -> TYZDEN
        CustomChannelManager.getAllYouTubeChannels().any { it.name == showName && Joj24Scraper.handles(it) } -> R.drawable.logo_joj24
        // Markíza and Tn live burn their own logo into the top-left of the picture, so no badge there
        showName in OWN_LOGO_IN_PICTURE -> null
        CustomChannelManager.getAllYouTubeChannels().any { it.name == showName } -> R.drawable.logo_youtube
        else -> null
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun logoFor(context: Context, showName: String): Any? = fixedLogo(showName)
}
