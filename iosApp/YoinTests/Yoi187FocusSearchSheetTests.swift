import Observation
import os
import XCTest
@testable import Yoin

@MainActor
final class Yoi187FocusSearchSheetTests: XCTestCase {
    // MARK: - F2: Non-pull-down close from Focus

    func test_f2_nonPullDownCloseFromFocusSetsFocusClosing() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        np.focusPull = true
        XCTAssertFalse(np.focusClosing)
        XCTAssertEqual(np.pullOffset, 0)

        // Route link, TrackMenu Go to Album, or `isIdle` closes via `show(false)` without a pull gesture.
        np.show(false)
        XCTAssertTrue(np.focusClosing)
        XCTAssertTrue(np.closing)
        XCTAssertTrue(np.inFlight)
    }

    func test_f2_nonPullDownCloseOutsideFocusLeavesFocusClosingFalse() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        np.focusPull = false

        np.show(false)
        XCTAssertFalse(np.focusClosing)
        XCTAssertTrue(np.closing)
    }

    // MARK: - F4: Mid-close reopen from `focusClosing`

    func test_f4_reopenMidFocusClosingSpringsPullOffsetInsteadOfSnapping() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        np.focusPull = true

        np.focusPullChanged(220, closeTravel: 874)
        let pulled = np.pullOffset
        XCTAssertGreaterThan(pulled, 100)

        let closed = np.focusPullEnded(220, velocity: 700, predicted: 500)
        XCTAssertTrue(closed)
        XCTAssertTrue(np.focusClosing)
        XCTAssertTrue(np.closing)

        // Reopen mid-close: `focusClosing` clears, and `pullOffset` springs smoothly back to 0
        // rather than snapping to 0 in a single frame.
        np.show(true)
        XCTAssertFalse(np.focusClosing)
        XCTAssertFalse(np.closing)
        XCTAssertGreaterThan(np.pullOffset, 0.5)
        XCTAssertTrue(np.isPullSpringRunning)
    }

    func test_f4_reopenWhilePullOffsetSettlingSpringsSmoothlyInsteadOfSnapping() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        np.focusPull = true

        np.focusPullChanged(90, closeTravel: 874)
        let closed = np.focusPullEnded(90, velocity: 0, predicted: 90)
        XCTAssertFalse(closed)
        XCTAssertGreaterThan(np.pullOffset, 0.5)
        XCTAssertTrue(np.isPullSpringRunning)

        np.show(true)
        XCTAssertGreaterThan(np.pullOffset, 0.5)
        XCTAssertTrue(np.isPullSpringRunning)
    }

    // MARK: - F8: Focus pull mid-drag flip & normal drag cleanup

    func test_f8_focusPullFinishesCleanlyEvenIfFocusPullFlipsFalseMidDrag() {
        let np = NowPlayingPresentation()
        np.snapOpen()
        np.focusPull = true

        np.focusPullChanged(100, closeTravel: 874)
        XCTAssertTrue(np.isPullingFocus)
        XCTAssertGreaterThan(np.pullOffset, 50)

        // `focusPull` flips false mid-gesture; `isPullingFocus` stays true so `onEnded`
        // still routes to `focusPullEnded` and cleans up cleanly.
        np.focusPull = false
        XCTAssertTrue(np.isPullingFocus)

        let closed = np.focusPullEnded(100, velocity: 0, predicted: 100)
        XCTAssertFalse(closed)
        XCTAssertFalse(np.isPullingFocus)
        XCTAssertTrue(np.isPullSpringRunning)

        // Starting a normal drag while `pullSpring` is settling stops `pullSpring` and resets `pullOffset`.
        np.dragChanged(40)
        XCTAssertTrue(np.dragging)
        XCTAssertEqual(np.pullOffset, 0)
        XCTAssertFalse(np.isPullSpringRunning)
    }

    // MARK: - F7: FocusEntryGate & `focusEntryReady` / `finishOpenForFocus`

    func test_f7_focusEntryGateDecisions() {
        // Settled -> enter immediately
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: false, closing: false, focusEntryReady: false), .enterNow)
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: false, closing: false, focusEntryReady: true), .enterNow)
        // Opening mid-flight before 0.98 -> defer
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: true, closing: false, focusEntryReady: false), .deferUntilSettled)
        // Opening spring tail (>= 0.98) -> enter immediately without waiting ~0.2 s tail
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: true, closing: false, focusEntryReady: true), .enterNow)
        // Closing always drops, even if `focusEntryReady` were true
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: true, closing: true, focusEntryReady: false), .drop)
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: true, closing: true, focusEntryReady: true), .drop)
        XCTAssertEqual(FocusEntryGate.evaluate(inFlight: false, closing: true, focusEntryReady: true), .drop)
    }

    func test_f7_focusEntryReadyFlipsDiscretelyAtThresholdAndResetsOnClose() {
        let np = NowPlayingPresentation()
        np.show(true)
        XCTAssertTrue(np.inFlight)
        XCTAssertFalse(np.focusEntryReady)

        // Track discrete `focusEntryReady` invalidations through intermediate open frames 0.0 -> 0.97.
        let invalidations = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = np.focusEntryReady
        } onChange: {
            invalidations.withLock { $0 += 1 }
        }

        for p: CGFloat in [0.10, 0.45, 0.72, 0.90, 0.97] {
            np.stepSpringProgress(p, open: true)
            XCTAssertFalse(np.focusEntryReady)
        }
        XCTAssertEqual(invalidations.withLock { $0 }, 0)

        // Crossing `focusReadyProgress` (0.98) fires exactly one discrete flip to true.
        np.stepSpringProgress(0.98, open: true)
        XCTAssertTrue(np.focusEntryReady)
        XCTAssertEqual(invalidations.withLock { $0 }, 1)

        // Further tail frames 0.985 -> 0.995 do not re-trigger `focusEntryReady` observers.
        let tailInvalidations = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = np.focusEntryReady
        } onChange: {
            tailInvalidations.withLock { $0 += 1 }
        }
        np.stepSpringProgress(0.985, open: true)
        np.stepSpringProgress(0.995, open: true)
        XCTAssertEqual(tailInvalidations.withLock { $0 }, 0)

        // Closing immediately resets `focusEntryReady` to false.
        np.show(false)
        XCTAssertFalse(np.focusEntryReady)
        XCTAssertEqual(tailInvalidations.withLock { $0 }, 1)
    }

    func test_f7_finishOpenForFocusCompletesSpringTailWithoutForcingControlsGlassSynchronously() {
        let np = NowPlayingPresentation()
        np.show(true)
        np.stepSpringProgress(0.985, open: true)
        XCTAssertTrue(np.inFlight)
        XCTAssertTrue(np.focusEntryReady)
        // Surface glass stays continuously live while mounted; nested controls stay deferred until settle + 36 ms.
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)

        np.finishOpenForFocus()
        XCTAssertEqual(np.progress, 1, accuracy: 0.0001)
        XCTAssertFalse(np.inFlight)
        XCTAssertTrue(np.chromeReady)
        XCTAssertTrue(np.glassReady)
        // `controlsGlassReady` stays staggered (+36 ms) rather than firing synchronously on the Focus entry frame.
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertTrue(np.focusEntryReady)

        // From iPad side panel (`fromPanel == true`), controls glass is already active throughout.
        let padNP = NowPlayingPresentation()
        padNP.fromPanel = true
        padNP.show(true)
        padNP.stepSpringProgress(0.985, open: true)
        padNP.finishOpenForFocus()
        XCTAssertFalse(padNP.inFlight)
        XCTAssertTrue(padNP.controlsGlassReady)
    }

    func test_f7_coldFocusReadinessWaitPredicate() {
        XCTAssertTrue(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: true, drives: false))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: true, drives: true))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: true, hasRenderer: true, eligible: true, drives: false))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: false, eligible: true, drives: false))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: false, drives: false))
    }

    // MARK: - F3: iPad Side Panel local lyric column coordinates & `coordsAreLocal`

    func test_f3_focusLocalLyricColumnRespectsCoordsAreLocalAndPadSidePanel() {
        // iPad side panel (`coordsAreLocal == false`, 400 pt wide at x = 794 on an 1194 pt screen):
        // global column starts at 794 + 24 = 818 -> subtracts 794 -> 24 -> narrow margin -6 = 18.
        let panel = focusLocalLyricColumn(reported: (left: 818, width: 352), originX: 794,
                                          coordsAreLocal: false,
                                          stageSize: CGSize(width: 400, height: 820), twoColumn: false)
        XCTAssertEqual(panel.left, 18, accuracy: 0.01)
        XCTAssertEqual(panel.width, 364, accuracy: 0.01)

        // Phone / iPad Full morph (`coordsAreLocal == true`): `reported.left` is already stage-local,
        // so a non-zero `originX` must NEVER be double-subtracted into negative coordinates.
        let localMorph = focusLocalLyricColumn(reported: (left: 24, width: 352), originX: 794,
                                               coordsAreLocal: true,
                                               stageSize: CGSize(width: 400, height: 820), twoColumn: false)
        XCTAssertEqual(localMorph.left, 18, accuracy: 0.01)
        XCTAssertEqual(localMorph.width, 364, accuracy: 0.01)

        // iPhone full-screen (originX == 0) remains unchanged.
        let phone = focusLocalLyricColumn(reported: (left: 24, width: 342), originX: 0,
                                          coordsAreLocal: false,
                                          stageSize: CGSize(width: 390, height: 844), twoColumn: false)
        XCTAssertEqual(phone.left, 18, accuracy: 0.01)
        XCTAssertEqual(phone.width, 354, accuracy: 0.01)

        // Two-column Split View right pane (`coordsAreLocal == false`, originX == 320).
        let split = focusLocalLyricColumn(reported: (left: 750, width: 360), originX: 320,
                                          coordsAreLocal: false,
                                          stageSize: CGSize(width: 860, height: 800), twoColumn: true)
        XCTAssertEqual(split.left, 430, accuracy: 0.01)

        // Two-column morph (`coordsAreLocal == true`): keeps local left without subtracting originX.
        let splitLocal = focusLocalLyricColumn(reported: (left: 430, width: 360), originX: 320,
                                               coordsAreLocal: true,
                                               stageSize: CGSize(width: 860, height: 800), twoColumn: true)
        XCTAssertEqual(splitLocal.left, 430, accuracy: 0.01)
    }

    // MARK: - SheetRise.isActive discrete transitions

    func test_sheetRise_isActiveTransitionsDiscretely() {
        let rise = SheetRise()
        let ownerA = NSObject()
        let ownerB = NSObject()
        let sourceA = ObjectIdentifier(ownerA)
        let sourceB = ObjectIdentifier(ownerB)

        XCTAssertEqual(rise.progress, 0)
        XCTAssertFalse(rise.isActive)

        // Sub-threshold movement stays inactive.
        rise.report(sourceA, 0.009)
        XCTAssertEqual(rise.progress, 0.009, accuracy: 0.0001)
        XCTAssertFalse(rise.isActive)

        // Crossing > 0.01 flips `isActive` to true.
        rise.report(sourceA, 0.02)
        XCTAssertTrue(rise.isActive)

        // Intermediate frames while already active must NOT invalidate observers of `isActive`.
        let activeInvalidations = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = rise.isActive
        } onChange: {
            activeInvalidations.withLock { $0 += 1 }
        }
        rise.report(sourceA, 0.25)
        rise.report(sourceA, 0.50)
        rise.report(sourceA, 0.85)
        rise.report(sourceA, 1.0)
        XCTAssertEqual(activeInvalidations.withLock { $0 }, 0)
        XCTAssertTrue(rise.isActive)

        // Second overlapping source keeps `isActive` true when the first dismisses.
        rise.report(sourceB, 0.4)
        rise.report(sourceA, nil)
        XCTAssertTrue(rise.isActive)
        XCTAssertEqual(activeInvalidations.withLock { $0 }, 0)

        // Dismissing the last source drops `progress` to 0 and fires the discrete `isActive` change once.
        rise.report(sourceB, nil)
        XCTAssertEqual(rise.progress, 0)
        XCTAssertFalse(rise.isActive)
        XCTAssertEqual(activeInvalidations.withLock { $0 }, 1)
    }
}
