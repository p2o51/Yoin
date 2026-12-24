package com.gpo.yoin.ui.text

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

@Composable
actual fun uiText(text: UiText, vararg args: Any): String =
    if (args.isEmpty()) stringResource(text.id) else stringResource(text.id, *args)

@Composable
actual fun uiPlural(text: UiPlural, count: Int, vararg args: Any): String =
    if (args.isEmpty()) pluralStringResource(text.id, count) else pluralStringResource(text.id, count, *args)
