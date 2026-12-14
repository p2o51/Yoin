import XCTest

/// YOI-70: while the progress bar is dragged the lyrics jump to the finger's time (before the release); letting go
/// seeks there; an oval × rides above the finger, and letting go on it calls the drag off (no seek). In the normal
/// Now Playing (the compact lyric lines) and in Focus (the ink stage).
///
/// Needs a mock Subsonic server with a song of synced lyrics (`YOIN_SCRUB_SERVER`, default 127.0.0.1:4981, album
/// al1: "Paper Lanterns", lines at 3 s + 6 s·i); skipped when nothing answers. `TEST_RUNNER_YOI70_SHOTS=<dir>` on
/// the xcodebuild line saves the mid-drag, hot-× and after-release screenshots there too (they are always attached
/// to the result bundle).
final class ProgressScrubLyricsUITests: XCTestCase {
    private let server = ProcessInfo.processInfo.environment["YOIN_SCRUB_SERVER"] ?? "http://127.0.0.1:4981"
    private let shotsDir = ProcessInfo.processInfo.environment["YOI70_SHOTS"]

    /// The mock song's lines: line i starts at 3 + 6·i s.
    private let lines = [
        "The harbour lights are coming on",
        "We fold the evening into boats and send them all the way down where the river goes",
        "Your name is written on the sail",
        "I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships",
        "Paper lanterns",
    ]

    override func setUp() {
        continueAfterFailure = true
    }

    private func serverUp() -> Bool {
        guard let url = URL(string: "\(server)/rest/ping.view?u=demo&p=demo&v=1.16.1&c=qa") else { return false }
        let done = expectation(description: "ping")
        nonisolated(unsafe) var up = false
        URLSession.shared.dataTask(with: url) { data, _, _ in
            up = data != nil
            done.fulfill()
        }.resume()
        wait(for: [done], timeout: 3)
        return up
    }

