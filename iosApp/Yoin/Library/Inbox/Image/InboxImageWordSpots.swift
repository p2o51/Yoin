import CoreGraphics
import Foundation
import YoinShared

/*
 * Where the words are on the picture (Android InboxImageWords.kt). The recognizer's boxes are kept by the line; a word's
 * place in its line is worked out from how wide its letters are. Everything counts in UTF-16 units, as `:shared` does.
 */

/// A box turned `tilt` degrees clockwise about its middle: the picture was taken at an angle.
struct TiltedBox: Hashable {
    var rect: CGRect
    var tilt: CGFloat = 0
    var center: CGPoint { CGPoint(x: rect.midX, y: rect.midY) }

    /// How far `p` is from it; 0 inside.
    func distance(_ p: CGPoint) -> CGFloat {
        let turned = -tilt * .pi / 180
        let x = p.x - center.x, y = p.y - center.y
        return hypot(max(abs(x * cos(turned) - y * sin(turned)) - rect.width / 2, 0),
                     max(abs(x * sin(turned) + y * cos(turned)) - rect.height / 2, 0))
    }
}

/// A word that can be picked: tile `index`, in the picture's own pixels, `corner` its corners' radius.
struct WordSpot: Hashable, Identifiable {
    var index: Int
    var text: String
    var box: TiltedBox
    var corner: CGFloat
    var id: Int { index }
}

/// One word of a picture's text (`:shared`'s WordTile).
struct ImageTile: Hashable, Sendable {
    var index: Int
    var text: String
    var start: Int
    var end: Int
    var line: Int

    init(_ tile: WordTile) {
        index = Int(tile.index)
        text = tile.text
        start = Int(tile.start)
        end = Int(tile.end)
        line = Int(tile.line)
    }

    init(index: Int, text: String, start: Int, end: Int, line: Int) {
        self.index = index
        self.text = text
        self.start = start
        self.end = end
        self.line = line
    }
}

private extension UInt16 {
    var isLetterOrDigit: Bool {
        guard let scalar = Unicode.Scalar(self) else { return false }
        switch scalar.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber: return true
        default: return false
        }
    }

    var isLetter: Bool { isLetterOrDigit && Unicode.Scalar(self)?.properties.generalCategory != .decimalNumber }

    /// How wide it is against a full-width one.
    var wide: CGFloat {
        if self == 0x3000 { return 1 }
        guard let scalar = Unicode.Scalar(self) else { return (0xDC00...0xDFFF).contains(self) ? 0 : 1 }
        if scalar.properties.isWhitespace { return 0.3 }
        if "iljtfrI.,:;'|!()[]".unicodeScalars.contains(scalar) { return 0.34 }
        if "mwMW@%".unicodeScalars.contains(scalar) { return 0.84 }
        if self < 0x2E80 { return scalar.properties.isUppercase ? 0.66 : 0.54 }
        return (0xFF61...0xFFDC).contains(self) ? 0.5 : 1
    }
}

private extension InboxImageLine {
    var units: [UInt16] { Array(text.utf16) }
    var wide: CGFloat { CGFloat(right - left) }
    var high: CGFloat { CGFloat(bottom - top) }

    /// Whether it runs down the picture.
    var runsDown: Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).utf16.count > 1 && high > wide * 1.8
            && text.utf16.contains { $0.isLetter && $0.wide == 1 }
    }

    /// How far it leans, in degrees; 0 when it hardly does, and when it is not a line across the picture.
    var tilt: CGFloat {
        guard let angle, (1...30).contains(abs(angle)), !runsDown else { return 0 }
        return CGFloat(angle)
    }

    /// How high its letters are: its box stands upright around it, and is higher when it leans.
    var letters: CGFloat {
        if runsDown { return wide }
        let t = tilt * .pi / 180
        if t == 0 { return high }
        return min(max((high * cos(t) - wide * sin(abs(t))) / (cos(t) * cos(t) - sin(t) * sin(t)), high * 0.2), high)
    }

    /// The box from `start` to `end` of it, to be turned by `tilt`.
    func box(_ start: Int, _ end: Int) -> CGRect {
        let units = units
        let all = units.reduce(0) { $0 + $1.wide }
        guard all > 0 else { return CGRect(x: CGFloat(left), y: CGFloat(top), width: wide, height: high) }
        func share(_ until: Int) -> CGFloat { units.prefix(min(max(until, 0), units.count)).reduce(0) { $0 + $1.wide } / all }
        let from = share(start), to = share(end)
        if tilt != 0 {
            let t = tilt * .pi / 180
            let tall = letters
            let long = (wide - tall * abs(sin(t))) / cos(t)
            let along = ((from + to) / 2 - 0.5) * long
            let half = (to - from) * long / 2
            return CGRect(x: CGFloat(left + right) / 2 + along * cos(t) - half, y: CGFloat(top + bottom) / 2 + along * sin(t) - tall / 2,
                          width: 2 * half, height: tall)
        }
        return runsDown ? CGRect(x: CGFloat(left), y: CGFloat(top) + high * from, width: wide, height: high * (to - from))
            : CGRect(x: CGFloat(left) + wide * from, y: CGFloat(top), width: wide * (to - from), height: high)
    }
}

