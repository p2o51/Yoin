import Foundation

/// The text keys written in Swift source: the literals given to `String(localized:)`, `Text(…)`, `.accessibilityLabel(…)`
/// and the like, with every interpolation as `%@`. Plain reading, not the compiler: a literal passed on through a
/// view's own parameter isn't seen. `#if DEBUG` is left out.
enum CopyKeyScanner {
    struct Key: Hashable {
        var text: String
        var table: String
    }

    /// The calls whose first argument is a text key.
    private static let openers: NSRegularExpression = {
        let views = "Text|Button|Label|Toggle|Section|TextField|SecureField|Menu|Link|NavigationLink|Picker|ProgressView"
            + "|LabeledContent|ContentUnavailableView|DisclosureGroup|IntentDescription|LocalizedStringKey|LocalizedStringResource|DisplayRepresentation"
        let modifiers = "accessibilityLabel|accessibilityHint|accessibilityValue|navigationTitle|alert|confirmationDialog"
        return try! NSRegularExpression(pattern: #"\bString\(\s*localized:|\baccessibilityAction\(\s*named:|\bshortTitle:|\bLocalizedString(?:Key|Resource)\s*=|\b(?:"#
            + views + #")\((?:\s*title:)?|\.(?:"# + modifiers + #")\("#)
    }()

    private static let hole: Character = "\u{1}"

    static func keys(in source: String) -> Set<Key> {
        var reader = Reader(source: Array(withoutDebug(source)))
        let (code, literals) = reader.read()
        let text = String(code)
        // Which literal a hole stands for.
        var literalAt: [Int: String] = [:]
        var next = 0
        for (i, c) in code.enumerated() where c == hole {
            literalAt[i] = literals[next]
            next += 1
        }
        var found: Set<Key> = []
        for match in openers.matches(in: text, range: NSRange(text.startIndex..., in: text)) {
            guard let range = Range(match.range, in: text) else { continue }
            let start = text.distance(from: text.startIndex, to: range.upperBound)
            let assigned = text[range].last == "=" || text[range].hasPrefix("shortTitle")
            collect(code, from: start, assigned: assigned, literalAt, into: &found)
        }
        return found
    }

    /// Plain literals a listener would read as an error: `SomeError(message: "…")`, and the ones an error's own
    /// `message` or `errorDescription` gives back. Neither reaches a catalogue. [except]: types nobody is shown.
    static func plainMessages(in source: String, except: Set<String> = []) -> [String] {
        var reader = Reader(source: Array(withoutDebug(source)))
        let (code, literals) = reader.read()
        let text = String(code) as NSString
        var found: [String] = []
        func literal(at location: Int) -> String {
            literals[text.substring(to: location).count { $0 == hole }]
        }
        let made = try! NSRegularExpression(pattern: #"\b(\w*(?:Failure|Error))\(\s*message:\s*(\x01)"#)
        for match in made.matches(in: text as String, range: NSRange(location: 0, length: text.length))
        where !except.contains(text.substring(with: match.range(at: 1))) {
            found.append(literal(at: match.range(at: 2).location))
        }
        let property = try! NSRegularExpression(pattern: #"\bvar (?:message|errorDescription): String\??\s*\{"#)
        // A value given back, not an argument (`localized: "…"`).
        let given = try! NSRegularExpression(pattern: #"(?:return|[?:{])\s*(\x01)"#)
        let argument = try! NSRegularExpression(pattern: #"[(,]\s*\w+:\s*$"#)
        for match in property.matches(in: text as String, range: NSRange(location: 0, length: text.length)) {
            var depth = 1, end = match.range.upperBound
            while depth > 0, end < text.length {
                depth += text.character(at: end) == 123 ? 1 : text.character(at: end) == 125 ? -1 : 0
                end += 1
            }
            for value in given.matches(in: text as String, range: NSRange(location: match.range.upperBound - 1, length: end - match.range.upperBound + 1)) {
                let at = value.range(at: 1).location
                let before = text.substring(with: NSRange(location: max(0, at - 40), length: min(40, at)))
                if argument.firstMatch(in: before, range: NSRange(location: 0, length: (before as NSString).length)) == nil {
                    found.append(literal(at: at))
                }
            }
        }
        return found.filter { $0.replacingOccurrences(of: "%@", with: "").contains(where: \.isLetter) }
    }

    /// A key as the catalogue writes it (`%lld`, `%2$@`, `%%`), in this scanner's form.
    static func plain(_ key: String) -> String {
        key.replacingOccurrences(of: #"%(?:\d+\$)?(?:\.\d+)?l{0,2}[@duf]"#, with: "%@", options: .regularExpression)
            .replacingOccurrences(of: "%%", with: "%")
    }

    private static func collect(_ code: [Character], from start: Int, assigned: Bool, _ literalAt: [Int: String], into found: inout Set<Key>) {
        var depth = 0, i = start, before: Character = "(", first = true
        var texts: [String] = []
        var table = "Localizable"
        var word = ""
        while i < code.count {
            let c = code[i]
            if "([{".contains(c) { depth += 1 }
            if ")]}".contains(c) {
                depth -= 1
                if depth < 0 { break }
            }
            if depth == 0 {
                if c == "," { first = false; if assigned { break } }
                if c == "\n", assigned, !texts.isEmpty { break }
                if c == hole, let literal = literalAt[i] {
                    let after = code[(i + 1)...].first { !$0.isWhitespace }
                    if first, "(?:".contains(before), after != "+" {
                        // `Text(verbatim: "…")` and other labels: only a ternary's colon counts.
                        if before != ":" || !texts.isEmpty { texts.append(literal) }
                    } else if word.hasSuffix("table:") || word.hasSuffix("tableName:") {
                        table = literal
                    }
                }
            }
            if !c.isWhitespace {
                before = c
                word = c == "," ? "" : String((word + String(c)).suffix(12))
            }
            i += 1
        }
        for text in texts where text.replacingOccurrences(of: "%@", with: "").contains(where: \.isLetter) {
            found.insert(Key(text: text, table: table))
        }
    }

    private static func withoutDebug(_ source: String) -> String {
        var kept: [Substring] = []
        // One entry for each open #if: whether its lines are left out.
        var open: [Bool] = []
        for line in source.split(separator: "\n", omittingEmptySubsequences: false) {
            let bare = line.trimmingCharacters(in: .whitespaces)
            if bare.hasPrefix("#if") {
                open.append(bare == "#if DEBUG" || bare.hasPrefix("#if DEBUG "))
            } else if bare.hasPrefix("#else") || bare.hasPrefix("#elseif") {
                if !open.isEmpty { open[open.count - 1] = false }
            } else if bare.hasPrefix("#endif") {
                _ = open.popLast()
            } else if !open.contains(true) {
                kept.append(line)
            }
        }
        return kept.joined(separator: "\n")
    }

    /// Source with the comments gone and a hole for each string literal.
    private struct Reader {
        let source: [Character]
        var i = 0

        init(source: [Character]) { self.source = source }

        private func at(_ text: String) -> Bool {
            var j = i
            for c in text {
                guard j < source.count, source[j] == c else { return false }
                j += 1
            }
            return true
        }

        /// Up to the end, or to the `)` closing an interpolation.
        mutating func read(interpolation: Bool = false) -> ([Character], [String]) {
            var code: [Character] = [], literals: [String] = [], depth = 0
            while i < source.count {
                if at("//") {
                    while i < source.count, source[i] != "\n" { i += 1 }
                } else if at("/*") {
                    while i < source.count, !at("*/") { i += 1 }
                    i += 2
                } else if at("#\"") {
                    i += 2
                    while i < source.count, !at("\"#") { i += 1 }
                    i += 2
                    code.append(CopyKeyScanner.hole)
                    literals.append("")
                } else if source[i] == "\"" {
                    code.append(CopyKeyScanner.hole)
                    literals.append(literal())
                } else {
                    if source[i] == "(" { depth += 1 }
                    if source[i] == ")" {
                        if interpolation, depth == 0 { i += 1; return (code, literals) }
                        depth -= 1
                    }
                    code.append(source[i])
                    i += 1
                }
            }
            return (code, literals)
        }

        private mutating func literal() -> String {
            let quote = at("\"\"\"") ? "\"\"\"" : "\""
            i += quote.count
            var text = ""
            while i < source.count, !at(quote) {
                if at("\\(") {
                    i += 2
                    _ = read(interpolation: true)
                    text += "%@"
                } else if at("\\u{") {
                    let end = source[i...].firstIndex(of: "}") ?? source.count - 1
                    if let code = UInt32(String(source[(i + 3)..<end]), radix: 16), let scalar = Unicode.Scalar(code) { text.unicodeScalars.append(scalar) }
                    i = end + 1
                } else if source[i] == "\\", i + 1 < source.count {
                    text.append(["n": "\n", "t": "\t"][source[i + 1]] ?? source[i + 1])
                    i += 2
                } else {
                    text.append(source[i])
                    i += 1
                }
            }
            i += quote.count
            return text
        }
    }
}