    private func launch(_ extra: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-openIn.friendsAppsPromptSeen", "YES",
                               "-subsonicURL", server, "-subsonicUser", "demo", "-subsonicPass", "demo",
                               "-serverPlay", "album:al1", "-serverOpenNowPlaying", "YES"] + extra
        app.launch()
        return app
    }

    private func bar(_ app: XCUIApplication) -> XCUIElement { app.otherElements["Playback position"].firstMatch }

    private static func seconds(_ s: Substring) -> Double? {
        let parts = s.split(separator: ":").compactMap { Double($0) }
        return parts.count == 2 ? parts[0] * 60 + parts[1] : nil
    }

    /// The bar's "m:ss of m:ss": the time it shows and the song's length.
    private func barTimes(_ app: XCUIApplication) -> (position: Double, duration: Double)? {
        let b = bar(app)
        guard b.exists, let v = b.value as? String else { return nil }
        let parts = v.components(separatedBy: " of ")
        guard parts.count == 2, let p = Self.seconds(Substring(parts[0])), let d = Self.seconds(Substring(parts[1]))
        else { return nil }
        return (p, d)
    }

    /// The elapsed time under / beside the bar ("0:16").
    private func elapsedLabel(_ app: XCUIApplication) -> Double? {
        let texts = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "^[0-9]+:[0-9][0-9]$"))
        return texts.allElementsBoundByIndex.compactMap { Self.seconds(Substring($0.label)) }.first
    }

    private func lineIndex(at sec: Double) -> Int { max(0, Int(((sec - 3) / 6).rounded(.down))) }

    /// A lyric line's centre on screen (the compact window draws every line; the current one sits at its anchor).
    private func lineY(_ app: XCUIApplication, _ i: Int) -> CGFloat? {
        guard lines.indices.contains(i) else { return nil }
        let t = app.staticTexts[lines[i]].firstMatch
        return t.exists ? t.frame.midY : nil
    }

    private func shot(_ name: String) {
        let s = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: s)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = shotsDir {
            try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
            try? s.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    /// Press `from`, drag to `to` and hold there until `hold` s have passed, then let go; `during` runs while the
    /// finger is still down (XCUICoordinate's drag blocks this thread until the lift, so the touch is synthesized
    /// on its own, as XCTest's coordinates do underneath).
    private func drag(from: XCUICoordinate, to: XCUICoordinate, hold: TimeInterval, during: () -> Void) {
        let done = expectation(description: "drag")
        let ok = SynthesizedTouch.drag(from: from.screenPoint, to: to.screenPoint, moveFor: 0.6, liftAt: 0.6 + hold) {
            DispatchQueue.main.async { done.fulfill() }
        }
        guard ok else {
            done.fulfill()
            return XCTFail("no event synthesizer")
        }
        during()
        wait(for: [done], timeout: hold + 30)
    }

    private func point(_ app: XCUIApplication, _ p: CGPoint) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: p.x, dy: p.y))
    }

    /// Focus: a tap at the title row's right end (nothing there) brings the stepped-away controls back.
    private func wake(_ app: XCUIApplication, focus: Bool) {
        guard focus else { return }
        let w = app.windows.firstMatch.frame
        point(app, CGPoint(x: w.maxX - 6, y: w.maxY - 120)).tap()
        Thread.sleep(forTimeInterval: 1.0)
    }

    private func scenario(_ app: XCUIApplication, tag: String, focus: Bool) {
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 30), "the song plays")
        // the audio has loaded (its own length known) and the song runs
        let deadline = Date().addingTimeInterval(30)
        while Date() < deadline, (barTimes(app)?.position ?? 0) < 1 { Thread.sleep(forTimeInterval: 0.5) }
        // the lyrics load (and in Focus the stage comes in, 4 s after the page, and settles: the transport takes no
        // touch while it hands over)
        Thread.sleep(forTimeInterval: focus ? 7 : 1)

        // 1. Drag along the bar, then up onto the × and let go: nothing changes.
        wake(app, focus: focus)
        guard let start = barTimes(app), start.duration > 12 else {
            return XCTFail("no playhead to read")
        }
        let f = bar(app).frame
        var duration = start.duration
        let x = { (sec: Double) in f.minX + f.width * CGFloat(sec / duration) }
        let t0 = Date()
        var hotPreview: Double?
        drag(from: point(app, CGPoint(x: x(start.position + 1), y: f.midY)),
             to: point(app, CGPoint(x: x(start.duration * 0.55), y: f.minY - ScrubCancel.lift)), hold: 2.5) {
            Thread.sleep(forTimeInterval: 1.8)
            hotPreview = barTimes(app)?.position
            shot("\(tag)-2-hot-x")
        }
        Thread.sleep(forTimeInterval: 0.6)
        let afterCancel = barTimes(app)?.position
        let elapsed = Date().timeIntervalSince(t0)
        print("YOI-70 \(tag): cancel \(start.position) → \(String(describing: afterCancel)) in \(elapsed) s; on the × the bar read \(String(describing: hotPreview))")
        if let afterCancel {
            XCTAssertLessThan(abs(afterCancel - start.position - elapsed), 2.5, "let go on the ×: no seek")
        }
        if let hotPreview {
            XCTAssertLessThan(abs(hotPreview - start.position), 4, "on the × the song's own time shows")
        }

        // 2. Drag to a later line and hold: the lyrics show it before the release; let go: the song seeks there.
        wake(app, focus: focus)
        guard let now = barTimes(app) else { return XCTFail("no playhead to read") }
        duration = now.duration
        let liveLine = lineIndex(at: now.position)
        let liveY = lineY(app, liveLine)
        // a line two or three ahead, well inside the song
        let targetSec = min(Double(3 + 6 * (liveLine + 2)) + 2.5, now.duration - 4)
        let target = lineIndex(at: targetSec)
        XCTAssertGreaterThan(target, liveLine, "the drag goes to a later line")
        var midBar: Double?, midElapsed: Double?, midY: CGFloat?, oldY: CGFloat?
        drag(from: point(app, CGPoint(x: x(now.position + 1), y: f.midY)),
             to: point(app, CGPoint(x: x(targetSec), y: f.midY)), hold: 3) {
            Thread.sleep(forTimeInterval: 2.2)
            midBar = barTimes(app)?.position
            midElapsed = elapsedLabel(app)
            midY = lineY(app, target)
            oldY = lineY(app, liveLine)
            shot("\(tag)-1-mid-drag")
        }
        print("YOI-70 \(tag): drag to \(targetSec) s (line \(target)) from \(now.position) s (line \(liveLine)); mid-drag bar \(String(describing: midBar)), time \(String(describing: midElapsed)), line \(target) at y \(String(describing: midY)) (the live line sat at \(String(describing: liveY)), now \(String(describing: oldY)))")
        if let midBar { XCTAssertEqual(midBar, targetSec, accuracy: 1.5, "mid-drag the bar reads the finger's time") }
        if let midElapsed {
            XCTAssertEqual(midElapsed, targetSec, accuracy: 1.5, "mid-drag the time shows the finger's time")
        } else if !focus {
            XCTFail("no elapsed time on show")
        }
        if !focus {
            // the compact window scrolled the dragged-to line to where the live one sat, before any seek
            if let liveY, let midY {
                XCTAssertEqual(midY, liveY, accuracy: 24, "the dragged-to line took the current line's place")
            } else {
                XCTFail("no lyric lines to read")
            }
        }
        Thread.sleep(forTimeInterval: 0.8)
        shot("\(tag)-3-after-release")
        wake(app, focus: focus)
        let after = barTimes(app)?.position
        print("YOI-70 \(tag): after release \(String(describing: after))")
        if let after {
            XCTAssertEqual(after, targetSec, accuracy: 3.5, "the release seeked to the dragged-to time")
        } else {
            XCTFail("no playhead to read")
        }
    }

    private enum ScrubCancel {
        /// The ×'s centre over the bar's top (pt), as in the app (ScrubCancelMark.lift).
        static let lift: CGFloat = 72
    }

    func test_should_previewLyricsWhileDraggingAndSeekOnRelease_when_inNowPlaying() throws {
        guard serverUp() else { throw XCTSkip("no mock Subsonic on \(server)") }
        scenario(launch([]), tag: "np", focus: false)
    }

    func test_should_previewLyricsWhileDraggingAndSeekOnRelease_when_inFocus() throws {
        guard serverUp() else { throw XCTSkip("no mock Subsonic on \(server)") }
        scenario(launch(["-npFocus", "YES"]), tag: "focus", focus: true)
    }
}

