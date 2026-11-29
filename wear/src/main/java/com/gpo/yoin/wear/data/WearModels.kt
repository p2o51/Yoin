package com.gpo.yoin.wear.data

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNowPlaying

/** Whether the phone (and Yoin on it) can be reached right now. */
enum class PhoneStatus {
    /** Not known yet (the first look at the nodes is out). */
    CHECKING,

    /** A phone with Yoin is connected: commands go through. */
    CONNECTED,

    /** No phone reachable (Bluetooth / cloud off): the last published copy shows, writes wait. */
    DISCONNECTED,

    /** A phone is connected but doesn't have Yoin (or a Yoin without the watch bridge). */
    NO_PHONE_APP,
}

@Immutable
data class NowPlayingCard(val state: WearNowPlaying, val cover: ImageBitmap?)

@Immutable
data class ContinueCard(val item: WearContinue, val cover: ImageBitmap?)

@Immutable
data class MemoryCard(val memory: WearMemory, val cover: ImageBitmap?)

/** A short message over the screen (a command the phone refused, or couldn't receive). */
enum class WearNotice { PHONE_UNREACHABLE, OPEN_PHONE, NOTHING_PLAYING, NO_ACCOUNT, FAILED }

/** Everything the watch's screens read. */
@Immutable
data class WearUiState(
    val status: PhoneStatus = PhoneStatus.CHECKING,
    /** Null when Yoin on the phone has nothing loaded (then Home is Continue playing). */
    val nowPlaying: NowPlayingCard? = null,
    val continueCard: ContinueCard? = null,
    val memories: List<MemoryCard> = emptyList(),
    /** A start (Continue playing, a memory's Play) is on its way to the phone. */
    val starting: Boolean = false,
    val notice: WearNotice? = null,
) {
    val connected: Boolean get() = status == PhoneStatus.CONNECTED
}
