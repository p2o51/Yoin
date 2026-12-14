package com.gpo.yoin.ui.nowplaying.focusink

/**
 * Every knob of the owner's Focus v15 prototype (yoin-focus-v15.html, `KDEF`) at the value the
 * file ships with — the owner's "现在这个效果特别好" state: preset v6 (natural flow), 满版 top,
 * bottom 从彩墨里汇聚, middle lines R3 平, 墨色 浅, field at ½ (1 px per dp). Phone layout only.
 * docs/FOCUS-V15.md lists them with what each does and anything left out.
 */
object FocusInkParams {
    // 主色墨（v12）
    const val Acc = 0.85
    const val AccArea = 0.66
    const val AccEdge = 0.14
    const val Adapt = 1.0

    // 切歌：沉下去 / 浮上来（v15）
    const val TrDur = 1.3
    const val TrLinger = 8.0
    const val TrRaw = 0.6
    const val TrWave = 1.2
    const val TrPal = 0.5
    const val TrSpin = 0.35

    // 自然流动 + 纸的质感（v6）
    const val NatRev = 34.0
    const val NatDiff = 0.6
    const val NatIrr = 0.6
    const val NatMorph = 1.0
    const val NatX = 290.0
    const val NatY = 640.0
    const val Rough = 0.5
    const val Gran = 0.4

    // 彩墨池 (the ones the natural flow still reads)
    const val Flow = 1.7
    const val CoverStill = 0.9
    const val Chroma = 1.5
    const val Calm = 0.45
    const val BleedSoft = 1.2

    // 彩墨碰撞（v5，默认关）: acid / edge / fringe / rim all 0 — only the lyric-zone floor is live.
    const val Lmin = 0.835

    // 深色 / 封面边缘 / 顶部
    const val DarkL = 0.36
    const val EdgeHard = 0.0
    const val EdgeFlow = 0.7
    const val EdgeTen = 0.6
    const val EdgeVar = 0.8
    const val Spill = 1.0
    const val StillLow = 1.0
    const val Scrim = 0.55

    // 歌词
    const val WinTop = 495.0

    // 顶部：字化回墨里
    const val ExitDur = 2.2
    const val ExitDrift = 88.0
    const val Stir = 2.75
    const val StirSize = 1.9
    const val StirCover = 0.55

    // 底部：墨汇聚成字
    const val EnDur = 1.1
    const val EnDrift = 74.0
    const val Emerge = 9.0

    /**
     * Android (Rebecca's review, YOI-31): while the transport shows, the ink lyrics are gone this far (dp)
     * above its first row, fading over [LyricCutFade] dp — the app's own list fades 48 dp above it.
     */
    const val LyricCutGap = 16.0
    const val LyricCutFade = 40.0

    // Fixed in the prototype's code (not knobs); the owner's aesthetic (round 5, "viscous, damp: the lyric
    // scroll is slower") stretches both: prototype 0.75 s / 0.9 s.
    /** The scroll's ease-out: 1.1 s, cubic. */
    const val ScrollSec = 1.1

    /** The leaving line's own, gentler glide: 1.3 s, quadratic. */
    const val LeaveGlideSec = 1.3
    const val SwapAt = 0.45

    /**
     * Lyric type: the app's original Focus lyric list (owner 2026-12-05, round 4: 「换成我们原本那个 focus
     * 里面的那个字体」) — the current line bodyLarge (16 sp / 24 sp) and the rest bodyMedium (14 sp), both ×
     * FocusLyricScale (1.6), in sp (they follow the font scale); faces in FocusInkStage. Rows share the
     * current line's line height (24 / 16). The prototype's were 27 / 22 dp at 700 / 480, line height 1.24.
     */
    const val FsActive = 25.6
    const val FsRest = 22.4
    const val LineHeight = 1.5
    const val Gap = 13.0
    const val Pad = 30.0
    const val LyricX = 28.0

    /** Cover's bottom dissolve, share of its height (before the per-track depth). */
    const val CoverFadeBottom = 0.30
    const val GrainLight = 0.042
    const val GrainDark = 0.055

    /** Pattern scale reference: 420 dp is one pattern unit on a phone. */
    const val PatternDp = 420.0
}
