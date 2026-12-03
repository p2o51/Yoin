import CoreGraphics
import SwiftUI

/// SVG path data (`d`) to a `Path`: the doodles' marks are written as Android's `PathParser` reads them
/// (EmptyDoodles.kt, NoteEmptyDoodle.kt), so the strings are copied as they are. Every command SVG has:
/// M L H V C S Q T A Z, absolute and relative; arcs become cubics (SVG 1.1 F.6.5, as Android's parser does).
enum DoodlePath {
    static func parse(_ d: String) -> Path {
        var scanner = Scanner(d)
        var path = Path()
        var current = CGPoint.zero
        var start = CGPoint.zero
        // The last cubic's / quad's second control point, for S / T.
        var lastCubic: CGPoint?
        var lastQuad: CGPoint?
        var command: Character?

        while true {
            scanner.skipSeparators()
            guard !scanner.atEnd else { break }
            if let c = scanner.command() {
                command = c
            } else if command == nil {
                break // numbers before any command: not a path
            }
            guard let cmd = command else { break }
            let relative = cmd.isLowercase
            let base = relative ? current : .zero
            func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: base.x + x, y: base.y + y) }

            switch cmd.uppercased().first! {
            case "M":
                guard let x = scanner.number(), let y = scanner.number() else { return path }
                current = pt(x, y)
                start = current
                path.move(to: current)
                // Pairs after a moveto are linetos.
                command = relative ? "l" : "L"
                lastCubic = nil; lastQuad = nil
            case "L":
                guard let x = scanner.number(), let y = scanner.number() else { return path }
                current = pt(x, y)
                path.addLine(to: current)
                lastCubic = nil; lastQuad = nil
            case "H":
                guard let x = scanner.number() else { return path }
                current = CGPoint(x: relative ? current.x + x : x, y: current.y)
                path.addLine(to: current)
                lastCubic = nil; lastQuad = nil
            case "V":
                guard let y = scanner.number() else { return path }
                current = CGPoint(x: current.x, y: relative ? current.y + y : y)
                path.addLine(to: current)
                lastCubic = nil; lastQuad = nil
            case "C":
                guard let x1 = scanner.number(), let y1 = scanner.number(),
                      let x2 = scanner.number(), let y2 = scanner.number(),
                      let x = scanner.number(), let y = scanner.number() else { return path }
                let c1 = pt(x1, y1), c2 = pt(x2, y2)
                current = pt(x, y)
                path.addCurve(to: current, control1: c1, control2: c2)
                lastCubic = c2; lastQuad = nil
            case "S":
                guard let x2 = scanner.number(), let y2 = scanner.number(),
                      let x = scanner.number(), let y = scanner.number() else { return path }
                let c1 = lastCubic.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
                let c2 = pt(x2, y2)
                current = pt(x, y)
                path.addCurve(to: current, control1: c1, control2: c2)
                lastCubic = c2; lastQuad = nil
            case "Q":
                guard let x1 = scanner.number(), let y1 = scanner.number(),
                      let x = scanner.number(), let y = scanner.number() else { return path }
                let c = pt(x1, y1)
                current = pt(x, y)
                path.addQuadCurve(to: current, control: c)
                lastQuad = c; lastCubic = nil
            case "T":
                guard let x = scanner.number(), let y = scanner.number() else { return path }
                let c = lastQuad.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
                current = pt(x, y)
                path.addQuadCurve(to: current, control: c)
                lastQuad = c; lastCubic = nil
            case "A":
                guard let rx = scanner.number(), let ry = scanner.number(), let rotation = scanner.number(),
                      let large = scanner.flag(), let sweep = scanner.flag(),
                      let x = scanner.number(), let y = scanner.number() else { return path }
                let end = pt(x, y)
                addArc(to: &path, from: current, to: end, rx: rx, ry: ry, rotationDegrees: rotation,
                       largeArc: large, sweep: sweep)
                current = end
                lastCubic = nil; lastQuad = nil
            case "Z":
                path.closeSubpath()
                current = start
                lastCubic = nil; lastQuad = nil
                command = nil
            default:
                return path
            }
        }
        return path
    }

    /// An SVG endpoint arc as cubics (one per quarter turn at most).
    static func addArc(to path: inout Path, from p1: CGPoint, to p2: CGPoint, rx rxIn: CGFloat, ry ryIn: CGFloat,
                       rotationDegrees: CGFloat, largeArc: Bool, sweep: Bool) {
        if p1 == p2 { return }
        var rx = abs(rxIn), ry = abs(ryIn)
        if rx == 0 || ry == 0 { path.addLine(to: p2); return }
        let phi = rotationDegrees * .pi / 180
        let cosPhi = cos(phi), sinPhi = sin(phi)
        let dx = (p1.x - p2.x) / 2, dy = (p1.y - p2.y) / 2
        let x1p = cosPhi * dx + sinPhi * dy
        let y1p = -sinPhi * dx + cosPhi * dy
        let lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
        if lambda > 1 { let s = lambda.squareRoot(); rx *= s; ry *= s }
        let num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
        let den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
        let sign: CGFloat = largeArc != sweep ? 1 : -1
        let coef = den == 0 ? 0 : sign * max(0, num / den).squareRoot()
        let cxp = coef * rx * y1p / ry
        let cyp = -coef * ry * x1p / rx
        let cx = cosPhi * cxp - sinPhi * cyp + (p1.x + p2.x) / 2
        let cy = sinPhi * cxp + cosPhi * cyp + (p1.y + p2.y) / 2

        func angle(_ ux: CGFloat, _ uy: CGFloat, _ vx: CGFloat, _ vy: CGFloat) -> CGFloat {
            atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        }
        let theta1 = angle(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
        var delta = angle((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
        if !sweep && delta > 0 { delta -= 2 * .pi }
        if sweep && delta < 0 { delta += 2 * .pi }

        let segments = max(1, Int((abs(delta) / (.pi / 2)).rounded(.up)))
        let step = delta / CGFloat(segments)
        let k = 4.0 / 3.0 * tan(step / 4)
        func map(_ ux: CGFloat, _ uy: CGFloat) -> CGPoint {
            CGPoint(x: cx + rx * cosPhi * ux - ry * sinPhi * uy, y: cy + rx * sinPhi * ux + ry * cosPhi * uy)
        }
        var a1 = theta1
        for i in 0..<segments {
            let a2 = a1 + step
            let c1 = map(cos(a1) - k * sin(a1), sin(a1) + k * cos(a1))
            let c2 = map(cos(a2) + k * sin(a2), sin(a2) - k * cos(a2))
            // The last segment lands exactly on the arc's end (no drift into the next command).
            let end = i == segments - 1 ? p2 : map(cos(a2), sin(a2))
            path.addCurve(to: end, control1: c1, control2: c2)
            a1 = a2
        }
    }

    /// Reads SVG path data: commands, numbers (`-4`, `.5`, `1e-3`, `7-7`), and arc flags (`0`, `1`, packed `01`).
    private struct Scanner {
        let chars: [Character]
        var i = 0
        init(_ s: String) { chars = Array(s) }

        var atEnd: Bool { i >= chars.count }

        mutating func skipSeparators() {
            while i < chars.count, chars[i] == " " || chars[i] == "," || chars[i] == "\n" || chars[i] == "\t" || chars[i] == "\r" {
                i += 1
            }
        }

        mutating func command() -> Character? {
            skipSeparators()
            guard i < chars.count, chars[i].isLetter, chars[i] != "e", chars[i] != "E" else { return nil }
            defer { i += 1 }
            return chars[i]
        }

        mutating func flag() -> Bool? {
            skipSeparators()
            guard i < chars.count, chars[i] == "0" || chars[i] == "1" else { return nil }
            defer { i += 1 }
            return chars[i] == "1"
        }

        mutating func number() -> CGFloat? {
            skipSeparators()
            let begin = i
            if i < chars.count, chars[i] == "-" || chars[i] == "+" { i += 1 }
            var digits = false, dot = false
            while i < chars.count {
                let c = chars[i]
                if c.isASCII && c.isNumber { digits = true; i += 1 }
                else if c == "." && !dot { dot = true; i += 1 }
                else { break }
            }
            if digits, i < chars.count, chars[i] == "e" || chars[i] == "E" {
                var j = i + 1
                if j < chars.count, chars[j] == "-" || chars[j] == "+" { j += 1 }
                if j < chars.count, chars[j].isASCII, chars[j].isNumber {
                    i = j
                    while i < chars.count, chars[i].isASCII, chars[i].isNumber { i += 1 }
                }
            }
            guard digits, let v = Double(String(chars[begin..<i])) else { i = begin; return nil }
            return CGFloat(v)
        }
    }
}
