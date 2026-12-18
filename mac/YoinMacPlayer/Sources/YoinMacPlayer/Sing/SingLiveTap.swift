import AVFoundation
import CYoinSing
import Foundation
import MediaToolbox

/// The song the live tap takes the vocal out of: the item key it plays as (ReplayGainTable.key of its URL) and its
/// vocal track. [engaged] is set (atomically) the first time V applies — the moment Sing audibly cuts in, which the JVM
/// reads as Ready's hand-over (`yoin_sing_status`).
final class SingBinding {
    let key: String
    let store: SingVocalStore
    /// Which bind this is (yoin_sing_bind's answer): marks for an older one are dropped.
    let id: Int64
    private let engagedPtr: UnsafeMutablePointer<Int32>

    init(key: String, store: SingVocalStore, id: Int64 = 0) {
        self.key = key
        self.store = store
        self.id = id
        engagedPtr = .allocate(capacity: 1)
        engagedPtr.initialize(to: 0)
    }

    deinit { engagedPtr.deallocate() }

    var engaged: Bool {
        get { yoin_i32_load_acquire(engagedPtr) != 0 }
        set { yoin_i32_store_release(engagedPtr, newValue ? 1 : 0) }
    }
}

/// What every tap reads from the rest of the app (Android's `SingMixControl` + `liveBinding`): the bound song, the gain
/// to head for, how fast and along which curve (a new [generation] starts a new glide), and whether the next cut-in
/// starts at unity. Written from any thread under a lock; the audio thread only ever *tries* the lock and keeps its last
/// snapshot when it can't get it. Bindings that leave stay alive for a while ([retire]) so a tap that still holds one
/// never frees its mapping on the audio thread.
final class SingTapControl: @unchecked Sendable {
    static let shared = SingTapControl()
    static var debug: Bool { ProcessInfo.processInfo.environment["YOIN_SING_DEBUG"] != nil }

    private var lock = os_unfair_lock()
    private(set) var binding: SingBinding?
    private(set) var targetGain: Float = 1
    private(set) var rampMs = SingLiveMixCore.sliderRampMs
    private(set) var curve = SingRampCurve.linear
    private(set) var generation: Int32 = 0
    private var retired: [(SingBinding, Date)] = []
    /// Set when Sing turns on: the first tap to take the vocal out glides from 1.0 (the mix) down to the target.
    let startAtUnity: UnsafeMutablePointer<Int32> = {
        let p = UnsafeMutablePointer<Int32>.allocate(capacity: 1)
        p.initialize(to: 0)
        return p
    }()

    /// Whether AV items carry the tap (Sing on, or gliding off). Main actor (AVEngine reads it when making items).
    @MainActor var armed = false

    func setTarget(gain: Float, rampMs: Int, curve: SingRampCurve, cutIn: Bool) {
        os_unfair_lock_lock(&lock)
        targetGain = min(max(gain, 0), 1)
        self.rampMs = max(0, rampMs)
        self.curve = curve
        generation &+= 1
        os_unfair_lock_unlock(&lock)
        if cutIn { yoin_i32_store_release(startAtUnity, 1) }
    }

    func bind(_ next: SingBinding?) {
        os_unfair_lock_lock(&lock)
        let old = binding
        binding = next
        if let old { retired.append((old, Date())) }
        // Bindings left more than 10 s ago can go: no tap callback lasts that long.
        retired.removeAll { Date().timeIntervalSince($0.1) > 10 }
        os_unfair_lock_unlock(&lock)
    }

    /// The audio thread's read: nil when the lock is busy (keep the last snapshot).
    @inline(__always) func trySnapshot() -> (binding: SingBinding?, target: Float, rampMs: Int, curve: SingRampCurve, generation: Int32)? {
        guard os_unfair_lock_trylock(&lock) else { return nil }
        let s = (binding, targetGain, rampMs, curve, generation)
        os_unfair_lock_unlock(&lock)
        return s
    }

    func snapshot() -> (binding: SingBinding?, target: Float, generation: Int32) {
        os_unfair_lock_lock(&lock)
        defer { os_unfair_lock_unlock(&lock) }
        return (binding, targetGain, generation)
    }
}

