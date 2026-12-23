@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.moving
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/*
 * Now Playing while an Inbox entry's own audio plays (Inbox phase 2, the temporary source): a small badge at the
 * top says where it is from ("收件箱  Navidrome 分享"); the heart is 收进资料库 (it isn't in a library yet, so there is
 * nothing to like), opening where it can go; the rating and the notes are locked with a light hint until it is kept.
 * A version from one of the listener's accounts plays exactly as ever.
 */

/** The temporary track playing: the Inbox entry it plays from, and where its audio came from ("Navidrome 分享"). */
@Immutable
data class NowPlayingTemporaryUi(val entryId: String, val from: String?)

/** 收进资料库's sheet: the accounts that found it, or none yet ([searching] while they are still being looked in). */
@Immutable
data class TemporaryKeepUi(
    val entryId: String,
    val destinations: List<TemporaryKeepDestination>,
    val searching: Boolean,
)

@Immutable
data class TemporaryKeepDestination(
    val profileId: String,
    val name: String,
    val provider: String,
    val title: String,
    val inLibrary: Boolean,
)

/** Where a temporary track can be kept (the Inbox's matches); [None] where there is no Inbox (tests, previews). */
interface TemporaryKeep {
    fun destinations(entryId: String): Flow<TemporaryKeepUi>

    /** Adds the entry to [profileId]'s library, as the Inbox's 加入资料库 does. */
    suspend fun keep(entryId: String, profileId: String): Result<Unit>

    companion object {
        val None: TemporaryKeep = object : TemporaryKeep {
            override fun destinations(entryId: String): Flow<TemporaryKeepUi> =
                flowOf(TemporaryKeepUi(entryId, emptyList(), searching = false))

            override suspend fun keep(entryId: String, profileId: String): Result<Unit> =
                Result.failure(UnsupportedOperationException("No Inbox"))
        }
    }
}

/** What the temporary track's controls do, deep in the player's layouts: 收进资料库 and the locked hint. */
@Immutable
class NowPlayingTemporaryActions(val onKeep: () -> Unit, val onLockedHint: () -> Unit)

val LocalNowPlayingTemporary = staticCompositionLocalOf<NowPlayingTemporaryActions?> { null }

/** The small badge at the top: 收件箱, then where its audio came from. */
@Composable
internal fun TemporaryBadge(temporary: NowPlayingTemporaryUi, modifier: Modifier = Modifier) {
    Surface(
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(YoinSymbols.Folder, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.np_temp_inbox), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            temporary.from?.let { from ->
                Text(
                    from,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The rating bar, locked: a faint track with a lock; a tap says it can be rated once kept. */
@Composable
internal fun LockedRatingBar(modifier: Modifier = Modifier) {
    val actions = LocalNowPlayingTemporary.current
    val haptics = rememberYoinHaptics()
    val hint = stringResource(R.string.np_temp_locked)
    Box(
        modifier = modifier
            .semantics { contentDescription = hint }
            .clickable(role = Role.Button) {
                haptics.performTick()
                actions?.onLockedHint?.invoke()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(YoinShapeTokens.Full)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)),
        )
        Icon(
            YoinSymbols.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 收进资料库, where the heart is: it opens where the song can be kept. */
@Composable
internal fun KeepInLibraryButton(modifier: Modifier = Modifier) {
    val actions = LocalNowPlayingTemporary.current
    val haptics = rememberYoinHaptics()
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.np_temp_keep)) {
                haptics.performConfirm()
                actions?.onKeep?.invoke()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            YoinSymbols.LibraryAdd,
            contentDescription = stringResource(R.string.np_temp_keep),
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** The notes page, locked: a lock and the light hint, nothing to write in. */
@Composable
internal fun LockedNotePane(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Icon(
                YoinSymbols.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.size(12.dp))
            Text(
                stringResource(R.string.np_temp_locked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 280.dp),
            )
        }
    }
}

/** 收进哪个资料库: the accounts that found it (加入, or 已在资料库), else why it can't be kept yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TemporaryKeepSheet(
    keep: TemporaryKeepUi,
    onKeep: (profileId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    YoinModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        TemporaryKeepContent(
            keep = keep,
            onKeep = onKeep,
            modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
            sheetMoving = { sheetState.moving },
        )
    }
}

/** The keep sheet's words changing: the old ones out, then the new. */
private val KeepWords: ContentTransform get() = YoinMotion.outThenIn(YoinMotion.FILL_IN_PLACE_MS)

@Composable
internal fun TemporaryKeepContent(
    keep: TemporaryKeepUi,
    onKeep: (profileId: String) -> Unit,
    modifier: Modifier = Modifier,
    // While the sheet is on its way, the content takes its new height in one step.
    sheetMoving: () -> Boolean = { false },
) {
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    Column(modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.np_temp_keep_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        // The line's room closes as the first account's opens, on the same spring: the sheet grows once.
        val message = when {
            keep.destinations.isNotEmpty() -> null
            keep.searching -> R.string.np_temp_keep_searching
            else -> R.string.np_temp_keep_none
        }
        val room: FiniteAnimationSpec<IntSize> =
            if (reduced || sheetMoving()) snap() else YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard)
        // On the way: in the same frame as the first account's opens, or the sheet would hear of two heights.
        val closedAtOnce = remember(message == null) { message == null && sheetMoving() }
        AnimatedContent(
            targetState = message,
            modifier = if (closedAtOnce) Modifier.withoutHeight() else Modifier,
            // Gone before the first row shows; its closing room doesn't cut it.
            transitionSpec = { KeepWords using SizeTransform(clip = false) { _, _ -> room } },
            label = "keepMessage",
        ) { shown ->
            if (shown == null) {
                Spacer(Modifier.fillMaxWidth())
            } else {
                Text(
                    stringResource(shown),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        // Found since the sheet opened: its room opens, then the row shows in it, whole. The ones there from the
        // start are just there.
        val opened = remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { opened.value = true }
        keep.destinations.forEach { destination ->
            key(destination.profileId) {
                // Settled as it is found: the sheet may land while the row still shows.
                val atOnce = remember { sheetMoving() }
                AnimatedVisibility(
                    visibleState = remember { MutableTransitionState(!opened.value).apply { targetState = true } },
                    enter = if (reduced) {
                        YoinMotion.fadeIn(YoinMotionRole.Standard)
                    } else if (atOnce) {
                        KeepWords.targetContentEnter
                    } else {
                        KeepWords.targetContentEnter + YoinMotion.expandVertically(YoinMotionRole.Standard, clip = false)
                    },
                    // Never asked for: a row once found stays as long as the sheet.
                    exit = ExitTransition.None,
                    label = "keepDestination",
                ) {
                    KeepDestinationRow(destination, onKeep)
                }
            }
        }
    }
}

/** Drawn as it is, but takes no room: what is under it moves up at once. */
private fun Modifier.withoutHeight(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, 0) { placeable.place(0, 0) }
}

@Composable
private fun KeepDestinationRow(destination: TemporaryKeepDestination, onKeep: (profileId: String) -> Unit) {
    val haptics = rememberYoinHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(horizontal = 24.dp),
    ) {
        Icon(
            com.gpo.yoin.ui.inbox.providerGlyph(destination.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(destination.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                destination.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (destination.inLibrary) {
            Text(
                stringResource(R.string.np_temp_keep_in_library),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Surface(
                onClick = {
                    haptics.performConfirm()
                    onKeep(destination.profileId)
                },
                shape = YoinShapeTokens.Full,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.handPointer(),
            ) {
                Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.np_temp_keep_add), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
