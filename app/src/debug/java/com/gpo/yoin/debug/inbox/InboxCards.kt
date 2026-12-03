@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.debug.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInAccountChoice
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.continueon.continueOnCardScheme
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.home.rememberActivityCardColors
import com.gpo.yoin.ui.openin.OpenInCardBody
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens

// ── Magic links and the share sheet: "Add to Inbox" on the Open in Yoin card ─────────────────────────────

/**
 * The card's second action: Inbox's mark (a clock — "later" — until yoin-symbols has an in-tray) on the
 * card's lifted tone, beside "Open in Yoin". Tapping it swaps the card for [InboxAddedCard].
 */
@Composable
internal fun InboxCardAction(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = Modifier.size(40.dp).handPointer(),
    ) {
        Icon(YoinSymbols.WatchLater, contentDescription = stringResource(R.string.inbox_card_add), modifier = Modifier.size(20.dp))
    }
}

/** What the card turns into once added: kept, where, how full, and an Undo. Same surface, same place. */
@Composable
internal fun InboxAddedCard(title: String, artist: String, count: Int, cap: Int?, modifier: Modifier = Modifier) {
    val page = MaterialTheme.colorScheme
    val scheme = remember(page) { continueOnCardScheme(page) }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(
            modifier = modifier,
            shape = YoinShapeTokens.ExtraLarge,
            color = scheme.surface,
            contentColor = scheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).background(scheme.primary, YoinShapeTokens.Full), contentAlignment = Alignment.Center) {
                    Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.inbox_card_added), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$title · $artist",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cap != null) {
                    Text(
                        stringResource(R.string.inbox_counter, count, cap),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                TextButton(onClick = {}) {
                    Text(stringResource(R.string.inbox_card_undo), color = scheme.primary)
                }
            }
        }
    }
}

private fun prompt(target: OpenInTarget, metadata: MusicLinkMetadata?, fromShare: Boolean, service: YoinMusicLinkService) = OpenInPrompt(
    serial = 1,
    link = YoinMusicLink(service, YoinMusicLinkKind.Track, "0VjIjW4GlUZAMYd2vXMi3b", storefront = null, url = "https://example.invalid/t"),
    target = target,
    metadata = metadata,
    accounts = listOf(
        OpenInAccountChoice("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isCurrent = target.profileId == "sp", directOpen = true),
        OpenInAccountChoice("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isCurrent = target.profileId == "nav", directOpen = false),
    ),
    fromShare = fromShare,
)

/** The four looks side by side: a clipboard hit, a clipboard link found elsewhere, a share, and after the tap. */
@Composable
internal fun InboxLinkCardsBoard(coverUrl: String?, modifier: Modifier = Modifier) {
    val meta = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective", artworkUrl = coverUrl)
    val other = MusicLinkMetadata(YoinMusicLinkKind.Track, "晴天", "周杰伦")
    ExpressivePageBackground(modifier = modifier) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val card = Modifier.widthIn(max = 420.dp).fillMaxWidth()
            BoardLabel(stringResource(R.string.inbox_board_clipboard_hit))
            OpenInCardBody(
                prompt = prompt(OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY), meta, false, YoinMusicLinkService.Spotify),
                currentProvider = MediaId.PROVIDER_SPOTIFY,
                menuOpen = false, onMenuOpenChange = {}, onAccept = {}, onAcceptProfile = {}, onDismiss = {},
                modifier = card,
                secondaryAction = { InboxCardAction {} },
            )
            BoardLabel(stringResource(R.string.inbox_board_clipboard_found))
            OpenInCardBody(
                prompt = prompt(OpenInTarget.Found("sp", "Spotify", MediaId.PROVIDER_SPOTIFY), other, false, YoinMusicLinkService.QQMusic),
                currentProvider = MediaId.PROVIDER_SPOTIFY,
                menuOpen = false, onMenuOpenChange = {}, onAccept = {}, onAcceptProfile = {}, onDismiss = {},
                modifier = card,
                secondaryAction = { InboxCardAction {} },
            )
            BoardLabel(stringResource(R.string.inbox_board_share))
            OpenInCardBody(
                prompt = prompt(OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY), meta, true, YoinMusicLinkService.Spotify),
                currentProvider = MediaId.PROVIDER_SPOTIFY,
                menuOpen = false, onMenuOpenChange = {}, onAccept = {}, onAcceptProfile = {}, onDismiss = {},
                modifier = card,
                secondaryAction = { InboxCardAction {} },
            )
            BoardLabel(stringResource(R.string.inbox_board_added))
            InboxAddedCard("Ajala", "Ezra Collective", count = 8, cap = InboxRollingCap, modifier = card)
        }
    }
}

@Composable
private fun BoardLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = 12.dp, start = 8.dp),
    )
}

// ── Echoes: "N years ago today you found this" ───────────────────────────────────────────────────────────

/**
 * A mock of the day an Inbox entry comes back in Home's 回响 / Echoes: the section's title and date, then a
 * big card in the Echoes card's dress (the cover-washed container, the cover standing on its shape, the
 * eyebrow, the title, the byline), the found-it line where a note's words would go, and a footer saying how
 * it was found with Play in the cover's own tone.
 */
@Composable
internal fun InboxEchoesMock(coverUrl: String?, years: Int, modifier: Modifier = Modifier) {
    ExpressivePageBackground(modifier = modifier) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)) {
                Text(stringResource(R.string.inbox_echo_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.inbox_echo_date),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            val colors = rememberActivityCardColors(coverUrl, extractBackdropColors = true)
            val interaction = remember { MutableInteractionSource() }
            Surface(
                shape = YoinContainerShapes.Card,
                color = colors.container,
                contentColor = colors.content,
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().elasticPress(interaction),
            ) {
                Column(Modifier.noRippleClickable(interaction) {}.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(104.dp)) {
                            WidgetBackdropArtwork(
                                model = coverUrl,
                                kind = WidgetShapeKind.Song,
                                contentDescription = "Ajala",
                                extractBackdropColors = true,
                                interactionSource = interaction,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.inbox_echo_eyebrow, years),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = colors.ink,
                            )
                            Text(
                                "Ajala",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Text(
                                "Ezra Collective · Where I'm Meant to Be",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.contentMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.inbox_echo_line), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(YoinSymbols.Waves, contentDescription = null, tint = colors.contentMuted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.inbox_echo_footer, 2024),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.contentMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        EchoPlayPill(colors.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun EchoPlayPill(tone: Color) {
    val ink = if (tone.luminance() > 0.45f) Color.Black.copy(alpha = 0.86f) else Color.White
    Surface(shape = YoinShapeTokens.Full, color = tone, contentColor = ink) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(start = 14.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.inbox_echo_play),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}
