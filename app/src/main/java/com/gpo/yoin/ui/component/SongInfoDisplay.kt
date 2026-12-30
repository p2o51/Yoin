package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.AboutGenerateButton
import com.gpo.yoin.ui.nowplaying.AboutParagraph
import com.gpo.yoin.ui.nowplaying.AboutRequestFlow
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.CollapsedAboutList
import com.gpo.yoin.ui.nowplaying.ReceiptRow
import com.gpo.yoin.ui.nowplaying.SpineSourceFacts
import com.gpo.yoin.ui.nowplaying.aboutParagraphs
import com.gpo.yoin.ui.nowplaying.aboutReceiptRows
import com.gpo.yoin.ui.nowplaying.resourceAboutLabels
import com.gpo.yoin.ui.nowplaying.retreatInput
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * Compact About used inside `NowPlayingScreen`'s middle pager: the fullscreen About's receipt lines and
 * its paragraphs in one column the finger scrolls (owner 2026-11-27, replacing the carousel that turned
 * every 7 seconds); a tap expands About (owner 2026-11-06). Gemini's state (loading, no key, an error) sits under it, or alone when there is nothing
 * to show yet. Editing / asking happens in the fullscreen About pane; this surface is read-only.
 */
@Composable
fun SongInfoDisplay(
    aboutUiState: AboutUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** Credits the lyrics source wrote into the lyrics; shown with or without Gemini. */
    credits: LyricCredits? = null,
    /** What the Subsonic server says about the song; null on other providers. */
    facts: SpineSourceFacts? = null,
    /** Starts the list at the top on a new song. */
    songKey: String = "",
    /** Off where the page is not the one on screen, so a hidden page never takes a drag. */
    scrollEnabled: Boolean = true,
) {
    val resources = LocalContext.current.resources
    val entries = (aboutUiState as? AboutUiState.Ready)?.entries.orEmpty()
    val reviewLabel = stringResource(R.string.np_about_review)
    val rows = remember(entries, credits, facts, resources) {
        aboutReceiptRows(entries, credits, facts, resourceAboutLabels(resources))
    }
    val paragraphs = remember(entries, reviewLabel) { aboutParagraphs(entries, reviewLabel) }
    // While the AI writes, the list holds its own footprint (shimmering lines under whatever is already
    // known) and the answer draws itself in (AboutReveal, owner 51 2026-11-28). The list and the status
    // line (no key, an error, nothing known) crossfade.
    val generating = aboutUiState is AboutUiState.Loading
    val showList = generating || rows.isNotEmpty() || paragraphs.isNotEmpty()
    // About not writing itself: the offer, the writing its tap started and the answer are one piece
    // (AboutRequestFlow), so the button gathers into the indicator where it stands and the answer draws in over it.
    val request = remember { AboutRequestFlow() }
    val inRequest = request.track(aboutUiState)
    val sourceRows = remember(credits, facts, resources) {
        aboutReceiptRows(emptyList(), credits, facts, resourceAboutLabels(resources))
    }
    AnimatedContent(
        targetState = if (inRequest) CompactOffer(request.id, busy = aboutUiState !is AboutUiState.OnRequest) else showList,
        transitionSpec = {
            YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard)
        },
        contentKey = { if (it is CompactOffer) CompactOffer::class to it.id else it },
        modifier = modifier.fillMaxSize(),
        label = "songInfoList",
    ) { shown ->
        if (shown is CompactOffer) {
            // Button → indicator → the answer (AboutHandOff).
            val written = aboutUiState is AboutUiState.Ready
            AboutHandOff(
                written = written,
                offer = {
                    GenerateOffer(
                        rows = sourceRows,
                        songKey = songKey,
                        scrollEnabled = scrollEnabled,
                        busy = shown.busy,
                        written = written,
                        onGenerate = {
                            request.onGenerate()
                            onRetry()
                        },
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                SongInfoBody(
                    list = rows.isNotEmpty() || paragraphs.isNotEmpty(),
                    knownRows = sourceRows,
                    aboutUiState = aboutUiState,
                    onRetry = onRetry,
                    rows = rows,
                    paragraphs = paragraphs,
                    songKey = songKey,
                    scrollEnabled = scrollEnabled,
                )
            }
        } else {
            SongInfoBody(
                list = shown == true,
                knownRows = sourceRows,
                aboutUiState = aboutUiState,
                onRetry = onRetry,
                rows = rows,
                paragraphs = paragraphs,
                songKey = songKey,
                scrollEnabled = scrollEnabled,
            )
        }
    }
}

/** The offer to generate ([AboutRequestFlow] [id]), [busy] once tapped: one content key per offer. */
private data class CompactOffer(val id: Int, val busy: Boolean)

/**
 * The compact About's offer to generate: what the lyrics and the server say with the button under it, or the button
 * alone in the middle; tapped ([busy]), it gathers into the indicator where it stands.
 */
@Composable
private fun GenerateOffer(
    rows: List<ReceiptRow>,
    songKey: String,
    scrollEnabled: Boolean,
    busy: Boolean,
    written: Boolean,
    onGenerate: () -> Unit,
) {
    val button = @Composable {
        AboutGenerateButton(onClick = onGenerate, height = ButtonDefaults.MinHeight, busy = busy, written = written)
    }
    if (rows.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { button() }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            CollapsedAboutList(
                rows = rows,
                paragraphs = emptyList(),
                songKey = songKey,
                scrollEnabled = scrollEnabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { button() }
        }
    }
}

/** The list (with Gemini's state under it), or the state line alone when there is nothing to list. */
@Composable
private fun SongInfoBody(
    list: Boolean,
    knownRows: List<ReceiptRow>,
    aboutUiState: AboutUiState,
    onRetry: () -> Unit,
    rows: List<ReceiptRow>,
    paragraphs: List<AboutParagraph>,
    songKey: String,
    scrollEnabled: Boolean,
) {
    if (!list) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            AboutStatus(aboutUiState, onRetry)
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            CollapsedAboutList(
                rows = rows,
                paragraphs = paragraphs,
                songKey = songKey,
                scrollEnabled = scrollEnabled,
                generating = aboutUiState is AboutUiState.Loading,
                knownRows = knownRows,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            // Often known only once the page is there: the line opens from the foot and the list gives way with it,
            // its words once the room is there for all of them.
            val told = aboutUiState is AboutUiState.ApiKeyMissing || aboutUiState is AboutUiState.Error
            val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
            AnimatedVisibility(
                visible = told,
                enter = if (reduced) {
                    YoinMotion.fadeIn(YoinMotionRole.Standard)
                } else {
                    YoinMotion.expandVertically(YoinMotionRole.Standard)
                },
                exit = if (reduced) {
                    YoinMotion.fadeOut(YoinMotionRole.Standard)
                } else {
                    YoinMotion.shrinkVertically(YoinMotionRole.Standard)
                },
            ) {
                val spring = YoinMotion.spatialSpring(visibilityThreshold = 0.002f, role = YoinMotionRole.Standard)
                val open = transition.animateFloat({ spring }, label = "songInfoStatusRoom") {
                    if (it == EnterExitState.Visible || reduced) 1f else 0f
                }
                Box(
                    Modifier
                        .graphicsLayer { alpha = ((open.value - 0.7f) / 0.3f).coerceIn(0f, 1f) }
                        .then(if (told) Modifier else Modifier.retreatInput { 1f }),
                ) {
                    AboutStatus(heldWhile(told, aboutUiState), onRetry, live = told)
                }
            }
        }
    }
}

