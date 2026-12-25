package com.gpo.yoin.desktop.pages

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.desktopClickable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AlbumScoreKind
import com.gpo.yoin.desktop.data.memories.MacMemories
import com.gpo.yoin.desktop.data.memories.MacMemory
import com.gpo.yoin.desktop.data.memories.MemoryDates
import com.gpo.yoin.desktop.data.memories.MemoryExcerpt
import com.gpo.yoin.desktop.data.memories.MemoryExcerptCandidate
import com.gpo.yoin.desktop.data.memories.MemoryExcerptSize
import com.gpo.yoin.desktop.data.memories.MemoryProseLanguage
import com.gpo.yoin.desktop.data.memories.MemoryTitleKind
import com.gpo.yoin.desktop.data.memories.MemoryWriting
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.rememberBackdropColors
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.mem_album_fallback
import com.gpo.yoin.desktop.res.mem_card_diary
import com.gpo.yoin.desktop.res.mem_card_excerpt_quote
import com.gpo.yoin.desktop.res.mem_card_go_album
import com.gpo.yoin.desktop.res.mem_cd_close_diary
import com.gpo.yoin.desktop.res.mem_cd_edit_title
import com.gpo.yoin.desktop.res.mem_cd_emblem_album
import com.gpo.yoin.desktop.res.mem_cd_emblem_average
import com.gpo.yoin.desktop.res.mem_cd_emblem_unrated
import com.gpo.yoin.desktop.res.mem_cd_page
import com.gpo.yoin.desktop.res.mem_cd_title_field
import com.gpo.yoin.desktop.res.mem_emblem_average
import com.gpo.yoin.desktop.res.mem_emblem_unrated
import com.gpo.yoin.desktop.res.mem_empty_title
import com.gpo.yoin.desktop.res.mem_error_load
import com.gpo.yoin.desktop.res.mem_footer_days_since
import com.gpo.yoin.desktop.res.mem_footer_plays
import com.gpo.yoin.desktop.res.mem_next_deck
import com.gpo.yoin.desktop.res.mem_other_profile_from
import com.gpo.yoin.desktop.res.mem_prev_deck
import com.gpo.yoin.desktop.res.mem_retry
import com.gpo.yoin.desktop.res.mem_cd_write_review
import com.gpo.yoin.desktop.res.mem_review_placeholder
import com.gpo.yoin.desktop.res.mem_review_today
import com.gpo.yoin.desktop.res.mem_switch_body_album
import com.gpo.yoin.desktop.res.mem_switch_confirm_album
import com.gpo.yoin.desktop.res.mem_switch_title
import com.gpo.yoin.desktop.res.mem_title_cancel
import com.gpo.yoin.desktop.res.mem_title_restore_ai
import com.gpo.yoin.desktop.res.mem_title_save
import com.gpo.yoin.desktop.res.mem_topbar_last_heard
import com.gpo.yoin.desktop.res.mem_topbar_memories
import com.gpo.yoin.desktop.res.memory_ledger_title
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.shell.KeyLayerEffect
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.LocalMainWidth
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.Tip
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.focusRing
import com.gpo.yoin.desktop.shell.itemMenu
import com.gpo.yoin.desktop.shell.lerpTo
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.symbols.YoinSymbols
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Memories page. */
object MemoriesTags {
    const val PAGE = "memories"
    const val TITLE = "memories.title"
    const val TITLE_FIELD = "memories.title.field"
    const val TITLE_SAVE = "memories.title.save"
    const val TITLE_CANCEL = "memories.title.cancel"
    const val TITLE_RESTORE = "memories.title.restore"
    const val DIARY = "memories.diary"
    const val DIARY_KEY = "memories.diary.key"
    const val GROOVE = "memories.groove"
    const val REVIEW_PAGE = "memories.review.page"
    const val REVIEW_WRITE = "memories.review.write"
    const val REVIEW_FIELD = "memories.review.field"
    const val REVIEW_SAVE = "memories.review.save"
    const val REVIEW_CANCEL = "memories.review.cancel"
    const val GO_ALBUM = "memories.goAlbum"
    const val NEXT = "memories.next"
    const val PREV = "memories.prev"
    const val LEDGER = "memories.ledger"
    const val EXCERPT = "memories.excerpt"
    fun dot(i: Int) = "memories.dot.$i"
}

