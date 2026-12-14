import AppKit
import XCTest
@testable import YoinMacPlayer

/// The Reduce motion read the Compose app polls (theme/ReduceMotion.kt): a 0 / 1 that matches NSWorkspace, off the main thread too.
final class AccessibilityTests: XCTestCase {
    func testReduceMotionMatchesNSWorkspace() {
        let expected: Int32 = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion ? 1 : 0
        XCTAssertEqual(yoin_reduce_motion(), expected)
        let done = expectation(description: "background read")
        DispatchQueue.global().async {
            XCTAssertEqual(yoin_reduce_motion(), expected)
            done.fulfill()
        }
        wait(for: [done], timeout: 5)
    }
}
