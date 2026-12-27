package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.FlowRow
import com.gpo.yoin.shared.nowplaying.YoinAboutLink
import com.gpo.yoin.ui.theme.YoinContainerShapes
import androidx.compose.ui.draw.clip
import com.gpo.yoin.ui.component.handPointer
import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.component.pointerPressPreview
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.ui.component.verticalEdgeFadeOnScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.ui.component.AboutPlaceholderLines
import com.gpo.yoin.ui.component.AboutReveal
import com.gpo.yoin.ui.component.ProvideAboutShimmer
import com.gpo.yoin.ui.component.endsSoftly
import com.gpo.yoin.ui.component.measuresRoom
import com.gpo.yoin.ui.component.rememberOpeningRoom
import com.gpo.yoin.ui.component.rememberAboutReducedMotion
import androidx.compose.ui.platform.LocalResources
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/*
 * Now Playing's About, reorganised (owner 2026-11-05): the short facts read like a receipt, one line each
 * with a dashed rule between, the label small on the left and the value on the right. Every fact the
 * Subsonic server gives is on it; from the lyrics' credits only the four headline roles, the rest behind
 * "more"; copyright notices small at the foot. Gemini's review, its answers and the listener's own entries
 * follow as paragraphs. Collapsed (the pager's middle page) it is a carousel of the same.
 */

/** One line of the receipt. [entry] is the Gemini row behind it (long press, regenerate); null otherwise. */
@Immutable
internal data class ReceiptRow(val label: String, val value: String, val entry: SongAboutEntry? = null)

/** One paragraph under the receipt: the review, a Gemini answer, or the listener's own entry. */
@Immutable
internal data class AboutParagraph(val label: String, val text: String, val entry: SongAboutEntry)

/** The labels the receipt needs on top of the spine's, so the rows stay a pure function. */
internal interface AboutLabels : SpineLabels {
    val arranger: String
    val duration: String
    val channels: String
    fun channelCount(count: Int): String
    val size: String
    fun megabytes(value: String): String
    val bpm: String
    val playCount: String
    val added: String
    val comment: String
    val file: String
}

/**
 * The receipt, in order: who wrote it (the lyrics' credits first, then the server's composer, then
 * Gemini), when and where (Gemini), then everything the Subsonic server says.
 */
internal fun aboutReceiptRows(
    entries: List<SongAboutEntry>,
    credits: LyricCredits?,
    facts: SpineSourceFacts?,
    labels: AboutLabels,
): List<ReceiptRow> {
    val canonical = entries.filter { it.kind == SongAboutEntry.KIND_CANONICAL }.associateBy { it.entryKey }
    val rows = mutableListOf<ReceiptRow>()
    fun gemini(key: String) {
        val row = canonical[key] ?: return
        val value = row.answerText.oneLine() ?: return
        rows += ReceiptRow(labels.about(key), value, row)
    }
    fun add(label: String, value: String?) {
        value?.oneLine()?.let { rows += ReceiptRow(label, it) }
    }
    fun credited(key: String, role: LyricCreditRole, fallback: String? = null) {
        val names = credits?.namesFor(role) ?: fallback
        if (names != null) add(labels.about(key), names) else gemini(key)
    }
    credited(SongAboutEntry.CANON_LYRICIST, LyricCreditRole.Lyricist)
    credited(SongAboutEntry.CANON_COMPOSER, LyricCreditRole.Composer, facts?.composer)
    add(labels.arranger, credits?.namesFor(LyricCreditRole.Arranger))
    credited(SongAboutEntry.CANON_PRODUCER, LyricCreditRole.Producer)
    gemini(SongAboutEntry.CANON_CREATION_TIME)
    gemini(SongAboutEntry.CANON_CREATION_LOCATION)
    if (facts != null) {
        add(labels.genre, facts.genre)
        add(labels.year, facts.year?.toString())
        facts.trackNumber?.let { track ->
            val disc = facts.discNumber
            add(labels.track, if (disc != null && disc > 1) labels.discTrack(disc, track) else track.toString())
        }
        add(labels.duration, facts.durationSec?.let(::formatDuration))
        val quality = listOfNotNull(
            facts.format,
            facts.bitDepth?.let(labels::bit),
            facts.samplingRateHz?.let { hz -> labels.khz(formatKhz(hz)) },
            facts.bitRateKbps?.let(labels::kbps),
        )
        // Two spaces between parts, as on the spine (oneLine would fold them).
        if (quality.isNotEmpty()) rows += ReceiptRow(labels.quality, quality.joinToString("  "))
        add(labels.channels, facts.channels?.let(labels::channelCount))
        add(labels.size, facts.sizeBytes?.let { labels.megabytes(formatMegabytes(it)) })
        add(labels.bpm, facts.bpm?.toString())
        add(labels.playCount, facts.playCount?.toString())
        facts.serverRating?.let { stars ->
            add(labels.serverRating, "★".repeat(stars) + "☆".repeat(5 - stars))
        }
        add(labels.added, facts.added?.take(10))
        add(labels.comment, facts.comment)
        add(labels.file, facts.path)
    }
    return rows
}

