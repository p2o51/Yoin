package com.gpo.yoin.ui.text

import androidx.compose.runtime.Composable
import java.util.Locale

/** The same choice Compose Resources makes for the desktop's own texts (`values-zh`): any Chinese reads Chinese. */
private val chinese: Boolean get() = Locale.getDefault().language == "zh"

@Composable
actual fun uiText(text: UiText, vararg args: Any): String = text.text(chinese).with(args)

@Composable
actual fun uiPlural(text: UiPlural, count: Int, vararg args: Any): String = text.text(count, chinese).with(args)

private fun String.with(args: Array<out Any>): String = if (args.isEmpty()) this else format(*args)
