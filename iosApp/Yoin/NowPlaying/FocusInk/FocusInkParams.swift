import Foundation

/// Every knob of the owner's Focus v15 prototype (yoin-focus-v15.html, `KDEF`) at the value the file ships with —
/// Android's FocusInkParams.kt, unchanged. docs/FOCUS-V15.md lists them with what each does.
enum FocusInkParams {
    // 主色墨（v12）
    static let acc = 0.85
    static let accArea = 0.66
    static let accEdge = 0.14
    static let adapt = 1.0

    // 切歌：沉下去 / 浮上来（v15）
    static let trDur = 1.3
    static let trLinger = 8.0
    static let trRaw = 0.6
    static let trWave = 1.2
    static let trPal = 0.5
    static let trSpin = 0.35

    // 自然流动 + 纸的质感（v6）
    static let natRev = 34.0
    static let natDiff = 0.6
    static let natIrr = 0.6
    static let natMorph = 1.0
    static let natX = 290.0
    static let natY = 640.0
    static let rough = 0.5
    static let gran = 0.4

    // 彩墨池
    static let flow = 1.7
    static let coverStill = 0.9
    static let chroma = 1.5
    static let calm = 0.45
    static let bleedSoft = 1.2

    // 彩墨碰撞（v5，默认关）: only the lyric-zone floor is live.
    static let lmin = 0.835

    // 深色 / 封面边缘 / 顶部
    static let darkL = 0.36
    static let edgeHard = 0.0
    static let edgeFlow = 0.7
    static let edgeTen = 0.6
    static let edgeVar = 0.8
    static let spill = 1.0
    static let stillLow = 1.0
    static let scrim = 0.55

    // 歌词
    static let winTop = 495.0

    // 顶部：字化回墨里
    static let exitDur = 2.2
    static let exitDrift = 88.0
    static let stir = 2.75
    static let stirSize = 1.9
    static let stirCover = 0.55

    // 底部：墨汇聚成字
    static let enDur = 1.1
    static let enDrift = 74.0
    static let emerge = 9.0

    /// While the transport shows, the ink lyrics are gone this far (pt) above its first row, fading over
    /// `lyricCutFade` pt.
    static let lyricCutGap = 16.0
    static let lyricCutFade = 40.0

    /// The scroll's ease-out: 1.1 s, cubic (viscous; the prototype's 0.75 s).
    static let scrollSec = 1.1
    /// The leaving line's own, gentler glide: 1.3 s, quadratic (the prototype's 0.9 s).
    static let leaveGlideSec = 1.3
    static let swapAt = 0.45

    /// Lyric type: the app's original Focus lyric list — the current line bodyLarge × 1.6, the rest bodyMedium × 1.6.
    static let fsActive = 25.6
    static let fsRest = 22.4
    static let lineHeight = 1.5
    static let gap = 13.0
    static let pad = 30.0
    static let lyricX = 28.0

    /// Cover's bottom dissolve, share of its height (before the per-track depth).
    static let coverFadeBottom = 0.30
    static let grainLight = 0.042
    static let grainDark = 0.055

    /// Pattern scale reference: 420 pt is one pattern unit on a phone.
    static let patternDp = 420.0
}

/// The Focus interaction layer's knobs, at the focus-interact prototype's defaults (Android FocusInteractParams).
enum FocusInteractParams {
    /// How far the ink goes with the lyrics (1 = as far as they do).
    static let seekStir = 1.0
    /// The stirred band's width / the eddy's size (× 118 pt).
    static let seekBand = 1.0
    /// How long stirred ink takes to go back into the pool (s).
    static let relax = 1.6
    /// How far the ripple swings the ink (pt).
    static let ripAmp = 7.0
    /// The ripple's speed (pt/s).
    static let ripSpeed = 240.0
    /// Its wavelength (pt).
    static let ripLen = 46.0
    /// Its decay (s).
    static let ripDamp = 1.0
    /// Ink density: denser where the ring squeezes, thinner where it stretches.
    static let ripInk = 0.55
    /// How far the sweep's front carries the ink (pt).
    static let sweep = 48.0
    /// Its speed (× the ripple's).
    static let sweepSpeed = 2.2
    /// How far the ink parts from the finger (pt).
    static let summon = 24.0
    /// The pool's flow rate while paused (1 = unchanged, 0 = still).
    static let pauseFlow = 0.25
    /// How long it takes to slow down / come back (s).
    static let pauseEase = 1.2
    static let seekPerLine = 0.07
    static let seekMaxSec = 1.45
    /// Reduced motion: a seek is a cut, the lyrics fading in over this (s).
    static let reducedFade = 0.35
    /// At most this many impulses at once (the pool's uniform arrays).
    static let maxImpulses = 6
}
