package com.gpo.yoin.desktop.about

import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.YoinTonalButton
import com.gpo.yoin.desktop.shell.handCursor
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRoundedDisplay
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.app_about_commit
import com.gpo.yoin.desktop.res.app_about_copyright
import com.gpo.yoin.desktop.res.app_about_licenses
import com.gpo.yoin.desktop.res.app_about_runtime
import com.gpo.yoin.desktop.res.app_about_source
import com.gpo.yoin.desktop.res.app_about_tagline
import com.gpo.yoin.desktop.res.app_about_version
import com.gpo.yoin.desktop.res.app_about_website
import com.gpo.yoin.desktop.res.licenses_intro
import com.gpo.yoin.desktop.res.licenses_missing
import com.gpo.yoin.desktop.res.licenses_modules
import com.gpo.yoin.desktop.res.licenses_project
import com.gpo.yoin.desktop.res.licenses_section_fonts
import com.gpo.yoin.desktop.res.licenses_section_inside
import com.gpo.yoin.desktop.res.licenses_section_libraries
import com.gpo.yoin.desktop.res.licenses_section_ported
import com.gpo.yoin.desktop.res.licenses_section_runtime
import com.gpo.yoin.desktop.res.licenses_title
import com.gpo.yoin.desktop.res.yoin_app_icon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

const val YOIN_SITE = "https://yoin.gojyuplus.com"
const val YOIN_SOURCE = "https://github.com/p2o51/Yoin"
const val YOIN_DOCS = "https://yoin.gojyuplus.com/docs.html"

/** Test tags of the About and licenses windows. */
object AboutTags {
    const val VERSION = "about.version"
    const val LICENSES = "about.licenses"
    fun component(id: String) = "licenses.component.$id"
    const val DETAIL_NAME = "licenses.detail.name"
}

/**
 * The About window's content (a small window of its own, so it opens with the main window closed too): the app's mark,
 * name, version and build (0.8.0 — the bundle's Info.plist is patched to the same numbers), what Yoin is, Open-source
 * licenses, the site and source links (they open only on a click), the copyright and the Java runtime it runs on.
 */
@Composable
fun AboutContent(openLicenses: () -> Unit, openUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxSize().background(c.surfaceContainer).padding(start = 28.dp, end = 28.dp, top = 40.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The app's artwork (a brand mark, not a symbol: AGENTS.md "Icons").
        Image(painterResource(Res.drawable.yoin_app_icon), contentDescription = null, modifier = Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
        Spacer(Modifier.height(16.dp))
        Text(
            "Yoin",
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = googleSansFlexRoundedDisplay(), fontWeight = FontWeight.SemiBold),
            color = c.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(Res.string.app_about_version, BuildInfo.version, BuildInfo.build),
            style = MaterialTheme.typography.bodyMedium,
            color = c.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp).testTag(AboutTags.VERSION),
        )
        if (BuildInfo.commit.isNotBlank()) {
            Text(stringResource(Res.string.app_about_commit, BuildInfo.commit), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant.copy(alpha = 0.7f))
        }
        Text(
            stringResource(Res.string.app_about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = c.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
        Spacer(Modifier.height(20.dp))
        YoinTonalButton(onClick = openLicenses, modifier = Modifier.handCursor().testTag(AboutTags.LICENSES)) { Text(stringResource(Res.string.app_about_licenses)) }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { openUrl(YOIN_SITE) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.app_about_website)) }
            TextButton(onClick = { openUrl(YOIN_SOURCE) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.app_about_source)) }
        }
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(Res.string.app_about_copyright),
            style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(Res.string.app_about_runtime, BuildInfo.runtime),
            style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

private val OssSection.title: StringResource
    get() = when (this) {
        OssSection.RUNTIME -> Res.string.licenses_section_runtime
        OssSection.LIBRARIES -> Res.string.licenses_section_libraries
        OssSection.INSIDE -> Res.string.licenses_section_inside
        OssSection.FONTS -> Res.string.licenses_section_fonts
        OssSection.PORTED -> Res.string.licenses_section_ported
    }

