@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.inbox.share

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.inbox.shapeKind
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget

/**
 * The share sheet's content (YOI-46): what was kept — its cover, title, artist and kind once read, a loading
 * cover and "Reading the link…" until then — and the receipt tile: 已存入收件箱 / Saved to Inbox (or 已在收件箱
 * / Already in your Inbox), with 稍后匹配 / Will match later when the link couldn't be read. Then 在 Yoin 中打开 /
 * Open in Yoin and 完成 / Done. Text with no music link says so and offers Search in Yoin instead.
 *
 * The Inbox's own look: the "+" sheet's surface, its tile (secondary container, a cookie-shaped badge) and cover
 * shapes. Motion: the badge's check pops in on the expressive spring when the link is kept; the cover settles
 * (a slight scale-up into place) as it arrives. [reducedMotion]: both only fade.
 *
 * [inInbox]: shown in the Inbox's own "+" sheet (a pasted link, YOI-63), where "Find it in Library › Inbox" goes
 * without saying.
 */
@Composable
internal fun ShareToInboxSheetContent(
    state: ShareToInboxState,
    onOpen: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
    inInbox: Boolean = false,
) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        AnimatedContent(
            targetState = state is ShareToInboxState.NoLink || state is ShareToInboxState.Refused,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                    .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                    .using(
                        SizeTransform(clip = false) { _, _ ->
                            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive, expressiveScheme = MotionScheme.expressive())
                        },
                    )
            },
            label = "shareInboxBody",
        ) { noLink ->
            if (noLink) {
                NoLinkBody(onSearch = onOpen, onDone = onDone, refused = (state as? ShareToInboxState.Refused)?.reason)
            } else {
                KeptBody(state as? ShareToInboxState.Kept, onOpen = onOpen, onDone = onDone, reducedMotion = reducedMotion, inInbox = inInbox)
            }
        }
    }
}

@Composable
private fun KeptBody(kept: ShareToInboxState.Kept?, onOpen: () -> Unit, onDone: () -> Unit, reducedMotion: Boolean, inInbox: Boolean) {
    val service = kept?.serviceLabel ?: kept?.service?.let { stringResource(serviceNameRes(it)) }
    val reading = kept == null || kept.resolving
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettlingCover(kept, reading, reducedMotion)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = when {
                    // Pictures (YOI-97): how many went in; their songs are found afterwards, on the device.
                    kept?.kind == InboxKind.Image -> pluralStringResource(R.plurals.share_inbox_images_kept, kept.count, kept.count)
                    else -> kept?.title ?: service?.let { stringResource(R.string.inbox_source_link, it).trim() }.orEmpty()
                }
                AnimatedContent(
                    targetState = title,
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "shareInboxTitle",
                ) { shown ->
                    Text(
                        text = shown,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val subtitle = when {
                    reading -> stringResource(R.string.share_inbox_reading)
                    kept?.kind == InboxKind.Image -> null
                    else -> kept?.artist
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // The kind (once known) and where the link is from: "Playlist · Spotify".
                val kind = kept?.takeIf { it.title != null || it.link?.kind != YoinMusicLinkKind.ShortLink }?.let { kindWord(it.kind) }
                Text(
                    text = listOfNotNull(kind, service).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        ReceiptTile(kept, reducedMotion, inInbox, Modifier.padding(horizontal = 16.dp).fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Buttons(
            secondary = stringResource(R.string.share_inbox_open),
            secondaryIcon = YoinSymbols.Launch,
            onSecondary = onOpen,
            secondaryEnabled = kept != null,
            onDone = onDone,
        )
    }
}

/** The cover on its kind's shape; a loading indicator over the empty shape while the link is read. */
@Composable
private fun SettlingCover(kept: ShareToInboxState.Kept?, reading: Boolean, reducedMotion: Boolean) {
    val kind = kept?.kind ?: InboxKind.Song
    val settle = remember { Animatable(if (reducedMotion) 1f else SETTLE_FROM) }
    val arrived = kept?.artworkUrl != null || (kept != null && !kept.resolving)
    val spring = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive, expressiveScheme = MotionScheme.expressive())
    LaunchedEffect(arrived, reducedMotion) {
        if (!arrived) return@LaunchedEffect
        if (reducedMotion) settle.snapTo(1f) else settle.animateTo(1f, spring)
    }
    Box(
        Modifier.size(CoverSize).graphicsLayer {
            scaleX = settle.value
            scaleY = settle.value
        },
        contentAlignment = Alignment.Center,
    ) {
        WidgetBackdropArtwork(
            model = kept?.artworkUrl,
            kind = kind.shapeKind(),
            contentDescription = kept?.title.orEmpty(),
            extractBackdropColors = true,
            pressMorph = false,
            requestSizePx = 256,
            modifier = Modifier.fillMaxSize(),
        )
        if (reading) YoinLoadingIndicator(size = 52.dp)
    }
}

/**
 * The receipt: the Inbox tile with its cookie badge. The check pops in once the link is kept; the line says
 * where it went, or that it will be matched later.
 */
@Composable
private fun ReceiptTile(kept: ShareToInboxState.Kept?, reducedMotion: Boolean, inInbox: Boolean, modifier: Modifier = Modifier) {
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = content,
        modifier = modifier.heightIn(min = 80.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondary, MaterialShapes.Cookie4Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = kept != null,
                    transitionSpec = {
                        val enter = if (reducedMotion) {
                            YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                        } else {
                            YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.4f) +
                                YoinMotion.fadeIn(role = YoinMotionRole.Expressive)
                        }
                        enter togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "shareInboxCheck",
                ) { saved ->
                    Icon(
                        imageVector = if (saved) YoinSymbols.Check else YoinSymbols.WatchLater,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                val headline = when {
                    kept == null -> stringResource(R.string.share_inbox_saving)
                    kept.alreadyListed -> stringResource(R.string.share_inbox_already)
                    else -> stringResource(R.string.share_inbox_saved)
                }
                AnimatedContent(
                    targetState = headline,
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "shareInboxHeadline",
                ) { shown ->
                    Text(shown, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                }
                val line = when {
                    kept == null -> null
                    kept.willMatchLater -> stringResource(R.string.share_inbox_match_later)
                    inInbox -> null
                    else -> stringResource(R.string.share_inbox_where)
                }
                if (line != null) {
                    Text(line, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.78f))
                }
            }
        }
    }
}

/**
 * No music link in the text: nothing kept; Search in Yoin takes the text to Library search, as before. A link or a
 * file that isn't kept ([refused], Inbox phase 2) says why, with Done alone.
 */
@Composable
private fun NoLinkBody(onSearch: () -> Unit, onDone: () -> Unit, refused: ShareToInboxState.Refused.Reason? = null) {
    val content = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(56.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialShapes.Cookie4Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(YoinSymbols.Link, contentDescription = null, tint = content, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                val (title, body) = refusedWords(refused)
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = content)
            }
        }
        Spacer(Modifier.height(12.dp))
        Buttons(
            secondary = stringResource(R.string.share_inbox_search),
            secondaryIcon = YoinSymbols.Search,
            onSecondary = onSearch,
            secondaryEnabled = true,
            onDone = onDone,
            // A link or file that wasn't kept: nothing to search for, Done alone.
            showSecondary = refused == null,
        )
    }
}

