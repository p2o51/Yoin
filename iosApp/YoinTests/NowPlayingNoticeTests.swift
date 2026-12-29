import Observation
import XCTest
@testable import Yoin

/// Now Playing's switches tell their readers of a change once it is stored (as `PathNoticeTests`): SwiftUI sometimes
/// draws right inside the notice, and a view told beforehand kept the old value (an open page without its header).
@MainActor
final class NowPlayingNoticeTests: XCTestCase {
    /// Reads one value as a view does, and again inside each notice, as SwiftUI does when it draws there.
    @MainActor private final class Reader {
        private let read: () -> Bool
        private(set) var shown = false
        private(set) var draws = 0

        init(_ read: @escaping () -> Bool) {
            self.read = read
            draw()
        }

        private func draw() {
            draws += 1
            shown = withObservationTracking(read) { [weak self] in MainActor.assumeIsolated { self?.draw() } }
        }
    }

    func test_should_showEverySwitch_when_aViewDrawsInsideTheNotice() {
        let np = NowPlayingPresentation()
        let switches: [(String, () -> Bool)] = [
            ("mounted", { np.mounted }), ("inFlight", { np.inFlight }), ("chromeReady", { np.chromeReady }),
            ("glassReady", { np.glassReady }), ("focusEntryReady", { np.focusEntryReady }),
            ("controlsGlassReady", { np.controlsGlassReady }), ("controlsGlassMounted", { np.controlsGlassMounted }),
            ("dragging", { np.dragging }), ("warming", { np.warming }), ("focusClosing", { np.focusClosing }),
        ]
        let readers = switches.map { Reader($0.1) }
        func check(_ step: String, line: UInt = #line) {
            for (s, r) in zip(switches, readers) { XCTAssertEqual(r.shown, s.1(), "\(s.0), \(step)", line: line) }
        }

        np.prewarm()
        XCTAssertTrue(np.mounted && np.warming)
        check("finger down on the pill")
        np.show(true)
        check("opening")
        np.stepSpringProgress(0.8, open: true)
        XCTAssertTrue(np.chromeReady)
        check("nearly open: the header fades in")
        np.stepSpringProgress(1, open: true)
        np.finishOpenForFocus()
        XCTAssertFalse(np.inFlight)
        check("open")
        np.dragChanged(300)
        XCTAssertTrue(np.dragging)
        check("held")
        np.snapOpen()
        np.focusPull = true
        np.show(false)
        XCTAssertTrue(np.focusClosing)
        check("folding from Focus")
    }

    func test_should_tellNobody_when_nothingChanges() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        let reader = Reader { np.chromeReady }
        np.stepSpringProgress(1, open: true)
        np.snapOpen()
        XCTAssertEqual(reader.draws, 1)
    }
}
