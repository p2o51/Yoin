package com.gpo.yoin.ui.memories

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.warmAlbumCover
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import kotlinx.coroutines.launch

/**
 * [open] for a Memories stamp's album, starting the album's tap-time prefetch first (ui/detail/DetailPrefetch.kt).
 * Remembered per [open] — a lambda the compiler already memoizes on what it captures — so the deck keeps getting
 * the same callback instance across recompositions and can still skip them.
 *
 * The page's cover and colours are warmed at the tap too ([warmAlbumCover]): another account's album can only be
 * read once the switch lands, and the page opens the moment it is.
 */
@Composable
internal fun rememberMemoryAlbumOpen(
    repository: YoinRepository,
    accountSwitcher: AccountSwitcherViewModel,
    switchGate: MemorySwitchGate,
    open: (MemoryEntry) -> Unit,
): (MemoryEntry) -> Unit {
    val context = LocalContext.current.applicationContext
    val isDark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    return remember(repository, accountSwitcher, switchGate, context, isDark, scope, open) {
        { memory ->
            scope.launch { warmAlbumCover(context, memory.paletteCoverUrl ?: memory.coverArtUrl, isDark) }
            val go = {
                repository.prefetchAlbumDetail("${memory.entityProvider}:${memory.entityId}")
                open(memory)
            }
            // Another account's memory: its album is that account's, so switch there first (the deck keeps
            // the card in view across the switch) and open the album once the account is in use. The first
            // time, the one-off notice asks before switching. A card not yet restamped after a switch
            // (MemoriesViewModel) may still name the account now in use: nothing to switch.
            val owner = memory.otherProfile
            if (owner == null || owner.id == repository.currentProfileId()) {
                go()
            } else {
                switchGate.request(owner, memory.title, opensAlbum = true) {
                    accountSwitcher.switchTo(owner.id, onLanded = go)
                }
            }
        }
    }
}
