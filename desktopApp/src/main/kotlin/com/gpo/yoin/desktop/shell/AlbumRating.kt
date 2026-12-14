package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumReviewLength
import com.gpo.yoin.desktop.data.AlbumScore
import com.gpo.yoin.desktop.data.AlbumScoreKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.pages.timeAgo
import com.gpo.yoin.desktop.ported.component.NoteEditorTransformation
import com.gpo.yoin.desktop.ported.component.NoteInk
import com.gpo.yoin.desktop.ported.component.RatingSliderHorizontal
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.ScrapbookColors
import com.gpo.yoin.desktop.ported.component.noteText
import com.gpo.yoin.desktop.ported.component.reconcileNoteEdit
import com.gpo.yoin.desktop.ported.component.scrapTilt
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_edit_comment
import com.gpo.yoin.desktop.res.album_rate
import com.gpo.yoin.desktop.res.album_rate_and_comment
import com.gpo.yoin.desktop.res.album_rated
import com.gpo.yoin.desktop.res.album_review
import com.gpo.yoin.desktop.res.album_review_count
import com.gpo.yoin.desktop.res.album_review_hint
import com.gpo.yoin.desktop.res.album_short_comment
import com.gpo.yoin.desktop.res.album_write_comment
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/*
 * Your album score and review on the Mac (Mac 0.8 WP14), Android's album rating UX (ui/detail/AlbumDetailScreen.kt
 * `AlbumScoreEmblem` / `AlbumHeroComment`, AlbumDetailComponents.kt `AlbumRateSheet` / `AlbumReviewField`,
 * AlbumScrapbookPage.kt `ReviewClipping` / `BlankReview`):
 *
 * - The album page's score (the header's cookie) shows your score, else the rated songs' average with "N/M rated",
 *   else the empty mould; a click opens **Rate and comment** — Android's rate sheet as an anchored popover (nothing on
 *   the Mac is a bottom sheet): "Rate" and the album's name, the score emblem (the cookie; it lifts and leans while the
 *   bar is held, and pops when the score lands), Now Playing's rating bar lying down (0–10 in tenths; release commits;
 *   the start is 0, which clears the album's score as on Android), and one review field that grows from a capsule into
 *   a card, with "Short comment 12 / 360" or "Review 412" under it once there are words. The words are kept when it
 *   closes (Done / ⌘↩, Esc, a click outside — Android saves on any close of the sheet).
 * - Your review shows under the header's facts (one line; a click edits it) and on the scrapbook beside the cover as
 *   a clipping in the primary container with the day it was written, or a dashed pen to write one.
 *
 * Not on the Mac: NeoDB (its line in the sheet, pushing the score / review, "What others say"), the groove emblem
 * (the Mac's cookie stands in), album links' scores, @ mentions typed new (existing ones edit as chips).
 */

object AlbumRateTags {
    const val SCORE = "album.score"
    const val SURFACE = "album.rate.popover"
    const val BAR = "album.rate.bar"
    const val FIELD = "album.rate.review"
    const val COUNT = "album.rate.count"
    const val DONE = "album.rate.done"
    const val REVIEW_LINE = "album.review.line"
    const val SCRAP_REVIEW = "album.scrap.review"
    const val SCRAP_WRITE = "album.scrap.write"
}

/** The album's score as its page shows it (Android `albumScore()`), from your row and its songs' scores. */
fun albumScoreOf(row: AlbumRatingRecord?, average: Float?, ratedCount: Int): AlbumScore =
    AlbumScore.of(row?.score, average, ratedCount)

/** Opens Rate and comment for [album] under [anchor]. */
fun YoinApp.requestRateAlbum(album: LibraryItem, average: Float?, ratedCount: Int, trackCount: Int, anchor: String = Anchors.ALBUM_SCORE) {
    menu = null
    popover = Popover.RateAlbum(album, average, ratedCount, trackCount, anchor)
}

/**
 * The header's score (Android `AlbumScoreEmblem`): the cookie — your score in the primary container, the songs'
 * average in the secondary one with "N/M rated" beside it, or the dashed mould — a click opens Rate and comment.
 */
