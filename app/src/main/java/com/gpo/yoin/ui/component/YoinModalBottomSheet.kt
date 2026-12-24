package com.gpo.yoin.ui.component

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import com.gpo.yoin.ui.notes.editor.LocalWindowTaps
import com.gpo.yoin.ui.notes.editor.WindowTaps
import com.gpo.yoin.ui.notes.editor.windowTapSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import com.gpo.yoin.ui.detail.findActivityOrNull
import com.gpo.yoin.ui.navigation.back.ProvideSheetBack
import com.gpo.yoin.ui.navigation.back.SheetWindowBackInput
import com.gpo.yoin.ui.navigation.back.rememberSheetBackBridge

/**
 * M3's [ModalBottomSheet] whose system back always reaches it. Use it for any sheet a detail page
 * opens: on a Wide window the page lives in the shell's detail column, which provides its own back
 * dispatcher, and a raw ModalBottomSheet there ignores back (see SheetWindowBack.kt). Everything
 * else — the predictive shrink, scrim, drag-to-dismiss — is M3's own.
 *
 * The status bar icons stay as the page left them: M3 picks them from the sheet's content colour,
 * which turns them dark over an album's docked spectrum bar (dark under the scrim) in light theme.
 *
 * A sheet that anything but the scrim, a swipe or back can close goes inside a [SheetPresence], or it
 * vanishes in one frame.
 *
 * No @Preview: a sheet is its own dialog window, which previews don't render.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YoinModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    // M3's handle; null when the content draws its own (one that has to clear the status bar at full height).
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    // The page under it goes on typing once the sheet is gone: the keyboard doesn't go down with it.
    keyboardStays: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val back = rememberSheetBackBridge()
    val leaving = rememberSheetLeaving(sheetState)
    val view = LocalView.current
    val lightNavigationBars = contentColorFor(containerColor).let { it != Color.Transparent && it.luminance() <= 0.5f }
    // A light / dark switch reads the page's icons again (the Activity has set the new theme's by then).
    val darkTheme = isSystemInDarkTheme()
    val properties = remember(view, lightNavigationBars, darkTheme) {
        val window = view.context.findActivityOrNull()?.window
        if (window == null) {
            ModalBottomSheetProperties()
        } else {
            val pageBars = WindowCompat.getInsetsController(window, view)
            ModalBottomSheetProperties(
                isAppearanceLightStatusBars = pageBars.isAppearanceLightStatusBars,
                isAppearanceLightNavigationBars = lightNavigationBars,
            )
        }
    }
    // The sheet is a window of its own: its taps end an @ mode in an editor on it. Heard inside the sheet's
    // content, not on the sheet's modifier: that one sits before M3's offset, so its hit area was the sheet's
    // size at the window's top, and over that band it took the taps the scrim needs to close the sheet.
    val sheetTaps = remember { WindowTaps() }
    ProvideSheetBack(back) {
      CompositionLocalProvider(LocalWindowTaps provides sheetTaps, LocalSheetPresence provides null) {
          StandardSheetMotion { withAppMotion ->
            ModalBottomSheet(
                onDismissRequest = onDismissRequest,
                modifier = modifier,
                sheetState = sheetState,
                sheetMaxWidth = sheetMaxWidth,
                sheetGesturesEnabled = !leaving,
                containerColor = containerColor,
                contentWindowInsets = { heldFrom(leaving, contentWindowInsets()) },
                properties = properties,
                dragHandle = dragHandle,
            ) {
                SheetWindowBackInput(back)
                // Down with the sheet, not after it.
                val keyboard = LocalSoftwareKeyboardController.current
                val typing = leaving && !keyboardStays && WindowInsets.isImeVisible
                LaunchedEffect(typing) { if (typing) keyboard?.hide() }
                CompositionLocalProvider(LocalSheetIme provides heldFrom(leaving, WindowInsets.ime)) {
                    withAppMotion {
                        Column(modifier = Modifier.fillMaxWidth().windowTapSource(sheetTaps).ignoreTouches(leaving), content = content)
                    }
                }
            }
          }
      }
    }
}

/**
 * M3 takes the sheet's rise from the theme's motion scheme, and the app's expressive one runs past the resting place
 * and sinks back. Sheets are Standard: no bounce. What is on the sheet goes in the lambda [sheet] is handed, and
 * keeps the app's own scheme.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StandardSheetMotion(sheet: @Composable (withAppMotion: @Composable (@Composable () -> Unit) -> Unit) -> Unit) {
    val appMotion = MaterialTheme.motionScheme
    // MaterialTheme sets the text style too; the sheet and its content keep the one they were called with.
    val textStyle = LocalTextStyle.current
    MaterialTheme(motionScheme = remember { MotionScheme.standard() }) {
        CompositionLocalProvider(LocalTextStyle provides textStyle) {
            sheet { content ->
                val inSheet = LocalTextStyle.current
                MaterialTheme(motionScheme = appMotion) {
                    CompositionLocalProvider(LocalTextStyle provides inSheet, content = content)
                }
            }
        }
    }
}

private val LocalSheetIme = compositionLocalOf<WindowInsets?> { null }

/**
 * The keyboard's room for a sheet's content that pads for it itself: like [WindowInsets.ime], but it stays as it
 * was once the sheet leaves, so the sheet keeps its height while the keyboard goes down.
 */
@Composable
internal fun sheetImeInsets(): WindowInsets = LocalSheetIme.current ?: WindowInsets.ime

/**
 * [insets] as they were when the sheet began to leave: each change of its height starts M3's way down over, so
 * with the keyboard going from under it the sheet would wait for that to end.
 */
@Composable
private fun heldFrom(leaving: Boolean, insets: WindowInsets): WindowInsets {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(leaving, insets) {
        if (!leaving) {
            insets
        } else {
            WindowInsets(
                left = insets.getLeft(density, direction),
                top = insets.getTop(density),
                right = insets.getRight(density, direction),
                bottom = insets.getBottom(density),
            )
        }
    }
}

/** While [ignored], nothing under the finger hears it: a row tapped twice would run twice. */
private fun Modifier.ignoreTouches(ignored: Boolean): Modifier = if (!ignored) {
    this
} else {
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