/** The language Yoin's dates on these pages are written in: the app's (Android's string tables are EN / ZH). */
fun appProseLanguage(): MemoryProseLanguage = if (Locale.getDefault().language == "zh") MemoryProseLanguage.ZH else MemoryProseLanguage.EN

/** "Jul 26" / "7月26日" (Memories' one date grammar, MemoryDates). */
fun memoryDay(at: Long, app: YoinApp): String {
    val day = MemoryDates.localDate(at, app.zone)
    val today = MemoryDates.localDate(app.clock(), app.zone)
    return if (appProseLanguage() == MemoryProseLanguage.ZH) MemoryDates.dayZh(day, today) else MemoryDates.day(day, today)
}

/** A diary header's date, always with the year ("Nov 8, 2025" / "2025年11月8日"). */
private fun memoryDayWithYear(at: Long, app: YoinApp): String {
    val day = MemoryDates.localDate(at, app.zone)
    return if (appProseLanguage() == MemoryProseLanguage.ZH) "${day.year}年${day.monthValue}月${day.dayOfMonth}日" else MemoryDates.dayWithYear(day)
}

/**
 * Memories (Mac 0.8 WP16; Android `MemoriesScreen`): one album Memory at a time from a deck of six, Android's card — the
 * cover with its score seal, the title (yours, else the phone's AI title, else the album's name; a click edits it), the
 * album, the excerpt of your words — and its diary. A wide main column lays card and diary side by side (Android's
 * spread); a narrow one shows the card, and Diary turns it to the diary. The dots and ‹ › move through the deck; past its
 * ends a new deck is dealt (Android's pull past the last card). Another account's Memory is read only and opening its
 * album switches accounts first, as on the phone.
 */
