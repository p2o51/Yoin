import SwiftUI
import XCTest
@testable import Yoin

/// Home's band is solid through the status bar, then eases out to clear at its foot (51, 2026-11-15: its short
/// falloff showed as an edge in dark).
final class ProgressiveEdgeBlurTests: XCTestCase {
    func test_should_beSolidToTheStart_and_easeToClear_when_fallingOffFromAPoint() {
        let stops = ProgressiveEdgeBlur.easedFalloff(from: 0.6)
        let env = EnvironmentValues()
        let alpha = stops.map { Double($0.color.resolve(in: env).opacity) }
        XCTAssertEqual(stops.first?.location, 0)
        XCTAssertEqual(stops[1].location, 0.6, accuracy: 1e-6)
        XCTAssertEqual(stops.last?.location ?? 0, 1, accuracy: 1e-6)
        XCTAssertEqual(stops.map(\.location), stops.map(\.location).sorted(), "in order")
        XCTAssertEqual(alpha[0], 1, accuracy: 1e-3)
        XCTAssertEqual(alpha[1], 1, accuracy: 1e-3, "solid up to the start")
        XCTAssertEqual(alpha.last ?? 1, 0, accuracy: 1e-3, "clear at the foot")
        // Stop 0 is the solid top, then the falloff's nine (eight steps): its middle is stop 1 + 4.
        XCTAssertEqual(alpha[5], 0.5, accuracy: 1e-3, "half way down, half")
        XCTAssertEqual(alpha, alpha.sorted(by: >), "never brighter further down")
    }

    /// The top blur is the system's soft edge (51, 2026-12-29); the app's own band stays only where glass is off or
    /// the system's edge doesn't blur.
    func test_should_keepTheBand_only_when_theSystemEdgeCantStandIn() {
        XCTAssertFalse(SoftTopEdge.keepsBand(solid: false, reduceTransparency: false, systemBlurs: true))
        XCTAssertTrue(SoftTopEdge.keepsBand(solid: true, reduceTransparency: false, systemBlurs: true))
        XCTAssertTrue(SoftTopEdge.keepsBand(solid: false, reduceTransparency: true, systemBlurs: true))
        XCTAssertTrue(SoftTopEdge.keepsBand(solid: false, reduceTransparency: false, systemBlurs: false))
    }

    /// The wash behind a header's lines is made of the page's own colour at every height, and is gone where it ends:
    /// in the page's top colour it left a coloured band under the header (51, 2026-12-29).
    func test_should_leaveNoColour_when_theHeadersWashEnds() {
        let page = PageEdgeColor(top: Color(red: 0.4, green: 0.2, blue: 0.3), below: Color(red: 0.2, green: 0.1, blue: 0.1),
                                 reach: 400)
        let env = EnvironmentValues()
        XCTAssertEqual(page.at(0).resolve(in: env).red, 0.4, accuracy: 0.01)
        XCTAssertEqual(page.at(200).resolve(in: env).red, 0.3, accuracy: 0.01, "the page's colour half way")
        XCTAssertEqual(page.at(900).resolve(in: env).red, 0.2, accuracy: 0.01)

        func wash(_ y: CGFloat) -> Double { HeaderEdgeWash.opacity(at: y, top: 60, lines: 6...54, foot: 91) }
        XCTAssertEqual(wash(0), HeaderEdgeWash.clock, accuracy: 1e-6, "thin behind the clock")
        XCTAssertEqual(wash(80), HeaderEdgeWash.title, accuracy: 1e-6, "whole behind the title")
        XCTAssertEqual(wash(151), 0, accuracy: 1e-6)
        let down = stride(from: CGFloat(102), through: 151, by: 1).map(wash)
        XCTAssertEqual(down, down.sorted(by: >), "never stronger further down")
        XCTAssertLessThan(zip(down, down.dropFirst()).map { $0 - $1 }.max() ?? 1, 0.03, "no step to see")
    }
}