@Composable
fun AlbumScoreKey(app: YoinApp, album: LibraryItem, score: AlbumScore, ratedCount: Int, trackCount: Int, average: Float?) {
    val label = stringResource(Res.string.album_rate_and_comment)
    val open = (app.popover as? Popover.RateAlbum)?.let { it.album.key == album.key && it.anchor == Anchors.ALBUM_SCORE } == true
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Rule (Android): only the songs' average says what it's based on; your own score stands alone.
        if (score.kind == AlbumScoreKind.AVERAGE) {
            Text(
                stringResource(Res.string.album_rated, ratedCount, trackCount),
                style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        Tip(label) {
            val bloom = rememberBloom(score)
            Box(
                Modifier.size(48.dp).popAnchor(app, Anchors.ALBUM_SCORE).testTag(AlbumRateTags.SCORE)
                    .graphicsLayer { scaleX = bloom(); scaleY = bloom() }
                    .clip(CircleShape)
                    .then(if (open) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Button, onClickLabel = label) {
                        app.requestRateAlbum(album, average, ratedCount, trackCount)
                    }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                ScoreCookie(score.shown, size = 44.dp, average = score.kind == AlbumScoreKind.AVERAGE)
            }
        }
    }
}

/**
 * The "score bloom" (Android `ratingBloom`): the emblem pops once when a score lands, not when the page opens or the
 * value is read again. Returns the scale to draw at.
 */
@Composable
private fun rememberBloom(score: AlbumScore): () -> Float {
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf<AlbumScore?>(null) }
    LaunchedEffect(score) {
        val before = seen
        seen = score
        if (before == null || before == score) return@LaunchedEffect
        scale.snapTo(1f)
        scale.animateTo(1.12f, YoinMotion.fastSpatialSpring())
        scale.animateTo(1f, YoinMotion.spatialSpring())
    }
    return { scale.value }
}

/** Your review under the header's facts (Android `AlbumHeroComment`, one line here): a click edits it. */
@Composable
fun AlbumReviewLine(app: YoinApp, review: AlbumRatingRecord, onEdit: () -> Unit) {
    val words = review.words ?: return
    val ink = NoteInk(MaterialTheme.colorScheme.primary)
    val edit = stringResource(Res.string.album_edit_comment)
    Tip(edit) {
        Text(
            noteText(words.replace('\n', ' '), ink),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp).testTag(AlbumRateTags.REVIEW_LINE)
                .popAnchor(app, Anchors.ALBUM_REVIEW)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(role = Role.Button, onClickLabel = edit, onClick = onEdit),
        )
    }
}

/**
 * The scrapbook's review (Android `ReviewClipping` / `BlankReview`): your words as a clipping in the listener's colour
 * (the primary container), the day they were written at its foot; or a pen in a dashed circle to write them.
 */
@Composable
fun ScrapReview(app: YoinApp, review: AlbumRatingRecord?, tilt: Float, colors: ScrapbookColors, onEdit: () -> Unit) {
    val words = review?.words
    if (words != null) {
        val edit = stringResource(Res.string.album_edit_comment)
        Column(
            Modifier.widthIn(max = 420.dp).scrapTilt(tilt).popAnchor(app, Anchors.ALBUM_SCRAP_REVIEW).testTag(AlbumRateTags.SCRAP_REVIEW)
                .clip(RoundedCornerShape(16.dp)).background(colors.sticky)
                .pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClickLabel = edit, onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                noteText(words, NoteInk(colors.onSticky)),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 1.55.em, letterSpacing = 0.sp),
                color = colors.onSticky,
            )
            val at = review.reviewUpdatedAt?.let { timeAgo(it) }
            if (at != null) Text(at, style = MaterialTheme.typography.labelMedium, color = colors.onSticky.copy(alpha = 0.6f))
        }
    } else {
        val write = stringResource(Res.string.album_write_comment)
        Tip(write) {
            Box(
                Modifier.scrapTilt(tilt).size(48.dp).popAnchor(app, Anchors.ALBUM_SCRAP_REVIEW).testTag(AlbumRateTags.SCRAP_WRITE)
                    .clip(CircleShape)
                    .drawBehind {
                        drawCircle(
                            colors.outline, radius = size.minDimension / 2 - 1.dp.toPx(),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                        )
                    }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Button, onClickLabel = write, onClick = onEdit)
                    .semantics { contentDescription = write },
                contentAlignment = Alignment.Center,
            ) {
                Icon(YoinSymbols.Edit, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Room over the emblem while it's held. */
private const val LIFT_SCALE = 0.06f

/** Degrees the held emblem leans per point away from 5. */
private const val LEAN_PER_POINT = 1.4f

/**
 * Rate and comment: Android's album rate sheet as a popover under the score (or the review it was opened from). The
 * score is saved when the bar is let go (0 clears it); the words when it closes, if they changed.
 */
@Composable
fun AlbumRatePopover(app: YoinApp, p: Popover.RateAlbum, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val store by app.store.data.collectAsState()
    val row = store.albumRatingOf(p.album.source, p.album.id)
    val storedWords = row?.review.orEmpty()
    var live by remember(p) { mutableFloatStateOf(row?.rating ?: 0f) }
    var dragging by remember { mutableStateOf(false) }
    var stamps by remember { mutableIntStateOf(0) }
    var value by remember(p) { mutableStateOf(TextFieldValue(storedWords, TextRange(storedWords.length))) }
    var saved by remember(p) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun keepWords() {
        if (saved) return
        saved = true
        // Android persists the draft on close when it was edited; unchanged words leave the row alone.
        if (value.text.trim() != storedWords.trim()) app.setAlbumReview(p.album, value.text)
    }
    fun close() {
        keepWords()
        if (app.popover == p) app.popover = null
    }
    // Words typed and the popover replaced by another surface (or the page left): still kept.
    DisposableEffect(p) { onDispose { keepWords() } }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.ESCAPE, PopKey.CMD_ENTER -> { close(); true }
            else -> false
        }
    }
    if (p.focusReview) {
        LaunchedEffect(p) {
            delay(60)
            runCatching { focus.requestFocus() }
        }
    }
    val score = when {
        live > 0f -> AlbumScore(AlbumScoreKind.USER_RATING, live)
        else -> AlbumScore.of(null, p.average, p.ratedCount)
    }
    val lift by animateFloatAsState(if (dragging) 1f else 0f, YoinMotion.spatialSpring(), label = "rateEmblemLift")
    val stamp = remember { Animatable(1f) }
    LaunchedEffect(stamps) {
        if (stamps == 0) return@LaunchedEffect
        stamp.snapTo(0.9f)
        stamp.animateTo(1f, YoinMotion.spatialSpring())
    }
    AnchoredSurface(
        anchor = anchor, side = PopSide.BELOW, visible = visible, align = PopAlign.END,
        onGone = { app.typing = false; app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 420.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(AlbumRateTags.SURFACE),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 6.dp).semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(Res.string.album_rate), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    Text(
                        p.album.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold),
                        color = c.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                ScoreCookie(
                    score.shown, size = 72.dp, average = score.kind == AlbumScoreKind.AVERAGE,
                    modifier = Modifier.graphicsLayer {
                        // Lifts and leans with the score while the bar is held; settles with a stamp on release.
                        val s = (1f + LIFT_SCALE * lift) * stamp.value
                        scaleX = s
                        scaleY = s
                        rotationZ = (live - 5f) * LEAN_PER_POINT * lift
                    },
                )
            }
            RatingSliderHorizontal(
                // An album's 0 is its clear: no score, so no number.
                rating = live.takeIf { it > 0f },
                onChange = { live = it },
                onInteraction = { active ->
                    dragging = active
                    if (!active) {
                        app.setAlbumRating(p.album, live)
                        stamps++
                    }
                },
                modifier = Modifier.testTag(AlbumRateTags.BAR),
            )
            ReviewField(app, value, { value = reconcileNoteEdit(value, it) }, focus)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Tip(stringResource(Res.string.done), "$CMD $RETURN_KEY", above = true) {
                    PopFilledButton(stringResource(Res.string.done), Modifier.testTag(AlbumRateTags.DONE)) { close() }
                }
            }
        }
    }
}

