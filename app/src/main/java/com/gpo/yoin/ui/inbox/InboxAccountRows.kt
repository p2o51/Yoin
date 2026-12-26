@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.pressSqueeze
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.AccountAvatar
import com.gpo.yoin.ui.settings.monogramOf
import com.gpo.yoin.ui.settings.profileCardsFlow
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The accounts' emblems, as Settings and the account switcher draw them ([profileCardsFlow]). */
internal fun inboxAccountFaces(container: AppContainer): Flow<Map<String, InboxAccountFace>> = profileCardsFlow(container).map { cards ->
    cards.associate { card ->
        val service = container.appContext.getString(card.provider.serviceIdentity.nameRes)
        card.id to InboxAccountFace(card.avatarShape, monogramOf(card.title, service), card.photoUrl)
    }
}

/** An account as its own shape, as at the Library's corner: nothing names it beside it but TalkBack. */
@Composable
internal fun InboxAccountEmblem(provider: String, face: InboxAccountFace, ground: Color, modifier: Modifier = Modifier, size: Dp = 44.dp) =
    AccountAvatar(
        monogram = face.monogram,
        shapeIndex = face.shape,
        identity = ProviderKind.fromKeyOrSubsonic(provider).serviceIdentity,
        ringColor = ground,
        photoUrl = face.photoUrl,
        size = size,
        modifier = modifier,
    )

/**
 * What one account has of an entry: the account's emblem, the song as that account names it, its artist and album,
 * and the way into that library. A tap plays it there, a long press ([onMenu]) opens the song's menu. Written on
 * [ground] in [ink]; the emblem stands in a column [emblemColumn] wide, so the names line up with what is above.
 */
@Composable
internal fun InboxAccountRow(
    account: InboxAccountUi,
    kind: InboxKind,
    artist: String,
    ink: Color,
    ground: Color,
    onAdd: () -> Unit,
    onResearch: () -> Unit,
    onPlay: () -> Unit,
    onMenu: (() -> Unit)?,
    modifier: Modifier = Modifier,
    emblemColumn: Dp = 72.dp,
) {
    val haptics = rememberYoinHaptics()
    val state = account.state
    val found = state as? InboxAccountState.Found
    val press = remember { MutableInteractionSource() }
    val there by animateFloatAsState(if (found != null) 1f else 0.4f, YoinMotion.effectsSpring(), label = "inboxAccountThere")
    val menuLabel = stringResource(R.string.inbox_song_menu)
    val playLabel = stringResource(R.string.inbox_original_play_on, account.name)
    val againLabel = stringResource(R.string.inbox_match_again)
    // The emblem says whose it is to the eye; to TalkBack its name does, before the song's.
    val spoken = listOfNotNull(
        account.name,
        when (state) {
            is InboxAccountState.Found -> state.title
            InboxAccountState.NotFound -> stringResource(R.string.inbox_match_none)
            InboxAccountState.Searching -> stringResource(R.string.inbox_match_searching)
        },
        found?.let { foundLine(it, kind, artist) }?.takeIf(String::isNotEmpty),
        stringResource(R.string.inbox_match_in_library).takeIf { found?.inLibrary == true },
    ).joinToString(", ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .pressSqueeze(press)
            .then(
                when (state) {
                    is InboxAccountState.Found -> Modifier.handPointer().combinedClickable(
                        interactionSource = press,
                        indication = null,
                        onClickLabel = playLabel,
                        onLongClickLabel = menuLabel.takeIf { onMenu != null },
                        onLongClick = onMenu,
                    ) {
                        haptics.performConfirm()
                        onPlay()
                    }
                    InboxAccountState.NotFound -> Modifier.noRippleClickable(press, onClickLabel = againLabel) {
                        haptics.performTick()
                        onResearch()
                    }
                    InboxAccountState.Searching -> Modifier
                },
            )
            .semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Box(Modifier.width(emblemColumn), contentAlignment = Alignment.Center) {
            InboxAccountEmblem(account.provider, account.face, ground, Modifier.graphicsLayer { alpha = there })
        }
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            contentKey = { it::class },
            label = "inboxAccountLine",
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 8.dp),
        ) { shown ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = when (shown) {
                        is InboxAccountState.Found -> shown.title
                        InboxAccountState.NotFound -> stringResource(R.string.inbox_match_none)
                        InboxAccountState.Searching -> stringResource(R.string.inbox_match_searching)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (shown is InboxAccountState.Found) ink else lerp(ink, ground, 0.3f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val line = (shown as? InboxAccountState.Found)?.let { foundLine(it, kind, artist) }.orEmpty()
                if (line.isNotEmpty()) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = lerp(ink, ground, 0.2f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            when {
                found?.inLibrary == true -> Icon(
                    YoinSymbols.LibraryAdded,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(24.dp),
                )
                found != null -> InboxRoundKey(YoinSymbols.LibraryAdd, stringResource(R.string.inbox_add_to_library), ink, ground, onClick = onAdd)
                state == InboxAccountState.Searching -> YoinLoadingIndicator(size = 24.dp)
                else -> Icon(YoinSymbols.Refresh, contentDescription = null, tint = lerp(ink, ground, 0.3f), modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** A round key on a card in the card's own two colours, as its keys below are. */
@Composable
internal fun InboxRoundKey(
    icon: ImageVector,
    label: String,
    ink: Color,
    ground: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .pressSqueeze(press)
            .noRippleClickable(press, enabled = enabled) {
                haptics.performClick()
                onClick()
            }
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .padding(2.dp)
            .clip(CircleShape)
            .background(lerp(ground, ink, 0.16f)),
    ) { Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp)) }
}

/** The line under what an account found: artist and album of a song; artist, year and length of an album. */
@Composable
private fun foundLine(found: InboxAccountState.Found, kind: InboxKind, artist: String): String {
    val count = found.trackCount?.let { pluralStringResource(R.plurals.inbox_match_tracks, it, it) }
    // A song's detail is its album, anything else's the artist's name as this account has it.
    val parts = if (kind == InboxKind.Song) listOf(artist, found.detail) else listOf(found.detail ?: artist, found.year?.toString(), count)
    return parts.filterNotNull().filter(String::isNotBlank).joinToString(" · ")
}
