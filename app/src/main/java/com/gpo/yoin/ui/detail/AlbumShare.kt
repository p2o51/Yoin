package com.gpo.yoin.ui.detail

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.AlbumAboutShare
import com.gpo.yoin.ui.nowplaying.AlbumReviewShare
import com.gpo.yoin.ui.nowplaying.AlbumShareAlbum
import com.gpo.yoin.ui.nowplaying.AlbumShareContent
import com.gpo.yoin.ui.nowplaying.ShareCredit
import kotlinx.coroutines.launch

/*
 * Sharing the album's About and the listener's review as images from the scrapbook (YOI-94, owner 2026-12-15:
 * both A and C). A: a quiet share glyph on the About card's header and at the review paper's foot. C: a long-press
 * on either paper opens its small sheet (the About row sheet's style) with 分享图片 among the paper's own actions,
 * and the About sheet carries the round Share button in its header. Every way in opens the one album share sheet
 * (nowplaying/AlbumShareSheet.kt) on the paper's tab.
 */

/**
 * What the album share sheet shares, read off the page: the About paragraph (the service's own notes signed with
 * the service) with the credits as the About sheet lists them, and the review with the score the page draws and
 * its last edit as the date. Null parts: the sheet has no such tab.
 */
internal fun albumShareContent(
    content: AlbumDetailUiState.Content,
    book: AlbumScrapbook,
    resources: Resources,
    aiProvider: AiProvider,
): AlbumShareContent {
    val album = AlbumShareAlbum(
        title = content.albumName,
        artist = content.artistName,
        year = content.year,
        coverArtUrl = content.coverArtUrl,
    )
    val aboutPiece = book.pieces.firstNotNullOfOrNull { it as? ScrapPiece.AlbumAbout }
    val credits = book.pieces.firstNotNullOfOrNull { it as? ScrapPiece.Opening }?.credits.orEmpty()
    val about = aboutPiece?.text?.takeIf(String::isNotBlank)?.let { text ->
        AlbumAboutShare(
            album = album,
            credits = albumCreditRows(credits, resources).map { ShareCredit(it.label, it.value) },
            paragraph = text,
            serviceName = resources.getString(R.string.settings_service_name_apple).takeIf { aboutPiece.fromService },
            aiProvider = aiProvider,
        )
    }
    val spec = content.emblemSpec()
    val review = AlbumReviewShare(
        album = album,
        score = spec.emblemScore(),
        scoreKind = spec.emblemKind(),
        trackRated = spec.trackRated,
        review = content.userReview.trim().takeIf(String::isNotEmpty),
        writtenAt = content.userReviewAt,
    )
    return AlbumShareContent(about = about, review = review.takeIf { it.review != null || it.score != null })
}

/**
 * A: the share glyph on a paper, quiet: the paper's own ink on a faint disc of it, 32dp, in a 40dp touch slot.
 * Laid over the paper's corner by its caller so the paper keeps its own size.
 */
@Composable
internal fun AlbumShareGlyph(label: String, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Box(
        modifier = modifier
            .size(AlbumShareGlyphSlot)
            .clip(CircleShape)
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = label) {
                haptics.performContextClick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Share, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
        }
    }
}

/** The glyph's touch slot (its disc is 32dp). */
internal val AlbumShareGlyphSlot = 40.dp

/** One row of a long-pressed paper's sheet. */
@Immutable
internal data class AlbumPaperAction(val label: String, val icon: ImageVector, val run: () -> Unit)

/**
 * C: a long-pressed paper's sheet, in the About row sheet's style (AboutEntrySheet): the album and the start of the
 * paper's words, then its actions (分享图片 last). A row runs, then the sheet folds away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumPaperSheet(
    title: String,
    excerpt: String,
    actions: List<AlbumPaperAction>,
    onDismissRequest: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close: () -> Unit = {
        scope.launch { sheetState.hidePaced() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismissRequest()
        }
    }
    YoinModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        AlbumPaperSheetBody(
            title = title,
            excerpt = excerpt,
            actions = actions,
            onAction = { action ->
                haptics.performContextClick()
                action.run()
                close()
            },
            modifier = Modifier.padding(bottom = navBottom),
        )
    }
}

/** [AlbumPaperSheet]'s content (apart from the sheet itself, so renders can draw it). */
@Composable
internal fun AlbumPaperSheetBody(
    title: String,
    excerpt: String,
    actions: List<AlbumPaperAction>,
    onAction: (AlbumPaperAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp)) {
            // The sheet's title scrolls rather than ending in "…" (YOI-71).
            MarqueeText(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            )
            Text(
                text = markdownBoldAnnotatedString(excerpt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        TrackMenuGroup(count = actions.size) { index, shape ->
            val action = actions[index]
            TrackMenuRowItem(label = action.label, icon = action.icon, shape = shape, onClick = { onAction(action) })
        }
    }
}

/** C: the About sheet's Share, a round tonal button as Now Playing's page Share, sized for a sheet header. */
@Composable
internal fun AlbumAboutSheetShareButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = label) {
                haptics.performContextClick()
                onClick()
            }
            .testTag(AlbumAboutSheetShareTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = YoinSymbols.Share,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}

internal const val AlbumAboutShareGlyphTag = "albumAboutShareGlyph"
internal const val AlbumReviewShareGlyphTag = "albumReviewShareGlyph"
internal const val AlbumAboutCardTag = "albumAboutCard"
internal const val AlbumReviewPaperTag = "albumReviewPaper"
internal const val AlbumAboutSheetShareTag = "albumAboutSheetShare"
