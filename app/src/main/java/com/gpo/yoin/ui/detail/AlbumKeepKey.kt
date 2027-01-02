package com.gpo.yoin.ui.detail

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.FavoriteGlyphIcon
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.rememberTogglePop
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * What the key beside the album's score keeps (YOI-253: it took the pen's place, since the score opens the comment
 * too). Where the service saves albums it is the ▾ menu's library row; where every album is in the library already
 * and albums can be favorites (a Subsonic server), the album's heart.
 */
internal enum class AlbumKeep(@param:StringRes val label: Int, val kept: Boolean, val acts: Boolean) {
    Save(R.string.detail_menu_save_to_library, kept = false, acts = true),
    Saving(R.string.detail_menu_saving_to_library, kept = false, acts = false),
    Remove(R.string.detail_menu_remove_from_library, kept = true, acts = true),
    InLibrary(R.string.player_action_in_library, kept = true, acts = false),
    Favorite(R.string.detail_album_cd_add_favorite, kept = false, acts = true),
    Unfavorite(R.string.detail_album_cd_remove_favorite, kept = true, acts = true),
}

/** Null — no key — on a service with neither, and until it is known which state the album is in. */
internal fun AlbumDetailUiState.Content.keep(): AlbumKeep? = when (libraryRow) {
    AlbumLibraryRow.Save -> AlbumKeep.Save
    AlbumLibraryRow.Saving -> AlbumKeep.Saving
    AlbumLibraryRow.Remove -> AlbumKeep.Remove
    AlbumLibraryRow.InLibrary -> AlbumKeep.InLibrary
    null -> albumFavorite?.let { if (it) AlbumKeep.Unfavorite else AlbumKeep.Favorite }
}

/** Whether the page can get a key at all, known before the album's state is. */
internal fun AlbumDetailUiState.Content.hasKeep(): Boolean {
    if (keep() != null) return true
    val features = ServiceFeatureCatalog.forProvider(MediaId.parseOrNull(albumId)?.provider)
    return Capability.ALBUM_SAVE in features.capabilities || Capability.ALBUM_FAVORITE in features.capabilities
}

internal val AlbumKeepKeySize = 40.dp

/** What the key's place shows: a library sign, or the heart, which moves by itself. */
private enum class KeepSign { Add, Saving, Added, Heart }

/**
 * The key for [keep], in a place of [AlbumKeepKeySize] that stays when there is none: put where an empty place reads
 * as plain space, a state that comes late grows the key in and moves nothing around it.
 */
@Composable
internal fun AlbumKeepKey(keep: AlbumKeep?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(modifier = modifier.size(AlbumKeepKeySize), contentAlignment = Alignment.Center) {
        // Keeps what it last showed while it leaves.
        val last = remember { arrayOfNulls<AlbumKeep>(1) }
        if (keep != null) last[0] = keep
        AnimatedVisibility(
            visible = keep != null,
            enter = YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.7f) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.7f) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            last[0]?.let { KeepButton(it, onClick, enabled = enabled && keep != null) }
        }
    }
}

@Composable
private fun KeepButton(keep: AlbumKeep, onClick: () -> Unit, enabled: Boolean) {
    val haptics = rememberYoinHaptics()
    val pop = rememberTogglePop()
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (keep.kept) scheme.secondary else scheme.secondaryContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "albumKeepContainer",
    )
    val ink by animateColorAsState(
        targetValue = if (keep.kept) scheme.onSecondary else scheme.onSecondaryContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "albumKeepInk",
    )
    val label = stringResource(keep.label)
    val acts = enabled && keep.acts
    FilledTonalIconButton(
        onClick = {
            pop.pop(filling = !keep.kept)
            if (keep.kept) haptics.performTick() else haptics.performConfirm()
            onClick()
        },
        enabled = acts,
        // A key that only says so (in the library, on its way there) isn't a greyed-out one.
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = container,
            contentColor = ink,
            disabledContainerColor = container,
            disabledContentColor = ink,
        ),
        modifier = Modifier
            .size(AlbumKeepKeySize)
            .graphicsLayer {
                scaleX = pop.scale
                scaleY = pop.scale
            }
            .handPointer(enabled = acts)
            .semantics { contentDescription = label },
    ) {
        AnimatedContent(
            targetState = keep.sign(),
            transitionSpec = {
                (YoinMotion.scaleIn(YoinMotionRole.Standard, initialScale = 0.6f) + YoinMotion.fadeIn(YoinMotionRole.Standard))
                    .togetherWith(
                        YoinMotion.scaleOut(YoinMotionRole.Standard, targetScale = 0.6f) +
                            YoinMotion.fadeOut(YoinMotionRole.Standard),
                    )
            },
            contentAlignment = Alignment.Center,
            label = "albumKeepSign",
        ) { sign ->
            when (sign) {
                KeepSign.Add -> Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(KeepGlyph))
                KeepSign.Added -> Icon(YoinSymbols.LibraryAdded, contentDescription = null, modifier = Modifier.size(KeepGlyph))
                KeepSign.Saving -> CircularProgressIndicator(
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(KeepGlyph),
                )
                KeepSign.Heart -> FavoriteGlyphIcon(
                    favorite = keep.kept,
                    quietFlips = 0,
                    contentDescription = null,
                    tint = LocalContentColor.current,
                    modifier = Modifier.size(KeepGlyph),
                )
            }
        }
    }
}

