package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareMatch
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.brand.ServiceLogo
import com.gpo.yoin.ui.brand.serviceLogoInk
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.withTabularFigures

/** What the panel's controls do; the Activity wires them to the share sheet, the clipboard and the browser. */
internal class ShareElsewhereActions(
    val onShare: (ShareCandidate) -> Unit = {},
    val onShareAggregate: (url: String) -> Unit = {},
    val onCopy: (url: String) -> Unit = {},
    val onOpen: (url: String) -> Unit = {},
    val onRetry: (YoinMusicLinkService) -> Unit = {},
    val onSearch: (query: String) -> Unit = {},
    val onShareTextOnly: () -> Unit = {},
    /** A card's 搜索: open the re-pick for that service. */
    val onRepick: (YoinMusicLinkService) -> Unit = {},
    /** The re-pick's search, on one service. */
    val onSearchService: (YoinMusicLinkService, query: String) -> Unit = { _, _ -> },
    /** Put a candidate on a service's card. */
    val onPick: (YoinMusicLinkService, ShareCandidate) -> Unit = { _, _ -> },
)

// ── Service identity ───────────────────────────────────────────────────────────────────────────────────

/** The badge's ink: the service's brand colour, readable on the surface (ui/brand/ServiceLogos.kt). */
@Composable
internal fun serviceInk(service: YoinMusicLinkService): Color = serviceLogoInk(service)

/** A faint wash of the brand colour over [over]. */
@Composable
internal fun serviceWash(service: YoinMusicLinkService, over: Color, alpha: Float = 0.14f): Color =
    serviceInk(service).copy(alpha = alpha).compositeOver(over)

@Composable
internal fun serviceName(service: YoinMusicLinkService): String = stringResource(
    // A tile is narrow: "NetEase Cloud Music" would be cut, so the panel says "NetEase Music".
    if (service == YoinMusicLinkService.NetEaseMusic) R.string.share_elsewhere_netease_short else serviceNameRes(service),
)

/** The service's logo (or monogram where Yoin has none) on a faint wash of its colour: the one place its brand shows. */
@Composable
internal fun ServiceBadge(service: YoinMusicLinkService, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val ink = serviceInk(service)
    Box(
        modifier = modifier
            .size(size)
            .background(ink.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        ServiceLogo(service, size = size * 0.55f, ink = ink)
    }
}

/** "同版 / Same recording": the only emphasised badge, for an ISRC match. */
@Composable
internal fun SameRecordingBadge(modifier: Modifier = Modifier, withIcon: Boolean = true) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(start = if (withIcon) 6.dp else 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (withIcon) {
            Icon(
                YoinSymbols.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(3.dp))
        }
        Text(
            text = stringResource(R.string.share_elsewhere_same_recording),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * "不同版本 / Other version": the title names another version than the reference's (and no ISRC says otherwise).
 * Plain text in the muted accent (tertiary), like an off length: a note, not a badge competing with "同版".
 */
@Composable
internal fun OtherVersionLabel(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.share_elsewhere_other_version),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.tertiary,
        maxLines = 1,
        modifier = modifier,
    )
}

/** m:ss, or h:mm:ss past an hour. */
internal fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * A candidate's verification line: the badge when it is the same recording, then its quiet MetaLine (artist
 * when [withArtist], album, year / tracks), and its length in tabular figures at the end, in the tertiary colour
 * when it is off the reference's by more than a few seconds.
 */
