@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.desktop.DesktopLayoutMode
import com.gpo.yoin.ui.desktop.DesktopLayoutPreference
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.tips.demoTarget

/**
 * Settings › Appearance › Desktop layout: Auto (desktop windows only), On
 * (any window of 960 × 600 or more, a tablet's full screen too) or Off. The
 * shell follows the choice at once.
 */
@Composable
internal fun DesktopLayoutSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    DesktopLayoutPreference.ensureLoaded(context)
    DesktopLayoutSection(
        mode = DesktopLayoutPreference.mode,
        onChoose = { DesktopLayoutPreference.set(context, it) },
        modifier = modifier,
    )
}

/** The section over a [mode] of the caller's (the Tips demo keeps its own). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopLayoutSection(
    mode: DesktopLayoutMode,
    onChoose: (DesktopLayoutMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupLabel(title = stringResource(R.string.desktop_layout_title))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            DesktopLayoutMode.entries.forEachIndexed { index, option ->
                ToggleButton(
                    checked = option == mode,
                    onCheckedChange = {
                        haptics.performSegmentTick()
                        onChoose(option)
                    },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        DesktopLayoutMode.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    elevation = null,
                    modifier = Modifier
                        .weight(1f)
                        .demoTarget("desktopLayout-${option.name}")
                        .seamDissolve()
                        .semantics { role = Role.RadioButton }
                        .handPointer(),
                ) {
                    Text(stringResource(option.labelRes), maxLines = 1, modifier = Modifier.seamFade())
                }
            }
        }
        Text(
            text = stringResource(R.string.desktop_layout_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp).seamFade(),
        )
    }
}
