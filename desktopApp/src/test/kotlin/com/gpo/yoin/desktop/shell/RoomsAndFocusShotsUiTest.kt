@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.theme.ReduceMotion
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** YOI-250's pictures: the window's rooms and Focus at the widths 51 looked at, light and dark (`yoi250-*`, -Pyoin.shots). */
class RoomsAndFocusShotsUiTest {
    private var savedLocale: Locale = Locale.getDefault()
    private val sizes = listOf(1440 to 900, 1000 to 700, 1040 to 1060)

    @BeforeTest
    fun setUp() {
        ReduceMotion.setForTest(false)
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private fun each(name: String, title: String = "Paper Lanterns", steps: RoomsAndFocusStage.Window.(String) -> Unit) {
        RoomsAndFocusStage().use { stage ->
            for ((w, h) in sizes) for (dark in listOf(false, true)) {
                stage.run(stage.app(listOf(stage.track(title = title))), w, h, dark) { steps("yoi250-$name-${w}x$h-${if (dark) "dark" else "light"}") }
            }
        }
    }

    /** Home, the pointer on the gap beside the rail. */
    @Test
    fun home() = each("home") {
        settle(2_400)
        point(ShellLayout.GAP * 1.5f + ShellLayout.RAIL_COLLAPSED, 400f)
        frames(300)
        shot(it)
    }

    @Test
    fun album() = each("album") {
        app.nav.go(Route.Album("al-0000", DesktopSource.SUBSONIC, scrapbook = true))
        settle(2_400)
        shot(it)
    }

    @Test
    fun settings() = each("settings") {
        app.nav.go(Route.Settings)
        settle()
        shot(it)
    }

    @Test
    fun focus() = each("focus") { focusShots(it) }

    @Test
    fun focusLongTitle() = each("focus-long", title = "Every Light a Little Slower than the Last") { focusShots(it) }

    private fun RoomsAndFocusStage.Window.focusShots(name: String) {
        settle()
        app.focusMode = true
        frames(600)
        settle(800)
        shot("$name-0s")
        frames(6_000)
        point(width / 2, height / 2)
        point(width / 2, height - 12f)
        frames(600)
        shot("$name-edge")
        point(width / 2, 12f)
        frames(4_500)
        shot("$name-top")
    }
}
