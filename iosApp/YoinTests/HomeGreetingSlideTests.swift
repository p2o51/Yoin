import XCTest
@testable import Yoin

/// Home's greeting said once (Android PR #419): it slides off right as the bubble's mark comes out and stays away
/// until the time of day moves on or the app comes back after a long while; the first idle wait is about 3 s while
/// it is up.
@MainActor
final class HomeGreetingSlideTests: XCTestCase {
    override func tearDown() async throws {
        HomeGreetingAwayLatch.shared.awayFor = nil
        HomeGreetingAwayLatch.shared.didBecomeActive()
    }

    func testSlidesItsFullWidthPastTheClipEdge() {
        XCTAssertEqual(HomeGreetingLine.slideOffset(slide: 0, width: 120, titleStep: 0), 0)
        XCTAssertEqual(HomeGreetingLine.slideOffset(slide: 0.5, width: 120, titleStep: 0), 62)
        XCTAssertEqual(HomeGreetingLine.slideOffset(slide: 1, width: 120, titleStep: 0), 124, "out through its own right edge")
    }

    func testKeepsAheadOfTheTitlesPush() {
        // The mark's spring pushes the title faster than the slide starts: the greeting keeps the push less the room.
        XCTAssertEqual(HomeGreetingLine.slideOffset(slide: 0.05, width: 120, titleStep: 56), 30)
        XCTAssertEqual(HomeGreetingLine.slideOffset(slide: 0, width: 120, titleStep: 20), 0, "inside the room: in place")
    }

    func testTheFirstIdleWaitIsAboutThreeSecondsWhileTheGreetingIsUp() {
        XCTAssertEqual(BubbleTiming.idleRange(greetingUp: true), 2.5...3.5)
        XCTAssertEqual(BubbleTiming.idleRange(greetingUp: false), 4.0...5.0)
    }

    func testTimesOfDay() {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Tokyo")!
        func at(_ h: Int) -> Date { c.date(from: DateComponents(year: 2026, month: 12, day: 1, hour: h, minute: 30))! }
        XCTAssertEqual(HomeDayPart.of(at(4), calendar: c), .evening)
        XCTAssertEqual(HomeDayPart.of(at(5), calendar: c), .morning)
        XCTAssertEqual(HomeDayPart.of(at(11), calendar: c), .noon)
        XCTAssertEqual(HomeDayPart.of(at(13), calendar: c), .afternoon)
        XCTAssertEqual(HomeDayPart.of(at(18), calendar: c), .evening)
        XCTAssertEqual(c.component(.minute, from: HomeDayPart.nextChange(after: at(9), calendar: c)), 0)
        XCTAssertEqual(c.component(.hour, from: HomeDayPart.nextChange(after: at(9), calendar: c)), 10)
    }

    func testStaysAwayForTheTimeOfDayItWentIn() {
        let latch = HomeGreetingAwayLatch.shared
        latch.awayFor = .morning
        XCTAssertTrue(latch.isAway(.morning))
        XCTAssertFalse(latch.isAway(.noon), "a new time of day: a new greeting, shown again")
    }

    func testComesBackOnlyAfterALongWhileInTheBackground() {
        let latch = HomeGreetingAwayLatch.shared
        let t0 = Date(timeIntervalSince1970: 1_800_000_000)
        latch.awayFor = .evening
        latch.didEnterBackground(at: t0)
        latch.didBecomeActive(at: t0.addingTimeInterval(9 * 60))
        XCTAssertTrue(latch.isAway(.evening), "a short trip away keeps it away")
        latch.didEnterBackground(at: t0)
        latch.didBecomeActive(at: t0.addingTimeInterval(10 * 60))
        XCTAssertFalse(latch.isAway(.evening), "back after 10 min: a new visit")
        XCTAssertFalse(HomeGreetingAwayLatch.backAfterBackground(stoppedAt: nil, now: t0))
    }
}