enum ImageWords {
    /// Where each line begins in the text (the lines, one after the other).
    static func starts(_ lines: [InboxImageLine]) -> [Int] {
        var sum = 0
        return lines.map { line in
            defer { sum += line.text.utf16.count + 1 }
            return sum
        }
    }

    static func box(_ line: InboxImageLine, _ start: Int, _ end: Int) -> TiltedBox { TiltedBox(rect: line.box(start, end), tilt: line.tilt) }

    /// `tiles` on the picture, each with a little air, never into the next one's.
    static func spots(_ lines: [InboxImageLine], _ tiles: [ImageTile]) -> [WordSpot] {
        let starts = starts(lines)
        let boxes: [CGRect?] = tiles.map { tile in
            lines.indices.contains(tile.line) ? lines[tile.line].box(tile.start - starts[tile.line], tile.end - starts[tile.line]) : nil
        }
        return tiles.indices.compactMap { i in
            guard let box = boxes[i] else { return nil }
            let tile = tiles[i]
            let line = lines[tile.line]
            let down = line.runsDown
            let letter = line.letters
            func gap(_ other: Int) -> CGFloat {
                guard boxes.indices.contains(other), tiles[other].line == tile.line, let next = boxes[other] else { return letter * 0.16 }
                let apart = down ? max(next.minY - box.maxY, box.minY - next.maxY) : max(next.minX - box.maxX, box.minX - next.maxX)
                // Side by side they part by a hair, so each reads as one.
                return apart < letter * 0.06 ? -letter * 0.03 : min(apart / 2 - letter * 0.03, letter * 0.16)
            }
            let before = gap(i - 1), after = gap(i + 1), across = letter * 0.08
            let spot = down
                ? CGRect(x: box.minX - across, y: box.minY - before, width: box.width + 2 * across, height: box.height + before + after)
                : CGRect(x: box.minX - before, y: box.minY - across, width: box.width + before + after, height: box.height + 2 * across)
            return WordSpot(index: tile.index, text: tile.text, box: TiltedBox(rect: spot, tilt: line.tilt), corner: letter * 0.28)
        }
    }

    /// The word under `p` (the picture's pixels), or the nearest within `reach`.
    static func at(_ spots: [WordSpot], _ p: CGPoint, reach: CGFloat) -> WordSpot? {
        spots.map { ($0, $0.box.distance(p)) }.filter { $0.1 <= reach }.min { $0.1 < $1.1 }?.0
    }

    // MARK: A song's name on the picture

    /// Where `name` is in `text`, marks, spaces and case aside.
    private static func find(_ text: [UInt16], _ name: String) -> ClosedRange<Int>? {
        let at = text.indices.filter { text[$0].isLetterOrDigit }
        let read = at.map { low(text[$0]) }
        let want = name.utf16.filter(\.isLetterOrDigit).map(low)
        guard !want.isEmpty, read.count >= want.count else { return nil }
        guard let i = (0...(read.count - want.count)).first(where: { Array(read[$0..<($0 + want.count)]) == want }) else { return nil }
        // What a title ends on is part of it ("…！").
        var last = at[i + want.count - 1]
        let ends = Array("!！?？…~～".utf16)
        while last + 1 < text.count, ends.contains(text[last + 1]) { last += 1 }
        return at[i]...last
    }

    private static func low(_ unit: UInt16) -> UInt16 {
        Unicode.Scalar(unit).flatMap { String($0).lowercased().utf16.first } ?? unit
    }

    private static func letters(_ text: some Sequence<UInt16>) -> [UInt16] { text.filter(\.isLetterOrDigit).map(low) }

    /// Between a title and its artist there is no more than this ("title - artist", "title" by artist).
    private static let betweenNames = 6

    /// Where a song's name is written: `title` (with `artist`, when it stands beside it) in the lines it was read from
    /// (`at`). A word between the two is neither's: they are two places then. A title broken over lines has them all; one
    /// the lines don't spell out as it was read, its whole lines. Named at two places, it is marked at both.
    static func nameSpans(_ lines: [InboxImageLine], at: [Int], title: String, artist: String?) -> [ImageSpan] {
        let written = writtenSpans(lines, at, title, artist)
        guard written.isEmpty else { return written }
        return at.uniqued().filter(lines.indices.contains).map { ImageSpan(line: $0, start: 0, end: lines[$0].text.utf16.count) }
    }

    private static func holds(_ whole: [UInt16], _ part: [UInt16]) -> Bool {
        guard part.count <= whole.count else { return false }
        return (0...(whole.count - part.count)).contains { Array(whole[$0..<($0 + part.count)]) == part }
    }