/**
 * Gemini's side of the compact About: tap to load, no key, or the error with Retry. A line on its way out (not
 * [live], or giving way to the next one here) takes no more taps, not even from a finger that was already down.
 */
@Composable
private fun AboutStatus(state: AboutUiState, onRetry: () -> Unit, live: Boolean = true) {
    AnimatedContent(
        targetState = state,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                // Not clipped to the width on its way between the two: the wider line would be cut in its last word.
                YoinMotion.fadeOut(role = YoinMotionRole.Standard) using SizeTransform(clip = false)
        },
        contentKey = { it::class },
        label = "songInfoStatus",
    ) { shown ->
        val answers = live && shown::class == state::class
        when (shown) {
            is AboutUiState.Idle -> TextButton(onClick = { if (answers) onRetry() }, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.cmp_song_info_tap_load))
            }
            // About set not to write itself: the offer has its own place (GenerateOffer), never this line.
            is AboutUiState.OnRequest -> Spacer(modifier = Modifier.width(0.dp))
            // Loading is the list's own placeholder (CollapsedAboutList), never this line.
            is AboutUiState.Loading -> Spacer(modifier = Modifier.width(0.dp))
            is AboutUiState.ApiKeyMissing -> {
                val context = LocalContext.current
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = aiString(R.string.ai_no_key),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TextButton(onClick = { if (answers) context.startActivity(SettingsActivity.intent(context)) }, modifier = Modifier.handPointer()) {
                        Text(stringResource(R.string.cmp_song_info_settings))
                    }
                }
            }
            is AboutUiState.Error -> Row(verticalAlignment = Alignment.CenterVertically) {
                val context = LocalContext.current
                Text(
                    text = shown.chatGpt?.text()?.asString() ?: shown.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                AiErrorAction(
                    problem = shown.chatGpt,
                    onRetry = onRetry,
                    onOpenSettings = { context.startActivity(SettingsActivity.intent(context)) },
                    enabled = { answers },
                )
            }
            // Ready with nothing in it: say so rather than leave the page blank.
            is AboutUiState.Ready -> Text(
                text = stringResource(R.string.detail_scrap_about_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun SongInfoDisplayLoadingPreview() {
    YoinTheme {
        SongInfoDisplay(
            aboutUiState = AboutUiState.Loading,
            onRetry = {},
            modifier = Modifier.heightIn(min = 160.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun SongInfoDisplayReadyPreview() {
    YoinTheme {
        val now = 1_700_000_000L
        val previewEntries = listOf(
            SongAboutEntry(
                titleKey = "starlight",
                artistKey = "muse",
                albumKey = "black holes and revelations",
                titleDisplay = "Starlight",
                artistDisplay = "Muse",
                albumDisplay = "Black Holes and Revelations",
                kind = SongAboutEntry.KIND_CANONICAL,
                entryKey = SongAboutEntry.CANON_CREATION_TIME,
                promptText = null,
                titleText = null,
                answerText = "2006",
                createdAt = now,
                updatedAt = now,
            ),
            SongAboutEntry(
                titleKey = "starlight",
                artistKey = "muse",
                albumKey = "black holes and revelations",
                titleDisplay = "Starlight",
                artistDisplay = "Muse",
                albumDisplay = "Black Holes and Revelations",
                kind = SongAboutEntry.KIND_CANONICAL,
                entryKey = SongAboutEntry.CANON_LYRICIST,
                promptText = null,
                titleText = null,
                answerText = "Matt Bellamy",
                createdAt = now,
                updatedAt = now,
            ),
            SongAboutEntry(
                titleKey = "starlight",
                artistKey = "muse",
                albumKey = "black holes and revelations",
                titleDisplay = "Starlight",
                artistDisplay = "Muse",
                albumDisplay = "Black Holes and Revelations",
                kind = SongAboutEntry.KIND_CANONICAL,
                entryKey = SongAboutEntry.CANON_REVIEW,
                promptText = null,
                titleText = null,
                answerText = "A soaring anthem blending stadium rock grandeur with intimate longing.",
                createdAt = now,
                updatedAt = now,
            ),
        )
        SongInfoDisplay(
            aboutUiState = AboutUiState.Ready(previewEntries),
            onRetry = {},
            modifier = Modifier.heightIn(min = 160.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun SongInfoDisplayApiKeyMissingPreview() {
    YoinTheme {
        SongInfoDisplay(
            aboutUiState = AboutUiState.ApiKeyMissing,
            onRetry = {},
            modifier = Modifier.heightIn(min = 160.dp),
        )
    }
}
