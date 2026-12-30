package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.shared.nowplaying.YoinAboutLink
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.AiErrorAction
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.handPointer
import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.component.rememberAboutReducedMotion
import androidx.compose.runtime.snapshotFlow
import com.gpo.yoin.ui.component.text
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.aboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.AboutHandOff
import com.gpo.yoin.ui.component.AboutReveal
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.YoinFilledTonalButton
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
    /**
     * The song on other sites ([YoinAboutLinks], YOI-154, YOI-169): 「Genius ↗」 and the others at the end of the 关于
     * paragraph, only while that paragraph shows. Empty for none (no title, or not a song).
     */
    links: List<YoinAboutLink> = emptyList(),
) {
    val context = LocalContext.current
    // Credits / server facts already in hand: show them while Gemini is
    // still to come or loading, instead of a blank page or a lone spinner.
    // While Gemini writes, the page holds its own footprint (AboutWritingPlaceholder: the receipt and a
    // paragraph as shimmering lines) and its answer draws itself in over it (AboutReveal, owner 51
    // 2026-11-28); loading and ready are one content key, so that is a reveal, not a page crossfade.
    val hasSourceRows = rememberAboutHasSourceRows(credits, facts)
    // About not writing itself: the offer, the writing its tap started and the answer are one piece
    // (AboutRequestFlow), so the button gathers into the indicator where it stands and the answer draws in over it.
    val request = remember { AboutRequestFlow() }
    val inRequest = request.track(aboutUiState)
    val shownState: Any = when {
        inRequest -> AboutOffer(id = request.id, entries = (aboutUiState as? AboutUiState.Ready)?.entries, busy = aboutUiState !is AboutUiState.OnRequest)
        aboutUiState is AboutUiState.Loading -> AboutBody(entries = emptyList(), generating = true)
        aboutUiState is AboutUiState.Idle -> if (hasSourceRows) AboutBody(emptyList(), generating = false) else aboutUiState
        aboutUiState is AboutUiState.Ready -> AboutBody(aboutUiState.entries, generating = false)
        else -> aboutUiState
    }
    AnimatedContent(
        targetState = shownState,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        contentKey = { if (it is AboutOffer) AboutOffer::class to it.id else it::class },
        modifier = modifier,
        label = "aboutContent",
    ) { state ->
        when (state) {
            // The offer and what its tap started: button → indicator → the answer (AboutHandOff).
            is AboutOffer -> AboutHandOff(
                written = state.entries != null,
                offer = {
                    GenerateOffer(
                        busy = state.busy,
                        written = state.entries != null,
                        credits = credits,
                        facts = facts,
                        hasSourceRows = hasSourceRows,
                        bottomPadding = contentBottomPadding,
                        onGenerate = {
                            request.onGenerate()
                            onRetryCanonical()
                        },
                    )
                },
            ) {
                ReadyContent(
                    entries = state.entries.orEmpty(),
                    generating = false,
                    credits = credits,
                    facts = facts,
                    bottomPadding = contentBottomPadding,
                    links = links,
                )
            }
            is AboutBody -> ReadyContent(
                entries = state.entries,
                generating = state.generating,
                credits = credits,
                facts = facts,
                bottomPadding = contentBottomPadding,
                links = links,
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
                    color = roomInk().quiet,
                )
                TextButton(
                    onClick = { context.startActivity(SettingsActivity.intent(context)) },
                    modifier = Modifier.handPointer(),
                    colors = ButtonDefaults.textButtonColors(contentColor = roomInk().accent),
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
                    text = state.chatGpt?.text()?.asString() ?: state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = roomInk().quiet,
                )
                val context = LocalContext.current
                Row {
                    AiErrorAction(
                        problem = state.chatGpt,
                        onRetry = onRetryCanonical,
                        onOpenSettings = { context.startActivity(SettingsActivity.intent(context)) },
                        colors = ButtonDefaults.textButtonColors(contentColor = roomInk().accent),
                        retryToo = true,
                    )
                }
            }
        }
    }
}

/** Gemini's rows, or none yet while it writes them ([generating]): one content key for the page. */
private data class AboutBody(val entries: List<SongAboutEntry>, val generating: Boolean)

/**
 * The offer to generate ([AboutRequestFlow] [id]): [busy] once tapped, [entries] once written. One content key
 * per offer.
 */
