package com.ta3.downloader

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The subscribe bell, wherever it sits (a show's page, the player): what a show name ([Episode.showName], the name
 * every queued item carries into the player) says about subscribing, and the one way to subscribe or unsubscribe.
 * The player has no viewmodel, so it goes through here; the viewmodel watches [changes] and keeps its own copies
 * (the Nastavenia switches, the show lists, the page bells) true with it.
 */
object Subscriptions {

    /** A show the bell can be put on: its channel, the show as the channel knows it, and the name it subscribes under. */
    class Subscribable internal constructor(
        val channel: ShowChannel,
        /** The show; a TA3 archive show keeps its slug as its name until it has a title from the archive. */
        val show: Show,
        /** An STVR legacy pick is subscribed under its old name (its switch, its folder) — see [StvrChannel.legacyFor]. */
        internal val legacy: Show?
    ) {
        /** The name the subscription lives under. */
        val name: String get() = legacy?.name ?: show.name
    }

    private val changed = MutableStateFlow(0L)

    /** Bumped after every change made here; the viewmodel keeps its state true on it. */
    val changes: StateFlow<Long> = changed

    /**
     * What subscribing to the show the episode name [showName] carries would mean, or null when there is no bell for
     * it: TA3's and STVR's archive shows and legacy picks, and the Markíza channels' shows; nothing for .týždeň,
     * YouTube or Prehraj.to. JOJ's shows go by their titles, JOJ24's by their names among the YouTube channels. A TA3 show only when its title is known (subscribed, or seen in the archive).
     */
    fun of(showName: String): Subscribable? {
        if (showName.isBlank()) return null
        val channel = channelOf(showName) ?: listOf(JojChannel, Joj24Channel).find { it.show(showName) != null } ?: return null
        val show = channel.show(showName) ?: return null
        return when (channel) {
            is MarkizaChannel, is StvrChannel -> Subscribable(channel, show, (channel as? StvrChannel)?.legacyFor(show.displayName))
            Ta3Channel, JojChannel, Joj24Channel -> Subscribable(channel, show, null)
            else -> null
        }
    }

    /** Whether [sub] is subscribed to (its new episodes download by themselves). */
    fun isSubscribed(context: android.content.Context, sub: Subscribable): Boolean =
        if (sub.legacy != null) AppSettings(context).isShowEnabled(sub.name)
        else when (sub.channel) {
            is MarkizaChannel -> MarkizaShows.isSubscribed(sub.show.name)
            is StvrChannel -> StvrShows.isSubscribed(sub.show.name)
            Ta3Channel -> Ta3Shows.isSubscribed(sub.show.name)
            JojChannel -> JojShows.isSubscribed(sub.show.name)
            Joj24Channel -> AppSettings(context).isShowEnabled(sub.name)
            else -> false
        }

    /**
     * Subscribes to (or unsubscribes from) [sub]: its new episodes then download (or stop downloading) by themselves.
     * Downloads already made stay put. The same the viewmodel's own toggles do, minus their state updates — those
     * follow here through [changes].
     */
    fun set(context: android.content.Context, sub: Subscribable, on: Boolean) {
        val settings = AppSettings(context)
        if (sub.legacy != null) {
            settings.setShowEnabled(sub.name, on)
        } else {
            when (sub.channel) {
                is MarkizaChannel -> MarkizaShows.setSubscribed(sub.show, on)
                is StvrChannel -> StvrShows.setSubscribed(sub.show, on)
                Ta3Channel -> Ta3Shows.setSubscribed(sub.show, on)
                JojChannel -> JojShows.setSubscribed(sub.show, on)
                Joj24Channel -> Unit   // its switch is all there is
                else -> return
            }
            settings.setShowEnabled(sub.name, on)
        }
        if (!on) TvSubscriptions.unfollowed(sub.name)
        changed.value = changed.value + 1
    }
}
