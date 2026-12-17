import Accelerate
import CYoinSing
import Foundation

/// Where the audio the tap is playing sits on a [SingVocalStore]'s timeline, to the sample: a Swift port of :shared
/// `SingLiveAligner` (normalised cross-correlation of a short capture of the input against the track's mono mix
/// reference, within ±[maxLagMs] of the claimed position; the same thresholds). The tap's claimed position is the
/// source time AVFoundation hands it, normally exact for the same decode — this is the safety net that keeps a vocal
/// that doesn't line up (a decoder that counts priming differently, a seek that lands off) from being subtracted at
/// all, instead of comb-filtering the voice.
enum SingAligner {
    static let minCorrelation = 0.99
    static let minRms = 5e-4
    static let maxLagMs = 500
    private static let tie = 0.002

    enum Result: Equatable {
        case found(offset: Int64, correlation: Double)
        case quiet
        case noMatch
    }

    /// [scratch] must hold 2 × maxLag + [count] floats plus the scores (see [scratchFloats]).
    static func align(
        capture: UnsafePointer<Float>, count: Int, claimedStart: Int64, store: SingVocalStore,
        scratch: UnsafeMutablePointer<Float>, scratchCount: Int, maxLagMs: Int = maxLagMs
    ) -> Result {
        guard count > 0 else { return .quiet }
        var energy = 0.0
        for i in 0..<count { energy += Double(capture[i]) * Double(capture[i]) }
        if (energy / Double(count)).squareRoot() < minRms { return .quiet }

        let maxLag = Int64(maxLagMs) * Int64(store.sampleRate) / 1000
        let frames = Int64(store.frames)
        let refStart = Int(min(max(claimedStart - maxLag, 0), frames))
        let refEnd = Int(min(max(claimedStart + Int64(count) + maxLag, 0), frames))
        let refLength = refEnd - refStart
        if refLength < count { return .noMatch }
        let lags = refLength - count
        guard refLength + (lags + 1) <= scratchCount else { return .noMatch }
        let ref = scratch
        let r = scratch.advanced(by: refLength)
        for i in 0..<refLength { ref[i] = store.reference(refStart + i) }
        // r[k] = Σ ref[k + i]·capture[i] (vDSP_conv with a forward filter is a correlation).
        vDSP_conv(ref, 1, capture, 1, r, 1, vDSP_Length(lags + 1), vDSP_Length(count))

        // Window energies of the reference, by a running sum in double.
        var window = 0.0
        for i in 0..<count { window += Double(ref[i]) * Double(ref[i]) }
        var best = -1.0
        var bestK = -1
        var scores = [Double](repeating: 0, count: lags + 1)
        for k in 0...lags {
            if k > 0 {
                let out = Double(ref[k - 1]), inn = Double(ref[k + count - 1])
                window += inn * inn - out * out
            }
            let s = window > 1e-12 ? Double(r[k]) / (energy * window).squareRoot() : 0
            scores[k] = s
            if s > best { best = s; bestK = k }
        }
        if best < minCorrelation || bestK < 0 { return .noMatch }
        var chosen = -1
        var chosenDistance = Int64.max
        for k in 0...lags where scores[k] >= best - tie {
            let distance = abs(Int64(refStart + k) - claimedStart)
            if distance < chosenDistance {
                chosen = k
                chosenDistance = distance
            }
        }
        return .found(offset: Int64(refStart + chosen) - claimedStart, correlation: scores[chosen])
    }

    /// Scratch floats [align] needs at [maxRate] for a [captureFrames] capture.
    static func scratchFloats(maxRate: Int, captureFrames: Int) -> Int {
        let maxLag = maxLagMs * maxRate / 1000
        return 2 * (2 * maxLag + captureFrames) + 16
    }
}

/// One alignment request of a tap, reused: the tap fills [capture] (state filling), hands it over (ready); the align
/// thread runs [SingAligner.align] and leaves the answer (done) for the tap to pick up. The atomic [state] orders the
/// hand-offs, as :shared `SingAlignJob`'s volatile state does.
final class SingAlignJob {
    static let idle: Int32 = 0
    static let filling: Int32 = 1
    static let ready: Int32 = 2
    static let done: Int32 = 3

    let capture: UnsafeMutablePointer<Float>
    let capacity: Int
    var count = 0
    var claimedStart: Int64 = 0
    var epoch = 0
    /// The store the capture is to be placed on (unretained: the binding keeps it alive while the tap uses it, and
    /// retired bindings stay alive well past any alignment).
    var store: Unmanaged<SingVocalStore>?
    var result: SingAligner.Result = .noMatch
    private let statePtr: UnsafeMutablePointer<Int32>

    init(capacity: Int) {
        self.capacity = capacity
        capture = .allocate(capacity: capacity)
        statePtr = .allocate(capacity: 1)
        statePtr.initialize(to: Self.idle)
    }

    deinit {
        capture.deallocate()
        statePtr.deallocate()
    }

    var state: Int32 {
        get { yoin_i32_load_acquire(statePtr) }
        set { yoin_i32_store_release(statePtr, newValue) }
    }
}

/// One thread for every tap's alignments: [submit] stores the job and signals; nothing else on the audio thread.
final class SingAlignThread: @unchecked Sendable {
    static let shared = SingAlignThread()

    private let signal = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var queue: [SingAlignJob] = []
    private let scratchCount = SingAligner.scratchFloats(maxRate: 192_000, captureFrames: SingTapContext.maxCaptureFrames)
    private let scratch: UnsafeMutablePointer<Float>

    private init() {
        scratch = .allocate(capacity: scratchCount)
        let thread = Thread { [unowned self] in self.loop() }
        thread.name = "YoinSingAlign"
        thread.qualityOfService = .userInitiated
        thread.start()
    }

    /// From the audio thread: the job is ready. Its slot was reserved when the tap was made ([reserve]), so this only
    /// signals; the job is found by its state.
    func submit(_ job: SingAlignJob) {
        signal.signal()
    }

    /// Keeps [job] in the thread's list (when a tap is made; not on the audio thread).
    func reserve(_ job: SingAlignJob) {
        lock.lock(); queue.append(job); lock.unlock()
    }

    /// Drops [job] (its tap is gone).
    func release(_ job: SingAlignJob) {
        lock.lock(); queue.removeAll { $0 === job }; lock.unlock()
    }

    private func loop() {
        while true {
            signal.wait()
            lock.lock()
            let jobs = queue.filter { $0.state == SingAlignJob.ready }
            lock.unlock()
            for job in jobs {
                if let store = job.store?.takeUnretainedValue() {
                    job.result = SingAligner.align(
                        capture: job.capture, count: job.count, claimedStart: job.claimedStart, store: store,
                        scratch: scratch, scratchCount: scratchCount
                    )
                } else {
                    job.result = .noMatch
                }
                if case .found(let offset, let c) = job.result {
                    if SingTapControl.debug { say("sing: aligned at \(job.claimedStart) offset \(offset) frames (r \(String(format: "%.4f", c)))") }
                }
                job.state = SingAlignJob.done
            }
        }
    }
}
