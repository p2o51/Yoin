import SwiftUI
import XCTest
@testable import Yoin

/// Yoin's check box (Android CookieTickTest): what it looks like on its way, and that its tick sets out after the cookie.
@MainActor
final class CookieTickTests: XCTestCase {
    private func face(_ turn: CGFloat, drawn: CGFloat? = nil, fill: CGFloat? = nil, held: CGFloat = 0, reduced: Bool = false) -> CookieTickFace {
        CookieTickFace(turn: turn, drawn: drawn ?? turn, fill: fill ?? turn, held: held, reduced: reduced, ring: .black, cookie: .black, tick: .white)
    }

    /// How much of the box is painted, 0 … 1.
    private func painted(_ face: CookieTickFace) throws -> Double {
        let renderer = ImageRenderer(content: face)
        renderer.scale = 2
        let image = try XCTUnwrap(renderer.cgImage)
        var bytes = [UInt8](repeating: 0, count: image.width * image.height)
        let context = try XCTUnwrap(CGContext(data: &bytes, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width,
                                              space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.alphaOnly.rawValue))
        context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        return Double(bytes.count { $0 > 8 }) / Double(bytes.count)
    }

    func test_should_growFromTheRingIntoTheCookie() throws {
        let ring = try painted(face(0)), cookie = try painted(face(1))
        XCTAssertGreaterThan(cookie, ring * 2)
        XCTAssertEqual(CookieTickFace.across(turn: 0, held: 0), 22)
        XCTAssertEqual(CookieTickFace.across(turn: 1, held: 0), 30)
        XCTAssertGreaterThan(CookieTickFace.across(turn: 1.05, held: 0), 30, "a little past it and back")
        XCTAssertEqual(CookieTickFace.across(turn: 1, held: 1), 30 * 0.86, accuracy: 0.01)
    }

    func test_should_drawTheTickAlongItsLine_andPastItsEnd() {
        let box = CGRect(x: 0, y: 0, width: 100, height: 100)
        XCTAssertTrue(CookieTickFace.tickPath(0, in: box).isEmpty)
        let start = CookieTickFace.tickPath(0.1, in: box).boundingRect
        XCTAssertLessThan(start.maxX, 44.5, "still on the short arm")
        XCTAssertEqual(CookieTickFace.tickPath(1, in: box).boundingRect.maxX, 70, accuracy: 0.01)
        XCTAssertGreaterThan(CookieTickFace.tickPath(1.1, in: box).boundingRect.maxX, 70)
    }

    func test_should_setTheTickOut_onceTheRingIsOnItsWay() {
        let waits = CookieTickMotion.tickWaits
        XCTAssertGreaterThan(waits, 0.02)
        XCTAssertLessThan(waits, 0.25)
        XCTAssertEqual(CookieTickMotion.spring.value(target: 1.0, time: waits), 0.35, accuracy: 0.05)
    }

    func test_should_onlyFade_when_motionIsReduced() throws {
        let early = try painted(face(1, fill: 0.2, reduced: true)), late = try painted(face(1, reduced: true))
        XCTAssertGreaterThanOrEqual(early, late * 0.95, "the whole cookie from the start")
    }
}
