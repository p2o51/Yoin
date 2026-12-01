import Foundation
import Observation
import UIKit

extension UIImage {
    /// Loads a custom Yoin symbol from `YoinSymbols.xcassets` (`yoin.<name>`), matching `YoinIcon`
    /// in SwiftUI (`size * 0.82` point size, template rendering). Never falls back to Apple SF Symbols.
    static func yoinSymbol(_ name: String, size: CGFloat) -> UIImage? {
        let cfg = UIImage.SymbolConfiguration(pointSize: size * 0.82)
        return UIImage(named: "yoin.\(name)", in: .main, with: cfg)?.withRenderingMode(.alwaysTemplate)
    }
}

/// Feature flag for the UIKit Now Playing + Focus feel experiment (#yoin:#84).
/// Toggleable in Settings › Yoin Labs (or via launch argument `-uikitNowPlaying 1`) so 51 can
/// switch between SwiftUI and UIKit Now Playing inside the same build on iPhone Air / iPad / Mac.
@MainActor
@Observable
final class UIKitNowPlayingLab {
    static let shared = UIKitNowPlayingLab()
    static let defaultsKey = "yoin.lab.uikitNowPlaying"

    /// Debug/QA launch flag (`-uikitFocus 1`) to start directly in UIKit Focus mode.
    static var launchFocus: Bool {
        let args = ProcessInfo.processInfo.arguments
        guard let idx = args.firstIndex(of: "-uikitFocus") else { return false }
        if idx + 1 < args.count {
            let raw = args[idx + 1].lowercased()
            return raw == "1" || raw == "true" || raw == "yes"
        }
        return true
    }

    var enabled: Bool {
        didSet {
            guard oldValue != enabled else { return }
            UserDefaults.standard.set(enabled, forKey: Self.defaultsKey)
        }
    }

    init(defaults: UserDefaults = .standard) {
        if ProcessInfo.processInfo.arguments.contains("-uikitNowPlaying") {
            let args = ProcessInfo.processInfo.arguments
            if let idx = args.firstIndex(of: "-uikitNowPlaying"), idx + 1 < args.count {
                let raw = args[idx + 1].lowercased()
                enabled = raw == "1" || raw == "true" || raw == "yes"
            } else {
                enabled = true
            }
        } else {
            enabled = defaults.bool(forKey: Self.defaultsKey)
        }
    }
}

// MARK: - 0.6.4 Unified Now Playing & Focus Layout Rules

/// Pure geometry classifier implementing the 0.6.4 layout rules agreed across Android / iOS / HarmonyOS
/// (`#yoin:a606aab1`):
/// - Two-column rule: `(height < 480 && width >= 560) || (width >= 680 && width / height >= 0.85)`.
/// - Browse shell stays single-column until 1104 pt; Now Playing reads its own container frame;
///   Focus always reads the full window frame.
/// - Guarantee: within the same window, `focusCoverSize >= restCoverSize` (zero 40 pt growth gate).
enum UIKitNowPlayingLayout {
    static let compactLandscapeHeightThreshold: CGFloat = 480
    static let compactLandscapeMinWidth: CGFloat = 560
    static let twoColumnMinWidth: CGFloat = 680
    static let twoColumnMinAspect: CGFloat = 0.85
    static let wideContentMaxWidth: CGFloat = 1280
    static let ratingColumnWidth: CGFloat = 44
    static let ratingGap: CGFloat = 12

    enum Form: Equatable, Sendable {
        /// Portrait phones, Fold outer screen, tablet portrait, tablet 50/50 split, phone top/bottom split.
        case singleColumn
        /// Phone landscape (`h < 480 && w >= 560`): compact two-column with single-row transport.
        case compactLandscape
        /// Square Fold inner screens (both orientations!), tablet 2/3 split, tablet landscape, iPad, desktop.
        case twoColumn
    }