/** Gemini's review first, then its answers and the listener's own entries, newest first. */
internal fun aboutParagraphs(entries: List<SongAboutEntry>, reviewLabel: String): List<AboutParagraph> {
    val review = entries.firstOrNull {
        it.kind == SongAboutEntry.KIND_CANONICAL && it.entryKey == SongAboutEntry.CANON_REVIEW &&
            it.answerText.isNotBlank()
    }
    val asks = entries.filter {
        (it.kind == SongAboutEntry.KIND_ASK || it.kind == SongAboutEntry.KIND_OWN) && it.answerText.isNotBlank()
    }
    return buildList {
        review?.let { add(AboutParagraph(reviewLabel, it.answerText.trim(), it)) }
        asks.forEach { row ->
            // Rows written before titles existed fall back to the question so history stays readable.
            val heading = row.titleText?.takeIf { it.isNotBlank() } ?: row.promptText.orEmpty()
            add(AboutParagraph(heading, row.answerText.trim(), row))
        }
    }
}

private fun String.oneLine(): String? = replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }

/** 245 → "4:05". */
internal fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** 9_437_184 → "9.0". */
internal fun formatMegabytes(bytes: Long): String = "%.1f".format(bytes / 1_048_576.0)

internal fun resourceAboutLabels(resources: Resources): AboutLabels {
    val spine = resourceSpineLabels(resources)
    return object : AboutLabels, SpineLabels by spine {
        override val arranger = resources.getString(R.string.np_about_arranger)
        override val duration = resources.getString(R.string.np_about_duration)
        override val channels = resources.getString(R.string.np_about_channels)
        override fun channelCount(count: Int) = when (count) {
            1 -> resources.getString(R.string.np_about_mono)
            2 -> resources.getString(R.string.np_about_stereo)
            else -> resources.getString(R.string.np_about_channel_count, count)
        }
        override val size = resources.getString(R.string.np_about_size)
        override fun megabytes(value: String) = resources.getString(R.string.np_about_megabytes, value)
        override val bpm = resources.getString(R.string.np_about_bpm)
        override val playCount = resources.getString(R.string.np_about_play_count)
        override val added = resources.getString(R.string.np_about_added)
        override val comment = resources.getString(R.string.np_about_comment)
        override val file = resources.getString(R.string.np_about_file)
    }
}

// ---------------------------------------------------------------------------
// The receipt.
// ---------------------------------------------------------------------------

/**
 * The receipt card. [credits] give the "more" roles and the notices; [thinking] marks a Gemini row being
 * written again; [onLongPress] opens a Gemini row's sheet (null: rows don't respond).
 */
