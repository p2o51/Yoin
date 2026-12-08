package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistMenuRows
import com.gpo.yoin.ui.detail.PlaylistPageMenuState
import com.gpo.yoin.ui.detail.PlaylistPageFixtures
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.settings.backup.PlaylistRestoreSheetContent
import com.gpo.yoin.ui.settings.backup.RestoreReviewFixtures
import com.gpo.yoin.ui.settings.backup.previewTargets
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.InMemoryTipReadStore
import com.gpo.yoin.ui.tips.LocalTipReadStore
import com.gpo.yoin.ui.tips.TipScreen
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of YOI-54 (floating actions instead of fixed bottom bars): the playlist restore review with its
 * floating Create pill (phone and tablet, light and dark), a playlist page with its ▾ menu open (the ⋮'s actions
 * moved there), and the tips page's floating Read / Next. Skipped unless YOIN_RENDER_OUT names a folder; into
 * `<YOIN_RENDER_OUT>/yoi54-*.png`. The sheet is drawn in place (a sheet is a window of its own, which a capture
 * of the page's root leaves out): the sheet's colour, corners, handle and width cap, over the dimmed page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingActionsRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun restorePhoneLight() = shoot("yoi54-restore-phone-light", 412, 915) { RestoreSheet() }

    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    @Test fun restorePhoneDark() = shoot("yoi54-restore-phone-dark", 412, 915) { RestoreSheet() }

    @Config(qualifiers = "w1280dp-h800dp-notnight-xhdpi")
    @Test fun restoreTabletLight() = shoot("yoi54-restore-tablet-light", 1280, 800) { RestoreSheet() }

    @Config(qualifiers = "w1280dp-h800dp-night-xhdpi")
    @Test fun restoreTabletDark() = shoot("yoi54-restore-tablet-dark", 1280, 800) { RestoreSheet() }

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun restoreTabletPortraitLight() = shoot("yoi54-restore-tablet-portrait-light", 800, 1280) { RestoreSheet() }

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun playlistMenuPhoneLight() = shoot("yoi54-playlist-menu-phone-light", 412, 915, openPlayMenu = true) { Playlist() }

    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    @Test fun playlistMenuPhoneDark() = shoot("yoi54-playlist-menu-phone-dark", 412, 915, openPlayMenu = true) { Playlist() }

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun playlistTabletLight() = shoot("yoi54-playlist-tablet-light", 800, 1280) { Playlist() }

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun playlistHeaderPhoneLight() = shoot("yoi54-playlist-header-phone-light", 412, 915) { Playlist() }

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun tipsPhoneLight() = shoot("yoi54-tips-phone-light", 412, 915) { Tips() }

    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    @Test fun tipsPhoneDark() = shoot("yoi54-tips-phone-dark", 412, 915) { Tips() }

    @Composable
    private fun RestoreSheet() {
        val scheme = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(scheme.surfaceDim)) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(top = 48.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(scheme.surfaceContainerLow),
            ) {
                CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(vertical = 22.dp)
                            .size(width = 32.dp, height = 4.dp)
                            .background(scheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
                    )
                    PlaylistRestoreSheetContent(
                        state = RestoreReviewFixtures.review,
                        backup = RestoreReviewFixtures.backup,
                        targets = previewTargets,
                        onChooseTarget = {},
                        onCheck = { _, _ -> },
                        onChoose = { _, _ -> },
                        onOpenSearch = { _, _ -> },
                        onCreate = {},
                        onChangeTarget = {},
                        onDone = {},
                    )
                }
            }
        }
    }

    @Composable
    private fun Playlist() {
        PlaylistDetailScreen(
            uiState = PlaylistPageFixtures.content(canWrite = true),
            onBackClick = {},
            onPlayAllClick = {},
            onSongClick = {},
            onRetry = {},
            onBackUp = {},
            modifier = Modifier.fillMaxSize(),
        )
    }

    @Composable
    private fun Tips() {
        CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
            TipScreen(startTip = HomeBubbleTip.MagicSharing, onBackClick = {}, modifier = Modifier.fillMaxSize())
        }
    }

    /**
     * The ▾ menu as it opens over the bar, drawn in place (a menu is a popup, a window of its own, which a
     * capture of the page's root leaves out): the Play menu's own rows, at the split's end, above the bar.
     */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun BoxScope.OpenPlayMenu() {
        val dismiss = {}
        // A popup measures its menu to its rows; laid out in the page it would fill the box.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 24.dp, bottom = 92.dp)
                .width(IntrinsicSize.Max)
                .height(IntrinsicSize.Min),
        ) {
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShapes(),
                shadowElevation = 0.dp,
            ) {
                PlayMenuItem(stringResource(R.string.cmp_play_menu_shuffle), YoinSymbols.Shuffle, dismiss) {}
                PlayMenuItem(stringResource(R.string.detail_playlist_share), YoinSymbols.Share, dismiss) {}
                PlaylistMenuRows(
                    canWrite = true,
                    offline = null,
                    onBackUp = {},
                    backingUp = false,
                    state = PlaylistPageMenuState(),
                    dismissMenu = dismiss,
                )
            }
        }
    }

    private fun shoot(
        name: String,
        widthDp: Int,
        heightDp: Int,
        openPlayMenu: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    Box(Modifier.fillMaxSize()) {
                        content()
                        if (openPlayMenu) OpenPlayMenu()
                    }
                }
            }
        }
        settle()
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun settle() {
        repeat(6) {
            rule.mainClock.advanceTimeBy(500L)
            Thread.sleep(120)
        }
        rule.waitForIdle()
    }
}