private data class AboutOffer(val id: Int, val entries: List<SongAboutEntry>?, val busy: Boolean)

/**
 * About doesn't write itself (Settings › Smart assist › About and Ask): what the lyrics and the server say, then one
 * button in the room left; tapped ([busy]), it gathers into the indicator where it stands.
 */
@Composable
private fun GenerateOffer(
    busy: Boolean,
    written: Boolean,
    credits: LyricCredits?,
    facts: SpineSourceFacts?,
    hasSourceRows: Boolean,
    bottomPadding: Dp,
    onGenerate: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(top = 8.dp, bottom = bottomPadding),
        ) {
            if (hasSourceRows) SourceReceipt(credits, facts)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                AboutGenerateButton(onClick = onGenerate, busy = busy, written = written)
            }
        }
    }
}

@Composable
private fun ReadyContent(
    entries: List<SongAboutEntry>,
    generating: Boolean,
    credits: LyricCredits?,
    facts: SpineSourceFacts?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    links: List<YoinAboutLink> = emptyList(),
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
    // A new answer opens its own room under the review; whatever else changes is simply there.
    val arrivals = remember { AboutArrivals() }
    arrivals.step(entries, paragraphs.map { it.entry.aboutRef() })
    val uriHandler = LocalUriHandler.current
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
                        color = roomInk().quiet,
                        modifier = Modifier
                            .padding(horizontal = 4.dp, vertical = 12.dp)
                            .testTag(AboutEmptyTag),
                    )
                }
                // Gemini's review, its answers and the listener's own entries (written in the scrapbook).
                paragraphs.forEachIndexed { i, paragraph ->
                    val ref = paragraph.entry.aboutRef()
                    // By row, so an older answer moves on with its own text.
                    key(ref) {
                        val arrival = arrivals[ref]
                        if (arrival != null) AboutArrivalEffect(arrival) { arrivals.landed(ref) }
                        Column(modifier = Modifier.aboutArrival(arrival)) {
                            if (i > 0) {
                                // The rule under a first answer comes in with it, not ahead of it.
                                DashedRule(modifier = Modifier.aboutArrivalRule(arrivals.ruleOf(ref)).padding(horizontal = 4.dp))
                            }
                            AboutParagraphSection(
                                paragraph = paragraph,
                                thinking = ref in regenerating,
                                onLongPress = longPressFor(paragraph.entry, paragraph.label),
                                // Only Gemini's 关于, not its answers or the listener's own entries.
                                links = if (paragraph.entry.isReview()) links else emptyList(),
                                onOpenLink = { runCatching { uriHandler.openUri(it.url) } },
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(bottomPadding))
    }
    // The song can move on while a row's sheet is open: the sheet goes with its row, so Manage never
    // pairs one song's row with the next song's album.
    val open = menuFor?.takeIf { (row, _) -> entries.any { it.aboutRef() == row.aboutRef() } }
    LaunchedEffect(open == null) { if (open == null) menuFor = null }
    if (actions != null) {
        SheetPresence(open) { (entry, label) ->
            AboutEntrySheet(
                entry = entry,
                label = label,
                actions = actions,
                onDismissRequest = { menuFor = null },
            )
        }
    }
}

/**
 * About's generate button when it doesn't write itself (51, YOI-146): a tonal pill in the player's own scheme, in
 * its tertiary (the AI's colour role, as the Ask bar), with the sparkle the AI features carry and the scrapbook's
 * words (「让 Gemini 生成」), at an M3 Expressive button size. No line under it.
 *
 * Tapped ([busy]), it gathers into the loading indicator in its own place (51: 「这个按钮点击以后做一个动画汇聚成那个
 * progress indicator」): the label lets go on the fast effects spring while the pill, corners full, closes in on its
 * centre to the indicator's first shape (its circle, at the indicator's own size) on the spatial spring, its fill
 * deepening from the tertiary container to the indicator's tertiary; the indicator then takes over from that very
 * circle (AskMark's hand-off), so the first frame of the indicator IS the gathered pill. Its footprint keeps the
 * pill's height, so nothing around it moves. From the tap TalkBack reads what the writing placeholder reads.
 * Reduced motion: a crossfade to the still circle.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AboutGenerateButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The pill's height: the medium size on the About page, the small one in the compact About's few lines. */
    height: Dp = ButtonDefaults.MediumContainerHeight,
    /** The tap went through and the AI is writing: the pill gathers into the indicator. */
    busy: Boolean = false,
    /** The AI has written it: the indicator shrinks away as the text takes over (AboutHandOff). */
    written: Boolean = false,
) {
    val reduced = rememberAboutReducedMotion()
    val writing = aiString(R.string.ai_writing)
    // The pill's footprint (its touch target where that is taller than the pill): the indicator keeps it.
    val touchTarget = LocalMinimumInteractiveComponentSize.current
    Box(
        modifier = modifier
            .heightIn(min = if (touchTarget.isSpecified) maxOf(height, touchTarget) else height)
            .then(if (busy) Modifier.clearAndSetSemantics { contentDescription = writing } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (reduced) {
            AnimatedContent(
                targetState = busy,
                transitionSpec = {
                    YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(YoinMotionRole.Standard) using null
                },
                contentAlignment = Alignment.Center,
                label = "aboutGenerateReduced",
            ) { gathered ->
                if (gathered) {
                    GenerateMarkCircle()
                } else {
                    GeneratePill(onClick = onClick, height = height, busy = false, gather = null, label = null)
                }
            }
        } else {
            GatheringPill(onClick = onClick, height = height, busy = busy, written = written)
        }
    }
}

/** The pill and the indicator it gathers into, as one piece (see [AboutGenerateButton]). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GatheringPill(onClick: () -> Unit, height: Dp, busy: Boolean, written: Boolean) {
    // 0: the pill; 1: gathered into the indicator's circle.
    val gather = remember { Animatable(if (busy) 1f else 0f) }
    // The label's alpha: gone well before the pill is a circle.
    val label = remember { Animatable(if (busy) 0f else 1f) }
    // The indicator has taken over from the gathered pill.
    var spinning by remember { mutableStateOf(busy) }
    val spatial = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val effects = YoinMotion.fastEffectsSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(busy) {
        if (busy) {
            coroutineScope {
                launch { label.animateTo(0f, effects) }
                launch { gather.animateTo(1f, spatial) }
                // The indicator takes over once the pill is its circle to the eye, not after the spring's tail,
                // so the circle never stands still between the two.
                snapshotFlow { gather.value }.first { it >= GatheredAt }
                spinning = true
            }
        } else {
            spinning = false
            coroutineScope {
                launch { label.animateTo(1f, effects) }
                gather.animateTo(0f, spatial)
            }
        }
    }
    // The text has come: the indicator shrinks away where it turned (AboutHandOff fades it with its page).
    val leave = remember { Animatable(if (written) 1f else 0f) }
    val leaveSpec = YoinMotion.fastSpatialSpec<Float>(YoinMotionRole.Standard)
    LaunchedEffect(written) { leave.animateTo(if (written) 1f else 0f, leaveSpec) }
    if (spinning) {
        Box(
            modifier = Modifier
                .size(GenerateMarkSize)
                .graphicsLayer {
                    val gone = leave.value.coerceIn(0f, 1f)
                    scaleX = 1f - gone * (1f - GeneratedScale)
                    scaleY = scaleX
                },
            contentAlignment = Alignment.Center,
        ) {
            LoadingIndicator(
                color = MaterialTheme.colorScheme.tertiary,
                polygons = AskMarkPolygons,
                // Unbounded: the indicator's box is larger than the circle it starts as.
                modifier = Modifier
                    .wrapContentSize(unbounded = true)
                    .size(GenerateIndicatorBox),
            )
        }
    } else {
        GeneratePill(onClick = onClick, height = height, busy = busy, gather = gather, label = label)
    }
}

/**
 * The pill itself. [gather] (when given) closes it in on its centre to [GenerateMarkSize] and deepens its fill to
 * the indicator's tertiary; [label] is its content's alpha.
 */
@Composable
private fun GeneratePill(
    onClick: () -> Unit,
    height: Dp,
    busy: Boolean,
    gather: Animatable<Float, *>?,
    label: Animatable<Float, *>?,
) {
    val haptics = rememberYoinHaptics()
    val scheme = MaterialTheme.colorScheme
    val toCircle = gather?.value?.coerceIn(0f, 1f) ?: 0f
    // The pill's own size, taken while it rests, for the gather to start from.
    val rest = remember { intArrayOf(0, 0) }
    YoinFilledTonalButton(
        onClick = {
            if (!busy) {
                haptics.performClick()
                onClick()
            }
        },
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = lerp(scheme.tertiaryContainer, scheme.tertiary, toCircle),
            contentColor = scheme.onTertiaryContainer,
        ),
        contentPadding = ButtonDefaults.contentPaddingFor(height),
        modifier = Modifier
            .then(
                if (gather == null) {
                    Modifier
                } else {
                    Modifier.layout { measurable, constraints ->
                        val f = gather.value.coerceIn(0f, 1f)
                        if (f == 0f) {
                            val placeable = measurable.measure(constraints)
                            rest[0] = placeable.width
                            rest[1] = placeable.height
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        } else {
                            // From the pill as drawn (its layout may be the taller touch target) to the circle;
                            // the layout keeps the resting height, so nothing around it moves.
                            val circle = GenerateMarkSize.roundToPx()
                            val restHeight = rest[1].takeIf { it > 0 } ?: height.roundToPx()
                            val width = lerp(rest[0].takeIf { it > 0 } ?: circle, circle, f)
                            val pillHeight = lerp(height.roundToPx().coerceAtMost(restHeight), circle, f)
                            val placeable = measurable.measure(Constraints.fixed(width, pillHeight))
                            layout(width, restHeight) { placeable.place(0, (restHeight - pillHeight) / 2) }
                        }
                    }
                },
            )
            .heightIn(min = height)
            .testTag(AboutGenerateTag)
            .handPointer(),
    ) {
        // Measured at its own size whatever the pill has left, so it stays centred while the pill closes over it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .graphicsLayer { alpha = label?.value?.coerceIn(0f, 1f) ?: 1f },
        ) {
            Icon(
                imageVector = YoinSymbols.Sparkle,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
            )
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
            Text(text = aiString(R.string.ai_generate_with), style = ButtonDefaults.textStyleFor(height), maxLines = 1)
        }
    }
}

