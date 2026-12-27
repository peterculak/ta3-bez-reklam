package com.ta3.downloader

import com.ta3.downloader.ui.HomeItem
import com.ta3.downloader.ui.mixed
import org.junit.Assert.assertEquals
import org.junit.Test

/** YouTube's home feed among the newest of the channels. */
class HomeMixTest {
    private fun ep(id: String) = Episode(title = id, date = "2026-12-20", url = "https://x/$id", showName = "a")
    private fun video(id: String, vararg shorts: String) = FoundVideo(ep(id), channel = "c", shorts = shorts.map { FoundVideo(ep(it), channel = "c", short = true) })
    private fun List<HomeItem>.names() = map { when (it) { is HomeItem.Newest -> it.episode.title; is HomeItem.Tip -> "(${it.video.episode.title})"; is HomeItem.Shorts -> it.shorts.joinToString("+", "[", "]") { s -> s.episode.title } } }
    private val newest = (1..5).map { ep("n$it") }
    private val feed = listOf(video("t1", "s1", "s2"), video("t2"), video("t3"), video("t4"))

    @Test fun oneAfterEveryTwoAndTheRestAtTheEnd() =
        assertEquals(listOf("n1", "n2", "(t1)", "[s1+s2]", "n3", "n4", "(t2)", "n5", "(t3)", "(t4)"), mixed(newest, feed, tips = true, shorts = true).names())

    @Test fun eachCanBeOff() {
        assertEquals(newest.map { it.title }, mixed(newest, feed, tips = false, shorts = false).names())
        assertEquals(listOf("n1", "n2", "n3", "[s1+s2]", "n4", "n5"), mixed(newest, feed, tips = false, shorts = true).names())
        assertEquals(listOf("n1", "n2", "(t1)", "n3", "n4", "(t2)", "n5", "(t3)", "(t4)"), mixed(newest, feed, tips = true, shorts = false).names())
    }

    @Test fun aVideoThatIsThereAlreadyIsNoTip() =
        assertEquals(listOf("n1", "n2", "(t2)"), mixed(newest.take(2), listOf(video("n1"), video("t2")), tips = true, shorts = true).names())

    @Test fun theNextPageChangesNothingBeforeIt() {
        val long = (1..40).map { ep("n$it") }
        val one = mixed(long, feed, tips = true, shorts = true).names(); val two = mixed(long, feed + video("t5", "s3") + video("t6"), tips = true, shorts = true).names()
        assertEquals(one.take(one.indexOf("(t4)")), two.take(two.indexOf("(t4)")))
        assertEquals(two.size, two.toSet().size)
    }
}