@Composable
internal fun CandidateMeta(
    candidate: ShareCandidate,
    subject: ShareSubject,
    withArtist: Boolean,
    modifier: Modifier = Modifier,
) {
    val groups = buildList {
        if (withArtist) candidate.artist?.takeIf(String::isNotBlank)?.let { add(MetaGroup.Plain(it)) }
        candidate.album?.takeIf(String::isNotBlank)?.let { add(MetaGroup.Plain(it, muted = true)) }
        candidate.year?.let { add(MetaGroup.Plain(it.toString(), muted = true)) }
        candidate.trackCount?.let {
            add(MetaGroup.Plain(pluralStringResource(R.plurals.share_elsewhere_tracks, it, it), muted = true))
        }
        if (candidate.viaAggregate && candidate.match != ShareMatch.SameRecording) {
            add(MetaGroup.Plain(stringResource(R.string.share_elsewhere_via_aggregate), muted = true))
        }
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (candidate.match == ShareMatch.SameRecording) {
            SameRecordingBadge()
            Spacer(Modifier.width(8.dp))
        } else if (candidate.otherVersion) {
            OtherVersionLabel()
            Spacer(Modifier.width(10.dp))
        }
        if (groups.isNotEmpty()) {
            MetaLine(
                groups = groups,
                overflow = MetaOverflow.Share,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        candidate.durationSec?.takeIf { it > 0 }?.let { seconds ->
            val off = candidate.otherVersion || ShareElsewhereMatcher.durationOff(subject, candidate)
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatDuration(seconds),
                style = MaterialTheme.typography.bodySmall.withTabularFigures().copy(fontWeight = FontWeight.Medium),
                color = if (off) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun CandidateArt(candidate: ShareCandidate, size: Dp, modifier: Modifier = Modifier) {
    ExpressiveMediaArtwork(
        model = candidate.artworkUrl,
        contentDescription = null,
        modifier = modifier.size(size),
        shape = if (candidate.kind == ShareKind.Artist) CircleShape else YoinArtworkShapes.Thumb,
        fallbackIcon = when (candidate.kind) {
            ShareKind.Track -> YoinSymbols.MusicNote
            ShareKind.Album -> YoinSymbols.Album
            ShareKind.Artist -> YoinSymbols.Artist
        },
        tonalElevation = 0.dp,
    )
}

/**
 * The secondary actions on anything shareable: Copy link and Open in browser, behind a long-press (and as TalkBack
 * actions), so a row shows one action and its quiet facts. The menu opens at the press.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.shareTarget(url: String, actions: ShareElsewhereActions, onShare: () -> Unit, menu: MenuState): Modifier {
    val haptics = rememberYoinHaptics()
    val copy = stringResource(R.string.share_elsewhere_copy_link)
    val open = stringResource(R.string.share_elsewhere_open_web)
    val share = stringResource(R.string.share_elsewhere_share)
    return this
        .handPointer()
        .combinedClickable(
            onClickLabel = share,
            onClick = {
                haptics.performContextClick()
                onShare()
            },
            onLongClickLabel = copy,
            onLongClick = {
                haptics.performLongPress()
                menu.open = true
            },
        )
        .semantics {
            customActions = listOf(
                CustomAccessibilityAction(copy) { actions.onCopy(url); true },
                CustomAccessibilityAction(open) { actions.onOpen(url); true },
            )
        }
}

internal class MenuState {
    var open by mutableStateOf(false)
}

@Composable
internal fun rememberMenuState(): MenuState = remember { MenuState() }

/** Copy link / Open in browser, for [url]; anchor it inside the target's Box. */
@Composable
internal fun ShareTargetMenu(url: String, actions: ShareElsewhereActions, menu: MenuState) {
    YoinDropdownMenu(expanded = menu.open, onDismissRequest = { menu.open = false }) {
        YoinDropdownMenuItem(
            text = stringResource(R.string.share_elsewhere_copy_link),
            onClick = {
                menu.open = false
                actions.onCopy(url)
            },
            leadingIcon = { Icon(YoinSymbols.Copy, contentDescription = null, modifier = Modifier.size(20.dp)) },
        )
        YoinDropdownMenuItem(
            text = stringResource(R.string.share_elsewhere_open_web),
            onClick = {
                menu.open = false
                actions.onOpen(url)
            },
            leadingIcon = { Icon(YoinSymbols.Launch, contentDescription = null, modifier = Modifier.size(20.dp)) },
        )
    }
}

// ── The reference ──────────────────────────────────────────────────────────────────────────────────────

/**
 * The item being shared, pinned at the top as the ruler every candidate is read against: its cover, title,
 * artist / album and length. Quieter than the candidates (smaller cover, no container). A tap turns its lines
 * into the search field (no keyboard until then, no extra control on the panel).
 */
@Composable
internal fun SourceReference(
    subject: ShareSubject,
    query: String,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
    initiallyEditing: Boolean = false,
    // The new look: the song leads the panel, its cover on its kind's backdrop shape as on Home.
    hero: Boolean = false,
) {
    var editing by remember { mutableStateOf(initiallyEditing) }
    val haptics = rememberYoinHaptics()
    val focus = LocalFocusManager.current
    val editLabel = stringResource(R.string.share_elsewhere_edit_search)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (editing) {
                    Modifier
                } else {
                    Modifier
                        .handPointer()
                        .combinedClickableCompat(label = editLabel) {
                            haptics.performTick()
                            editing = true
                        }
                },
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hero) {
            WidgetBackdropArtwork(
                model = subject.coverUrl,
                kind = when (subject.kind) {
                    ShareKind.Track -> WidgetShapeKind.Song
                    ShareKind.Album -> WidgetShapeKind.Album
                    ShareKind.Artist -> WidgetShapeKind.Artist
                },
                contentDescription = "",
                extractBackdropColors = true,
                modifier = Modifier.size(HeroArtSize),
                letterName = null,
            )
        } else ExpressiveMediaArtwork(
            model = subject.coverUrl,
            contentDescription = null,
            modifier = Modifier.size(SourceCoverSize),
            shape = if (subject.kind == ShareKind.Artist) CircleShape else YoinArtworkShapes.Thumb,
            fallbackIcon = when (subject.kind) {
                ShareKind.Track -> YoinSymbols.MusicNote
                ShareKind.Album -> YoinSymbols.Album
                ShareKind.Artist -> YoinSymbols.Artist
            },
            tonalElevation = 0.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            subject.sourceName?.let { source ->
                Text(
                    text = stringResource(R.string.share_elsewhere_source_on, source),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val reduced = rememberShareReducedMotion()
            // Its height at once: at most a few dp at the usual font sizes, and a height on its way would lay the whole
            // panel out again every frame. Not clipped: the field is the taller one, and leaves whole.
            AnimatedContent(
                targetState = editing,
                transitionSpec = { if (reduced) YoinMotion.fillInPlace(reduced = true) else YoinMotion.stateSwap(heightAtOnce = true, clip = false) },
                contentAlignment = Alignment.TopStart,
                label = "shareSource",
                modifier = Modifier.fillMaxWidth(),
            ) { field ->
                val gone = Modifier.leaving(transition.targetState == EnterExitState.PostExit)
                if (field) {
                    QueryField(query = query, modifier = gone, onSearch = {
                        // The keyboard goes with the tap, not when the field has faded.
                        focus.clearFocus()
                        editing = false
                        onSearch(it)
                    })
                } else {
                    SourceLines(subject, gone, hero)
                }
            }
        }
    }
}

/** What is being shared: its title, and its artist, album and length under it. */
@Composable
private fun SourceLines(subject: ShareSubject, modifier: Modifier = Modifier, hero: Boolean = false) {
    Column(modifier) {
        // The song being shared scrolls rather than ending in "…" (YOI-71).
        MarqueeText(
            text = subject.title,
            style = (if (hero) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge).copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
        )
        val groups = buildList {
            subject.artist?.takeIf { subject.kind != ShareKind.Artist && it.isNotBlank() }
                ?.let { add(MetaGroup.Plain(it)) }
            subject.album?.takeIf(String::isNotBlank)?.let { add(MetaGroup.Plain(it, muted = true)) }
            subject.year?.let { add(MetaGroup.Plain(it.toString(), muted = true)) }
            subject.trackCount?.let {
                add(MetaGroup.Plain(pluralStringResource(R.plurals.share_elsewhere_tracks, it, it), muted = true))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (groups.isNotEmpty()) {
                MetaLine(
                    groups = groups,
                    overflow = MetaOverflow.Share,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            subject.durationSec?.takeIf { subject.kind == ShareKind.Track && it > 0 }?.let {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = formatDuration(it),
                    style = MaterialTheme.typography.bodySmall.withTabularFigures()
                        .copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(label: String, onClick: () -> Unit): Modifier =
    combinedClickable(onClickLabel = label, onClick = onClick)

@Composable
private fun QueryField(query: String, modifier: Modifier = Modifier, onSearch: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(query, TextRange(0, query.length))) }
    val focus = remember { FocusRequester() }
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
    )
    BasicTextField(
        value = value,
        onValueChange = { value = it },
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch(value.text) }),
        modifier = modifier.fillMaxWidth().focusRequester(focus),
        decorationBox = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.share_elsewhere_search_hint),
                        style = style.copy(fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                field()
            }
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

// ── Loading ────────────────────────────────────────────────────────────────────────────────────────────

/**
 * Battery saver or low RAM (the reduced motion profile), or the system's "remove animations": a tile's result swaps
 * in without its fade.
 */
@Composable
internal fun rememberShareReducedMotion(): Boolean {
    val profile = LocalMotionProfile.current
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor
    return profile == MotionProfile.AdaptiveReduced || scale == 0f
}

/** The skeleton's breathing alpha, shared so every placeholder pulses together. To be read while drawing only: it never stops. */
@Composable
internal fun skeletonAlpha(): State<Float> {
    val transition = rememberInfiniteTransition(label = "shareSkeleton")
    return transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        // motion-allow: a looping alpha runs on a clock, a spring can't loop
        animationSpec = infiniteRepeatable(tween(durationMillis = 900), RepeatMode.Reverse),
        label = "shareSkeletonAlpha",
    )
}

@Composable
internal fun SkeletonBlock(width: Dp?, height: Dp, alpha: State<Float>, modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(6.dp)) {
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(height)
            .graphicsLayer { this.alpha = alpha.value }
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
    )
}

/** The section title over a service's results: its badge and name, and the "N more" toggle at the end. */
@Composable
internal fun ServiceHeader(
    service: YoinMusicLinkService,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ServiceBadge(service, size = 26.dp)
        Text(
            text = serviceName(service),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

internal val SourceCoverSize = 48.dp

private val HeroArtSize = 104.dp
