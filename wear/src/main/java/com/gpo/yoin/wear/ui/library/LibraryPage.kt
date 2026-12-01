package com.gpo.yoin.wear.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearAge
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.components.PlaceToggle
import com.gpo.yoin.wear.ui.components.StatusChip
import com.gpo.yoin.wear.ui.components.watchUsable
import com.gpo.yoin.wear.ui.components.serviceMark
import com.gpo.yoin.wear.ui.theme.YoinWearSerif

/**
 * The Library page (bottom of Home), like the library page of Spotify's watch app: the account in use on top
 * (its service mark and name; tap for the account list), then what was played recently and the Memories, each
 * a tap away from its songs (the track list, where a song or Play / Shuffle plays it — on the phone, or P2 on
 * the watch). Memories live here rather than as pages of their own: they are things
 * to play, and Home stays three pages — song, player, library.
 */
@Composable
fun LibraryPage(
    state: WearUiState,
    listState: TransformingLazyColumnState,
    onOpenProfiles: () -> Unit,
    onOpen: (WearContinue) -> Unit,
    onOpenMemory: (WearMemory) -> Unit,
    modifier: Modifier = Modifier,
    nowMs: Long = System.currentTimeMillis(),
    onChoosePlace: (WearPlace) -> Unit = {},
) {
    // An item opens its songs, also with the phone away: the list says what it waits for (and a list read in the
    // last few minutes shows as it was).
    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.wear_library_label)) } }
            item {
                if (state.notice != null || state.status != PhoneStatus.CONNECTED) {
                    StatusChip(state.status, state.notice, maxLines = 2)
                } else {
                    state.activeProfile?.let { AccountButton(it, state.profiles.size, onOpenProfiles) }
                }
            }
            if (state.canChoosePlace) {
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        PlaceToggle(state.nextPlace, onChoosePlace, watchUsable = state.readiness.watchUsable)
                    }
                }
            }
            if (state.library.isNotEmpty()) {
                item { ListHeader { Text(stringResource(R.string.wear_library_recent)) } }
                items(state.library, key = { "r:" + it.item.id }) { card ->
                    ItemButton(
                        cover = card.cover,
                        title = card.item.title,
                        subtitle = card.item.subtitle,
                        enabled = !state.starting,
                        onClick = { onOpen(card.item) },
                    )
                }
            }
            if (state.memories.isNotEmpty()) {
                item { ListHeader { Text(stringResource(R.string.wear_memories_label)) } }
                items(state.memories, key = { "m:" + it.memory.sessionId }) { card ->
                    val memory = card.memory
                    ItemButton(
                        cover = card.cover,
                        title = memory.title ?: memory.albumName,
                        subtitle = memorySubtitle(memory, nowMs),
                        serif = memory.title != null,
                        enabled = !state.starting,
                        onClick = { onOpenMemory(memory) },
                    )
                }
            }
            if (state.library.isEmpty() && state.memories.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.wear_empty_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The account in use: the service's mark, the account's name; tap for the others. */
@Composable
private fun AccountButton(profile: WearProfile, count: Int, onClick: () -> Unit) {
    val description = stringResource(R.string.wear_cd_accounts, profile.title)
    Button(
        onClick = onClick,
        enabled = count > 1,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        colors = ButtonDefaults.filledTonalButtonColors(),
        icon = { Icon(serviceMark(profile.provider), contentDescription = null) },
        secondaryLabel = profile.subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = {
            Text(profile.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (count > 1) Icon(YoinSymbols.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
        },
    )
}

@Composable
private fun ItemButton(
    cover: ImageBitmap?,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    serif: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.filledTonalButtonColors(),
        icon = { SmallCover(cover) },
        secondaryLabel = subtitle?.takeIf {
            it.isNotBlank()
        }?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (serif) YoinWearSerif else null,
                fontWeight = if (serif) FontWeight.SemiBold else null,
            )
        },
    )
}

@Composable
private fun SmallCover(image: ImageBitmap?) {
    Box(
        modifier = Modifier
            .size(COVER_SIZE)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(YoinSymbols.Album, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

private val COVER_SIZE = 32.dp

@Composable
private fun memorySubtitle(memory: WearMemory, nowMs: Long): String = listOfNotNull(
    memory.artistName?.takeIf { it.isNotBlank() },
    memory.score?.let { WearRatingSteps.label(it) },
    ageText(WearAge.of(memory.lastHeardAtMs, nowMs)),
).joinToString(" · ")

@Composable
internal fun ageText(age: WearAge?): String? = when (age) {
    null -> null
    WearAge.Today -> stringResource(R.string.wear_last_heard_today)
    is WearAge.Days -> pluralStringResource(R.plurals.wear_last_heard_days, age.count, age.count)
    is WearAge.Months -> pluralStringResource(R.plurals.wear_last_heard_months, age.count, age.count)
    is WearAge.Years -> pluralStringResource(R.plurals.wear_last_heard_years, age.count, age.count)
}
