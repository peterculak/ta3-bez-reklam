package com.ta3.downloader

import org.junit.Assert.*
import org.junit.Test

class PiLinkTest {
    private val secret = "0123456789abcdef0123456789abcdef"

    @Test fun codeOfTheTv() {
        val c = PiLink.parseCode("prehraj-pi:1?lan=192.168.0.10:8766&vpn=100.64.0.5:8766&code=$secret")
        assertEquals(PiLink.Code("192.168.0.10:8766", "100.64.0.5:8766", secret), c)
        assertNull(PiLink.parseCode("prehraj-pi:1?lan=192.168.0.10:8766&code=$secret")!!.vpn)
    }

    @Test fun otherCodesAreRefused() {
        for (t in listOf(
            "https://example.com", "prehraj-pi:2?lan=192.168.0.10:8766&code=$secret", "prehraj-pi:1?lan=192.168.0.10:8766",
            "prehraj-pi:1?lan=8.8.8.8:80&code=$secret", "prehraj-pi:1?lan=192.168.0.10:8766&vpn=8.8.8.8:80&code=$secret",
            "prehraj-pi:1?lan=192.168.0.10:8766@evil.example&code=$secret", "prehraj-pi:1?lan=192.168.0.10:8766&code=short"
        )) assertNull(t, PiLink.parseCode(t))
    }

    /** The same numbers as proxy/pairing.py gives. */
    @Test fun signsAsThePiChecks() {
        assertEquals("123e5f4e5917eb92d01abd3ad925a81b5bc39f6f391ed1f10fc0ae267edc73af", PiLink.mac(secret, "pair", "a1a1a1a1a1a1a1a1", "Môj Pixel"))
        val key = PiLink.mac(secret, "key", "a1a1a1a1a1a1a1a1")
        assertEquals("ad6a8ba6d412901161a7cb1484f1b99a9676a0d5fe459d7b3309bd6813be0efb", key)
        assertEquals("71996224759519684278329ad2c0e8be1e6965d1c88f21b68a9348de97012db1", PiLink.requestSign(key, "POST", "/downloads", "1800000000", "c".repeat(32), "{\"title\":\"Pelíšky\"}".toByteArray()))
    }

    @Test fun filmsForTheCards() {
        fun film(meta: String) = PiLink.parseDisk("""{"available":true,"free":1,"items":[{"id":"ab","pageUrl":"https://prehraj.to/a/b","title":"subor.mkv","state":"downloading","ready":true,"size":2,"received":1,"error":null,"meta":$meta}]}""").films.single()
        val item = """"item":{"id":7,"title":"Pelíšky","originalTitle":"Pelíšky","year":"1999","rating":8.1,"posterPath":"/p.jpg","mediaType":"%s"}"""
        val f = film("""{"season":null,"episode":null,${item.format("movie")}}""")
        assertTrue(f.plays)
        assertEquals("Pelíšky", com.ta3.downloader.ui.filmTitle(f))
        assertEquals("https://prehraj.to/a/b", com.ta3.downloader.ui.filmPlayId(f))
        val e = film("""{"season":5,"episode":3,${item.format("tv")}}""")
        assertEquals("Pelíšky · S5 E3", com.ta3.downloader.ui.filmTitle(e))
        assertEquals("prehraj-series:7:S05E03", com.ta3.downloader.ui.filmPlayId(e))
        assertEquals("subor.mkv", com.ta3.downloader.ui.filmTitle(film("{}")))
    }

    @Test fun tunnelIsTold() {
        fun a(vararg n: Int) = ByteArray(4) { n[it].toByte() }
        assertTrue(PiLink.tunnel(a(100, 90, 1, 2))); assertTrue(PiLink.tunnel(a(100, 127, 0, 1)))
        assertFalse(PiLink.tunnel(a(192, 168, 0, 20))); assertFalse(PiLink.tunnel(a(100, 128, 0, 1))); assertFalse(PiLink.tunnel(a(100, 63, 0, 1)))
    }

    @Test fun newsOfFilmsSentFromHere() {
        fun film(id: String, state: String, got: Long = 0) = PiLink.Film(id, "", "", state, 1_000_000_000, got, null)
        val films = listOf(film("a", "done"), film("b", "error"), film("c", "downloading", 900_000_000), film("d", "queued"), film("e", "done"))
        val n = PiNews.of(setOf("a", "b", "c", "d", "gone"), films)
        assertEquals(listOf("a"), n.finished.map { it.id }); assertEquals(listOf("b"), n.failed.map { it.id })   // not e, the TV's
        assertEquals(setOf("c", "d"), n.still)
        assertEquals(2, PiNews.nextMinutes(films, setOf("c")))
        assertEquals(15, PiNews.nextMinutes(listOf(film("c", "downloading", 0)), setOf("c")))
        assertEquals(10, PiNews.nextMinutes(films, setOf("d")))
    }

    @Test fun liveBar() {
        val eta = LiveProgress.Eta()
        assertEquals(null, eta.minutes(0.10f, 0)); assertEquals(null, eta.minutes(0.11f, 10_000))
        assertEquals(8, eta.minutes(0.20f, 60_000))   // a tenth a minute
        assertEquals(null, eta.minutes(0.05f, 70_000))   // started over
        assertEquals("Na Raspberry · 68 % · ešte 1 h 5 min · čaká: 1", LiveProgress.text("Na Raspberry", 0.68f, 65, 1))
        assertEquals("V telefóne", LiveProgress.text("V telefóne", null, null))
    }

    @Test fun diskList() {
        val d = PiLink.parseDisk("""{"available":true,"free":58400000000,"items":[{"id":"ab","pageUrl":"https://prehraj.to/a/b","title":"Film","state":"downloading","size":200,"received":50,"error":null}],"notify":{"state":"off","error":null}}""")
        assertEquals(58400000000, d.free)
        assertEquals(0.25f, d.films.single().progress)
        assertTrue(d.films.single().running)
        assertNull(d.films.single().error)
        assertFalse(PiLink.parseDisk("""{"available":false}""").available)
    }
}