/// One AV item's tap state (Android's live `SingMixerAudioProcessor`, its Media3 parts replaced by the tap's source
/// time): the position of every frame is the source time AVFoundation hands the tap, made sample-exact by aligning a
/// capture against the vocal track's mix reference ([SingAligner]); the arithmetic is [SingLiveMixCore].
final class SingTapContext {
    static let captureMs = 150
    static let skipMs = 60
    static let noMatchRetryMs = 1000
    static let quietRetryMs = 100
    static let maxCaptureFrames = captureMs * 192
    /// A buffer this close to where the last one ended continues it (no seek).
    static let continuityFrames: Int64 = 2

    let key: String
    private(set) var sampleRate = 0
    private var channels = 0
    private var interleaved = false
    private var isFloat = true
    private var core = SingLiveMixCore()
    private var seenGeneration: Int32 = -1
    private var snapshotBinding: SingBinding?
    private var snapshotTarget: Float = 1
    private var snapshotRampMs = SingLiveMixCore.sliderRampMs
    private var snapshotCurve = SingRampCurve.linear
    private var snapshotGeneration: Int32 = 0
    private var active: SingBinding?
    private var expectedNext: Int64 = -1
    private var framesSinceEpoch: Int64 = 0
    private var epoch = 0
    private var aligned = false
    private var alignOffset: Int64 = 0
    private var retryAfterFrame: Int64 = 0
    private var wanted = false
    private var captureFrames = 1
    private var skipFrames: Int64 = 0
    let job = SingAlignJob(capacity: SingTapContext.maxCaptureFrames)

    // For checks and the log (read from other threads; plain values, approximate there). "Engaged" frames are the
    // ones with the vocal fully out (availability 1).
    private(set) var framesSeen: Int64 = 0
    private(set) var framesEngaged: Int64 = 0
    private(set) var sumSquaresOutEngaged = 0.0
    private(set) var sumSquaresInEngaged = 0.0
    private(set) var lastClaimedFrame: Int64 = -1
    var isAligned: Bool { aligned }
    var alignmentOffset: Int64 { alignOffset }
    var gain: Float { core.gain }
    var availability: Float { core.availability }

    init(key: String) {
        self.key = key
        SingAlignThread.shared.reserve(job)
    }

    deinit { SingAlignThread.shared.release(job) }

    func prepare(format: AudioStreamBasicDescription) {
        sampleRate = Int(format.mSampleRate.rounded())
        channels = Int(format.mChannelsPerFrame)
        interleaved = format.mFormatFlags & kAudioFormatFlagIsNonInterleaved == 0
        isFloat = format.mFormatFlags & kAudioFormatFlagIsFloat != 0 && format.mBitsPerChannel == 32
        core.configure(rate: sampleRate)
        captureFrames = min(max(Self.captureMs * sampleRate / 1000, 1), Self.maxCaptureFrames)
        skipFrames = Int64(Self.skipMs * sampleRate / 1000)
        newEpoch()
        if SingTapControl.debug {
            say("sing tap prepared: \(sampleRate) Hz, \(channels) ch, \(interleaved ? "interleaved" : "planar"), float \(isFloat)")
        }
    }

    private func newEpoch() {
        epoch += 1
        framesSinceEpoch = 0
        aligned = false
        alignOffset = 0
        retryAfterFrame = 0
        core.availability = 0
        wanted = false
        if job.state == SingAlignJob.filling { job.state = SingAlignJob.idle }
    }

