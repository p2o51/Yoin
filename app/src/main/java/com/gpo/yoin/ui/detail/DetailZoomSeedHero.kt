package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.navigation.zoom.DetailZoomTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.navigation.zoom.DetailZoomSeed
import com.gpo.yoin.ui.navigation.zoom.LocalDetailZoomHero
import com.gpo.yoin.ui.theme.YoinArtworkShapes

/**
 * The seed, held UNDER the page's Loading → Content crossfade: drawn while the page is
 * loading and kept fully opaque after its data arrives until the real hero has been laid
 * out and its fade-in has run ([DetailZoomTokens.SeedHoldMs]), then faded out. The real page
 * always comes up over an opaque stand-in — no frame shows the bare background (device QA
 * 2026-12-05: one blank frame at the hand-over). A page that opens with its data already
 * there never shows it.
 */
@Composable
internal fun DetailZoomSeedUnderlay(
    loading: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val hero = LocalDetailZoomHero.current ?: return
    if (hero.seed == null) return
    var shown by remember { mutableStateOf(loading) }
    val alpha = remember { Animatable(1f) }
    val fade = YoinMotion.defaultEffectsSpec<Float>(role = YoinMotionRole.Standard)
    LaunchedEffect(loading) {
        if (loading) {
            alpha.snapTo(1f)
            shown = true
            return@LaunchedEffect
        }
        if (!shown) return@LaunchedEffect
        // The real hero first (an error page has none: the wait is capped), then its fade-in.
        withTimeoutOrNull(DetailZoomTokens.SeedHeroWaitMs) {
            while (hero.coordinates?.isAttached != true) withFrameNanos { }
        }
        delay(DetailZoomTokens.SeedHoldMs)
        alpha.animateTo(0f, fade)
        shown = false
    }
    if (shown) {
        Box(modifier = modifier.graphicsLayer { this.alpha = alpha.value }) { content() }
    }
}

/** The loading page's stand-in cover (tests). */
internal const val DETAIL_ZOOM_SEED_COVER_TAG = "detailZoomSeedCover"

/** The tapped card's seed while this page loads under a zoom (ui/navigation/zoom); null otherwise. */
@Composable
internal fun detailZoomSeed(): DetailZoomSeed? = LocalDetailZoomHero.current?.seed

/**
 * A page zooming out of its card, still loading: the card's cover (already decoded, so it is
 * there from the first frame) where the page's hero will sit, and — when the page's own header
 * doesn't carry it — the title and subtitle under it. The zoom carries this stand-in; the real
 * page crossfades over it when its data arrives (the zoom holds its anchor, so nothing moves).
 *
 * Placed on each page's breakpoints: a Compact page centres a big cover (the album / playlist
 * hero, the artist portrait), a Medium or wider one starts it on the content column.
 */
@Composable
internal fun DetailZoomSeedHero(
    seed: DetailZoomSeed,
    kind: DetailPageKind,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
) {
    val hero = LocalDetailZoomHero.current
    val windowInfo = LocalYoinWindowInfo.current
    val landscape = windowInfo.isCompactHeight
    val compact = !landscape &&
        (windowInfo.layoutMode == LayoutMode.Compact || windowInfo.layoutMode == LayoutMode.Tabletop)
    val artist = kind == DetailPageKind.Artist
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val side: Dp = when {
            artist -> min(maxWidth * SeedArtistFraction, SeedArtistMax)
            compact -> min(maxWidth * SeedCompactFraction, SeedCompactMax)
            landscape -> min(SeedWideSide, maxHeight - SeedLandscapeRoom)
            else -> SeedWideSide
        }
        val centred = artist || compact
        val columnStart = (maxWidth - min(maxWidth, YoinPageWidths.Feed)) / 2 + SeedColumnInset
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SeedTopGap)
                .padding(start = if (centred) 0.dp else columnStart),
            horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(SeedTextGap),
        ) {
            ExpressiveMediaArtwork(
                model = seed.coverModel,
                // The card's own picture, from memory: no blank cover while the page's request runs.
                placeholderModel = seed.coverModel,
                contentDescription = seed.title,
                modifier = Modifier
                    .size(side)
                    .testTag(DETAIL_ZOOM_SEED_COVER_TAG)
                    .then(hero?.seedAnchor ?: Modifier),
                shape = if (artist) CircleShape else YoinArtworkShapes.Hero,
                fallbackIcon = when (kind) {
                    DetailPageKind.Album -> YoinSymbols.Album
                    DetailPageKind.Artist -> YoinSymbols.Artist
                    DetailPageKind.Playlist -> YoinSymbols.Playlist
                },
                border = null,
                shadowElevation = 0.dp,
                tonalElevation = 3.dp,
            )
            if (showTitle) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = SeedTextInset)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
                    ) {
                        seed.title?.let { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = if (centred) TextAlign.Center else TextAlign.Start,
                            )
                        }
                        seed.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

// The pages' own hero sizes, as their layouts set them (albumHeroCoverSidePx, AlbumMediumHeroCoverSide,
// the artist ring's portrait): the stand-in lands about where the real hero will.
private const val SeedCompactFraction = 0.74f
private val SeedCompactMax = 300.dp
private const val SeedArtistFraction = 0.52f
private val SeedArtistMax = 216.dp
private val SeedWideSide = 240.dp
private val SeedLandscapeRoom = 24.dp
private val SeedColumnInset = 16.dp
private val SeedTopGap = 4.dp
private val SeedTextGap = 16.dp
private val SeedTextInset = 24.dp
