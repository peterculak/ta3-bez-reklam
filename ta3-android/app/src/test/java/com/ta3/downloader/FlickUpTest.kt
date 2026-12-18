package com.ta3.downloader

import com.ta3.downloader.ui.flicksAway
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickUpTest {
    private val height = 300f
    private val flick = 900f

    @Test fun fastFlickGoesEvenAfterAShortDistance() = assertTrue(flicksAway(40f, 2000f, height, flick))
    @Test fun slowLongDragPastAThirdGoes() = assertTrue(flicksAway(101f, 50f, height, flick))
    @Test fun slowShortDragSpringsBack() = assertFalse(flicksAway(60f, 200f, height, flick))
    @Test fun exactlyAThirdSpringsBack() = assertFalse(flicksAway(100f, 0f, height, flick))
    @Test fun downwardFlickNeverGoes() = assertFalse(flicksAway(0f, -2000f, height, flick))
    @Test fun flickBackDownAfterGoingUpStaysIfSlow() = assertFalse(flicksAway(80f, -1500f, height, flick))
}