    /// `nameSpans`, only where the lines do spell it out.
    private static func writtenSpans(_ lines: [InboxImageLine], _ at: [Int], _ title: String, _ artist: String?) -> [ImageSpan] {
        let own = at.uniqued().filter(lines.indices.contains)
        let broken = brokenSpans(lines, own.sorted(), title)
        let whole = letters(title.utf16)
        let rest = own.filter { i in !broken.contains { $0.line == i } }
        let looked = rest.isEmpty ? (own.isEmpty ? Array(lines.indices) : []) : rest
        let written: [[ImageSpan]] = looked.map { i in
            let text = lines[i].units
            guard let name = find(text, title) else {
                let part = letters(text)
                return !own.isEmpty && part.count > 1 && holds(whole, part) ? [ImageSpan(line: i, start: 0, end: text.count)] : []
            }
            let by = artist.flatMap { find(text, $0) }
            let between: Range<Int>? = by.flatMap { by in
                if by.lowerBound > name.upperBound { return (name.upperBound + 1)..<by.lowerBound }
                if name.lowerBound > by.upperBound { return (by.upperBound + 1)..<name.lowerBound }
                return nil
            }.flatMap { $0.count <= betweenNames ? $0 : nil }
            let spans: [ClosedRange<Int>]
            if let by, let between {
                spans = between.contains { text[$0].isLetterOrDigit }
                    ? [name, by].sorted { $0.lowerBound < $1.lowerBound }
                    : [min(name.lowerBound, by.lowerBound)...max(name.upperBound, by.upperBound)]
            } else {
                spans = [name]
            }
            return spans.map { ImageSpan(line: i, start: $0.lowerBound, end: $0.upperBound + 1) }
        }.filter { !$0.isEmpty }
        // Named once: a word that is also said elsewhere in the text is not the song's name there.
        if own.isEmpty { return written.first ?? [] }
        return (broken + written.flatMap { $0 }).enumerated().sorted { ($0.element.line, $0.offset) < ($1.element.line, $1.offset) }.map(\.element)
    }

    /// `title` begun in one of the lines `own` and gone on with in the next ("…《また明日の駅" / "で》…").
    private static func brokenSpans(_ lines: [InboxImageLine], _ own: [Int], _ title: String) -> [ImageSpan] {
        zip(own, own.dropFirst()).flatMap { a, b -> [ImageSpan] in
            let first = lines[a].units, second = lines[b].units
            guard b == a + 1, find(first, title) == nil, find(second, title) == nil,
                  let name = find(first + [0x0A] + second, title) else { return [] }
            return [ImageSpan(line: a, start: name.lowerBound, end: first.count), ImageSpan(line: b, start: 0, end: name.upperBound - first.count)]
        }
    }

    /// Where a song's words stand on a picture that has it at `places`: as the listener chose them, or as its name was
    /// read; at each of them, once.
    static func spans(_ lines: [InboxImageLine], _ places: [ImagePlace]) -> [ImageSpan] {
        var spans: [ImageSpan] = []
        for (i, place) in places.enumerated() {
            // Words typed, not on the picture anywhere: nothing to mark.
            var there = chosen(lines, place)
            if there.isEmpty, !(i > 0 && place.lines.isEmpty) { there = nameSpans(lines, at: place.lines, title: place.title, artist: place.artist) }
            spans += there.filter { new in !spans.contains { $0.line == new.line && $0.start < new.end && $0.end > new.start } }
        }
        return spans
    }

    /// `spans` only where the picture spells the name out: what may stand for it as words.
    static func ownSpans(_ lines: [InboxImageLine], _ places: [ImagePlace]) -> [ImageSpan] {
        guard let place = places.first else { return [] }
        let there = chosen(lines, place)
        return there.isEmpty ? writtenSpans(lines, place.lines, place.title, place.artist) : there
    }

    private static func chosen(_ lines: [InboxImageLine], _ place: ImagePlace) -> [ImageSpan] {
        place.spans.filter { lines.indices.contains($0.line) && $0.end <= lines[$0.line].text.utf16.count }
    }

    /// The words `spans` are made of.
    static func tiles(_ lines: [InboxImageLine], _ tiles: [ImageTile], in spans: [ImageSpan]) -> Set<Int> {
        let starts = starts(lines)
        return Set(tiles.filter { tile in
            spans.contains { $0.line == tile.line && tile.start - starts[tile.line] < $0.end && tile.end - starts[tile.line] > $0.start }
        }.map(\.index))
    }

    /// The marker's stroke over `span`: past the letters on every side.
    static func mark(_ line: InboxImageLine, _ span: ImageSpan) -> TiltedBox {
        let box = line.box(span.start, span.end)
        let letter = line.letters
        return TiltedBox(rect: line.runsDown ? box.insetBy(dx: -letter * 0.16, dy: -letter * 0.24) : box.insetBy(dx: -letter * 0.24, dy: -letter * 0.16),
                         tilt: line.tilt)
    }
}