    /// The tap's process callback: [frames] frames of [list] at source frame [claimed] (−1: unknown), in place.
    func process(_ list: UnsafeMutablePointer<AudioBufferList>, frames: Int, claimed: Int64) {
        guard frames > 0, isFloat, channels == 1 || channels == 2 else { return }
        let buffers = UnsafeMutableAudioBufferListPointer(list)
        guard let p0 = buffers.first?.mData?.assumingMemoryBound(to: Float.self) else { return }
        let p1: UnsafeMutablePointer<Float>? = (!interleaved && channels == 2 && buffers.count > 1)
            ? buffers[1].mData?.assumingMemoryBound(to: Float.self) : nil
        if !interleaved && channels == 2 && p1 == nil { return }

        if let s = SingTapControl.shared.trySnapshot() {
            snapshotBinding = s.binding
            snapshotTarget = s.target
            snapshotRampMs = s.rampMs
            snapshotCurve = s.curve
            snapshotGeneration = s.generation
        }
        if seenGeneration == -1 {
            // First samples: take the gain as it stands, no glide.
            core.setGain(snapshotTarget)
            seenGeneration = snapshotGeneration
        }
        if snapshotGeneration != seenGeneration {
            seenGeneration = snapshotGeneration
            core.startRamp(target: snapshotTarget, ms: snapshotRampMs, curve: snapshotCurve)
        }
        framesSeen += Int64(frames)
        lastClaimedFrame = claimed

        // A jump in the source time (a seek, a loop, a new item): a new stretch, placed and aligned afresh.
        if claimed < 0 || expectedNext < 0 || abs(claimed - expectedNext) > Self.continuityFrames {
            newEpoch()
        }
        expectedNext = claimed < 0 ? -1 : claimed + Int64(frames)

        let desired: SingBinding? = (snapshotBinding?.key == key) ? snapshotBinding : nil
        if active !== desired && core.availability == 0 { switchTo(desired) }
        guard let binding = active, claimed >= 0 else {
            core.advanceGain(frames)
            framesSinceEpoch += Int64(frames)
            return
        }
        let store = binding.store
        let placed = store.sampleRate == sampleRate
        if placed && !aligned && binding === desired { serviceAlignment(store, claimed: claimed) }
        let readable = placed && aligned
        let base = claimed + alignOffset
        let rampFrames = Int64(core.availabilityRampFrames)
        let coveredEnd = readable ? store.readyEnd(from: base, limit: base + Int64(frames) + rampFrames + 1) : Int64.min
        var capturing = job.state == SingAlignJob.filling && job.epoch == epoch
        let trackFrames = Int64(store.frames)
        let stride = interleaved ? channels : 1

        for f in 0..<frames {
            let li = f * stride
            let left = p0[li]
            let right: Float = channels == 2 ? (interleaved ? p0[li + 1] : p1![f]) : left
            if capturing {
                job.capture[job.count] = channels == 2 ? 0.5 * (left + right) : left
                job.count += 1
                if job.count >= captureFrames {
                    job.state = SingAlignJob.ready
                    SingAlignThread.shared.submit(job)
                    capturing = false
                }
            }
            let index = base + Int64(f)
            let want = readable && binding === desired && index >= 0 && (coveredEnd &- index) > rampFrames
            if want != wanted { wanted = want }
            if want && !binding.engaged { engage(binding) }
            let s = core.step(want: want, inVocal: readable && index < coveredEnd, inSong: index >= 0 && index < trackFrames)
            if s != SingLiveMixCore.pass {
                let i = Int(index)
                let out: Float
                if channels == 2 {
                    out = SingLiveMixCore.mixFloat(left, s, store.vocalLeft(i))
                    let outR = SingLiveMixCore.mixFloat(right, s, store.vocalRight(i))
                    p0[li] = out
                    if interleaved { p0[li + 1] = outR } else { p1![f] = outR }
                } else {
                    out = SingLiveMixCore.mixFloat(left, s, store.vocalMono(i))
                    p0[li] = out
                }
                // Fully in (past the availability ramp): what the checks measure.
                if core.availability >= 1 {
                    sumSquaresOutEngaged += Double(out) * Double(out)
                    sumSquaresInEngaged += Double(left) * Double(left)
                    framesEngaged += 1
                }
            }
        }
        framesSinceEpoch += Int64(frames)
    }

    private func engage(_ binding: SingBinding) {
        binding.engaged = true
        if yoin_i32_exchange(SingTapControl.shared.startAtUnity, 0) == 1 {
            core.cutIn(target: snapshotTarget)
            seenGeneration = snapshotGeneration
        }
    }

    private func switchTo(_ binding: SingBinding?) {
        active = binding
        wanted = false
        aligned = false
        alignOffset = 0
        retryAfterFrame = 0
        if job.state == SingAlignJob.filling { job.state = SingAlignJob.idle }
    }

