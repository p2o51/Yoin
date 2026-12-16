package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.LaunchedEffect

import androidx.compose.ui.graphics.luminance

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.edit_home
import com.gpo.yoin.desktop.res.greeting_afternoon
import com.gpo.yoin.desktop.res.greeting_evening
import com.gpo.yoin.desktop.res.greeting_morning
import com.gpo.yoin.desktop.res.greeting_night
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.res.nav_forward
import com.gpo.yoin.desktop.res.nav_home
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.desktop.res.search_hint
import com.gpo.yoin.desktop.res.search_title
import com.gpo.yoin.desktop.res.settings
import com.gpo.yoin.desktop.res.settings_add_account
import com.gpo.yoin.desktop.res.shortcuts
import com.gpo.yoin.symbols.YoinSymbols
import java.time.LocalTime
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import com.gpo.yoin.desktop.app.latencyTarget

/**
 * The one integrated top row (owner 2026-12-03, Spotify-for-Mac-like): traffic lights + back / forward
 * at the start, Home + search centred on the window, a small greeting + shortcuts + settings + avatar
 * at the end, all on the traffic lights' centre axis. Empty parts of the row are window chrome.
 */
@Composable
fun TitleRow(app: YoinApp, m: ShellLayout.Metrics, modifier: Modifier = Modifier) {
    val bridge = LocalTitleBar.current
    val dark = MaterialTheme.colorScheme.surfaceContainer.luminance() < 0.5f
    LaunchedEffect(bridge, dark) { bridge?.setControlsDark(dark) }
    Box(modifier.fillMaxWidth().height(ShellLayout.TOP_ROW.dp)) {
        // The chrome under everything: drag / zoom where nothing else takes the press.
        Box(Modifier.fillMaxSize().dragRegion(bridge))
        Row(
            Modifier.align(Alignment.CenterStart).padding(start = (bridge?.leftInset ?: 78f).dp + 6.dp).titleKeys(bridge),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            RoundKey(YoinSymbols.ChevronLeft, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "$CMD [", enabled = app.nav.canGoBack, size = 36.dp, modifier = Modifier.latencyTarget("back"), fire = ClickFire.Press)
            RoundKey(YoinSymbols.ChevronRight, stringResource(Res.string.nav_forward), { app.nav.forward() }, keys = "$CMD ]", enabled = app.nav.canGoForward, size = 36.dp, fire = ClickFire.Press)
        }
        Row(
            Modifier.align(Alignment.Center).titleKeys(bridge),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // One Home key (YOI-93): the Library is the panel beside the page, never a page of its own.
            HomeKey(app.nav.current == Route.Home && !app.libraryFullScreen) { app.showHome() }
            SearchBox(app, m)
        }
        Row(
            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp + (bridge?.rightInset ?: 0f).dp).titleKeys(bridge),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (m.showGreeting) {
                Text(
                    greeting(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            RoundKey(YoinSymbols.Keyboard, stringResource(Res.string.shortcuts), { app.overlay = Overlay.Shortcuts }, keys = "?")
            RoundKey(YoinSymbols.Settings, stringResource(Res.string.settings), { app.nav.go(Route.Settings) }, keys = "$CMD ,", selected = app.nav.current == Route.Settings, fire = ClickFire.Press)
            AccountAvatar(app)
        }
    }
}

/** Test tags of the top row. */
object TitleTags {
    const val HOME = "title.home"
}

@Composable
private fun greeting(): String {
    val h = LocalTime.now().hour
    return stringResource(
        when (h) {
            in 5..11 -> Res.string.greeting_morning
            in 12..17 -> Res.string.greeting_afternoon
            in 18..22 -> Res.string.greeting_evening
            else -> Res.string.greeting_night
        },
    )
}

@Composable
private fun HomeKey(selected: Boolean, onClick: () -> Unit) {
    RoundKey(
        if (selected) YoinSymbols.HomeFilled else YoinSymbols.Home,
        stringResource(Res.string.nav_home), onClick, keys = "$CMD 1", selected = selected, size = 44.dp, fire = ClickFire.Press,
        modifier = Modifier.testTag(TitleTags.HOME),
    )
}

@Composable
private fun SearchBox(app: YoinApp, m: ShellLayout.Metrics) {
    val width by animateDpAsState(m.searchWidth.dp, YoinMotion.spatialSpring())
    val onSearch = app.nav.current is Route.Search
    if (m.search == ShellLayout.Search.ICON) {
        RoundKey(
            YoinSymbols.Search, stringResource(Res.string.search_title), { app.search(app.searchQuery) },
            keys = "$CMD F", selected = onSearch, size = 44.dp,
        )
        return
    }
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        if (focused) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh,
        YoinMotion.fastEffectsSpec(),
    )
    Row(
        Modifier.width(width).height(44.dp).clip(YoinShapeTokens.Full).background(bg)
            .pointerHoverIcon(PointerIcon.Text)
            .clickable(interactionSource = null, indication = null) { app.searchFocus.requestFocus() }
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (app.searchQuery.isEmpty()) {
                Text(
                    stringResource(Res.string.search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = app.searchQuery,
                onValueChange = { app.search(it) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { app.search(app.searchQuery) }),
                modifier = Modifier.fillMaxWidth().focusRequester(app.searchFocus)
                    .onFocusChanged {
                        focused = it.isFocused
                        app.typing = it.isFocused
                        if (it.isFocused && app.nav.current !is Route.Search) app.search(app.searchQuery)
                    }
                    .onPreviewKeyEvent { e ->
                        if (e.key == Key.Escape) {
                            app.searchQuery = ""
                            app.nav.back()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        if (m.search == ShellLayout.Search.FIELD && !focused) {
            Kbd(CMD)
            Spacer(Modifier.width(4.dp))
            Kbd("F")
        }
    }
}

/**
 * The account's avatar (prototype dkAvatar: Gem for Navidrome, Ghostish for Apple Music) and its menu — the popup
 * system's Menu below it, end-aligned: the accounts (a check on the active one), then Add account, Edit Home, Settings.
 */
@Composable
private fun AccountAvatar(app: YoinApp) {
    val account by remember(app) { app.store.data.map { it.activeAccount }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.activeAccount)
    val addAccount = stringResource(Res.string.settings_add_account)
    val editHome = stringResource(Res.string.edit_home)
    val settings = stringResource(Res.string.settings)
    val open = app.menu?.anchor == Anchors.AVATAR
    Box {
        Tip(account?.label ?: addAccount) {
            Avatar(
                account,
                // The open ring and the hover / press layer follow the avatar's own shape, not a square (YOI-75).
                Modifier.popAnchor(app, Anchors.AVATAR)
                    .then(if (open) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, avatarShape(account)) else Modifier)
                    .clip(avatarShape(account))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable {
                        if (open) {
                            app.menu = null
                        } else {
                            app.openMenu(accountMenu(app, addAccount, editHome, settings))
                        }
                    },
            )
        }
    }
}

/** The avatar's menu: the accounts (a check on the active one), then Add account, Edit Home, Settings. */
fun accountMenu(app: YoinApp, addAccount: String, editHome: String, settings: String): MenuSpec {
    val data = app.store.data.value
    val account = data.activeAccount
    return MenuSpec(
        Offset.Zero, null,
        listOf(
            data.accounts.map { a ->
                MenuAction(null, a.label, checked = a.id == account?.id, leading = { Avatar(a, Modifier.size(22.dp)) }) { app.switchAccount(a.id) }
            },
            listOf(
                MenuAction(YoinSymbols.Add, addAccount) { app.nav.go(Route.SignIn) },
                MenuAction(YoinSymbols.Edit, editHome) { app.showHome(); app.overlay = Overlay.EditHome },
                MenuAction(YoinSymbols.Settings, settings, "$CMD ,") { app.nav.go(Route.Settings) },
            ),
        ).filter { it.isNotEmpty() },
        anchor = Anchors.AVATAR,
        width = 264.dp,
    )
}

/** The account's avatar shape: Ghostish for Apple Music, the four-sided cookie for Spotify, Gem for Navidrome / Subsonic. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun avatarShape(account: Account?): androidx.compose.ui.graphics.Shape = when (account?.kind) {
    AccountKind.APPLE_MUSIC -> MaterialShapes.Ghostish
    AccountKind.SPOTIFY -> MaterialShapes.Cookie4Sided
    else -> MaterialShapes.Gem
}.toShape()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Avatar(account: Account?, modifier: Modifier = Modifier) {
    val apple = account?.kind == AccountKind.APPLE_MUSIC
    val spotify = account?.kind == AccountKind.SPOTIFY
    val shape = avatarShape(account)
    // The service is its colour, as Android's account identity (Spotify green, Apple Music rose, Subsonic blue).
    val (bg, fg) = when {
        account == null -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        apple -> Color(0xFFFFB2BC) to Color(0xFF7D293B)
        spotify -> Color(0xFFA6E3B0) to Color(0xFF0D5224)
        else -> Color(0xFFA1C9FF) to Color(0xFF0E487C)
    }
    Box(modifier.size(34.dp).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        // A Spotify account's initial is from its name ("Spotify · Mia" → M), not its user id.
        val name = if (spotify) account?.label?.substringAfter("· ") else account?.username ?: account?.label
        val initial = name?.firstOrNull()?.uppercaseChar()?.toString()
        if (initial != null) {
            Text(initial, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = fg)
        } else {
            Icon(YoinSymbols.Person, null, tint = fg, modifier = Modifier.size(18.dp))
        }
    }
}