    struct Metrics: Equatable, Sendable {
        var form: Form
        /// Centered content frame inside the container (capped at `1280 pt` on ultra-wide / external monitors).
        var contentFrame: CGRect
        /// Horizontal outer margin inside `contentFrame`.
        var horizontalMargin: CGFloat
        /// Left column width (meaningful in `.twoColumn` and `.compactLandscape`; equals usable width in `.singleColumn`).
        var leftColumnWidth: CGFloat
        /// Right column width (meaningful in `.twoColumn` and `.compactLandscape`).
        var rightColumnWidth: CGFloat
        /// Gap between left and right columns.
        var columnGap: CGFloat
        /// Rest-state album artwork side length.
        var restCoverSize: CGFloat
        /// Focus-state album artwork side length (always `>= restCoverSize`).
        var focusCoverSize: CGFloat
        /// Transport button diameter (`PAUSE` pill is ~2.1× wide).
        var controlSize: CGFloat
        /// Primary lyrics body font size in rest vs Focus.
        var restLyricFontSize: CGFloat
        var focusLyricFontSize: CGFloat
        /// Hero title font size.
        var titleFontSize: CGFloat
    }

    nonisolated static func classify(size: CGSize) -> Form {
        let w = max(size.width, 1)
        let h = max(size.height, 1)
        if h < compactLandscapeHeightThreshold && w >= compactLandscapeMinWidth {
            return .compactLandscape
        }
        if w >= twoColumnMinWidth && (w / h) >= twoColumnMinAspect {
            return .twoColumn
        }
        return .singleColumn
    }

    /// Continuous horizontal margin for single-column windows so 600–680 pt split-screen tablets
    /// don't jump abruptly to huge 160 pt side margins.
    nonisolated static func singleColumnMargin(width: CGFloat) -> CGFloat {
        if width < 520 { return 20 }
        if width <= 680 {
            let t = (width - 520) / (680 - 520)
            return 20 + t * 40 // 20 → 60 pt smooth ramp
        }
        return max(60, (width - 640) * 0.5)
    }

