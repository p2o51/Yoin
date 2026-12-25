package com.gpo.yoin.ui.text

import androidx.compose.runtime.Composable

/** [text] in the app's language, with [args] in its placeholders. */
@Composable
expect fun uiText(text: UiText, vararg args: Any): String

/** [text] for [count], in the app's language, with [args] in its placeholders. */
@Composable
expect fun uiPlural(text: UiPlural, count: Int, vararg args: Any): String