/** The indicator's first shape, standing still (reduced motion keeps no indicator turning). */
@Composable
private fun GenerateMarkCircle() {
    Box(
        modifier = Modifier
            .size(GenerateMarkSize)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.tertiary),
    )
}

/** How small the indicator gets as it lets go of the page to the text. */
private const val GeneratedScale = 0.4f

/** How far the pill has gathered when the indicator takes over (the last ~1dp of width left to close). */
private const val GatheredAt = 0.99f

/** The generate button's indicator: the official LoadingIndicator at its own size, AskMark's shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val GenerateIndicatorBox = LoadingIndicatorDefaults.ContainerWidth

/** The circle the pill gathers into: the indicator's first shape, exactly as large as the indicator draws it. */
private val GenerateMarkSize = GenerateIndicatorBox * loadingIndicatorShapeFraction(AskMarkPolygons)

/** About's generate button (tests find it by this tag). */
internal const val AboutGenerateTag = "aboutGenerate"

/**
 * Which About states belong to one tap of the generate button (51, YOI-146), so the About surfaces show them as one
 * piece: the offer, the writing that tap started (the button gathered into the indicator in its own place) and what
 * it wrote (taking over from it in [AboutHandOff]). Anything else (the song moving on, no key, an error) leaves the
 * piece and changes state as before. [id] changes each time the offer comes up anew, for a content key per offer.
 * Read during composition; [track] answers the same for the same state.
 */
internal class AboutRequestFlow {
    var id = 0
        private set
    private var last: AboutUiState? = null
    private var inFlow = false
    private var tapped = false

    /** The generate button was tapped. */
    fun onGenerate() {
        tapped = true
    }

    /** Whether [state] is part of the current offer and what its tap started. */
    fun track(state: AboutUiState): Boolean {
        if (state == last) return inFlow
        last = state
        inFlow = when (state) {
            AboutUiState.OnRequest -> {
                id++
                tapped = false
                true
            }
            AboutUiState.Loading, is AboutUiState.Ready -> inFlow && tapped
            else -> false
        }
        return inFlow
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

private fun SongAboutEntry.isReview(): Boolean =
    kind == SongAboutEntry.KIND_CANONICAL && entryKey == SongAboutEntry.CANON_REVIEW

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