@Composable
fun MemoriesPage(app: YoinApp, route: Route.Memories) {
    val state = app.memories
    val store by app.store.data.collectAsState()
    LaunchedEffect(route.focus, app.libraryEpoch) {
        state.open(route.focus)
        state.follow()
    }
    val mainW = LocalMainWidth.current
    val spread = mainW >= SPREAD_WIDTH
    val language = remember { appProseLanguage() }
    val deck = state.deck
    val page = state.page.coerceIn(0, (deck.size - 1).coerceAtLeast(0))
    val memory = deck.getOrNull(page)?.let { key -> remember(store, key, state.pool) { state.resolve(store, key, language) } }
    var diaryOpen by remember(deck.getOrNull(page)) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag(MemoriesTags.PAGE)) {
        MemoriesTopBar(app, memory, deck, page)
        when {
            state.pool == null && state.failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.mem_error_load), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val scope = rememberCoroutineScope()
                    Text(
                        stringResource(Res.string.mem_retry), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 8.dp).clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand)
                            .clickable { scope.launchOpen(app, route.focus) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            state.pool == null -> LoadingState()
            deck.isEmpty() || memory == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.mem_empty_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> AnimatedContent(
                targetState = memory.key to page,
                transitionSpec = {
                    val forward = if (initialState.first == targetState.first) true else targetState.second >= initialState.second && state.dealtForward ||
                        targetState.second > initialState.second
                    val dir = if (forward) 1 else -1
                    // The desktop (and Reduce motion) swaps the entry where it is: no slide.
                    fun shift(width: Int): Int = YoinMotion.offsetFrom(width / 10f * dir).toInt()
                    (slideInHorizontally(YoinMotion.spatialSpring()) { shift(it) } + fadeIn(YoinMotion.defaultEffectsSpec()))
                        .togetherWith(slideOutHorizontally(YoinMotion.spatialSpring()) { -shift(it) } + fadeOut(YoinMotion.fastEffectsSpec()))
                },
                contentKey = { it.first },
                modifier = Modifier.fillMaxSize(),
            ) { (key, _) ->
                val m = remember(store, key, state.pool) { state.resolve(store, key, language) } ?: return@AnimatedContent
                if (spread) {
                    // Card and diary scroll as one page under one scroll bar (not a bar per column).
                    val spreadScroll = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxSize().verticalScroll(spreadScroll).padding(start = 32.dp, end = 32.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(40.dp),
                        ) {
                            Box(Modifier.weight(1f)) { MemoryCard(app, m, spread = true, onDiary = {}, ownScroll = false) }
                            Box(Modifier.weight(1f)) { MemoryDiary(app, m, header = false, onClose = {}, ownScroll = false) }
                        }
                        PageScrollbar(spreadScroll)
                    }
                } else {
                    AnimatedContent(
                        diaryOpen,
                        transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()).togetherWith(fadeOut(YoinMotion.fastEffectsSpec())) },
                        modifier = Modifier.fillMaxSize(),
                    ) { open ->
                        Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = 520.dp).fillMaxHeight()) {
                                if (open) MemoryDiary(app, m, header = true, onClose = { diaryOpen = false })
                                else MemoryCard(app, m, spread = false, onDiary = { diaryOpen = true })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Main-column width from which card and diary sit side by side (Android's Spread tier, 900). */
const val SPREAD_WIDTH = 900f

private fun kotlinx.coroutines.CoroutineScope.launchOpen(app: YoinApp, focus: String?) {
    launch { app.memories.open(focus, force = true) }
}

/** Opens [m]'s album, asking first when it is another account's (Android `MemorySwitchNotice`). */
fun openMemoryAlbum(app: YoinApp, m: MacMemory) {
    app.memories.openAlbum(m) { confirm ->
        app.launch {
            app.dialog = ConfirmSpec(
                title = getString(Res.string.mem_switch_title, m.otherAccount.orEmpty()),
                body = getString(Res.string.mem_switch_body_album, m.albumName),
                confirm = getString(Res.string.mem_switch_confirm_album),
                cancel = getString(Res.string.dialog_cancel),
                icon = YoinSymbols.Album,
                objectTitle = m.albumName,
                objectSubtitle = m.artist,
                onConfirm = confirm,
            )
        }
    }
}

/** A line of text joining or leaving a column. */
private fun lineEnter(): EnterTransition = expandVertically(YoinMotion.spatialSpring()) + fadeIn(YoinMotion.defaultEffectsSpec())

private fun lineExit(): ExitTransition = shrinkVertically(YoinMotion.spatialSpring()) + fadeOut(YoinMotion.fastEffectsSpec())

@Composable
private fun MemoriesTopBar(app: YoinApp, memory: MacMemory?, deck: List<String>, page: Int) {
    val state = app.memories
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(Res.string.mem_topbar_memories), color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = GoogleSansFlexRoundedDisplay, fontWeight = FontWeight.SemiBold),
            )
            val heard = memory?.lastHeardAt
            AnimatedVisibility(heard != null, enter = lineEnter(), exit = lineExit()) {
                Text(
                    stringResource(Res.string.mem_topbar_last_heard, heard?.let { memoryDay(it, app) }.orEmpty()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (deck.size > 1) {
            val store by app.store.data.collectAsState()
            val language = remember { appProseLanguage() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                deck.forEachIndexed { i, key ->
                    val m = remember(store, key, state.pool) { state.resolve(store, key, language) }
                    PageDot(app, m, i, deck.size, i == page) { state.page = i }
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        val more = (state.pool?.size ?: 0) > deck.size
        RoundKey(
            YoinSymbols.ChevronLeft, stringResource(if (page == 0) Res.string.mem_prev_deck else Res.string.nav_back),
            { if (page > 0) state.page = page - 1 else state.deal(forward = false) },
            modifier = Modifier.testTag(MemoriesTags.PREV), enabled = page > 0 || more, size = 36.dp,
        )
        RoundKey(
            YoinSymbols.ChevronRight, stringResource(Res.string.mem_next_deck),
            { if (page < deck.lastIndex) state.page = page + 1 else state.deal(forward = true) },
            modifier = Modifier.testTag(MemoriesTags.NEXT), enabled = page < deck.lastIndex || more, size = 36.dp,
        )
        Spacer(Modifier.width(8.dp))
        TonalPill(stringResource(Res.string.memory_ledger_title), YoinSymbols.Calendar, Modifier.testTag(MemoriesTags.LEDGER)) { app.nav.go(Route.MemoryLedger) }
    }
}

/** A page dot in the album's colour (Android's top-bar dots): the current one larger and opaque. */
@Composable
private fun PageDot(app: YoinApp, m: MacMemory?, i: Int, count: Int, current: Boolean, onClick: () -> Unit) {
    val colors = rememberBackdropColors(m?.let { app.memories.coverUrl(it, 120) })
    val size by animateDpAsState(if (current) 12.dp else 7.dp, YoinMotion.fastSpatialSpring())
    val label = stringResource(Res.string.mem_cd_page, i + 1, count, m?.title?.text.orEmpty())
    Box(
        Modifier.size(width = 18.dp, height = 32.dp).testTag(MemoriesTags.dot(i)).pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Tab, onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(colors.baseColor.copy(alpha = if (current) 1f else 0.5f)))
    }
}

/** A tonal pill key with an icon (Memories' Diary / Go to album / All Memories). */
@Composable
fun TonalPill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer, badge: Int? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(if (hovered) lerpTo(container, content, 0.08f) else container, YoinMotion.fastEffectsSpec())
    Row(
        modifier.height(40.dp).clip(YoinShapeTokens.Full).background(bg).focusRing(YoinShapeTokens.Full).hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand).clickable(source, null, role = Role.Button, onClick = onClick)
            .padding(start = if (icon != null) 14.dp else 18.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = content)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
        if (badge != null && badge > 0) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(CircleShape).background(content.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text("$badge", style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = content)
            }
        }
    }
}

/**
 * The card (Android `MemoryCardFace`): the cover with the score seal on its corner, the title, the album (when the title
 * isn't it), artist · year, the excerpt of your words, Diary (narrow) and Go to album, and "From <account>".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoryCard(app: YoinApp, m: MacMemory, spread: Boolean, onDiary: () -> Unit, ownScroll: Boolean = true) {
    val cover = app.memories.coverUrl(m)
    val colors = rememberBackdropColors(cover)
    val labels = menuLabels()
    val scope = rememberCoroutineScope()
    val item = app.memories.item(m)
    val pageScroll = rememberScrollState()
    Box(if (ownScroll) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
    Column(if (ownScroll) Modifier.fillMaxSize().verticalScroll(pageScroll) else Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf(maxWidth - 40.dp, if (spread) 340.dp else 300.dp).coerceAtLeast(160.dp)
            Box(Modifier.padding(top = 8.dp, bottom = 22.dp)) {
                CoverImage(
                    cover,
                    Modifier.size(side).then(
                        if (item != null) Modifier.contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, item, scope) } else Modifier,
                    ).clip(YoinArtworkShapes.Cover).desktopClickable { openMemoryAlbum(app, m) },
                    YoinArtworkShapes.Cover, requestSize = 600.dp, fallbackIcon = YoinSymbols.Album,
                )
                MemorySeal(m, Modifier.offset(x = side - 52.dp, y = side - 56.dp), size = if (spread) 84.dp else 76.dp)
            }
        }
        MemoryTitleEditor(app, m, cardTitleStyle(m.title.kind, spread))
        AnimatedVisibility(m.title.kind != MemoryTitleKind.ALBUM, enter = lineEnter(), exit = lineExit()) {
            Text(
                m.albumName, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = GoogleSansFlex, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        ArtistYear(m, Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(24.dp))
        MemoryExcerptView(m, capped = !spread, ink = colors.baseColor)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!spread) {
                TonalPill(stringResource(Res.string.mem_card_diary), YoinSymbols.Note, Modifier.testTag(MemoriesTags.DIARY_KEY).semantics { contentDescription = "" }, badge = m.noteCount, onClick = onDiary)
            }
            TonalPill(
                stringResource(Res.string.mem_card_go_album), null, Modifier.testTag(MemoriesTags.GO_ALBUM),
                container = colors.baseColor, content = onTone(colors.baseColor),
            ) { openMemoryAlbum(app, m) }
        }
        m.otherAccount?.let { FromLine(it, Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(24.dp))
    }
    if (ownScroll) PageScrollbar(pageScroll)
    }
}

/** "From <account>" under another account's Memory (Android `MemoryOtherProfileLine`). */
@Composable
private fun FromLine(account: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.Person, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f))
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(Res.string.mem_other_profile_from, account), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}

