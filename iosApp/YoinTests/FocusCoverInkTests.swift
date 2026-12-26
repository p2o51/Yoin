import XCTest
@testable import Yoin

/// Android FocusCoverInkTest and FocusKeyInksTest: the paper and inks one cover gives, and Focus's keys in them.
final class FocusCoverInkTests: XCTestCase {
    private func palette(_ pixel: (Int, Int) -> UInt32) -> FocusInkPalette {
        let data = (0..<1600).map { pixel($0 % 40, $0 / 40) | 0xFF00_0000 }
        return focusCoverInk(FocusInkSource.from(pixels: data, width: 40, height: 40)!)
    }

    func test_should_notCarryBlackLettering_when_thePaperIsSolidLime() {
        let ink = palette { x, y in (10...29).contains(x) && (14...24).contains(y) ? 0x000000 : 0x8ACE00 }
        XCTAssertEqual(1, ink.solid, accuracy: 0.001)
        XCTAssertFalse(ink.dark)
        XCTAssertTrue((ink.area + [ink.accent]).allSatisfy { FocusInkColor.labToRgb($0)[1] > 0.65 })
        XCTAssertGreaterThanOrEqual(FocusInkColor.contrastRatio(ink.lyricActive, ink.water), 4.5)
    }

    func test_should_keepLessGrainThanPhotos_when_thePaperIsFlatAndSaturated() {
        let lime = palette { _, _ in 0x8ACE00 }, neutral = palette { _, _ in 0xCCCCCC }
        let texture = focusPaperTexture(lime.solid, lime.water)
        XCTAssertTrue((0.1...0.2).contains(texture), "\(texture)")
        XCTAssertLessThan(texture, focusPaperTexture(neutral.solid, neutral.water))
        XCTAssertEqual(1, focusPaperTexture(0, lime.water), accuracy: 0.001)
    }

    func test_should_keepChromaticDetailsAsInk_when_thePaperIsDark() {
        let ink = palette { x, y in
            if !(6...33).contains(x) || !(6...33).contains(y) { return 0x030303 }
            return x % 3 == 0 ? 0xFFB038 : 0xEC3652
        }
        XCTAssertTrue(ink.dark)
        XCTAssertGreaterThan(ink.solid, 0.9)
        XCTAssertLessThan(ink.water.max()!, 0.03)
        XCTAssertGreaterThan(FocusInkColor.labToRgb(ink.accent)[0], 0.8)
        XCTAssertGreaterThanOrEqual(FocusInkColor.contrastRatio(ink.lyricActive, ink.water), 4.5)
    }

    func test_should_continueTheSky_when_aLargerRedForegroundStandsBeforeIt() {
        let ink = palette { x, y in y < 9 || x > 34 ? 0x414483 : 0xFE4024 }
        XCTAssertLessThan(ink.solid, 0.1)
        XCTAssertGreaterThan(ink.water[2], ink.water[0])
        XCTAssertGreaterThan(ink.pigment[0], ink.pigment[2])
    }

    func test_should_inventNoColours_when_theCoverIsNeutral() {
        for colour: UInt32 in [0x000000, 0x808080, 0xFFFFFF] {
            let ink = palette { _, _ in colour }
            XCTAssertTrue(ink.mono)
            XCTAssertTrue(ink.area.allSatisfy { $0.allSatisfy(\.isFinite) && FocusInkColor.labToLch($0)[1] < 0.02 })
        }
    }

    // MARK: the keys

    /// Android's set of covers: every flat colour of a 7-step cube, and eight inks over and beside each other.
    private static let palettes: [(String, FocusInkPalette)] = {
        var covers: [(String, [UInt32])] = []
        func add(_ name: String, _ pixel: (Int, Int) -> UInt32) {
            covers.append((name, (0..<1600).map { 0xFF00_0000 | pixel($0 % 40, $0 / 40) }))
        }
        let steps: [UInt32] = [0, 40, 90, 128, 170, 215, 255]
        for r in steps { for g in steps { for b in steps { add("flat \(r) \(g) \(b)") { _, _ in r << 16 | g << 8 | b } } } }
        let inks: [UInt32] = [0x0B0B10, 0xF5EFE0, 0xD9502A, 0x2B3A7A, 0x3F8F5A, 0xE7C04A, 0x8A4A8F, 0x7F7F7F]
        for a in inks { for b in inks where a != b {
            add("\(String(a, radix: 16)) over \(String(b, radix: 16))") { x, y in (x - 20) * (x - 20) + (y - 18) * (y - 18) < 150 ? a : b }
            add("\(String(a, radix: 16)) to \(String(b, radix: 16))") { _, y in y < 20 ? a : b }
        } }
        let set = covers
        let out = UnsafeMutableBufferPointer<FocusInkPalette?>.allocate(capacity: set.count)
        out.initialize(repeating: nil)
        nonisolated(unsafe) let slots = out
        DispatchQueue.concurrentPerform(iterations: set.count) { i in
            slots[i] = focusCoverInk(FocusInkSource.from(pixels: set[i].1, width: 40, height: 40)!)
        }
        defer { out.deinitialize(); out.deallocate() }
        return set.indices.map { (set[$0].0, out[$0]!) }
    }()

    func test_should_readEveryGlyphOnItsKeyAndEveryKeyOnThePaper() {
        typealias C = FocusInkColor
        func seen(_ c: FocusRgb) -> FocusRgb { C.argbToRgb(C.toArgb(c)) }
        for (name, p) in Self.palettes {
            let keys = focusKeyInks(p)
            for (which, key) in [("pause", keys.strong), ("next", keys.middle), ("repeat", keys.quiet)] {
                XCTAssertGreaterThanOrEqual(C.contrastRatio(seen(key.glyph), seen(key.fill)), 4.5, "\(name), \(which): its glyph")
                XCTAssertGreaterThanOrEqual(C.contrastRatio(seen(key.fill), seen(p.paper)), 1.45, "\(name), \(which): on the paper")
            }
        }
    }

    func test_should_beOneFamilyWithPauseTheStrongest() {
        typealias C = FocusInkColor
        for (name, p) in Self.palettes {
            let keys = focusKeyInks(p)
            let c = [keys.strong, keys.middle, keys.quiet].map { C.contrastRatio($0.fill, p.paper) }
            XCTAssertTrue(c[0] > c[1] * 1.4 && c[1] > c[2] * 1.2, "\(name): \(c)")
            XCTAssertGreaterThanOrEqual(c[0], 3, name)
        }
    }

    func test_should_standClearOfEveryInkInThePool_when_theKeyIsPause() {
        typealias C = FocusInkColor
        for (name, p) in Self.palettes {
            let strong = focusKeyInks(p).strong.fill
            let least = p.area.map { C.contrastRatio(strong, C.labToRgb($0)) }.min()!
            XCTAssertGreaterThanOrEqual(least, 2.5, name)
        }
    }
}
