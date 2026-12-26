import Foundation
import Testing

/// Mechanically enforces iOS source invariants that previously lived only in `iosApp/docs/` prose.
struct SourceGuardrailTests {
    private static func repoRoot() -> URL {
        var url = URL(fileURLWithPath: #filePath)
        // Walk up from iosApp/YoinTests/SourceGuardrailTests.swift -> repo root
        url.deleteLastPathComponent()
        url.deleteLastPathComponent()
        url.deleteLastPathComponent()
        return url
    }

    @Test func usesYoinSymbolsInsteadOfSystemSfSymbols() throws {
        let appDir = Self.repoRoot().appendingPathComponent("iosApp/Yoin")
        let fm = FileManager.default
        let enumerator = try #require(fm.enumerator(at: appDir, includingPropertiesForKeys: nil))
        let sfSymbolRegex = try NSRegularExpression(pattern: #"\bImage\s*\(\s*systemName:|\bsystemImage\s*:"#)

        var violations: [String] = []
        for case let fileURL as URL in enumerator where fileURL.pathExtension == "swift" {
            let content = try String(contentsOf: fileURL, encoding: .utf8)
            for (idx, line) in content.components(separatedBy: .newlines).enumerated() {
                let code = line.components(separatedBy: "//").first ?? ""
                let trimmed = code.trimmingCharacters(in: .whitespaces)
                if trimmed.hasPrefix("/*") || trimmed.hasPrefix("*") { continue }
                let range = NSRange(code.startIndex..<code.endIndex, in: code)
                if sfSymbolRegex.firstMatch(in: code, range: range) != nil {
                    violations.append("\(fileURL.lastPathComponent):\(idx + 1): \(trimmed)")
                }
            }
        }
        #expect(violations.isEmpty, "Raw SF Symbols found in iosApp/Yoin (use YoinIcon instead):\n\(violations.joined(separator: "\n"))")
    }

    /// `location(in: nil)` and its kin answer in portrait's space on an iPad on its side (WindowTouch.swift).
    @Test func readsTouchesInTheWindowsSpace() throws {
        let appDir = Self.repoRoot().appendingPathComponent("iosApp/Yoin")
        let enumerator = try #require(FileManager.default.enumerator(at: appDir, includingPropertiesForKeys: nil))
        let nilSpace = try NSRegularExpression(pattern: #"\bin:\s*nil\b"#)
        var violations: [String] = []
        for case let fileURL as URL in enumerator where fileURL.pathExtension == "swift" {
            let content = try String(contentsOf: fileURL, encoding: .utf8)
            for (idx, line) in content.components(separatedBy: .newlines).enumerated() {
                let code = line.components(separatedBy: "//").first ?? ""
                if nilSpace.firstMatch(in: code, range: NSRange(code.startIndex..., in: code)) != nil {
                    violations.append("\(fileURL.lastPathComponent):\(idx + 1): use windowPoint, windowTranslation or windowVelocity")
                }
            }
        }
        #expect(violations.isEmpty, Comment(rawValue: violations.joined(separator: "\n")))
    }

    @Test func centralizesIsiOSAppOnMacInPlatformHelper() throws {
        let appDir = Self.repoRoot().appendingPathComponent("iosApp/Yoin")
        let fm = FileManager.default
        let enumerator = try #require(fm.enumerator(at: appDir, includingPropertiesForKeys: nil))

        var violations: [String] = []
        for case let fileURL as URL in enumerator where fileURL.pathExtension == "swift" {
            if fileURL.lastPathComponent == "Platform.swift" { continue }
            let content = try String(contentsOf: fileURL, encoding: .utf8)
            for (idx, line) in content.components(separatedBy: .newlines).enumerated() {
                let code = line.components(separatedBy: "//").first ?? ""
                if code.contains("isiOSAppOnMac") {
                    violations.append("\(fileURL.lastPathComponent):\(idx + 1): read Platform.current.isMac instead of isiOSAppOnMac")
                }
            }
        }
        #expect(violations.isEmpty, Comment(rawValue: violations.joined(separator: "\n")))
    }
}
