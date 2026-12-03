package com.gpo.yoin.shared.nowplaying

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The layout v4 reference windows (proposal 「参考窗口落在哪」) and where each lands. */
class NowPlayingStageTest {

    private data class Window(val id: String, val width: Float, val height: Float, val sideBySide: Boolean)

    private val presets = listOf(
        Window("phone portrait", 412f, 915f, false),
        Window("phone landscape", 915f, 412f, true),
        Window("small phone", 360f, 780f, false),
        Window("Pixel Fold inner", 874f, 906f, true),
        Window("Pixel Fold inner turned", 906f, 874f, true),
        Window("Galaxy Z Fold 8 inner", 832f, 750f, true),
        Window("Galaxy Z Fold 8 inner turned", 750f, 832f, true),
        Window("Galaxy Z Fold 8 outer", 475f, 750f, false),
        Window("tablet portrait", 800f, 1280f, false),
        Window("tablet landscape", 1280f, 800f, true),
        Window("tablet split half", 640f, 800f, false),
        Window("iPad 13 landscape", 1376f, 1032f, true),
        Window("desktop 1024", 1024f, 700f, true),
        Window("desktop 1440", 1440f, 900f, true),
        Window("phone split half", 412f, 450f, false),
        Window("744 × 600", 744f, 600f, true),
        Window("tablet two-thirds split", 853f, 800f, true),
        Window("1080p", 1920f, 1080f, true),
    )

    @Test
    fun should_placeEveryReferenceWindow() {
        for (w in presets) {
            assertEquals(w.sideBySide, NowPlayingStage.sideBySide(w.width, w.height), w.id)
        }
    }

    @Test
    fun should_notJumpOnRotation_when_aFoldableInnerScreen() {
        for ((w, h) in listOf(874f to 906f, 832f to 750f)) {
            assertTrue(NowPlayingStage.sideBySide(w, h))
            assertTrue(NowPlayingStage.sideBySide(h, w))
        }
    }

    @Test
    fun should_keepTheSidePanelStacked() {
        for (w in listOf(360f, 400f, 420f)) assertFalse(NowPlayingStage.sideBySide(w, 800f))
    }

    @Test
    fun should_placeTheEdgesOfTheRule() {
        assertTrue(NowPlayingStage.sideBySide(560f, 479f))
        assertFalse(NowPlayingStage.sideBySide(559f, 479f))
        assertFalse(NowPlayingStage.sideBySide(679f, 480f))
        assertTrue(NowPlayingStage.sideBySide(680f, 800f))
        assertFalse(NowPlayingStage.sideBySide(680f, 801f))
    }

    @Test
    fun should_keepTheContentWidth_onlyFromTheWideLine() {
        assertFalse(NowPlayingStage.isWide(1103f))
        assertTrue(NowPlayingStage.isWide(1104f))
        assertTrue(NowPlayingStage.isWide(1280f))
        assertFalse(NowPlayingStage.isWide(906f))
    }

    @Test
    fun should_growTheEnlargedMarginsFrom600To760() {
        assertEquals(80f, NowPlayingStage.enlargedMargins(600f))
        assertEquals(100f, NowPlayingStage.enlargedMargins(640f))
        assertEquals(120f, NowPlayingStage.enlargedMargins(680f))
        assertEquals(160f, NowPlayingStage.enlargedMargins(760f))
        assertEquals(160f, NowPlayingStage.enlargedMargins(800f))
    }
}
