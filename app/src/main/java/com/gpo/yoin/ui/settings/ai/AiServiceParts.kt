package com.gpo.yoin.ui.settings.ai

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.ai.AiApiFormat
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.chatgpt.ChatGptPrefs
import com.gpo.yoin.data.remote.chatgpt.ChatGptSignIn
import com.gpo.yoin.data.remote.chatgpt.ChatGptState
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.chatGptStateRes
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.ServiceMarks
import com.gpo.yoin.ui.settings.SettingsGroupScope
import com.gpo.yoin.ui.settings.SettingsHue
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.settings.SettingsRowIcon
import com.gpo.yoin.ui.settings.animateSelectedRowShape
import com.gpo.yoin.ui.settings.settingsSurfaces
import com.gpo.yoin.ui.settings.tone
import com.gpo.yoin.ui.theme.YoinMotion

/** Where the AI pages lead. The Tips demo leads nowhere. */
internal class AiSettingsLinks(
    val openServices: () -> Unit = {},
    val openService: (AiProvider) -> Unit = {},
    val openTiers: () -> Unit = {},
    val openTry: () -> Unit = {},
    val openUrl: (String) -> Unit = {},
    val signIn: (ChatGptSignIn) -> Unit = {},
)

/** From here the pages have large type: a row's end keeps its sign and gives up its word. */
@Composable
internal fun hasLargeType(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** How a row says that something is the matter: red where nothing works any more, amber where the person can go on. */
internal enum class AiRowTone { Plain, Warning, Error }

internal val ChatGptState.tone: AiRowTone
    get() = when (this) {
        ChatGptState.SignedOut, ChatGptState.SignedIn -> AiRowTone.Plain
        ChatGptState.LimitReached, ChatGptState.NoPlanPermission -> AiRowTone.Warning
        ChatGptState.LoginEnded, ChatGptState.NotEligible -> AiRowTone.Error
    }

/** A service's 40dp sign. ChatGPT's is OpenAI's logo in black or white, as their rules allow. */
@Composable
internal fun AiServiceMark(service: AiProvider, modifier: Modifier = Modifier) {
    if (service == AiProvider.ChatGpt) {
        val ink = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        Surface(
            shape = CircleShape,
            color = if (ink) Color.White else ChatGptBlack,
            contentColor = if (ink) ChatGptBlack else Color.White,
            modifier = modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(ServiceMarks.OpenAi, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
        return
    }
    val (icon: ImageVector, hue) = when (service) {
        AiProvider.Gemini, AiProvider.ChatGpt -> ServiceMarks.Gemini to SettingsHue.Blue
        AiProvider.DeepSeek -> YoinSymbols.Waves to SettingsHue.Green
        AiProvider.Qwen -> YoinSymbols.Cloud to SettingsHue.Amber
        AiProvider.Custom -> YoinSymbols.Code to SettingsHue.Rose
    }
    SettingsRowIcon(icon = icon, tone = hue.tone(), modifier = modifier)
}

internal val ChatGptBlack = Color(0xFF171717)

/**
 * One service as a row. It draws its own segment, so its group item is `paintsOwnSegment`. [pieces] stand side by
 * side under the title, or under each other where they don't fit. [selected]: it is the one open beside the list.
 */
@Composable
internal fun AiServiceRow(
    service: AiProvider,
    title: String,
    pieces: List<String>,
    modifier: Modifier = Modifier,
    rowTone: AiRowTone = AiRowTone.Plain,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val amber = SettingsHue.Amber.tone()
    val (container, ink) = when (rowTone) {
        AiRowTone.Error -> scheme.errorContainer to scheme.onErrorContainer
        AiRowTone.Warning -> amber.container to amber.onContainer
        AiRowTone.Plain -> if (selected) {
            scheme.primaryContainer to scheme.onPrimaryContainer
        } else {
            settingsSurfaces().row to scheme.onSurface
        }
    }
    val color by animateColorAsState(container, YoinMotion.defaultEffectsSpec(), label = "aiServiceRow")
    val quiet = if (rowTone == AiRowTone.Plain && !selected) scheme.onSurfaceVariant else ink
    Surface(
        color = color,
        contentColor = ink,
        shape = animateSelectedRowShape(selected),
        modifier = Modifier.seamDissolve().semantics { if (selected) this.selected = true },
    ) {
        SettingsItem(
            icon = YoinSymbols.Cloud,
            leading = { AiServiceMark(service) },
            title = title,
            contentColor = ink,
            summaryContent = if (pieces.isEmpty()) {
                null
            } else {
                {
                    RowPieces(pieces, quiet)
                }
            },
            onClick = onClick,
            trailing = trailing,
            modifier = modifier,
        )
    }
}

/** Facts under a row's title: side by side, or under each other where they don't fit. */
@Composable
internal fun RowPieces(pieces: List<String>, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        pieces.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = color) }
    }

/** What stands under a service's name in the list, on the first row of Online AI and in the two panes. */
@Composable
internal fun serviceFacts(service: AiProvider, state: AiSettingsState): List<String> {
    val prefs = state.prefs
    val ready = state.ai.isReady(service)
    return when (service) {
        AiProvider.ChatGpt -> with(prefs.chatGpt) {
            when (this.state) {
                ChatGptState.SignedIn -> listOfNotNull(email.ifEmpty { null }, modelInUse?.name)
                else -> listOfNotNull(stringResource(chatGptStateRes(this.state)), email.ifEmpty { null })
            }
        }

        AiProvider.Gemini, AiProvider.DeepSeek ->
            listOf(if (ready) tierName(prefs.tier) else stringResource(R.string.ai_key_empty))

        AiProvider.Qwen -> listOf(stringResource(if (ready) R.string.ai_key_added else R.string.ai_key_empty))

        AiProvider.Custom -> when {
            ready -> listOf(
                stringResource(
                    if (prefs.customFormat == AiApiFormat.OpenAi) {
                        R.string.ai_format_openai
                    } else {
                        R.string.ai_format_anthropic
                    },
                ),
                searchServiceName(prefs.searchService),
            )

            prefs.customKey.isBlank() -> listOf(stringResource(R.string.ai_key_empty))
            else -> listOf(stringResource(R.string.ai_custom_unfinished))
        }
    }
}

/** The tone of [service]'s row: only ChatGPT can stop working without the person changing anything. */
internal fun ChatGptPrefs.toneOf(service: AiProvider): AiRowTone =
    if (service == AiProvider.ChatGpt) state.tone else AiRowTone.Plain

/**
 * Whether [service] can be picked by its radio: it is set up, or it is the ChatGPT account in use that needs
 * something. Anything else shows `›`, and its page is where it gets its key or its account.
 */
internal fun AiSettingsState.hasRadio(service: AiProvider): Boolean = ai.isReady(service) ||
    (service == AiProvider.ChatGpt && prefs.provider == service && prefs.chatGpt.state != ChatGptState.SignedOut)

/**
 * [services] as rows of a group: a row opens the service's page, its radio makes it the one in use. A service more is a
 * row more. [open]: the one whose page stands beside the list.
 */
internal fun SettingsGroupScope.aiServices(
    services: List<AiProvider>,
    state: AiSettingsState,
    onUse: (AiProvider) -> Unit,
    onOpen: (AiProvider) -> Unit,
    open: AiProvider? = null,
    radioModifier: (AiProvider) -> Modifier = { Modifier },
) = services.forEach { service ->
    item(key = service, paintsOwnSegment = true) {
        AiServiceRow(
            service = service,
            title = providerName(service),
            pieces = serviceFacts(service, state),
            rowTone = state.prefs.chatGpt.toneOf(service),
            selected = open == service,
            onClick = { onOpen(service) },
            trailing = {
                if (state.hasRadio(service)) {
                    ServiceRadio(
                        service = service,
                        inUse = state.prefs.provider == service,
                        onTint = open == service || state.prefs.chatGpt.toneOf(service) != AiRowTone.Plain,
                        onUse = { onUse(service) },
                        modifier = radioModifier(service),
                    )
                } else {
                    RowChevron()
                }
            },
        )
    }
}

/** The radio at a row's end: a target of its own inside the row. */
@Composable
internal fun ServiceRadio(
    service: AiProvider,
    inUse: Boolean,
    onTint: Boolean,
    onUse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val label = stringResource(R.string.ai_service_cd_use, providerName(service))
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .selectable(selected = inUse, role = Role.RadioButton) {
                haptics.performSegmentTick()
                onUse()
            }
            .semantics { contentDescription = label }
            .handPointer(),
    ) {
        // The row's own ink: on a tinted row the scheme's primary can be the row's colour over again.
        val ink = LocalContentColor.current
        RadioButton(
            selected = inUse,
            onClick = null,
            colors = if (onTint) RadioButtonDefaults.colors(ink, ink) else RadioButtonDefaults.colors(),
        )
    }
}

/** "In use" at the end of a row. */
@Composable
internal fun InUseBadge() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            stringResource(R.string.ai_service_in_use),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun RowChevron(contentDescription: String? = null) = Icon(
    imageVector = YoinSymbols.ChevronRight,
    contentDescription = contentDescription,
    tint = LocalContentColor.current,
)
