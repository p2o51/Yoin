import MediaPlayer
import SwiftUI
import XCTest
@testable import Yoin

@MainActor
final class PlayModeGlyphParityTests: XCTestCase {
    // MARK: Play mode glyph (C-U8)

    func test_should_tell_all_six_play_modes_apart() {
        var seen = Set<String>()
        for shuffle in [false, true] {
            for mode in RepeatMode.allCases {
                let g = PlayModeGlyph(shuffle: shuffle, repeatMode: mode)
                XCTAssertEqual(g.icon, shuffle ? "shuffle" : "repeat")
                XCTAssertEqual(g.one, mode == .one)
                XCTAssertEqual(g.off, mode == .off)
                seen.insert("\(g.icon)/\(g.one)/\(g.off)")
            }
        }
        XCTAssertEqual(seen.count, 6)
    }

    // MARK: Repeat off's line (Android repeatOffSlash)

    func test_should_draw_the_line_from_the_top_left_when_repeat_turns_off() {
        let box = CGRect(x: 0, y: 0, width: 100, height: 100)
        XCTAssertTrue(RepeatOffLine(progress: 0).path(in: box).isEmpty)
        let half = RepeatOffLine(progress: 0.5).path(in: box).boundingRect
        XCTAssertEqual(half.minX, 18, accuracy: 0.01)
        XCTAssertEqual(half.maxY, 50, accuracy: 0.01)
        let whole = RepeatOffLine(progress: 1).path(in: box).boundingRect
        XCTAssertEqual(whole.maxX, 82, accuracy: 0.01)
        XCTAssertEqual(whole.maxY, 82, accuracy: 0.01)
    }

    func test_should_weigh_what_the_symbol_lines_do_when_repeat_is_off() throws {
        // Yoin Symbols: 1.5 on the 24 artboard.
        XCTAssertEqual(RepeatOffLine.width(24), 1.5, accuracy: 0.001)
        // A red square for a symbol, over nothing: across the middle, the line and the clear gap beside it.
        let side = 240
        let renderer = ImageRenderer(content: Color.red.frame(width: 240, height: 240)
            .repeatOffSlash(true, side: 240).foregroundStyle(.blue))
        renderer.scale = 1
        let image = try XCTUnwrap(renderer.cgImage)
        var px = [UInt8](repeating: 0, count: side * side * 4)
        let context = try XCTUnwrap(CGContext(data: &px, width: side, height: side, bitsPerComponent: 8,
                                              bytesPerRow: side * 4, space: CGColorSpaceCreateDeviceRGB(),
                                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        context.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
        var line = 0, gap = 0
        for x in 0..<side {
            let i = ((side - 1 - x) * side + x) * 4
            if px[i + 3] < 128 { gap += 1 } else if px[i + 2] > 128 { line += 1 }
        }
        let root2 = 2.0.squareRoot()
        XCTAssertEqual(Double(line) * root2, 15, accuracy: 3)
        XCTAssertEqual(Double(line + gap) * root2, 33, accuracy: 3)
    }
}