    nonisolated static func solve(
        containerSize: CGSize,
        safeArea: UIEdgeInsets,
        hasLyrics: Bool
    ) -> Metrics {
        let W = max(containerSize.width, 1)
        let H = max(containerSize.height, 1)
        let form = classify(size: containerSize)

        let contentW = min(W, wideContentMaxWidth)
        let contentX = (W - contentW) * 0.5
        let safeTop = safeArea.top
        let safeBottom = max(safeArea.bottom, 16)
        let usableH = max(H - safeTop - safeBottom, 240)

        switch form {
        case .singleColumn:
            let m = singleColumnMargin(width: contentW)
            let colW = max(240, contentW - 2 * m)
            let controlSize: CGFloat = colW >= 520 ? 60 : 54
            let topBarH: CGFloat = 48
            let pillsH: CGFloat = 34
            let titleFs: CGFloat = colW >= 520 ? 34 : (colW < 340 ? 26 : 30)
            let heroH: CGFloat = 20 + titleFs * 1.18 * 1.5
            let transportH: CGFloat = controlSize + 10 + 44 + 20 // row1 + gap + row2 + time labels
            let tabsH: CGFloat = 28
            let minLyricsH: CGFloat = usableH < 520 ? 36 : 96
            let verticalChrome = topBarH + 8 + 14 + tabsH + 10 + minLyricsH + 12 + transportH + 14 + heroH + 12 + pillsH + 8
            let maxCoverByWidth = max(120, colW - ratingColumnWidth - ratingGap)
            let maxCoverByHeight = max(120, usableH - verticalChrome)
            let restCover = min(maxCoverByWidth, maxCoverByHeight, 584)

            // Focus reclaims top bar, tabs, rating column, and bottom pills; floating controls sit at bottom.
            let focusMaxByWidth = min(colW, 640)
            let focusMaxByHeight: CGFloat
            if hasLyrics {
                let focusCapRatio: CGFloat = H >= 1000 ? 0.45 : 0.425
                focusMaxByHeight = max(restCover, usableH * focusCapRatio)
            } else {
                // Instrumental / no-lyrics: generous centered poster with persistent two-row controls.
                focusMaxByHeight = max(restCover, usableH - heroH - transportH - 96)
            }
            let focusCover = max(restCover, min(focusMaxByWidth, focusMaxByHeight, 640))

            let restLyricFs: CGFloat = colW >= 520 ? 18 : 16
            let focusLyricFs: CGFloat = min(32, max(21, min(colW, usableH * 0.72) * 0.052))

            return Metrics(
                form: form,
                contentFrame: CGRect(x: contentX, y: 0, width: contentW, height: H),
                horizontalMargin: m,
                leftColumnWidth: colW,
                rightColumnWidth: colW,
                columnGap: 0,
                restCoverSize: restCover.rounded(),
                focusCoverSize: focusCover.rounded(),
                controlSize: controlSize,
                restLyricFontSize: restLyricFs,
                focusLyricFontSize: focusLyricFs.rounded(),
                titleFontSize: titleFs
            )

        case .compactLandscape:
            let m: CGFloat = 20
            let gap: CGFloat = 24
            let leftW = min(max(contentW * 0.40, 260), 380)
            let rightW = max(200, contentW - 2 * m - leftW - gap)
            let controlSize: CGFloat = 46
            let titleFs: CGFloat = 20
            // Left: cover + rating bar, 2-line title+artist, progress wave, compact 1-row transport.
            let belowCoverH: CGFloat = 10 + (16 + titleFs * 1.15 * 2) + 8 + 26 + 8 + controlSize
            let maxCoverW = max(110, leftW - ratingColumnWidth - ratingGap)
            let maxCoverH = max(110, usableH - belowCoverH - 8)
            let restCover = min(maxCoverW, maxCoverH, 240)
            // Focus reclaims rating bar width.
            let focusCover = max(restCover, min(leftW, maxCoverH + 8, 260))
            return Metrics(
                form: form,
                contentFrame: CGRect(x: contentX, y: 0, width: contentW, height: H),
                horizontalMargin: m,
                leftColumnWidth: leftW,
                rightColumnWidth: rightW,
                columnGap: gap,
                restCoverSize: restCover.rounded(),
                focusCoverSize: focusCover.rounded(),
                controlSize: controlSize,
                restLyricFontSize: 18,
                focusLyricFontSize: 22,
                titleFontSize: titleFs
            )

        case .twoColumn:
            let m: CGFloat = contentW >= 1000 ? 36 : 24
            let gap: CGFloat = contentW >= 1000 ? 44 : 28
            let innerW = contentW - 2 * m
            let leftFraction: CGFloat = contentW >= 1100 ? 0.41 : 0.46
            let leftW = min(max(innerW * leftFraction, 310), 500)
            let rightW = max(240, innerW - leftW - gap)
            let controlSize: CGFloat = usableH >= 820 ? 56 : 50
            let topBarH: CGFloat = 48
            let titleFs: CGFloat = contentW >= 1100 ? 32 : 26
            let heroH: CGFloat = 20 + titleFs * 1.15 * 2
            let transportH: CGFloat = controlSize + 10 + 44 + 20
            let restMaxCoverW = max(180, leftW - ratingColumnWidth - ratingGap)
            let restMaxCoverH = max(180, usableH - topBarH - 12 - 18 - transportH - 20 - heroH - 8)
            let restCap: CGFloat = contentW >= 1100 ? 440 : 380
            let restCover = min(restMaxCoverW, restMaxCoverH, restCap)

            // Focus reclaims top bar height and rating bar width; allow cover up to 520 pt on large displays.
            let focusMaxCoverW = min(leftW, 520)
            let focusMaxCoverH = max(restCover, usableH - 16 - transportH - 20 - heroH - 16)
            let focusCover = max(restCover, min(focusMaxCoverW, focusMaxCoverH, 520))

            let restLyricFs: CGFloat = min(24, max(17, rightW * 0.036))
            let focusLyricFs: CGFloat = min(38, max(22, rightW * 0.052))

            return Metrics(
                form: form,
                contentFrame: CGRect(x: contentX, y: 0, width: contentW, height: H),
                horizontalMargin: m,
                leftColumnWidth: leftW,
                rightColumnWidth: rightW,
                columnGap: gap,
                restCoverSize: restCover.rounded(),
                focusCoverSize: focusCover.rounded(),
                controlSize: controlSize,
                restLyricFontSize: restLyricFs.rounded(),
                focusLyricFontSize: focusLyricFs.rounded(),
                titleFontSize: titleFs
            )
        }
    }
}

