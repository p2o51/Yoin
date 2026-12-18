import Foundation

/// The vocal level's glide shapes: a Swift port of :shared `SingRampCurve` (the raw values are its ordinals, as the JVM
/// sends them).
enum SingRampCurve: Int32 {
    /// Click-free 20 ms linear ramp for slider moves.
    case linear = 0
    /// ~0.95 s ease-out cubic cut-in.
    case easeOutCubic = 1
    /// ~0.75 s ease-in-out exit.
    case easeInOut = 2

    func evaluate(_ t: Float) -> Float {
        let u = min(max(t, 0), 1)
        switch self {
        case .linear:
            return u
        case .easeOutCubic:
            let inv: Float = 1 - u
            return 1 - inv * inv * inv
        case .easeInOut:
            if u < 0.5 { return 2 * u * u }
            let k: Float = -2 * u + 2
            return 1 - (k * k) * 0.5
        }
    }
}

/// The arithmetic of live Sing, frame by frame: a Swift port of :shared `SingLiveMixCore` (the vocal gain g and its
/// glides, the availability a and its ramp, out = X − a·(1 − g)·V). The golden vectors
/// shared/src/commonTest/resources/golden/sing-mix.json pin both to the same numbers (SingMixGoldenTests).
/// One thread (the audio thread); allocates nothing.
struct SingLiveMixCore {
    static let pass: Float = -1
    static let availabilityRampMs = 120
    static let sliderRampMs = 20
    static let cutInGlideMs = 950
    static let cutOutGlideMs = 750

    private(set) var sampleRate = 0
    private(set) var gain: Float = 1
    private var rampStartGain: Float = 1
    private var rampTarget: Float = 1
    private var rampTotal = 0
    private var rampElapsed = 0
    private var rampCurve = SingRampCurve.linear
    var availability: Float = 0
    private(set) var availabilityRampFrames = 1
    private var availabilityStep: Float = 1

    var isRamping: Bool { rampTotal > 0 && rampElapsed < rampTotal }

    mutating func configure(rate: Int) {
        guard rate > 0 else { return }
        sampleRate = rate
        availabilityRampFrames = max(1, Self.availabilityRampMs * rate / 1000)
        availabilityStep = 1 / Float(availabilityRampFrames)
    }

    mutating func setGain(_ value: Float) {
        gain = value
        rampStartGain = value
        rampTarget = value
        rampTotal = 0
        rampElapsed = 0
    }

    mutating func startRamp(target: Float, ms: Int, curve: SingRampCurve) {
        let samples = Int(Int64(ms) * Int64(sampleRate) / 1000)
        if samples <= 0 {
            gain = target
            rampStartGain = target
            rampTarget = target
            rampTotal = 0
            rampElapsed = 0
            rampCurve = curve
            return
        }
        rampStartGain = gain
        rampTarget = target
        rampTotal = samples
        rampElapsed = 0
        rampCurve = curve
    }

    mutating func cutIn(target: Float) {
        gain = 1
        startRamp(target: target, ms: Self.cutInGlideMs, curve: .easeOutCubic)
    }

    mutating func nextGain() -> Float {
        if rampTotal > 0 && rampElapsed < rampTotal {
            rampElapsed += 1
            if rampElapsed >= rampTotal {
                rampTotal = 0
                gain = rampTarget
            } else {
                let progress = rampCurve.evaluate(Float(rampElapsed) / Float(rampTotal))
                gain = rampStartGain + (rampTarget - rampStartGain) * progress
            }
        }
        return gain
    }

    mutating func advanceGain(_ frames: Int) {
        guard rampTotal != 0 else { return }
        for _ in 0..<frames { _ = nextGain() }
    }

    mutating func reset() {
        setGain(1)
        rampCurve = .linear
        availability = 0
    }

    /// One frame: g one step, a one step towards [want]; the scale s = a·(1 − g) to take V out with, or [pass].
    mutating func step(want: Bool, inVocal: Bool, inSong: Bool) -> Float {
        let g = nextGain()
        availability = want ? min(1, availability + availabilityStep) : max(0, availability - availabilityStep)
        if availability > 0 && inVocal && inSong { return availability * (1 - g) }
        if availability > 0 && !inVocal { availability = 0 }
        return Self.pass
    }

    @inline(__always) static func mixFloat(_ x: Float, _ scale: Float, _ vocal: Float) -> Float {
        min(max(x - scale * vocal, -1), 1)
    }

    @inline(__always) static func mix16(_ x: Float, _ scale: Float, _ vocal: Float) -> Int16 {
        clip16((x - scale * vocal) * 32768)
    }

    /// Kotlin's `roundToInt()` (half up) then clipped to 16 bits.
    @inline(__always) static func clip16(_ v: Float) -> Int16 {
        let r = (Double(v) + 0.5).rounded(.down)
        return Int16(min(max(r, -32768), 32767))
    }
}