@Composable
private fun ArtistYear(m: MacMemory, modifier: Modifier = Modifier) {
    val v = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        when {
            m.artist == null && m.year == null -> Text(stringResource(Res.string.mem_album_fallback), style = MaterialTheme.typography.bodyMedium, color = v)
            else -> {
                m.artist?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = v, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                m.year?.let { Text((if (m.artist != null) "  " else "") + it, style = MaterialTheme.typography.bodyMedium, color = v.copy(alpha = 0.6f)) }
            }
        }
    }
}

/** The title's look (Android `cardTitleStyle`): your title and the AI's in the serif, the album name in Google Sans Flex. */
private fun cardTitleStyle(kind: MemoryTitleKind, spread: Boolean): TextStyle {
    val serif = kind == MemoryTitleKind.USER || kind == MemoryTitleKind.AI
    return TextStyle(
        fontFamily = if (serif) FontFamily.Serif else null,
        fontWeight = FontWeight.SemiBold,
        fontSize = if (spread) 30.sp else 26.sp,
        lineHeight = if (spread) 38.sp else 34.sp,
    )
}

/**
 * The score seal on the cover's corner (Android's groove emblem, here the Mac's 12-sided cookie as on the album page):
 * your album score in the primary container, the songs' average in the secondary one with "Avg." under it, or the dashed
 * mould with "Unrated".
 */
