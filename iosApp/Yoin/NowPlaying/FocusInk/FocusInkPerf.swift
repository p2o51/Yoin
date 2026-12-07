import Metal
import QuartzCore

/*
 * Focus v15's frame budget, measured (Android FocusInkPerf): every 2 s while the stage moves, the display link's
 * ticks, the composite's draws and the pool's renders per second, the main thread's time per step and the GPU's
 * time per drawn frame (command buffer gpuStart → gpuEnd). Off unless launched with `-focusInkPerf YES`
 * (`log stream --predicate 'category == "FocusInk"'`).
 */
@MainActor
final class FocusInkPerf {
    let on = UserDefaults.standard.bool(forKey: "focusInkPerf")
    private var start = 0.0
    private var ticks = 0, draws = 0, pools = 0
    private var cpu = 0.0, cpuMax = 0.0
    private let gpu = GPUTimes()

    private final class GPUTimes: @unchecked Sendable {
        let lock = NSLock()
        var sum = 0.0, max = 0.0, n = 0
        func add(_ t: Double) {
            lock.lock(); sum += t; max = Swift.max(max, t); n += 1; lock.unlock()
        }
        func take() -> (avg: Double, max: Double, n: Int) {
            lock.lock(); defer { sum = 0; max = 0; n = 0; lock.unlock() }
            return (n > 0 ? sum / Double(n) : 0, max, n)
        }
    }

    func step(_ seconds: Double, now: Double, level: Int, poolSize: (Int, Int), active: Bool) {
        guard on else { return }
        if start == 0 { start = now }
        ticks += 1
        cpu += seconds
        cpuMax = max(cpuMax, seconds)
        guard now - start >= 2 else { return }
        let span = now - start
        let g = gpu.take()
        if active {
            FocusInkLog.log.info("""
            FocusInkPerf level \(level) pool \(poolSize.0)x\(poolSize.1) ticks/s \(Int(Double(self.ticks) / span)) \
            draws/s \(Int(Double(self.draws) / span)) pool/s \(Int(Double(self.pools) / span)) \
            step ms avg \(String(format: "%.2f", self.cpu / Double(max(self.ticks, 1)) * 1000)) \
            max \(String(format: "%.2f", self.cpuMax * 1000)) gpu ms avg \(String(format: "%.2f", g.avg * 1000)) \
            max \(String(format: "%.2f", g.max * 1000)) (\(g.n) frames)
            """)
        }
        if active, !sections.isEmpty {
            let parts = sections.sorted { $0.key < $1.key }
                .map { "\($0.key) \(String(format: "%.2f", $0.value / Double(max(ticks, 1)) * 1000))" }
            FocusInkLog.log.info("FocusInkPerf sections ms/step \(parts.joined(separator: " "), privacy: .public)")
        }
        sections = [:]
        start = now
        ticks = 0; draws = 0; pools = 0; cpu = 0; cpuMax = 0
    }

    func pool() { if on { pools += 1 } }

    private var markAt = 0.0
    private var lastMark = ""
    private var sections: [String: Double] = [:]
    /// Section timing inside a step (perf only): time since the last mark goes to the last mark's name.
    func mark(_ name: String) {
        guard on else { return }
        let t = CACurrentMediaTime()
        if !lastMark.isEmpty && name != "start" { sections[lastMark, default: 0] += t - markAt }
        lastMark = name
        markAt = t
    }

    func draw(_ cb: MTLCommandBuffer) {
        guard on else { return }
        draws += 1
        let g = gpu
        cb.addCompletedHandler { b in
            let t = b.gpuEndTime - b.gpuStartTime
            if t > 0 { g.add(t) }
        }
    }
}