/**
 * The album's one comment (Android `AlbumReviewField`): a capsule at rest that grows into a card while written, the
 * note field's look (mentions as chips), and once there are words a line saying what they are — a short comment up to
 * [AlbumReviewLength.SHORT_COMMENT_MAX] characters ("12 / 360"), a review beyond ("412").
 */
@Composable
private fun ReviewField(app: YoinApp, value: TextFieldValue, onValue: (TextFieldValue) -> Unit, focus: FocusRequester) {
    val c = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val text = value.text
    val open = focused || text.isNotEmpty()
    val corner by animateDpAsState(if (open) 20.dp else 28.dp, YoinMotion.spatialSpring(), label = "reviewFieldCorner")
    val transformation = remember(c.primary, c.onSurfaceVariant) { NoteEditorTransformation(NoteInk(c.primary), c.onSurfaceVariant) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(corner))
            .background(if (hovered && !focused) c.surfaceContainerHighest.copy(alpha = 0.85f) else c.surfaceContainerHighest)
            .then(if (focused) Modifier.border(2.dp, c.primary, RoundedCornerShape(corner)) else Modifier)
            .hoverable(hover)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (text.isEmpty()) {
                Text(stringResource(Res.string.album_review_hint), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            }
            BasicTextField(
                value, onValue,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                visualTransformation = transformation,
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp, max = 220.dp).testTag(AlbumRateTags.FIELD)
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
            )
        }
        AnimatedVisibility(
            visible = text.isNotEmpty(),
            enter = fadeIn(YoinMotion.defaultEffectsSpec()) + expandVertically(YoinMotion.spatialSpring()),
            exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkVertically(YoinMotion.spatialSpring()),
        ) {
            val count = AlbumReviewLength.count(text)
            val short = count <= AlbumReviewLength.SHORT_COMMENT_MAX
            Row(Modifier.fillMaxWidth().testTag(AlbumRateTags.COUNT), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(if (short) Res.string.album_short_comment else Res.string.album_review),
                    style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                )
                Text(
                    if (short) stringResource(Res.string.album_review_count, count, AlbumReviewLength.SHORT_COMMENT_MAX) else "$count",
                    style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = c.onSurfaceVariant,
                )
            }
        }
    }
}
