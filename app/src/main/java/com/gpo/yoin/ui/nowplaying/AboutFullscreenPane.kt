package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.handPointer
import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.ui.component.AboutReveal
import com.gpo.yoin.ui.component.verticalEdgeFadeOnScroll
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * Fullscreen About page content. Intentionally does NOT render the Ask
 * Gemini bar — the bar is a sibling accessory in `NowPlayingScreen`
 * so it can slide with the About page and grow upward when focused.
 */
@Composable
fun AboutFullscreenPane(
    aboutUiState: AboutUiState,
    onRetryCanonical: () -> Unit,
    modifier: Modifier = Modifier,
    /** Credits the lyrics source wrote into the lyrics; shown first, with or without Gemini. */
    credits: LyricCredits? = null,
    /** What the Subsonic server says about the song; null on other providers. */
    facts: SpineSourceFacts? = null,
    contentBottomPadding: androidx.compose.ui.unit.Dp = 96.dp,
) {
    val context = LocalContext.current
    // Credits / server facts already in hand: show them while Gemini is
    // still to come or loading, instead of a blank page or a lone spinner.
    // While Gemini writes, the page holds its own footprint (AboutWritingPlaceholder: the receipt and a
    // paragraph as shimmering lines) and its answer draws itself in over it (AboutReveal, owner 51
    // 2026-11-28); loading and ready are one content key, so that is a reveal, not a page crossfade.
    val hasSourceRows = rememberAboutHasSourceRows(credits, facts)
    val shownState: Any = when (aboutUiState) {
        AboutUiState.Loading -> AboutBody(entries = emptyList(), generating = true)
        AboutUiState.Idle -> if (hasSourceRows) AboutBody(emptyList(), generating = false) else aboutUiState
        is AboutUiState.Ready -> AboutBody(aboutUiState.entries, generating = false)
        else -> aboutUiState
    }
    AnimatedContent(
        targetState = shownState,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        contentKey = { it::class },
        modifier = modifier,
        label = "aboutContent",
    ) { state ->
        when (state) {
            is AboutBody -> ReadyContent(
                entries = state.entries,
                generating = state.generating,
                credits = credits,
                facts = facts,
                bottomPadding = contentBottomPadding,
            )
            AboutUiState.Idle -> Box(modifier = Modifier.fillMaxSize())
            AboutUiState.ApiKeyMissing -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    // The credits card can expand past the viewport.
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
            ) {
                SourceReceipt(credits, facts)
                Text(
                    text = aiString(R.string.ai_no_key),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { context.startActivity(SettingsActivity.intent(context)) },
                    modifier = Modifier.handPointer(),
                ) { Text(stringResource(R.string.np_about_open_settings)) }
            }
            is AboutUiState.Error -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
            ) {
                SourceReceipt(credits, facts)
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onRetryCanonical, modifier = Modifier.handPointer()) { Text(stringResource(R.string.np_about_retry)) }
            }
        }
    }
}

/** Gemini's rows, or none yet while it writes them ([generating]): one content key for the page. */
private data class AboutBody(val entries: List<SongAboutEntry>, val generating: Boolean)

