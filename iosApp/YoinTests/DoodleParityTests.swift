import SwiftUI
import XCTest
@testable import Yoin

/// The doodles (Android #440): the iOS marks are Android's, mark for mark, read off the Kotlin sources
/// (EmptyDoodles.kt, NoteEmptyDoodle.kt); the path data parses as Android's PathParser reads it; Reduce Motion
/// shows a doodle drawn and still; the state pages' rules.
@MainActor
final class DoodleParityTests: XCTestCase {
    // MARK: Parity with Android's sources

    private static let androidDoodleDir: URL = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("app/src/main/java/com/gpo/yoin/ui")

    private func source(_ path: String) throws -> String {
        let url = Self.androidDoodleDir.appendingPathComponent(path)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else {
            throw XCTSkip("Android source not found at \(url.path)")
        }
        return text
    }

    func test_should_matchAndroidMarkForMark_when_emptyDoodlesAreDrawn() throws {
        let kotlin = try source("component/doodle/EmptyDoodles.kt")
        for doodle in EmptyDoodle.allCases {
            let fn = doodle.androidName.prefix(1).lowercased() + doodle.androidName.dropFirst()
            let body = try XCTUnwrap(KotlinMarks.listBody(in: kotlin, after: "private fun \(fn)(): List<DoodleMark> = listOf("),
                                     "Android has no \(fn)()")
            let android = try KotlinMarks.parse(body)
            XCTAssertEqual(doodle.marks.count, android.count, "\(doodle) mark count")
            for (i, (mine, theirs)) in zip(doodle.marks, android).enumerated() {
                XCTAssertEqual(mine, theirs, "\(doodle) mark \(i)")
            }
        }
    }

    func test_should_matchAndroidMarkForMark_when_noteDoodlesAreDrawn() throws {
        let kotlin = try source("nowplaying/NoteEmptyDoodle.kt")
        for doodle in NoteDoodle.allCases {
            let body = try XCTUnwrap(KotlinMarks.listBody(in: kotlin, after: "NoteDoodle.\(doodle.androidName) -> listOf("))
            let android = try KotlinMarks.parse(body)
            XCTAssertEqual(doodle.marks, android, "\(doodle)")
        }
    }

    func test_should_keepAndroidsBoxAndWeights_when_doodlesAreSized() throws {
        let kotlin = try source("component/doodle/Doodle.kt")
        XCTAssertTrue(kotlin.contains("DoodleViewBoxWidth = 260f"))
        XCTAssertTrue(kotlin.contains("DoodleViewBoxHeight = 170f"))
        XCTAssertTrue(kotlin.contains("DoodleMaxWidth: Dp = 220.dp"))
        XCTAssertTrue(kotlin.contains("PaperTint = 0.45f"))
        XCTAssertTrue(kotlin.contains("DoodleCaretBlinks = 3"))
        for weight in ["Outline = 2.4f", "Line = 3f", "Ribbon = 3.2f", "Bold = 5f"] {
            XCTAssertTrue(kotlin.contains("const val \(weight)"), weight)
        }
        XCTAssertEqual(Doodle.box, CGSize(width: 260, height: 170))
        XCTAssertEqual(Doodle.maxWidth, 220)
        XCTAssertEqual(Doodle.paperTint, 0.45)
        XCTAssertEqual(Doodle.caretBlinks, 3)
        XCTAssertEqual([DoodleWeight.outline, DoodleWeight.line, DoodleWeight.ribbon, DoodleWeight.bold], [2.4, 3, 3.2, 5])
    }

    func test_should_drawEveryMarkInsideTheBox_when_parsed() {
        let all = EmptyDoodle.allCases.flatMap(\.marks) + NoteDoodle.allCases.flatMap(\.marks)
        for mark in all {
            let b = mark.geometry.path.boundingRect
            XCTAssertFalse(b.isNull, "\(mark.geometry) parsed to nothing")
            XCTAssertTrue(CGRect(x: 0, y: 0, width: 260, height: 170).insetBy(dx: -1, dy: -1).contains(b),
                          "\(mark.geometry) leaves the box: \(b)")
        }
    }

    // MARK: Path data

    func test_should_readAbsoluteAndRelativeCommands_when_pathDataIsParsed() {
        let tick = DoodlePath.parse("M200 50 l7 -7")
        XCTAssertEqual(tick.currentPoint, CGPoint(x: 207, y: 43))
        let rect = DoodlePath.parse("M56 26 L200 18 L208 132 L66 142 Z").boundingRect
        XCTAssertEqual(rect, CGRect(x: 56, y: 18, width: 152, height: 124))
        // S reflects the last control point; the wave ends where Android's does.
        let wave = DoodlePath.parse("M30 104 C44 78 58 128 74 104 S102 78 116 104 S144 128 158 102 S184 80 198 100")
        XCTAssertEqual(wave.currentPoint, CGPoint(x: 198, y: 100))
        XCTAssertEqual(elementCount(wave), 5) // move + 4 cubics
        // Unseparated signs and leading dots.
        XCTAssertEqual(DoodlePath.parse("M1-2l.5.5").currentPoint, CGPoint(x: 1.5, y: -1.5))
    }

