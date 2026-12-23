package com.gpo.yoin.ui.memories.ledger

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.memory.mediaId
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.ui.detail.AlbumDetailActivity
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.warmAlbumCover
import com.gpo.yoin.ui.home.AccountSwitcherViewModel
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.memories.MemorySwitchNotice
import com.gpo.yoin.ui.memories.decks.MemoryDecksScreen
import com.gpo.yoin.ui.memories.rememberMemorySwitchGate
import com.gpo.yoin.ui.navigation.keyboard.PlaybackKeysActivity
import kotlinx.coroutines.launch

/**
 * All Memories (owner 2026-11-08; month decks since YOI-96, 2026-12), opened from Home's Memories grid.
 *
 * Back surface: full-screen destination without shared chrome → native cross-Activity predictive back
 * (Pattern A). The top-bar arrow just finishes; with a deck open, back folds it first (the page's own handler).
 */
class MemoryLedgerActivity : PlaybackKeysActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        val container = (application as YoinApplication).container
        setContent {
            YoinActivityRoot {
                val viewModel: MemoryLedgerViewModel =
                    viewModel(factory = MemoryLedgerViewModel.Factory(container, cards = true))
                val state by viewModel.state.collectAsState()
                // Another account's album switches there first; the first time, the one-off notice asks
                // (the same notice and flag as the Memories deck and Home's other-accounts shelf).
                val switchGate = rememberMemorySwitchGate()
                val accountSwitcher: AccountSwitcherViewModel =
                    viewModel(factory = AccountSwitcherViewModel.Factory(container))
                val isDark = isSystemInDarkTheme()
                val scope = rememberCoroutineScope()
                MemoryDecksScreen(
                    state = state,
                    onBack = { finish() },
                    onOpenCard = { card ->
                        val album = card.album
                        // The page's cover and colours are read while the switch runs; its data once it lands.
                        scope.launch { warmAlbumCover(applicationContext, state?.coverUrls?.get(album.key), isDark) }
                        val open = {
                            container.repository.prefetchAlbumDetail(album.mediaId.toString())
                            startActivity(AlbumDetailActivity.intent(this, album.mediaId.toString()))
                        }
                        val owner = state?.profile(album.profileId)
                        if (owner == null || owner.id == state?.activeProfileId) {
                            open()
                        } else {
                            switchGate.request(
                                owner = MemoryOtherProfile(owner.id, owner.name, owner.shape, owner.kind),
                                subject = album.name,
                                opensAlbum = true,
                            ) {
                                accountSwitcher.switchTo(owner.id, onLanded = open)
                            }
                        }
                    },
                    focusKey = intent.getStringExtra(EXTRA_FOCUS),
                    modifier = Modifier.fillMaxSize(),
                )
                MemorySwitchNotice(switchGate)
            }
        }
    }

    companion object {
        /**
         * [focus]: a card's key ([com.gpo.yoin.ui.memories.decks.MemoryCard.key], an album's ledger key for an album
         * memory) to open the page on; see [com.gpo.yoin.ui.memories.decks.OpenFocusedDeckExpanded].
         */
        fun intent(context: Context, focus: String? = null): Intent =
            Intent(context, MemoryLedgerActivity::class.java).apply { focus?.let { putExtra(EXTRA_FOCUS, it) } }

        private const val EXTRA_FOCUS = "focus"
    }
}
