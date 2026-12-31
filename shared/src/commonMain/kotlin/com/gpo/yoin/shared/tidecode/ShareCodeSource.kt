package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.share.ShareSong

/** Where a share card's code comes from. */
interface ShareCodeSource {
    /** [song]'s code when no look-up is needed. */
    fun known(song: ShareSong): Long?

    /** [song]'s code, looked up at most once; null for none. */
    suspend fun codeFor(song: ShareSong): Long?
}
