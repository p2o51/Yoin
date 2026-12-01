import CoreGraphics
import Testing
import UIKit
@testable import Yoin

@Suite("UIKit Now Playing + Focus Experiment (#yoin:#84)")
struct UIKitNowPlayingTests {
    /// All 19 reference window sizes agreed for 0.6.4 across phone, Fold, tablet, and desktop.
    private static let referenceSizes: [(name: String, width: CGFloat, height: CGFloat, expected: UIKitNowPlayingLayout.Form)] = [
        ("Phone standard", 412, 915, .singleColumn),
        ("Phone compact", 360, 780, .singleColumn),
        ("Phone split top/bottom", 412, 450, .singleColumn),
        ("Phone landscape", 915, 412, .compactLandscape),
        ("Compact landscape edge", 560, 479, .compactLandscape),
        ("Fold outer portrait", 475, 750, .singleColumn),
        ("Fold 8 inner portrait", 874, 906, .twoColumn),
        ("Fold 8 inner landscape", 906, 874, .twoColumn),
        ("Pixel Fold inner portrait", 750, 832, .twoColumn),
        ("Pixel Fold inner landscape", 832, 750, .twoColumn),
        ("Fold inner narrow aspect", 685, 760, .twoColumn),
        ("Tablet portrait 10\"", 800, 1280, .singleColumn),
        ("Tablet 50/50 split", 640, 800, .singleColumn),
        ("Tablet 2/3 split", 853, 800, .twoColumn),
        ("iPad mini landscape", 744, 600, .twoColumn),
        ("iPad Pro 11\" landscape", 1024, 700, .twoColumn),
        ("Tablet landscape 1280", 1280, 800, .twoColumn),
        ("iPad Pro 13\" landscape", 1376, 1032, .twoColumn),
        ("Desktop 1440x900", 1440, 900, .twoColumn),
        ("Desktop 1920x1080", 1920, 1080, .twoColumn),
    ]

    @Test("0.6.4 layout classification matches agreed rules across all 19+ window sizes")
    func layoutClassificationMatrix() {
        for entry in Self.referenceSizes {
            let form = UIKitNowPlayingLayout.classify(size: CGSize(width: entry.width, height: entry.height))
            #expect(form == entry.expected, "\(entry.name) (\(entry.width)x\(entry.height)) expected \(entry.expected), got \(form)")
        }
    }

