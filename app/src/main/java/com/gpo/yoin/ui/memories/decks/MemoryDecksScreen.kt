package com.gpo.yoin.ui.memories.decks

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.detail.DetailBackButton
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerState
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import com.gpo.yoin.ui.memories.showcase.rememberMemoryCoverColors
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinSerifTitle

/**
 * All Memories (YOI-96): the ledger's cards as month decks. [state] null is still loading (the page's own
 * colour, nothing else, so the decks don't pop in over a placeholder), and what comes then fades in, once; no
 * memories yet says so.
 */
@Composable
internal fun MemoryDecksScreen(
    state: MemoryLedgerState?,
    onBack: () -> Unit,
    onOpenCard: (MemoryCard) -> Unit,
    modifier: Modifier = Modifier,
    focusKey: String? = null,
    hands: MemoryDecksHands? = null,
) {
    // Loaded before the page was first drawn: nothing to fade.
    val shown = remember { Animatable(if (state == null) 0f else 1f) }
    val fade = YoinMotion.defaultEffectsSpec<Float>()
    LaunchedEffect(state != null) { if (state != null) shown.animateTo(1f, fade) }
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .graphicsLayer { alpha = shown.value },
    ) {
        when {
            state == null -> Unit
            state.isEmpty -> EmptyDecks(onBack)
            else -> {
                val cards = rememberMemoryCardSet(state)
                if (cards.memories.isEmpty()) {
                    EmptyDecks(onBack)
                } else {
                    MemoryDecksPage(
                        cards,
                        onBack = onBack,
                        onOpenCard = onOpenCard,
                        focusKey = focusKey,
                        topInset = WindowInsets.topBars.asPaddingValues().calculateTopPadding(),
                        hands = hands,
                    )
                }
            }
        }
    }
}

/** The ledger as cards, each album's palette read off its cover (a cover not read yet wears the theme's). */
@Composable
private fun rememberMemoryCardSet(state: MemoryLedgerState): MemoryCardSet {
    val memories = remember(state.entries, state.albumTracks, state.yoinTitles) {
        buildMemoryCards(
            entries = state.entries,
            tracksOf = { state.albumTracks[it.key] },
            yoinTitleOf = { state.yoinTitles[it.key] },
        )
    }
    val albums = remember(memories) { memories.map { it.album }.distinctBy { it.key } }
    val art = HashMap<String, CardArt>(albums.size)
    albums.forEach { album ->
        key(album.key) {
            val url = state.coverUrls[album.key]
            val colors = rememberMemoryCoverColors(url)
            val palette = remember(colors) { MemoryPalette.fromBackdrop(colors.seed, colors.accent) }
            art[album.key] = CardArt(cover = null, url = url, palette = palette)
        }
    }
    return MemoryCardSet(memories, art, state.today, state.zone, YoinSerifTitle)
}

@Composable
private fun EmptyDecks(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        DetailBackButton(onClick = onBack, modifier = Modifier.topBarsPadding().padding(12.dp))
        Text(
            text = stringResource(R.string.memory_ledger_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}
