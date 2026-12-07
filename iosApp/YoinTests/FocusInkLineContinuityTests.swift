import XCTest
@testable import Yoin

/// Android FocusInkLineContinuityTest (its pure parts): every line's box, scale and tone run continuously, frame by
/// frame, through line changes — the last frame before a change equals the first after it, the settled frames sit on
/// whole device pixels — including lines that wrap to two rows.
final class FocusInkLineContinuityTests: XCTestCase {
    private let density: Float = 3
    private let dt = 1 / 120.0
    private let lh = Float(FocusInkParams.fsActive * FocusInkParams.lineHeight)

    private struct ListClock: FocusSongClock {
        var starts: [Double]
        var lineCount: Int { starts.count }
        func startSec(_ i: Int) -> Double { starts[i] }
    }

    /// Uneven timing, and lines 2 and 4 wrap to two rows.
    private let clock = ListClock(starts: [0, 3.1, 5.0, 9.4, 11.0, 14.2, 18.0, 19.6, 23.5, 27.0])
    private lazy var metrics: [FocusLineMetric] = (0..<clock.lineCount).map {
        FocusLineMetric(heightDp: lh * ($0 == 2 || $0 == 4 ? 2 : 1), widthDp: 300)
    }
    private let frame = FocusLyricFrame(winTop: 442, winBottom: 813, row1: 694, lyricX: 24, lyricWidth: 364)

    private struct Pose {
        var box: [Float]
        var scale: Float
        var tone: Float
        var moving: Bool
    }

    private func poses(_ t: Double) -> [Int: Pose] {
        let m = metrics
        var out: [Int: Pose] = [:]
        for l in focusLineStates(clock, m, frame, t) {
            out[l.index] = Pose(box: focusLineBox(l, m[l.index], frame, density), scale: l.scale, tone: l.tone, moving: l.moving)
        }
        return out
    }

    func test_should_moveEveryLineContinuously_when_linesChange() {
        var prev: [Int: Pose]?
        var t = 2.0
        var frames = 0
        while t < 21 {
            let now = poses(t)
            let k = clock.lineAt(t)
            let from = poses(clock.starts[k])
            let to = poses(min(clock.starts[k] + 1.0, clock.starts[k + 1] - 1e-6))
            if let p = prev {
                for (i, a) in p {
                    guard let b = now[i] else { continue }
                    for j in 0..<4 {
                        let travel = abs((to[i]?.box[j] ?? b.box[j]) - (from[i]?.box[j] ?? a.box[j]))
                        let limitPx = (3 * travel / Float(FocusInkParams.scrollSec) * Float(dt) * 1.05) * density + 1.2
                        let stepPx = abs(b.box[j] - a.box[j]) * density
                        XCTAssertLessThanOrEqual(stepPx, limitPx, "line \(i) box[\(j)] at t=\(t)")
                    }
                    XCTAssertLessThanOrEqual(abs(b.scale - a.scale), 0.02, "line \(i) scale at t=\(t)")
                    XCTAssertLessThanOrEqual(abs(b.tone - a.tone), 0.01, "line \(i) tone at t=\(t)")
                }
            }
            prev = now
            t += dt
            frames += 1
        }
        XCTAssertGreaterThan(frames, 2000)
    }

    func test_should_startFromTheOldPoseAndEndOnTheNewOne_when_aLineChanges() {
        for k in 1..<(clock.lineCount - 1) {
            let change = clock.starts[k]
            let before = poses(change - 1e-6)
            let after = poses(change)
            for (i, a) in before {
                guard let b = after[i] else { continue }
                for j in 0..<4 { XCTAssertEqual(a.box[j], b.box[j], accuracy: 0.6 / density, "line \(i) at change \(k)") }
                XCTAssertEqual(a.scale, b.scale, accuracy: 1e-3)
                XCTAssertEqual(a.tone, b.tone, accuracy: 2e-3)
            }
            let settled = poses(min(change + 1.0, clock.starts[k + 1] - 1e-6))
            for (i, p) in settled where !p.moving {
                for j in 0..<2 {
                    let px = p.box[j] * density
                    XCTAssertEqual(px.rounded(), px, accuracy: 1e-3, "line \(i) settled on a pixel")
                }
            }
        }
    }

    func test_should_keepTwoRowLinesWhole_when_theyMove() {
        let m = metrics
        for t in [4.9, 5.0, 5.2, 5.6, 6.0] {
            let l = focusLineStates(clock, m, frame, t).first { $0.index == 2 }!
            let box = focusLineBox(l, m[2], frame, density)
            XCTAssertEqual((m[2].heightDp + 2 * Float(FocusInkParams.pad)) * l.scale, box[3], accuracy: 1e-3)
        }
    }

    func test_should_useTheOriginalFocusLyricSizes_when_drawn() {
        // the app's own Focus list: bodyLarge (16 / 24) and bodyMedium (14) × FocusLyricScale (1.6)
        XCTAssertEqual(16 * 1.6, FocusInkParams.fsActive, accuracy: 1e-9)
        XCTAssertEqual(14 * 1.6, FocusInkParams.fsRest, accuracy: 1e-9)
        XCTAssertEqual(24.0 / 16.0, FocusInkParams.lineHeight, accuracy: 1e-9)
    }

    func test_should_joinTheToneStepsSmoothly_when_aLineMovesPastAStep() {
        XCTAssertEqual(0.05, focusTone(0, 0))
        XCTAssertEqual(0.05, focusTone(1, 0))
        XCTAssertEqual(0.09, focusTone(2, 0), accuracy: 1e-6)
        XCTAssertEqual(0.30, focusTone(3, 0), accuracy: 1e-6)
        XCTAssertEqual(0, focusTone(1, 1))
        var p = focusTone(0, 0)
        for i in 1...400 {
            let v = focusTone(Float(i) / 100, 0)
            XCTAssertLessThan(abs(v - p), 0.01)
            p = v
        }
    }
}