/// A touch drawn as one synthesized event (XCTest's own XCPointerEventPath / XCSynthesizedEventRecord, which
/// XCUICoordinate's gestures are made of), sent without blocking the test so it can look at the screen meanwhile.
private enum SynthesizedTouch {
    private typealias InitTouch = @convention(c) (Unmanaged<AnyObject>, Selector, CGPoint, Double) -> Unmanaged<AnyObject>
    private typealias MoveTo = @convention(c) (AnyObject, Selector, CGPoint, Double) -> Void
    private typealias LiftUp = @convention(c) (AnyObject, Selector, Double) -> Void
    private typealias InitRecord = @convention(c) (Unmanaged<AnyObject>, Selector, NSString, Int) -> Unmanaged<AnyObject>
    private typealias Synthesize = @convention(c) (AnyObject, Selector, AnyObject, AnyObject) -> Void

    private static func imp<T>(_ object: AnyObject, _ name: String, as: T.Type) -> (Selector, T)? {
        let sel = NSSelectorFromString(name)
        guard let o = object as? NSObject, o.responds(to: sel) else { return nil }
        return (sel, unsafeBitCast(o.method(for: sel), to: T.self))
    }

    private static func alloc(_ className: String) -> Unmanaged<AnyObject>? {
        guard let cls = NSClassFromString(className) as? NSObject.Type else { return nil }
        return cls.perform(NSSelectorFromString("alloc"))
    }

    /// Down at `from`, along to `to` over `moveFor` s, up at `liftAt` s (screen points).
    static func drag(from: CGPoint, to: CGPoint, moveFor: Double, liftAt: Double,
                     completion: @escaping @Sendable () -> Void) -> Bool {
        guard let pathAlloc = alloc("XCPointerEventPath"), let recordAlloc = alloc("XCSynthesizedEventRecord"),
              let (initSel, initTouch) = imp(pathAlloc.takeUnretainedValue(), "initForTouchAtPoint:offset:", as: InitTouch.self),
              let (recSel, initRecord) = imp(recordAlloc.takeUnretainedValue(), "initWithName:interfaceOrientation:",
                                             as: InitRecord.self)
        else { return false }
        let path = initTouch(pathAlloc, initSel, from, 0).takeRetainedValue()
        guard let (moveSel, move) = imp(path, "moveToPoint:atOffset:", as: MoveTo.self),
              let (liftSel, lift) = imp(path, "liftUpAtOffset:", as: LiftUp.self) else { return false }
        let steps = 12
        for k in 1...steps {
            let t = Double(k) / Double(steps)
            let p = CGPoint(x: from.x + (to.x - from.x) * t, y: from.y + (to.y - from.y) * t)
            move(path, moveSel, p, 0.15 + moveFor * t)
        }
        lift(path, liftSel, liftAt)
        let record = initRecord(recordAlloc, recSel, "YOI-70 drag" as NSString, 1).takeRetainedValue()
        _ = (record as? NSObject)?.perform(NSSelectorFromString("addPointerEventPath:"), with: path)
        guard let synth = XCUIDevice.shared.perform(NSSelectorFromString("eventSynthesizer"))?.takeUnretainedValue(),
              let (synthSel, synthesize) = imp(synth, "synthesizeEvent:completion:", as: Synthesize.self)
        else { return false }
        let done: @convention(block) (Bool, NSError?) -> Void = { _, error in
            if let error { print("YOI-70 synthesized drag: \(error)") }
            completion()
        }
        synthesize(synth, synthSel, record, unsafeBitCast(done, to: AnyObject.self))
        return true
    }
}