@Composable
private fun ReadyContent(
    entries: List<SongAboutEntry>,
    generating: Boolean,
    credits: LyricCredits?,
    facts: SpineSourceFacts?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    // Scroll-aware fade on the content itself (not the AnimatedContent
    // wrapper): releases at the end of the scroll so the last entry reads
    // crisp above the Ask Gemini bar.
    val scrollState = rememberScrollState()
    // A long-press on a row opens its sheet (manage in the scrapbook, regenerate); none in previews.
    val actions = LocalAboutEntryActions.current
    val regenerating = actions?.regenerating?.collectAsState()?.value.orEmpty()
    val haptics = rememberYoinHaptics()
    var menuFor by remember { mutableStateOf<Pair<SongAboutEntry, String>?>(null) }
    val longPressFor: (SongAboutEntry, String) -> (() -> Unit)? = { row, label ->
        actions?.let {
            {
                haptics.performLongPress()
                menuFor = row to label
            }
        }
    }
    val resources = LocalContext.current.resources
    val labels = remember(resources) { resourceAboutLabels(resources) }
    val rows = remember(entries, credits, facts, labels) { aboutReceiptRows(entries, credits, facts, labels) }
    val reviewLabel = stringResource(R.string.np_about_review)
    val paragraphs = remember(entries, reviewLabel) { aboutParagraphs(entries, reviewLabel) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalEdgeFadeOnScroll(scrollState, bottom = 64.dp)
            .verticalScroll(scrollState)
            .padding(top = 8.dp),
    ) {
        AboutReveal(
            generating = generating,
            placeholder = { AboutWritingPlaceholder(credits = credits, facts = facts) },
        ) {
            Column {
                AboutReceipt(
                    rows = rows,
                    credits = credits,
                    thinking = { it.aboutRef() in regenerating },
                    onLongPress = if (actions == null) {
                        null
                    } else {
                        { row -> row.entry?.let { longPressFor(it, row.label)?.invoke() } }
                    },
                )
                // Nothing at all to show (no credits, facts or answers): say so, instead of a blank page that
                // reads as stuck. Ask below still asks.
                if (rows.isEmpty() && paragraphs.isEmpty()) {
                    Text(
                        text = stringResource(R.string.detail_scrap_about_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 4.dp, vertical = 12.dp)
                            .testTag(AboutEmptyTag),
                    )
                }
                // Gemini's review, its answers and the listener's own entries (written in the scrapbook).
                paragraphs.forEachIndexed { i, paragraph ->
                    if (i > 0) DashedRule(modifier = Modifier.padding(horizontal = 4.dp))
                    AboutParagraphSection(
                        paragraph = paragraph,
                        thinking = paragraph.entry.aboutRef() in regenerating,
                        onLongPress = longPressFor(paragraph.entry, paragraph.label),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(bottomPadding))
    }
    // The song can move on while a row's sheet is open: the sheet goes with its row, so Manage never
    // pairs one song's row with the next song's album.
    val open = menuFor?.takeIf { (row, _) -> entries.any { it.aboutRef() == row.aboutRef() } }
    LaunchedEffect(open == null) { if (open == null) menuFor = null }
    if (actions != null && open != null) {
        AboutEntrySheet(
            entry = open.first,
            label = open.second,
            actions = actions,
            onDismissRequest = { menuFor = null },
        )
    }
}

/** The receipt without Gemini (no key, or it failed): the lyrics' credits and the server's facts. */
@Composable
private fun SourceReceipt(credits: LyricCredits?, facts: SpineSourceFacts?) {
    val resources = LocalContext.current.resources
    val rows = remember(credits, facts, resources) {
        aboutReceiptRows(emptyList(), credits, facts, resourceAboutLabels(resources))
    }
    AboutReceipt(rows = rows, credits = credits, modifier = Modifier.padding(bottom = 12.dp))
}

/** The empty About's line (tests find it by this tag). */
internal const val AboutEmptyTag = "aboutEmpty"

internal fun labelFor(entryKey: String, resources: Resources): String = when (entryKey) {
    SongAboutEntry.CANON_CREATION_TIME -> resources.getString(R.string.np_about_creation_time)
    SongAboutEntry.CANON_CREATION_LOCATION -> resources.getString(R.string.np_about_creation_location)
    SongAboutEntry.CANON_LYRICIST -> resources.getString(R.string.np_about_lyricist)
    SongAboutEntry.CANON_COMPOSER -> resources.getString(R.string.np_about_composer)
    SongAboutEntry.CANON_PRODUCER -> resources.getString(R.string.np_about_producer)
    SongAboutEntry.CANON_REVIEW -> resources.getString(R.string.np_about_review)
    else -> entryKey
}