    private func serviceAlignment(_ store: SingVocalStore, claimed: Int64) {
        switch job.state {
        case SingAlignJob.done:
            let result = job.result
            let current = job.epoch == epoch && job.store?.takeUnretainedValue() === store
            job.state = SingAlignJob.idle
            if current {
                switch result {
                case .found(let offset, _):
                    aligned = true
                    alignOffset = offset
                    return
                case .quiet:
                    retryAfterFrame = framesSinceEpoch + Int64(Self.quietRetryMs * sampleRate / 1000)
                case .noMatch:
                    retryAfterFrame = framesSinceEpoch + Int64(Self.noMatchRetryMs * sampleRate / 1000)
                }
            }
            startCapture(store, claimed: claimed)
        case SingAlignJob.idle:
            startCapture(store, claimed: claimed)
        default:
            break
        }
    }

    private func startCapture(_ store: SingVocalStore, claimed: Int64) {
        if framesSinceEpoch < skipFrames || framesSinceEpoch < retryAfterFrame { return }
        job.store = Unmanaged.passUnretained(store)
        job.epoch = epoch
        job.claimedStart = claimed
        job.count = 0
        job.state = SingAlignJob.filling
    }
}

/// MTAudioProcessingTap plumbing: one tap (and one [SingTapContext]) per AV item, made when the item is (Sing armed)
/// and kept with it, so a new audio mix (a ReplayGain change) reuses it. Pre-effects: the tap sees the decoded audio
/// before the mix's volume, the scale the vocal track was decoded at.
enum SingLiveTap {
    private static var contextKey = 0
    private static var tapKey = 0

    /// [item]'s tap, made on first use for the song [key].
    static func tap(for item: AVPlayerItem, key: String) -> MTAudioProcessingTap? {
        if let existing = objc_getAssociatedObject(item, &tapKey) {
            return (existing as! MTAudioProcessingTap)
        }
        let context = SingTapContext(key: key)
        var callbacks = MTAudioProcessingTapCallbacks(
            version: kMTAudioProcessingTapCallbacksVersion_0,
            clientInfo: Unmanaged.passRetained(context).toOpaque(),
            init: tapInit, finalize: tapFinalize, prepare: tapPrepare, unprepare: tapUnprepare, process: tapProcess
        )
        var tap: MTAudioProcessingTap?
        let status = MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks, kMTAudioProcessingTapCreationFlag_PreEffects, &tap)
        guard status == noErr, let tap else {
            Unmanaged.passUnretained(context).release()
            say("sing: tap not made (\(status))")
            return nil
        }
        objc_setAssociatedObject(item, &tapKey, tap, .OBJC_ASSOCIATION_RETAIN)
        objc_setAssociatedObject(item, &contextKey, context, .OBJC_ASSOCIATION_RETAIN)
        return tap
    }

    /// [item]'s tap state, if it has a tap (for checks and the status line).
    static func context(of item: AVPlayerItem) -> SingTapContext? {
        objc_getAssociatedObject(item, &contextKey) as? SingTapContext
    }
}

private let tapInit: MTAudioProcessingTapInitCallback = { _, clientInfo, storageOut in
    storageOut.pointee = clientInfo
}

private let tapFinalize: MTAudioProcessingTapFinalizeCallback = { tap in
    Unmanaged<SingTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).release()
}

private let tapPrepare: MTAudioProcessingTapPrepareCallback = { tap, _, format in
    Unmanaged<SingTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().prepare(format: format.pointee)
}

private let tapUnprepare: MTAudioProcessingTapUnprepareCallback = { _ in }

private let tapProcess: MTAudioProcessingTapProcessCallback = { tap, frames, _, list, framesOut, flagsOut in
    var range = CMTimeRange()
    let status = MTAudioProcessingTapGetSourceAudio(tap, frames, list, flagsOut, &range, framesOut)
    guard status == noErr else { return }
    let context = Unmanaged<SingTapContext>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue()
    let claimed = SingDecoder.frame(of: range.start, rate: context.sampleRate)
    context.process(list, frames: Int(framesOut.pointee), claimed: claimed)
}