    func test_should_drawArcsAsAndroidDoes_when_dotsAndNoteHeadsAreParsed() {
        let dot = DoodleGeometry.dot(x: 149, y: 101, r: 2.6).path.boundingRect
        XCTAssertEqual(dot.midX, 149, accuracy: 0.01)
        XCTAssertEqual(dot.midY, 101, accuracy: 0.01)
        XCTAssertEqual(dot.width, 5.2, accuracy: 0.01)
        XCTAssertEqual(dot.height, 5.2, accuracy: 0.01)
        let head = DoodlePath.parse("M190 124 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z").boundingRect
        XCTAssertEqual(head.minX, 190, accuracy: 0.01)
        XCTAssertEqual(head.width, 20, accuracy: 0.01)
        XCTAssertEqual(head.minY, 116.5, accuracy: 0.01)
        XCTAssertEqual(head.height, 15, accuracy: 0.01)
    }

    func test_should_drawCircleAsOneStroke_when_androidsCircleHelperIsUsed() {
        let circle = DoodleGeometry.circle(cx: 97, cy: 80, r: 15).path
        XCTAssertEqual(elementCount(circle), 5) // one move, four cubics, no close: one stroke from the top
        XCTAssertEqual(circle.currentPoint, CGPoint(x: 97, y: 65))
    }

    // MARK: Motion

    func test_should_showTheDrawingFinished_when_reduceMotionIsOn() {
        XCTAssertTrue(DoodleMotion.isStill(reduceMotion: true))
        XCTAssertEqual(DoodleMotion.shown(0, still: true), 1)
        XCTAssertEqual(DoodleMotion.shown(0.3, still: true), 1)
    }

    func test_should_drawIn_when_reduceMotionIsOff() {
        XCTAssertFalse(DoodleMotion.isStill(reduceMotion: false))
        XCTAssertEqual(DoodleMotion.shown(0, still: false), 0)
        XCTAssertEqual(DoodleMotion.shown(0.3, still: false), 0.3)
    }

    func test_should_blinkCaretAfterLastMark_when_aDoodleHasOne() {
        XCTAssertEqual(EmptyDoodle.memories.marks.filter { if case .caret = $0.kind { true } else { false } }.count, 1)
        XCTAssertGreaterThan(DoodleMotion.blinkStartMs(EmptyDoodle.memories.marks),
                             EmptyDoodle.memories.marks.map(\.delayMs).max()!)
    }

    // MARK: Sizing

    func test_should_dropTheDoodle_when_theAreaIsTooShort() {
        // 220 wide → 143.85 tall; with 96 kept for the line it needs 239.85.
        XCTAssertNil(Doodle.size(width: 320, height: 200, reserve: 96))
        let fits = try! XCTUnwrap(Doodle.size(width: 320, height: 260, reserve: 96))
        XCTAssertEqual(fits.width, 220)
        XCTAssertEqual(fits.height, 220 * 170 / 260, accuracy: 0.001)
        // Narrower than the widest: as wide as the area.
        XCTAssertEqual(Doodle.size(width: 180, height: 600, reserve: 96)?.width, 180)
        // A scroll view's unbounded height always has room.
        XCTAssertNotNil(Doodle.size(width: 320, height: nil, reserve: 1_000))
    }

    // MARK: State pages

    func test_should_pickTheSameNoteDoodle_when_theSameSongComesBack() {
        XCTAssertEqual(NoteDoodle.forSong("subsonic:42"), NoteDoodle.forSong("subsonic:42"))
        let picked = Set((0..<60).map { NoteDoodle.forSong("song-\($0)") })
        XCTAssertEqual(picked, Set(NoteDoodle.allCases), "every drawing turns up across songs")
    }

    func test_should_goToLibrary_when_nowPlayingShortcutFindsNothingPlaying() {
        let model = AppModel()
        model.isIdle = true
        model.section = .home
        model.toggleNowPlayingFromKeyboard()
        XCTAssertEqual(model.section, .library)
        XCTAssertFalse(model.npExpanded)
        XCTAssertFalse(model.npPanel)
    }

    // MARK: Helpers

    private func elementCount(_ path: Path) -> Int {
        var n = 0
        path.forEach { _ in n += 1 }
        return n
    }
}

/// Reads `DoodleMark.Line(…)`, `.Fill(…)`, `.Caret(…)` calls out of Android's Kotlin.
private enum KotlinMarks {
    struct Failure: Error, CustomStringConvertible { var description: String }

    /// The text inside `listOf(` … its closing paren, after `marker`.
    static func listBody(in text: String, after marker: String) -> String? {
        guard let r = text.range(of: marker) else { return nil }
        let chars = Array(text[r.upperBound...])
        var depth = 1, inString = false
        for (i, c) in chars.enumerated() {
            if c == "\"" { inString.toggle() }
            if inString { continue }
            if c == "(" { depth += 1 }
            if c == ")" { depth -= 1; if depth == 0 { return String(chars[..<i]) } }
        }
        return nil
    }

