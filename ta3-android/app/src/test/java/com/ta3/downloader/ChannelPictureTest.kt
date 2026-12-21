package com.ta3.downloader

import com.ta3.downloader.player.Playback
import com.ta3.downloader.player.lineAbout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelPictureTest {
    private fun v(from: YtChannelRef? = null, avatar: String? = null) =
        FoundVideo(Episode("t", "", url = "u", showName = "YouTube"), channel = "C", from = from, avatar = avatar)

    @Test fun foundVideoKeepsItsChannelsPicture() =
        assertEquals("a", Playback.avatarOf(v(from = YtChannelRef("id", "C", avatar = "a"), avatar = "b")))

    @Test fun foundVideoFallsBackToItsOwnPicture() {
        assertEquals("b", Playback.avatarOf(v(from = YtChannelRef("id", "C"), avatar = "b")))
        assertNull(Playback.avatarOf(v()))
    }

    @Test fun lineLeavesOutTheRepeatedName() {
        assertEquals("pred 2 hodinami", lineAbout("Televízia ta3\npred 2 hodinami", " televízia TA3 "))
        assertEquals("Iný kanál  pred 2 hodinami", lineAbout("Iný kanál\npred 2 hodinami", "Televízia ta3"))
        assertNull(lineAbout("Televízia ta3", "Televízia ta3"))
        assertNull(lineAbout(null, "x"))
    }
}