private val KeepGlyph = 20.dp

private fun AlbumKeep.sign(): KeepSign = when (this) {
    AlbumKeep.Save -> KeepSign.Add
    AlbumKeep.Saving -> KeepSign.Saving
    AlbumKeep.Remove, AlbumKeep.InLibrary -> KeepSign.Added
    AlbumKeep.Favorite, AlbumKeep.Unfavorite -> KeepSign.Heart
}

/**
 * The phone hero's one row, its items centred on one line: the [emblem], then the [key] right beside it, or the
 * [comment] with the key after it at the row's end. The comment's lines leave the key its room from the start
 * ([keyExpected]), so a key that comes late wraps nothing anew; on a service without one they take the whole row.
 * Once the page has settled, the first words written (or the last cleared) move the key on a spring.
 */
@Composable
internal fun AlbumScoreRow(
    emblem: @Composable () -> Unit,
    key: @Composable () -> Unit,
    comment: (@Composable () -> Unit)?,
    keyExpected: Boolean,
    modifier: Modifier = Modifier,
) {
    val written = comment != null
    val slide = remember { Animatable(if (written) 1f else 0f) }
    val spec = YoinMotion.spatialSpring<Float>()
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(ScoreRowSettleMs)
        settled = true
    }
    LaunchedEffect(written) {
        val target = if (written) 1f else 0f
        if (settled) slide.animateTo(target, spec) else slide.snapTo(target)
    }
    Layout(
        modifier = modifier,
        content = {
            Box { emblem() }
            Box { key() }
            if (comment != null) Box(Modifier.graphicsLayer { alpha = slide.value.coerceIn(0f, 1f) }) { comment() }
        },
    ) { measurables, constraints ->
        val gap = ScoreRowGap.roundToPx()
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val emblemPlaceable = measurables[0].measure(loose)
        val keyPlaceable = measurables[1].measure(loose)
        val start = emblemPlaceable.width + gap
        val room = constraints.maxWidth - start - if (keyExpected) keyPlaceable.width + gap else 0
        val commentPlaceable = measurables.getOrNull(2)?.measure(Constraints(maxWidth = room.coerceAtLeast(0)))
        val height = maxOf(emblemPlaceable.height, keyPlaceable.height, commentPlaceable?.height ?: 0)
        layout(constraints.maxWidth, height) {
            emblemPlaceable.placeRelative(0, (height - emblemPlaceable.height) / 2)
            commentPlaceable?.placeRelative(start, (height - commentPlaceable.height) / 2)
            val end = constraints.maxWidth - keyPlaceable.width
            keyPlaceable.placeRelative(
                x = lerp(start.toFloat(), end.toFloat(), slide.value).roundToInt(),
                y = (height - keyPlaceable.height) / 2,
            )
        }
    }
}

private val ScoreRowGap = 20.dp

/** The saved comment is read just after the page: until then it lands without a move (as the score does, ratingBloom). */
private const val ScoreRowSettleMs = 800L

@Preview(showBackground = true)
@Composable
private fun AlbumKeepKeyPreview() {
    YoinTheme {
        Surface {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AlbumKeep.entries.forEach { AlbumKeepKey(keep = it, onClick = {}) }
            }
        }
    }
}