    static func parse(_ body: String) throws -> [DoodleMark] {
        var marks: [DoodleMark] = []
        var rest = Substring(body)
        while let r = rest.range(of: "DoodleMark.") {
            let after = rest[r.upperBound...]
            guard let open = after.firstIndex(of: "(") else { break }
            let kind = String(after[..<open])
            let args = try splitArgs(String(after[after.index(after: open)...]))
            marks.append(try mark(kind, args.args))
            rest = after[after.index(after.index(after: open), offsetBy: args.consumed)...]
        }
        return marks
    }

    /// Top-level comma-separated arguments up to the call's closing paren, and how many characters that took.
    private static func splitArgs(_ s: String) throws -> (args: [String], consumed: Int) {
        var args: [String] = [], current = "", depth = 0, inString = false
        for (i, c) in s.enumerated() {
            if c == "\"" { inString.toggle() }
            if !inString {
                if c == "(" { depth += 1 }
                if c == ")" {
                    if depth == 0 {
                        let last = current.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !last.isEmpty { args.append(last) }
                        return (args, i + 1)
                    }
                    depth -= 1
                }
                if c == "," && depth == 0 {
                    args.append(current.trimmingCharacters(in: .whitespacesAndNewlines))
                    current = ""
                    continue
                }
            }
            current.append(c)
        }
        throw Failure(description: "unclosed call: \(s.prefix(80))")
    }

    private static func mark(_ kind: String, _ args: [String]) throws -> DoodleMark {
        var positional: [String] = []
        var named: [String: String] = [:]
        for a in args {
            if let eq = a.range(of: " = "), !a.hasPrefix("\"") {
                named[String(a[..<eq.lowerBound])] = String(a[eq.upperBound...])
            } else {
                positional.append(a)
            }
        }
        let geometry = try self.geometry(positional[0])
        let ink = try self.ink(positional[1])
        switch kind {
        case "Line":
            let width = try number(named["width"] ?? positional[2])
            let delay = try int(named["delayMs"] ?? positional[3])
            let long = (named["long"] ?? (positional.count > 4 ? positional[4] : "false")) == "true"
            return DoodleMark(kind: .line(width: width, long: long), geometry: geometry, ink: ink, delayMs: delay)
        case "Fill":
            let delay = try int(named["delayMs"] ?? positional[2])
            let rotation = try number(named["rotationDegrees"] ?? (positional.count > 3 ? positional[3] : "0"))
            return DoodleMark(kind: .fill(rotation: rotation), geometry: geometry, ink: ink, delayMs: delay)
        case "Caret":
            let width = try number(named["width"] ?? positional[2])
            let delay = try int(named["delayMs"] ?? positional[3])
            return DoodleMark(kind: .caret(width: width), geometry: geometry, ink: ink, delayMs: delay)
        default:
            throw Failure(description: "unknown mark \(kind)")
        }
    }

    private static func geometry(_ s: String) throws -> DoodleGeometry {
        if s.hasPrefix("\"") { return .d(String(s.dropFirst().dropLast())) }
        let nums = s.replacingOccurrences(of: "Offset(", with: "").replacingOccurrences(of: ")", with: "")
            .split(separator: "(", maxSplits: 1).last.map(String.init) ?? ""
        let v = try nums.split(separator: ",").map { try number(String($0)) }
        if s.hasPrefix("circle(") { return .circle(cx: v[0], cy: v[1], r: v[2]) }
        if s.hasPrefix("doodleDot(") { return .dot(x: v[0], y: v[1], r: v[2]) }
        if s.hasPrefix("doodleSparkle(") { return .sparkle(cx: v[0], cy: v[1], r: v[2]) }
        throw Failure(description: "unknown geometry \(s)")
    }

    private static func ink(_ s: String) throws -> DoodleInk {
        let name = s.replacingOccurrences(of: "DoodleInk.", with: "").lowercased()
        guard let ink = DoodleInk(rawValue: name) else { throw Failure(description: "unknown ink \(s)") }
        return ink
    }

    private static func number(_ s: String) throws -> CGFloat {
        switch s.trimmingCharacters(in: .whitespaces) {
        case "DoodleWeight.Outline": return 2.4
        case "DoodleWeight.Line": return 3
        case "DoodleWeight.Ribbon": return 3.2
        case "DoodleWeight.Bold": return 5
        case let t:
            let clean = t.replacingOccurrences(of: "f", with: "").replacingOccurrences(of: "_", with: "")
            guard let d = Double(clean) else { throw Failure(description: "not a number: \(s)") }
            return CGFloat(d)
        }
    }

    private static func int(_ s: String) throws -> Int {
        let clean = s.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "_", with: "")
        guard let v = Int(clean) else { throw Failure(description: "not an int: \(s)") }
        return v
    }
}
