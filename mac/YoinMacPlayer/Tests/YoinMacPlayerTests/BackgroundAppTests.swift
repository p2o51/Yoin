import XCTest
@testable import YoinMacPlayer

/// The background-app calls (BackgroundApp.swift) on an app that doesn't exist: nothing is launched, hidden or read
/// from a real app (the Spotify app on this Mac is never touched by tests).
final class BackgroundAppTests: XCTestCase {
    private let missing = "com.gpo.yoin.tests.no-such-app"

    func testAMissingAppIsNotInstalledRunningOrLaunched() {
        missing.withCString { id in
            XCTAssertEqual(yoin_app_installed(id), 0)
            XCTAssertEqual(yoin_app_state(id), 0)
            XCTAssertEqual(yoin_app_hide(id), 0)
            XCTAssertEqual(yoin_app_launch_hidden(id, 2_000), 0)
        }
    }

    func testAnEmptyOrNullIdIsNothing() {
        XCTAssertEqual(yoin_app_installed(nil), 0)
        XCTAssertEqual(yoin_app_state(nil), 0)
        "".withCString { XCTAssertEqual(yoin_app_launch_hidden($0, 100), 0) }
    }

    func testSecondsSinceInputIsANumber() {
        XCTAssertGreaterThanOrEqual(yoin_seconds_since_input(), 0)
    }
}