    @Test("Focus cover is always >= Rest cover across every reference size (no 40pt gate)")
    func focusCoverMonotonicAcrossAllSizes() {
        let safe = UIEdgeInsets(top: 59, left: 0, bottom: 34, right: 0)
        for entry in Self.referenceSizes {
            for hasLyrics in [true, false] {
                let m = UIKitNowPlayingLayout.solve(
                    containerSize: CGSize(width: entry.width, height: entry.height),
                    safeArea: entry.height < 500 ? .zero : safe,
                    hasLyrics: hasLyrics
                )
                #expect(
                    m.focusCoverSize >= m.restCoverSize,
                    "\(entry.name) (hasLyrics=\(hasLyrics)): focus \(m.focusCoverSize) < rest \(m.restCoverSize)"
                )
                #expect(m.restCoverSize > 0)
                #expect(m.leftColumnWidth > 0)
                #expect(m.contentFrame.width <= UIKitNowPlayingLayout.wideContentMaxWidth + 0.01)
            }
        }
    }

    @Test("Wide screens clamp centered content width to 1280 pt")
    func wideScreenContentClamp() {
        let m = UIKitNowPlayingLayout.solve(
            containerSize: CGSize(width: 1920, height: 1080),
            safeArea: .zero,
            hasLyrics: true
        )
        #expect(m.form == .twoColumn)
        #expect(m.contentFrame.width == 1280)
        #expect(m.contentFrame.minX == 320)
    }

    @Test("Single-column margin transitions smoothly across 520-680 pt split widths")
    func singleColumnMarginSmoothness() {
        let m520 = UIKitNowPlayingLayout.singleColumnMargin(width: 520)
        let m600 = UIKitNowPlayingLayout.singleColumnMargin(width: 600)
        let m640 = UIKitNowPlayingLayout.singleColumnMargin(width: 640)
        let m680 = UIKitNowPlayingLayout.singleColumnMargin(width: 680)
        #expect(m520 == 20)
        #expect(m600 == 40)
        #expect(m640 == 50)
        #expect(m680 == 60)
    }

    @Test("Instrumental and credit-only placeholder lyrics are rejected")
    func instrumentalPlaceholderFiltering() {
        #expect(!UIKitLyricsFilter.hasRenderableLyrics([]))
        #expect(!UIKitLyricsFilter.hasRenderableLyrics(["纯音乐，请欣赏"]))
        #expect(!UIKitLyricsFilter.hasRenderableLyrics(["纯音乐, 请欣赏"]))
        #expect(!UIKitLyricsFilter.hasRenderableLyrics(["Instrumental"]))
        #expect(!UIKitLyricsFilter.hasRenderableLyrics(["作曲 : 坂本龙一", "编曲 : 坂本龙一"]))
        #expect(UIKitLyricsFilter.hasRenderableLyrics(["作曲 : 坂本龙一", "风吹过安静的午后"]))
        #expect(UIKitLyricsFilter.hasRenderableLyrics(["Hello from the other side"]))
    }

    @Test("Focus 4s idle state arms only for Focus + synced lyrics + playing, and first tap wakes & swallows")
    func focusIdleStateMachine() {
        var state = UIKitFocusIdleState()

        // Rest mode never arms idle timer
        state.update(isFocus: false, hasSyncedLyrics: true, isPlaying: true)
        #expect(!state.shouldScheduleTimer)
        #expect(!state.isIdle)

        // Focus without synced lyrics never fades controls
        state.update(isFocus: true, hasSyncedLyrics: false, isPlaying: true)
        #expect(!state.shouldScheduleTimer)
        #expect(!state.isIdle)

        // Focus with synced lyrics while paused keeps controls visible
        state.update(isFocus: true, hasSyncedLyrics: true, isPlaying: false)
        #expect(!state.shouldScheduleTimer)
        #expect(!state.isIdle)

        // Focus with synced lyrics while playing arms timer
        state.update(isFocus: true, hasSyncedLyrics: true, isPlaying: true)
        #expect(state.shouldScheduleTimer)
        #expect(!state.isIdle)

        // Timer fires -> enters idle
        state.timerFired()
        #expect(state.isIdle)
        #expect(!state.shouldScheduleTimer)

        // First tap wakes controls and returns true (caller MUST swallow tap)
        let swallowedFirst = state.wakeOnUserInteraction()
        #expect(swallowedFirst)
        #expect(!state.isIdle)
        #expect(state.shouldScheduleTimer)

        // Subsequent tap while awake returns false (normal tap behavior)
        let swallowedSecond = state.wakeOnUserInteraction()
        #expect(!swallowedSecond)

        // Pausing while idle immediately wakes controls
        state.timerFired()
        #expect(state.isIdle)
        state.update(isFocus: true, hasSyncedLyrics: true, isPlaying: false)
        #expect(!state.isIdle)
    }

    @Test("Scrubber time formatting handles zero, normal, and invalid durations")
    func scrubberTimeFormatting() {
        #expect(UIKitWavyScrubberView.formatTime(0) == "0:00")
        #expect(UIKitWavyScrubberView.formatTime(65) == "1:05")
        #expect(UIKitWavyScrubberView.formatTime(245) == "4:05")
        #expect(UIKitWavyScrubberView.formatTime(-12) == "0:00")
        #expect(UIKitWavyScrubberView.formatTime(.nan) == "0:00")
    }

    @Test("All custom YoinSymbols icons used by UIKit Now Playing resolve cleanly")
    @MainActor
    func yoinSymbolsResolve() {
        let names = [
            "chevron_down", "open_in_full", "close_fullscreen",
            "skip_next_filled", "skip_previous_filled",
            "shuffle", "repeat",
            "queue", "devices", "edit_note",
            "favorite", "favorite_filled", "add", "check",
        ]
        for name in names {
            #expect(UIImage.yoinSymbol(name, size: 24) != nil, "Missing YoinSymbols asset yoin.\(name)")
        }
    }
}
