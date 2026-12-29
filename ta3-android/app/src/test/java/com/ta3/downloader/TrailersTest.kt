package com.ta3.downloader

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class TrailersTest {
    private fun video(key: String, type: String, lang: String?, official: Boolean = true, site: String = "YouTube") =
        """{"key":"$key","type":"$type","iso_639_1":${lang?.let { "\"$it\"" }},"official":$official,"site":"$site"}"""

    private fun of(vararg v: String) = TmdbApi.trailersOf(JsonParser.parseString("""{"videos":{"results":[${v.joinToString(",")}]}}""").asJsonObject)

    @Test
    fun trailersFirstThenOurLanguages() = assertEquals(
        listOf("sk", "cs", "en", "fan", "teaser"),
        of(video("teaser", "Teaser", "sk"), video("fan", "Trailer", "en", official = false), video("en", "Trailer", "en"),
            video("clip", "Clip", "sk"), video("cs", "Trailer", "cs"), video("vimeo", "Trailer", "sk", site = "Vimeo"), video("sk", "Trailer", "sk"))
    )

    @Test
    fun noneIsFine() {
        assertEquals(emptyList<String>(), of())
        assertEquals(emptyList<String>(), TmdbApi.trailersOf(JsonParser.parseString("{}").asJsonObject))
    }
}