// MARK: - Instrumental / Placeholder Lyrics Filter

/// Treats instrumental placeholders ("纯音乐，请欣赏", "Instrumental") and credit-only lyric payloads
/// as having no lyrics so Focus automatically switches to the centered-poster + persistent-controls mode.
enum UIKitLyricsFilter {
    private static let placeholderTokens: [String] = [
        "纯音乐请欣赏",
        "此歌曲为没有填词的纯音乐请您欣赏",
        "此歌曲为没有填词的纯音乐",
        "puremusic",
        "instrumental",
    ]

    private static let creditPrefixes: [String] = [
        "作词", "作曲", "编曲", "制作", "制作人", "混音", "母带", "录音", "演唱", "歌手",
        "lyricist", "composer", "arranger", "producer", "mixing", "mastering", "written by",
    ]

    nonisolated static func hasRenderableLyrics(_ lines: [String]) -> Bool {
        let nonEmpty = lines
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard !nonEmpty.isEmpty else { return false }

        let stripSet = CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: ",，。.!！[]()（）【】-—·•"))
        let meaningful = nonEmpty.filter { line in
            let lower = line.lowercased()
            let compact = String(lower.unicodeScalars.filter { !stripSet.contains($0) })
            if placeholderTokens.contains(where: { compact.contains($0) }) {
                return false
            }
            if compact == "纯音乐" || compact == "instrumental" || compact == "music" {
                return false
            }
            // Check credit-only lines (e.g. "作曲: Ludovico Einaudi", "Producer：Jack Antonoff").
            for prefix in creditPrefixes {
                if lower.hasPrefix(prefix + ":") || lower.hasPrefix(prefix + "：") || lower.hasPrefix(prefix + " :") {
                    return false
                }
            }
            return true
        }
        return !meaningful.isEmpty
    }
}

// MARK: - Focus Idle State Machine

/// Pure state machine for Focus 4-second idle fade:
/// - Only arms when `isFocus && hasSyncedLyrics && isPlaying`.
/// - First tap while `isIdle` wakes controls and returns `true` (caller MUST swallow the tap so it
///   never exits Focus or activates an underlying button).
struct UIKitFocusIdleState: Equatable, Sendable {
    static let idleDuration: TimeInterval = 4.0

    var isFocus = false
    var hasSyncedLyrics = false
    var isPlaying = false
    var isIdle = false

    var shouldScheduleTimer: Bool {
        isFocus && hasSyncedLyrics && isPlaying && !isIdle
    }

    mutating func update(isFocus: Bool, hasSyncedLyrics: Bool, isPlaying: Bool) {
        self.isFocus = isFocus
        self.hasSyncedLyrics = hasSyncedLyrics
        self.isPlaying = isPlaying
        if !isFocus || !hasSyncedLyrics || !isPlaying {
            isIdle = false
        }
    }

    mutating func timerFired() {
        if isFocus && hasSyncedLyrics && isPlaying {
            isIdle = true
        }
    }

    /// Call on touch-down / tap in Focus. Returns `true` if the gesture was consumed to wake controls.
    @discardableResult
    mutating func wakeOnUserInteraction() -> Bool {
        guard isFocus, isIdle else { return false }
        isIdle = false
        return true
    }
}