/** The title and the line under it for text with no link, or for what wasn't kept and why. */
internal fun refusedWords(reason: ShareToInboxState.Refused.Reason?): Pair<Int, Int> = when (reason) {
    null -> R.string.share_inbox_no_link to R.string.share_inbox_no_link_body
    ShareToInboxState.Refused.Reason.OwnServer -> R.string.share_inbox_own_server to R.string.share_inbox_own_server_body
    ShareToInboxState.Refused.Reason.NeedsPublicShare -> R.string.share_inbox_needs_public to R.string.share_inbox_needs_public_body
    ShareToInboxState.Refused.Reason.ShareExpired -> R.string.share_inbox_share_expired to R.string.share_inbox_share_expired_body
    ShareToInboxState.Refused.Reason.NotAudio -> R.string.share_inbox_not_audio to R.string.share_inbox_not_audio_body
    ShareToInboxState.Refused.Reason.NotImage -> R.string.share_inbox_not_image to R.string.share_inbox_not_image_body
    ShareToInboxState.Refused.Reason.FileUnreadable -> R.string.share_inbox_file_failed to R.string.share_inbox_file_failed_body
}

@Composable
private fun Buttons(
    secondary: String,
    secondaryIcon: ImageVector,
    onSecondary: () -> Unit,
    secondaryEnabled: Boolean,
    onDone: () -> Unit,
    showSecondary: Boolean = true,
) {
    val haptics = rememberYoinHaptics()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (showSecondary) OutlinedButton(
            onClick = {
                haptics.performClick()
                onSecondary()
            },
            enabled = secondaryEnabled,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.weight(1f).widthIn(max = 280.dp).heightIn(min = 48.dp).demoTarget("shareInboxOpen").handPointer(),
        ) {
            Icon(secondaryIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        YoinButton(
            onClick = {
                haptics.performConfirm()
                onDone()
            },
            contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
            modifier = Modifier.weight(1f).widthIn(max = 280.dp).heightIn(min = 48.dp).handPointer(),
        ) {
            Text(stringResource(R.string.share_inbox_done), maxLines = 1)
        }
    }
}

@Composable
private fun kindWord(kind: InboxKind): String = stringResource(
    when (kind) {
        InboxKind.Song -> R.string.inbox_kind_song
        InboxKind.Album -> R.string.inbox_kind_album
        InboxKind.Playlist -> R.string.inbox_kind_playlist
        InboxKind.Artist -> R.string.inbox_kind_artist
        InboxKind.Image -> R.string.inbox_kind_image
    },
)

private val CoverSize = 72.dp
private const val SETTLE_FROM = 0.86f

@Preview(showBackground = true)
@Composable
private fun ShareToInboxSheetPreview() {
    YoinTheme {
        ShareToInboxSheetContent(
            state = ShareToInboxState.Kept(
                entryId = "e1",
                link = YoinMusicLink(
                    YoinMusicLinkService.Spotify,
                    YoinMusicLinkKind.Playlist,
                    "37i9dQZF1DXdbXrPNafg9d",
                    null,
                    "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d",
                ),
                kind = InboxKind.Playlist,
                title = "City Pop Essentials",
                artist = "Spotify",
                resolving = false,
            ),
            onOpen = {},
            onDone = {},
        )
    }
}