@Composable
fun MemorySeal(m: MacMemory, modifier: Modifier = Modifier, size: Dp = 76.dp) {
    val label = when (m.scoreKind) {
        AlbumScoreKind.USER_RATING -> stringResource(Res.string.mem_cd_emblem_album, MemoryScoreText(m.score))
        AlbumScoreKind.AVERAGE -> stringResource(Res.string.mem_cd_emblem_average, MemoryScoreText(m.score))
        AlbumScoreKind.NONE -> stringResource(Res.string.mem_cd_emblem_unrated)
    }
    Column(modifier.semantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        val grooves = m.totalTracks.coerceAtMost(MAX_GROOVES)
        val rated = if (m.totalTracks == 0) 0 else (m.ratedTracks * grooves + m.totalTracks - 1) / m.totalTracks
        val ink = MaterialTheme.colorScheme.primary
        val faint = MaterialTheme.colorScheme.outline
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                .testTag(MemoriesTags.GROOVE)
                .drawBehind { drawGrooves(grooves, rated, ink, faint) }
                .padding(if (grooves > 0) size * GROOVE_SHARE else 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            ScoreCookie(m.score, size = if (grooves > 0) size - size * GROOVE_SHARE * 2 else size - 8.dp, average = m.scoreKind == AlbumScoreKind.AVERAGE)
        }
        val caption = when (m.scoreKind) {
            AlbumScoreKind.AVERAGE -> stringResource(Res.string.mem_emblem_average)
            AlbumScoreKind.NONE -> stringResource(Res.string.mem_emblem_unrated)
            AlbumScoreKind.USER_RATING -> null
        }
        caption?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** The groove medal's rings take the seal's edge, this share of its size on each side; at most [MAX_GROOVES] rings. */
private const val GROOVE_SHARE = 0.17f
private const val MAX_GROOVES = 12

/**
 * The groove medal (Android's Groove emblem, simplified for the Mac): one ring per song around the score, like a
 * record's grooves; the songs you scored are cut solid, the rest a dotted line. A long album's songs share the rings
 * (at most [MAX_GROOVES]); the rings scored are the share of songs scored. Android's award ceremony (tilt, haptics) has
 * no Mac counterpart.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGrooves(count: Int, rated: Int, ink: Color, faint: Color) {
    if (count <= 0) return
    val outer = size.minDimension / 2f - 1.5f
    val inner = size.minDimension / 2f * (1f - GROOVE_SHARE * 2f) + 1.5f
    val step = (outer - inner) / count
    val stroke = (step * 0.55f).coerceIn(0.8f, 2.6f)
    for (i in 0 until count) {
        val r = outer - step * (i + 0.5f)
        val cut = i < rated
        drawCircle(
            color = if (cut) ink else faint.copy(alpha = 0.7f),
            radius = r,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                pathEffect = if (cut) null else androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(stroke, stroke * 2.2f)),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            ),
        )
    }
}

private fun MemoryScoreText(score: Float?): String = score?.let { com.gpo.yoin.desktop.data.memories.MemoryScores.text(it) }.orEmpty()

/**
 * The excerpt (Android `MemoryCardFace`'s excerpt slot): the first candidate whose quote fits five lines at this width —
 * whole sentences of your review, else a song note — with its signature ("Your review · Jul 26", "Your note · Night Ferry
 * 0:52"); the last candidate is the signature alone, so no words are ever cut.
 */
@Composable
private fun MemoryExcerptView(m: MacMemory, capped: Boolean, ink: Color) {
    val candidates = if (capped) m.excerptsCapped else m.excerpts
    if (candidates.isEmpty()) {
        // No review and no song notes: Yoin's paragraph speaks on the card (Android's card stays empty; the Mac's spread
        // has no other place for it on the left page).
        return
    }
    val measurer = rememberTextMeasurer()
    val quoteFmt = stringResource(Res.string.mem_card_excerpt_quote, "%s")
    BoxWithConstraints(Modifier.fillMaxWidth().testTag(MemoriesTags.EXCERPT)) {
        val width = constraints.maxWidth
        val chosen = remember(candidates, width) {
            candidates.firstOrNull { c ->
                val text = c.text ?: return@firstOrNull true
                val r = measurer.measure(quoteFmt.replace("%s", text), excerptStyle(c), constraints = Constraints(maxWidth = width), maxLines = 5)
                !r.hasVisualOverflow
            } ?: candidates.last()
        }
        Column {
            chosen.text?.let {
                Text(quoteFmt.replace("%s", it), style = excerptStyle(chosen), color = MaterialTheme.colorScheme.onSurface)
            }
            chosen.attribution.detail?.let { detail ->
                if (chosen.text != null) Spacer(Modifier.height(10.dp))
                Text(detail, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun excerptStyle(c: MemoryExcerptCandidate): TextStyle = when (c.size) {
    MemoryExcerptSize.SHORT -> TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium)
    MemoryExcerptSize.MEDIUM -> TextStyle(fontSize = 17.sp, lineHeight = 25.sp)
    MemoryExcerptSize.LONG -> TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
}

/**
 * The title, edited in place (Android `MemoryTitleEditor`): a click on it (your own Memory only) turns it into a field
 * in the same type — seeded with the shown title, or empty with Yoin's (or the album's) name as the placeholder when the
 * album's name stands in; one line, 80 characters. Under it, Restore AI title (your title over one of Yoin's), Cancel
 * and Save. Return saves, Esc cancels; the same words change nothing, an emptied field restores Yoin's title.
 */
@Composable
fun MemoryTitleEditor(app: YoinApp, m: MacMemory, style: TextStyle) {
    val editable = m.otherAccount == null
    var editing by remember(m.key) { mutableStateOf(false) }
    val seed = if (m.title.kind == MemoryTitleKind.ALBUM) "" else m.title.text
    var draft by remember(m.key, editing) { mutableStateOf(TextFieldValue(seed, androidx.compose.ui.text.TextRange(seed.length))) }
    val focus = remember { FocusRequester() }
    fun close(save: Boolean) {
        if (save) {
            when (val e = MacMemories.titleEdit(draft.text, seed, m.title.user != null)) {
                MacMemories.TitleEdit.Unchanged -> Unit
                MacMemories.TitleEdit.Restore -> app.memories.setTitle(m, null)
                is MacMemories.TitleEdit.Save -> app.memories.setTitle(m, e.title)
            }
        }
        editing = false
        app.typing = false
    }
    KeyLayerEffect(app, enabled = editing) { k ->
        when (k.key) {
            com.gpo.yoin.desktop.app.PopKey.ENTER, com.gpo.yoin.desktop.app.PopKey.CMD_ENTER -> { close(save = true); true }
            com.gpo.yoin.desktop.app.PopKey.ESCAPE -> { close(save = false); true }
            else -> false
        }
    }
    if (!editing) {
        val label = stringResource(Res.string.mem_cd_edit_title)
        Tip(label, enabled = editable) {
            Text(
                m.title.text, color = MaterialTheme.colorScheme.onSurface, style = style,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(MemoriesTags.TITLE).then(
                    if (editable) Modifier.clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Text).clickable(onClickLabel = label) { editing = true }
                    else Modifier,
                ),
            )
        }
        return
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val c = MaterialTheme.colorScheme
    val fieldLabel = stringResource(Res.string.mem_cd_title_field)
    Column {
        Box {
            if (draft.text.isEmpty()) {
                Text(m.title.generated ?: m.albumName, style = style, color = c.onSurface.copy(alpha = 0.7f * 0.6f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                draft,
                { v -> draft = v.copy(text = MacMemories.oneLine(v.text)) },
                singleLine = true,
                textStyle = style.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { close(save = true) }),
                modifier = Modifier.fillMaxWidth().testTag(MemoriesTags.TITLE_FIELD).focusRequester(focus)
                    .onFocusChanged { app.typing = it.isFocused }
                    .semantics { contentDescription = fieldLabel },
            )
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (m.title.canRestoreGenerated) {
                SmallTextKey(stringResource(Res.string.mem_title_restore_ai), Modifier.testTag(MemoriesTags.TITLE_RESTORE)) {
                    app.memories.setTitle(m, null)
                    editing = false
                    app.typing = false
                }
            }
            Spacer(Modifier.weight(1f))
            SmallTextKey(stringResource(Res.string.mem_title_cancel), Modifier.testTag(MemoriesTags.TITLE_CANCEL)) { close(save = false) }
            Spacer(Modifier.width(6.dp))
            TonalPill(stringResource(Res.string.mem_title_save), null, Modifier.testTag(MemoriesTags.TITLE_SAVE), container = c.primary, content = c.onPrimary) { close(save = true) }
        }
    }
}

@Composable
private fun SmallTextKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.clip(YoinShapeTokens.Full).focusRing(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/**
 * The diary (Android `MemoryDiary`): the title with the seal, Yoin's paragraph while there's no review, your review
 * under its date, then the liner — album notes, oldest first, and the songs you scored or wrote on in album order with
 * their notes (a click plays from there) — and the foot: plays and days since you first heard it, Go to album.
 */
@Composable
private fun MemoryDiary(app: YoinApp, m: MacMemory, header: Boolean, onClose: () -> Unit, ownScroll: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val cover = app.memories.coverUrl(m, 120)
    val colors = rememberBackdropColors(cover)
    val pageScroll = rememberScrollState()
    Box(if (ownScroll) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
    Column(if (ownScroll) Modifier.fillMaxSize().testTag(MemoriesTags.DIARY).verticalScroll(pageScroll) else Modifier.fillMaxWidth().testTag(MemoriesTags.DIARY)) {
        if (header) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClickLabel = stringResource(Res.string.mem_cd_close_diary), onClick = onClose).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(cover, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(m.albumName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ArtistYear(m)
                }
                Icon(YoinSymbols.ChevronDown, stringResource(Res.string.mem_cd_close_diary), Modifier.size(20.dp), tint = c.onSurfaceVariant)
            }
            Spacer(Modifier.height(20.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) {
                if (header) MemoryTitleEditor(app, m, cardTitleStyle(m.title.kind, false).copy(fontSize = 24.sp, lineHeight = 32.sp))
                else Text(m.albumName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (header) MemorySeal(m, Modifier.padding(start = 12.dp), size = 48.dp)
        }
        Spacer(Modifier.height(18.dp))
        if (m.review == null) {
            m.paragraph?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 27.sp), color = c.onSurfaceVariant)
                Spacer(Modifier.height(22.dp))
            }
            // Android's blank "Today" page: your own Memory's review is written here, in the diary.
            if (m.otherAccount == null) {
                DiaryReviewWriter(app, m, colors.baseColor)
                Spacer(Modifier.height(22.dp))
            }
        } else {
            DiaryEntryHead(memoryDayWithYear(m.review.writtenAt, app), colors.baseColor)
            val big = m.review.text.length <= 16
            Text(
                com.gpo.yoin.shared.notes.NoteMarkup.plainText(m.review.text),
                style = TextStyle(fontFamily = FontFamily.Serif, fontSize = if (big) 26.sp else 18.sp, lineHeight = if (big) 34.sp else 28.sp),
                color = c.onSurface,
            )
            Spacer(Modifier.height(22.dp))
        }
        m.diaryAlbumNotes.forEach { n ->
            Column(Modifier.padding(vertical = 8.dp)) {
                DiaryEntryHead(memoryDayWithYear(n.writtenAt, app), colors.baseColor)
                Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(n.text), style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 27.sp), color = c.onSurface)
            }
        }
        val playable = m.otherAccount == null && m.songs.isNotEmpty() && app.library.value?.source == m.ref.source
        m.diaryTracks.forEach { row ->
            Column(Modifier.padding(top = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                        .then(if (playable) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { app.play(m.songs, row.track.playbackIndex) } else Modifier)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${row.track.number}", style = MaterialTheme.typography.labelLarge.withTabularFigures(), color = c.onSurfaceVariant, modifier = Modifier.width(32.dp))
                    Text(row.track.title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    row.track.rating?.let { ScoreCookie(it, size = 32.dp) }
                }
                row.notes.forEach { n ->
                    Row(Modifier.padding(start = 40.dp, end = 8.dp, bottom = 8.dp)) {
                        n.positionMs?.let {
                            Text(MemoryExcerpt.anchorTime(it), style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = inkOf(colors.baseColor), modifier = Modifier.padding(end = 10.dp, top = 3.dp))
                        }
                        Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(n.text), style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 16.sp, lineHeight = 25.sp), color = c.onSurface)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        val plays = m.plays
        val first = m.firstHeardAt
        if (plays != null && first != null) {
            val days = MemoryDates.daysBetween(MemoryDates.localDate(first, app.zone), MemoryDates.localDate(app.clock(), app.zone)).coerceAtLeast(0)
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                FootStat("$plays", pluralStringResource(Res.plurals.mem_footer_plays, plays))
                FootStat("$days", pluralStringResource(Res.plurals.mem_footer_days_since, days, memoryDay(first, app)))
            }
            Spacer(Modifier.height(18.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TonalPill(stringResource(Res.string.mem_card_go_album), null, container = colors.baseColor, content = onTone(colors.baseColor)) { openMemoryAlbum(app, m) }
            m.otherAccount?.let { FromLine(it, Modifier.padding(start = 12.dp)) }
        }
        Spacer(Modifier.height(32.dp))
    }
    if (ownScroll) PageScrollbar(pageScroll)
    }
}

/**
 * The diary's blank page (Android `MemoryDiaryWriter`): "Today" and Write a review; a click opens the page to write on,
 * in the diary's serif, with Cancel and Save. Save keeps it as the album's review for this account (the album page's
 * review: it syncs like one); a blank page saves nothing. Esc cancels, ⌘Return saves.
 */
@Composable
private fun DiaryReviewWriter(app: YoinApp, m: MacMemory, ink: Color) {
    val c = MaterialTheme.colorScheme
    var writing by remember(m.key) { mutableStateOf(false) }
    var draft by remember(m.key, writing) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun close(save: Boolean) {
        if (save && draft.isNotBlank()) app.memories.saveReview(m, draft)
        writing = false
        app.typing = false
    }
    KeyLayerEffect(app, enabled = writing) { k ->
        when (k.key) {
            com.gpo.yoin.desktop.app.PopKey.CMD_ENTER -> { close(save = true); true }
            com.gpo.yoin.desktop.app.PopKey.ESCAPE -> { close(save = false); true }
            else -> false
        }
    }
    DisposableEffect(Unit) { onDispose { if (writing) app.typing = false } }
    val serif = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 28.sp)
    Column(Modifier.fillMaxWidth().testTag(MemoriesTags.REVIEW_PAGE)) {
        DiaryEntryHead(stringResource(Res.string.mem_review_today), ink)
        if (!writing) {
            val label = stringResource(Res.string.mem_cd_write_review)
            Text(
                label, style = serif, color = c.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Text)
                    .clickable(onClickLabel = label) { writing = true }.padding(vertical = 6.dp).testTag(MemoriesTags.REVIEW_WRITE),
            )
            return@Column
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val fieldLabel = stringResource(Res.string.mem_cd_write_review)
        Box(Modifier.fillMaxWidth().heightIn(min = 96.dp)) {
            if (draft.isEmpty()) Text(stringResource(Res.string.mem_review_placeholder), style = serif, color = c.onSurface.copy(alpha = 0.42f))
            BasicTextField(
                draft, { draft = it },
                textStyle = serif.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag(MemoriesTags.REVIEW_FIELD).focusRequester(focus)
                    .onFocusChanged { app.typing = it.isFocused }
                    .semantics { contentDescription = fieldLabel },
            )
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            SmallTextKey(stringResource(Res.string.mem_title_cancel), Modifier.testTag(MemoriesTags.REVIEW_CANCEL)) { close(save = false) }
            Spacer(Modifier.width(6.dp))
            TonalPill(stringResource(Res.string.mem_title_save), null, Modifier.testTag(MemoriesTags.REVIEW_SAVE), container = c.primary, content = c.onPrimary) { close(save = true) }
        }
    }
}

@Composable
private fun DiaryEntryHead(date: String, ink: Color) {
    Text(date, style = MaterialTheme.typography.labelLarge, color = inkOf(ink), modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun FootStat(value: String, caption: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium.withTabularFigures().copy(fontFamily = GoogleSansFlexRoundedDisplay, fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
        Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Words on an album's tone (Go to album): near-black on a light tone, white on a dark one. */
private fun onTone(tone: Color): Color = if (tone.luminance() > 0.45f) Color.Black.copy(alpha = 0.86f) else Color.White

/** The album's tone as ink on the page: pulled toward the page's ink until it reads in both themes. */
@Composable
private fun inkOf(tone: Color): Color = lerpTo(tone, MaterialTheme.colorScheme.onSurface, 0.55f)