@Composable
internal fun AboutReceipt(
    rows: List<ReceiptRow>,
    credits: LyricCredits?,
    modifier: Modifier = Modifier,
    thinking: (SongAboutEntry) -> Boolean = { false },
    onLongPress: ((ReceiptRow) -> Unit)? = null,
) {
    val others = credits?.others.orEmpty()
    val notices = credits?.notices.orEmpty()
    if (rows.isEmpty() && others.isEmpty() && notices.isEmpty()) return
    var expanded by rememberSaveable(credits) { mutableStateOf(false) }
    val more = remember(credits) { MutableTransitionState(expanded) }
    more.targetState = expanded
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                // For lines that come in later. While "more" opens or folds, that is the only spring.
                .then(if (more.isIdle) Modifier.animateContentSize(YoinMotion.defaultSpatialSpec()) else Modifier),
        ) {
            rows.forEachIndexed { i, row ->
                if (i > 0) DashedRule()
                ReceiptLine(
                    label = row.label,
                    value = row.value,
                    thinking = row.entry?.let(thinking) == true,
                    onLongPress = if (row.entry != null) onLongPress?.let { press -> { press(row) } } else null,
                )
            }
            if (others.isNotEmpty()) {
                if (rows.isNotEmpty()) DashedRule()
                val reduced = rememberAboutReducedMotion()
                val room = rememberOpeningRoom()
                AnimatedVisibility(
                    visibleState = more,
                    modifier = Modifier.measuresRoom(room),
                    enter = if (reduced) {
                        YoinMotion.fadeIn(YoinMotionRole.Standard)
                    } else {
                        YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard)
                    },
                    exit = if (reduced) {
                        ExitTransition.None
                    } else {
                        YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard)
                    },
                ) {
                    Column(modifier = Modifier.endsSoftly(room)) {
                        others.forEach { credit ->
                            OtherCreditLine(credit)
                            DashedRule()
                        }
                    }
                }
                val noteLabel = stringResource(R.string.cmp_lyric_credits_note)
                // "N more", then the first roles quieter beside it: space between, no glyph.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // The two labels are not quite as tall: the difference goes with the rows.
                        .then(if (reduced) Modifier else Modifier.animateContentSize(YoinMotion.defaultSpatialSpec()))
                        .handPointer()
                        // The press keeps a row's corners inside the card, never a square band.
                        .clip(YoinContainerShapes.ListRow)
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (expanded) {
                            stringResource(R.string.cmp_lyric_credits_less)
                        } else {
                            stringResource(R.string.cmp_lyric_credits_more, others.size)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    if (!expanded) {
                        Text(
                            text = others.take(3).joinToString("、") { it.role.ifEmpty { noteLabel } } + "…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
            if (notices.isNotEmpty()) {
                DashedRule()
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(vertical = 10.dp),
                ) {
                    notices.forEach { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptLine(
    label: String,
    value: String,
    thinking: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .longPressable(label, onLongPress)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .width(ReceiptLabelWidth)
                .padding(top = 2.dp, end = 12.dp),
        )
        // Written again by the AI: the value's line shimmers in place, then the new value draws in.
        AboutReveal(
            generating = thinking,
            placeholder = {
                AboutPlaceholderLines(
                    lines = 1,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    lengths = floatArrayOf(0.55f),
                    alignEnd = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = markdownBoldAnnotatedString(value),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun OtherCreditLine(credit: LyricCredit) {
    if (credit.role.isEmpty()) {
        Text(
            text = credit.names,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    } else {
        ReceiptLine(label = credit.role, value = credit.names)
    }
}

/** The receipt's dashed rule between lines. */
@Composable
internal fun DashedRule(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outlineVariant) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp),
    ) {
        val dash = 4.dp.toPx()
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.75f)),
        )
    }
}

/**
 * One paragraph section: a small heading and its text. [links] (the 关于 paragraph of a song, YOI-154) end it in
 * 「Genius ↗ Wikipedia ↗ WhoSampled ↗」, side by side under the text and wrapping where it is narrow; they come and go
 * with the text.
 */
@Composable
internal fun AboutParagraphSection(
    paragraph: AboutParagraph,
    modifier: Modifier = Modifier,
    thinking: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    links: List<YoinAboutLink> = emptyList(),
    onOpenLink: (YoinAboutLink) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .longPressable(paragraph.label, onLongPress)
            .padding(vertical = 14.dp),
    ) {
        Text(
            text = paragraph.label,
            style = MaterialTheme.typography.labelLarge,
            color = roomInk().accent,
        )
        // Written again by the AI: shimmering lines in its place, then the new text draws in.
        AboutReveal(
            generating = thinking,
            placeholder = {
                AboutPlaceholderLines(
                    lines = 3,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = markdownBoldAnnotatedString(paragraph.text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = roomInk().strong,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (links.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        links.forEach { link -> AboutLinkText(link) { onOpenLink(link) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutLinkText(link: YoinAboutLink, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = "${link.name} ↗",
        style = MaterialTheme.typography.labelLarge,
        color = roomInk().accent,
        modifier = Modifier
            // A link: no square ripple behind the words (a pointer's wash keeps rounded corners).
            .pointerPressPreview(interaction, shape = YoinShapeTokens.Small)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
            .testTag(aboutLinkTag(link.id)),
    )
}

@Composable
private fun Modifier.longPressable(label: String, onLongPress: (() -> Unit)?): Modifier {
    if (onLongPress == null) return this
    val menuLabel = stringResource(R.string.np_about_cd_entry_menu)
    val current by rememberUpdatedState(onLongPress)
    return this
        .pointerInput(label) { detectTapGestures(onLongPress = { current() }) }
        .semantics {
            onLongClick(label = menuLabel) {
                current()
                true
            }
        }
}

private val ReceiptLabelWidth = 96.dp

// ---------------------------------------------------------------------------
// The collapsed About.
// ---------------------------------------------------------------------------

/** Test tag of the collapsed About's scrolling column. */
internal const val CollapsedAboutTag = "np_collapsed_about"

/**
 * The collapsed About (owner 2026-11-27, replacing the 7-second carousel: "reading it is tiring, I have to
 * wait"): the receipt lines and then the paragraphs, one column the finger scrolls directly. Content that
 * fits sits centred in the window; content that doesn't starts at the top, and each end fades only while
 * there is more beyond it. [scrollEnabled] is off wherever the page is not the one on screen (expanded
 * over it, or under the one-line lyric), so a hidden page never takes a drag.
 *
 * It takes no tap of its own: a tap falls through to the pager page, which expands About (owner
 * 2026-11-06). A drag that reaches its top edge hands on to the player's pull-down-to-close through nested
 * scroll (NowPlayingOverlayHost); sideways drags stay the pager's. [songKey] starts it at the top on a new
 * song.
 */
@Composable
internal fun CollapsedAboutList(
    rows: List<ReceiptRow>,
    paragraphs: List<AboutParagraph>,
    songKey: String,
    modifier: Modifier = Modifier,
    scrollEnabled: Boolean = true,
    /** The AI is writing the About: its footprint shimmers under whatever is already known, then draws in. */
    generating: Boolean = false,
    /**
     * What was known before the AI wrote (the lyrics' credits, the server's facts): the placeholder's real lines.
     * Not [rows], which take the AI's rows as they land and would cut them in above the reveal's front.
     */
    knownRows: List<ReceiptRow> = rows,
) {
    if (rows.isEmpty() && paragraphs.isEmpty() && !generating) return
    val scroll = remember(songKey) { ScrollState(initial = 0) }
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalEdgeFadeOnScroll(
                    state = scroll,
                    top = CollapsedAboutFade,
                    bottom = CollapsedAboutFade,
                    maxFraction = 0.25f,
                )
                .verticalScroll(scroll, enabled = scrollEnabled)
                .testTag(CollapsedAboutTag),
        ) {
            AboutReveal(
                generating = generating,
                placeholder = { CollapsedWritingPlaceholder(knownRows) },
            ) {
                Column {
                    rows.forEachIndexed { i, row ->
                        if (i > 0) DashedRule()
                        ReceiptLine(label = row.label, value = row.value)
                    }
                    paragraphs.forEachIndexed { i, paragraph ->
                        Column(modifier = Modifier.padding(top = if (i == 0 && rows.isEmpty()) 0.dp else 12.dp)) {
                            Text(
                                text = paragraph.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = markdownBoldAnnotatedString(paragraph.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
            // The last line clears the bottom fade once scrolled to the end.
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/**
 * Whether About already has something to show before Gemini answers: the
 * lyrics' credits or the server's facts. While Gemini loads over such a
 * page those rows stay real and only the paragraph shimmers
 * (AboutWritingPlaceholder; the tab row's indicator went with PR #390).
 */
@androidx.compose.runtime.Composable
internal fun rememberAboutHasSourceRows(credits: LyricCredits?, facts: SpineSourceFacts?): Boolean {
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    return androidx.compose.runtime.remember(credits, facts, resources) {
        aboutReceiptRows(emptyList(), credits, facts, resourceAboutLabels(resources)).isNotEmpty()
    }
}

/** The collapsed About's edge fades (only while there is more beyond the edge). */
private val CollapsedAboutFade = 24.dp

// ---------------------------------------------------------------------------
// While the AI writes (owner 51, 2026-11-28; the shared spec in AboutGenerating.kt).
// ---------------------------------------------------------------------------

/**
 * The About page while the AI writes it: the page's own shape instead of a spinner in a void. What is
 * already known (the lyrics' credits, the server's facts) is the real receipt; with nothing known, the
 * receipt as shimmering lines. Under it a paragraph's worth of lines, where the review will be. In the
 * generated text's tertiary. Nothing else: every line sits where the final page puts it (owner 51, PR #390
 * review: no "Searching for song info…" line above it, and no indicator in the tab row).
 */
@Composable
internal fun AboutWritingPlaceholder(
    credits: LyricCredits?,
    facts: SpineSourceFacts?,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val sourceRows = remember(credits, facts, resources) {
        aboutReceiptRows(emptyList(), credits, facts, resourceAboutLabels(resources))
    }
    val knows = sourceRows.isNotEmpty() || !credits?.others.isNullOrEmpty() || !credits?.notices.isNullOrEmpty()
    ProvideAboutShimmer {
        Column(modifier = modifier.fillMaxWidth()) {
            if (knows) {
                AboutReceipt(rows = sourceRows, credits = credits)
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        repeat(WritingReceiptLines) { i ->
                            if (i > 0) DashedRule()
                            ReceiptLinePlaceholder(i)
                        }
                    }
                }
            }
            ParagraphPlaceholder(lines = 5, modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp))
        }
    }
}

/** The collapsed About's version of [AboutWritingPlaceholder]: the same, without the receipt's card. */
@Composable
private fun CollapsedWritingPlaceholder(rows: List<ReceiptRow>) {
    ProvideAboutShimmer {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (rows.isNotEmpty()) {
                rows.forEachIndexed { i, row ->
                    if (i > 0) DashedRule()
                    ReceiptLine(label = row.label, value = row.value)
                }
            } else {
                repeat(CollapsedWritingLines) { i ->
                    if (i > 0) DashedRule()
                    ReceiptLinePlaceholder(i)
                }
            }
            ParagraphPlaceholder(lines = 3, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** One receipt line as shimmering lines: a short label, a value against the end edge. */
@Composable
private fun ReceiptLinePlaceholder(index: Int) {
    val ink = MaterialTheme.colorScheme.tertiary
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        AboutPlaceholderLines(
            lines = 1,
            style = MaterialTheme.typography.labelMedium,
            color = ink,
            lengths = floatArrayOf(PlaceholderLabelLengths[index % PlaceholderLabelLengths.size]),
            modifier = Modifier
                .width(ReceiptLabelWidth)
                .padding(top = 2.dp, end = 12.dp),
        )
        AboutPlaceholderLines(
            lines = 1,
            style = MaterialTheme.typography.bodyMedium,
            color = ink,
            lengths = floatArrayOf(PlaceholderValueLengths[index % PlaceholderValueLengths.size]),
            alignEnd = true,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A paragraph as shimmering lines: a short heading, then [lines] lines of body text. */
@Composable
private fun ParagraphPlaceholder(lines: Int, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.tertiary
    Column(modifier = modifier.fillMaxWidth()) {
        AboutPlaceholderLines(
            lines = 1,
            style = MaterialTheme.typography.labelLarge,
            color = ink,
            lengths = floatArrayOf(0.22f),
            modifier = Modifier.fillMaxWidth(),
        )
        AboutPlaceholderLines(
            lines = lines,
            style = MaterialTheme.typography.bodyMedium,
            color = ink,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}

private const val WritingReceiptLines = 4
private const val CollapsedWritingLines = 3
private val PlaceholderLabelLengths = floatArrayOf(0.62f, 0.5f, 0.7f, 0.55f)
private val PlaceholderValueLengths = floatArrayOf(0.46f, 0.6f, 0.38f, 0.52f)
