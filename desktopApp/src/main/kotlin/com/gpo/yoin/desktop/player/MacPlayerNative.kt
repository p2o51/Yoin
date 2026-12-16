package com.gpo.yoin.desktop.player

/** The two native engines in libYoinMacPlayer; [id] matches the Swift side. */
enum class MacEngine(val id: Int) {
    MUSIC_KIT(0),
    AV(1),
    ;

    companion object {
        fun of(id: Int): MacEngine? = entries.firstOrNull { it.id == id }
    }
}

enum class RemoteCommand { PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS, SEEK }

/** What the Swift player reports. Indexes are within the queue last given to that engine. */
sealed interface MacPlayerEvent {
    data class State(
        val engine: MacEngine,
        val generation: Long,
        val playing: Boolean,
        val index: Int,
        val positionMs: Long,
        val durationMs: Long?,
        val itemId: String,
    ) : MacPlayerEvent

    /** The engine played past the last item of its queue. */
    data class Ended(val engine: MacEngine, val generation: Long) : MacPlayerEvent

    data class Error(val engine: MacEngine, val generation: Long, val index: Int, val message: String) : MacPlayerEvent {
        /** The network failed (offline, connection lost, timed out, host unreachable), not the song itself. */
        val network: Boolean get() = message.startsWith(NETWORK_PREFIX)

        /** The Apple Music account's content restrictions (explicit content blocked) held the song back. */
        val restricted: Boolean get() = message.startsWith(RESTRICTED_PREFIX)

        /**
         * MusicKit dropped the request for a newer one ("Queue was interrupted by another queue": next / previous
         * clicked fast), not the song itself: the user's latest request wins, nothing is skipped.
         */
        val superseded: Boolean get() = message.startsWith(SUPERSEDED_PREFIX)

        /** The Apple Music storefront ("jp") whose catalog doesn't have the song (Apple answered 404), else null. */
        val unavailableIn: String? get() = unavailableIn(message)
    }

    /**
     * The engine could not make a queue edit and dropped the items after the current one instead (MusicKit
     * refused the change): it now ends after the current item, and the JVM goes on from its own queue then.
     */
    data class Cut(val engine: MacEngine, val generation: Long) : MacPlayerEvent

    /** Repeat one: the current item started over by itself, without a reload or a gap (a new play of the song). */
    data class Looped(val engine: MacEngine, val generation: Long) : MacPlayerEvent

    /** Media keys, headphones, Control Center. */
    data class Remote(val command: RemoteCommand, val positionMs: Long) : MacPlayerEvent

    companion object {
        /** How the Swift side starts an error's message when the network failed (AVEngine `classify`). */
        const val NETWORK_PREFIX = "network: "

        /** How it starts when the account's content restrictions held the song back (Swift `restrictedPrefix`). */
        const val RESTRICTED_PREFIX = "restricted: "

        /**
         * How it starts when MusicKit dropped the request because another queue request replaced it
         * (MPMusicPlayerControllerErrorDomain 2; Swift `supersededPrefix`).
         */
        const val SUPERSEDED_PREFIX = "superseded: "

        /** `unavailable(jp): …`: the song isn't in that storefront's catalog (Swift `unavailableMessage`). */
        private val UNAVAILABLE = Regex("""^unavailable\(([^)]*)\): """)

        fun unavailableIn(message: String): String? = UNAVAILABLE.find(message)?.groupValues?.get(1)

        /** Parses the Swift side's (kind, tab-separated payload); null for anything malformed. */
        fun parse(kind: Int, payload: String?): MacPlayerEvent? = runCatching {
            val f = payload.orEmpty().split('\t')
            when (kind) {
                1 -> State(
                    engine = MacEngine.of(f[0].toInt())!!,
                    generation = f[1].toLong(),
                    playing = f[2] == "1",
                    index = f[3].toInt(),
                    positionMs = f[4].toLong(),
                    durationMs = f[5].toLong().takeIf { it > 0 },
                    itemId = f.getOrElse(6) { "" },
                )
                2 -> Ended(MacEngine.of(f[0].toInt())!!, f[1].toLong())
                3 -> Error(MacEngine.of(f[0].toInt())!!, f[1].toLong(), f[2].toInt(), f.drop(3).joinToString(" "))
                4 -> Remote(RemoteCommand.valueOf(f[0].uppercase()), f.getOrNull(1)?.toLongOrNull() ?: 0)
                5 -> Cut(MacEngine.of(f[0].toInt())!!, f[1].toLong())
                6 -> Looped(MacEngine.of(f[0].toInt())!!, f[1].toLong())
                else -> null
            }
        }.getOrNull()
    }
}

data class NowPlayingInfo(
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val durationMs: Long?,
    val positionMs: Long,
    val playing: Boolean,
)

/**
 * The native player as [MacDesktopPlayer] sees it: [JnaMacPlayerNative] in the app, a fake in tests.
 * Every call returns at once; results arrive through the listener (on any thread).
 */
interface MacPlayerNative {
    fun setListener(listener: ((MacPlayerEvent) -> Unit)?)

    /** [items]: Apple Music song ids (MUSIC_KIT) or URLs (AV). [generation] comes back on every event about this queue. */
    fun setQueue(engine: MacEngine, generation: Long, items: List<String>, start: Int, positionMs: Long, autoplay: Boolean)
    fun play(engine: MacEngine)
    fun pause(engine: MacEngine)
    fun stop(engine: MacEngine)
    fun skipTo(engine: MacEngine, index: Int)
    fun seek(engine: MacEngine, positionMs: Long)
    fun setVolume(engine: MacEngine, volume: Float)
    /** Drops the items after the current one, so the engine sends `ended` when this track ends (a play-mode change). */
    fun endAfterCurrent(engine: MacEngine)

    // Queue edits on the loaded queue; indexes are the engine's (as in its events), always after its current item.

    /** Inserts [items] (ids / URLs, as in [setQueue]) so the first one is at [index]. */
    fun insert(engine: MacEngine, index: Int, items: List<String>)

    /** Removes [count] items from [index]. */
    fun remove(engine: MacEngine, index: Int, count: Int)

    /** Moves item [from] so it ends at [to]. */
    fun move(engine: MacEngine, from: Int, to: Int)

    /**
     * Replaces every item from [index] on with [items] in one step (a play-mode change: the upcoming songs in the new
     * order). AVQueuePlayer keeps the items already enqueued while they match, so an unchanged next song keeps what it
     * preloaded and the hand-over stays gapless; MusicKit swaps its entries after the current one (sending
     * [MacPlayerEvent.Cut] if it refuses). The current item is never touched.
     */
    fun replaceAfter(engine: MacEngine, index: Int, items: List<String>)

    /**
     * Repeat one on or off for the loaded queue, mid-song: the engine plays the current item again by itself at its end
     * (AVQueuePlayer: the song enqueued again after itself; MusicKit: its own repeat mode) and sends
     * [MacPlayerEvent.Looped], so the loop has no gap. A new queue ([setQueue]) starts with it off.
     */
    fun setRepeatOne(engine: MacEngine, on: Boolean)

    /**
     * Volume leveling: the AV engine's gains, song id (Subsonic) → the linear volume its item plays at (≤ 1), replacing
     * what was set; songs not listed play as they are. The items already enqueued (the one playing too) follow at once.
     */
    fun setGains(gains: Map<String, Float>) {}

    fun setNowPlaying(info: NowPlayingInfo)
    fun updateNowPlaying(positionMs: Long, durationMs: Long?, playing: Boolean)
    fun clearNowPlaying()
    fun setRemoteCommandsEnabled(enabled: Boolean)
}