/**
 * The licenses view (a window of its own, from About or Help › Open-Source Licenses): every bundled component down the
 * left by section, and the chosen one on the right — its copyright, licenses, the Maven modules it is (with versions),
 * and each license or notice text in full, selectable for copying.
 */
@Composable
fun LicensesContent(components: List<OssComponent>, openUrl: (String) -> Unit, modifier: Modifier = Modifier, initial: String? = null) {
    val c = MaterialTheme.colorScheme
    var selected by remember { mutableStateOf(initial ?: components.firstOrNull()?.id) }
    Row(modifier.fillMaxSize().background(c.surfaceContainer)) {
        LazyColumn(Modifier.width(300.dp).fillMaxHeight(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 8.dp, top = 40.dp, bottom = 16.dp)) {
            item {
                Text(
                    stringResource(Res.string.licenses_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold),
                    color = c.onSurface,
                    modifier = Modifier.padding(start = 12.dp).semantics { heading() },
                )
                Text(
                    stringResource(Res.string.licenses_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp, end = 8.dp),
                )
            }
            components.groupBy { it.section }.toSortedMap().forEach { (section, list) ->
                item(key = "section.$section") {
                    Text(
                        stringResource(section.title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = c.primary,
                        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
                items(list, key = { it.id }) { comp -> ComponentRow(comp, comp.id == selected) { selected = comp.id } }
            }
        }
        VerticalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
        val comp = components.firstOrNull { it.id == selected }
        if (comp != null) ComponentDetail(comp, openUrl, Modifier.weight(1f))
    }
}

@Composable
private fun ComponentRow(comp: OssComponent, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(
        when {
            selected -> c.secondaryContainer
            hovered -> c.onSurface.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        YoinMotion.fastEffectsSpec(),
    )
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .testTag(AboutTags.component(comp.id))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(comp.name, style = MaterialTheme.typography.bodyMedium, color = if (selected) c.onSecondaryContainer else c.onSurface, maxLines = 2)
        Text(comp.licenses.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = if (selected) c.onSecondaryContainer.copy(alpha = 0.8f) else c.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun ComponentDetail(comp: OssComponent, openUrl: (String) -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    LaunchedEffect(comp.id) { list.scrollToItem(0) }
    Box(modifier.fillMaxHeight()) {
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 28.dp, end = 28.dp, top = 40.dp, bottom = 28.dp)) {
        item(key = "head.${comp.id}") {
            Text(
                comp.name,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = googleSansFlexRoundedDisplay(), fontWeight = FontWeight.SemiBold),
                color = c.onSurface,
                modifier = Modifier.testTag(AboutTags.DETAIL_NAME).semantics { heading() },
            )
            if (comp.copyright.isNotBlank()) {
                Text(comp.copyright, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                comp.licenses.forEach { l ->
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(c.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(l, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    }
                }
                comp.url?.let { url -> TextButton(onClick = { openUrl(url) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.licenses_project)) } }
            }
            if (comp.modules.isNotEmpty()) {
                Text(
                    stringResource(Res.string.licenses_modules, comp.modules.size),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = c.onSurface,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                SelectionContainer {
                    Text(
                        comp.modules.joinToString("\n") { it.coordinates },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp),
                        color = c.onSurfaceVariant,
                    )
                }
            }
        }
        items(comp.texts, key = { "${comp.id}.${it.title}.${it.resource ?: it.file}" }) { t ->
            var body by remember(t) { mutableStateOf<String?>(null) }
            LaunchedEffect(t) { body = withContext(Dispatchers.IO) { t.read() } }
            Column(Modifier.padding(top = 20.dp)) {
                HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
                Text(
                    t.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = c.onSurface,
                    modifier = Modifier.padding(top = 12.dp, bottom = 6.dp).semantics { heading() },
                )
                val text = body
                when {
                    text == null -> Spacer(Modifier.height(40.dp))
                    text.isBlank() -> Text(stringResource(Res.string.licenses_missing), style = MaterialTheme.typography.bodySmall, color = c.error)
                    else -> SelectionContainer {
                        Text(
                            text.trimEnd(),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp),
                            color = c.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    PageScrollbar(list)
    }
}
