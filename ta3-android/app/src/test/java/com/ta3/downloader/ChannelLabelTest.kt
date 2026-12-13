package com.ta3.downloader

import com.ta3.downloader.ui.channelLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelLabelTest {
    @Test fun everyTyzdenShowIsNamedWithItsChannel() {
        TYZDEN_SHOWS.forEach { assertEquals(".týždeň • ${it.displayName}", channelLabel(it.name)) }
    }
}
