import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// The owner's 12.1 and 12.3 notes as Android shipped them (#433, #434, #450): the dark search highlighter, the calm
/// dark About roles, the note-save glow guard, the clear-rating button's colours, Retry's symbol and the phone shelf.
@MainActor
final class Polish1203Tests: XCTestCase {
    // Android HighlighterInkTest's seeds: Yoin's violet, the owner's lime-tertiary room, a blue cover, a red cover,
    // a grey-ish seed.
    private let seeds = [0xFF6750A4, 0xFF3B2F7A, 0xFF1E88E5, 0xFFC62828, 0xFF7A7A70]

    private func hct(_ color: Color) -> Hct {
        Hct.companion.fromInt(argb: Int32(truncatingIfNeeded: CoverScheme.argb(of: color)))
    }

    private func hueDistance(_ a: Double, _ b: Double) -> Double {
        let d = abs(a - b)
        return min(d, 360 - d)
    }

    // MARK: Search highlighter (Android HighlighterInkTest)

    func test_should_keepTertiaryContainer_when_themeIsLight() {
        for seed in seeds {
            let scheme = CoverScheme(seedArgb: seed, dark: false)
            XCTAssertFalse(scheme.isDark)
            XCTAssertEqual(scheme.searchHighlighterInk, scheme.tertiaryContainer)
        }
    }

    func test_should_useDarkToneOfTheContainerReadableUnderOnSurface_when_themeIsDark() {
        for seed in seeds {
            let scheme = CoverScheme(seedArgb: seed, dark: true)
            XCTAssertTrue(scheme.isDark)
            let ink = scheme.searchHighlighterInk
            let inkHct = hct(ink), containerHct = hct(scheme.tertiaryContainer)
            XCTAssertEqual(inkHct.tone, SchemeTones.darkHighlighterTone, accuracy: 1.0)
            XCTAssertLessThan(SchemeTones.luminance(ink), SchemeTones.luminance(scheme.tertiaryContainer))
            if containerHct.chroma > 8 {
                XCTAssertLessThan(hueDistance(inkHct.hue, containerHct.hue), 12, "hue kept for seed \(seed)")
            }
            XCTAssertGreaterThanOrEqual(SchemeTones.contrast(scheme.onSurface, ink), 4.5)
            XCTAssertGreaterThanOrEqual(SchemeTones.contrast(scheme.onSurfaceVariant, ink), 3.0)
            XCTAssertGreaterThan(SchemeTones.contrast(scheme.onSurface, ink),
                                 SchemeTones.contrast(scheme.onSurface, scheme.tertiaryContainer))
        }
    }

    /// The mention clippings: the container at half strength over light paper, the search marker's dark tone over dark.
    func test_should_markMentionsWithTheSearchInk_when_themeIsDark() {
        for seed in seeds {
            let light = CoverScheme(seedArgb: seed, dark: false)
            XCTAssertEqual(ScrapBacklinkCard.marker(light), light.tertiaryContainer.opacity(0.55))
            let dark = CoverScheme(seedArgb: seed, dark: true)
            XCTAssertEqual(ScrapBacklinkCard.marker(dark), dark.searchHighlighterInk)
        }
    }

    // MARK: About roles (Android albumAboutRoles)

    func test_should_keepTertiaryRoles_when_themeIsLight() {
        for seed in seeds {
            let scheme = CoverScheme(seedArgb: seed, dark: false)
            XCTAssertEqual(scheme.about, AlbumAboutRoles(container: scheme.tertiaryContainer,
                                                         content: scheme.onTertiaryContainer, mark: scheme.tertiary))
        }
    }

    func test_should_calmTheAboutPaper_when_darkTertiaryContainerIsBright() {
        var calmed = 0
        for seed in seeds {
            let scheme = CoverScheme(seedArgb: seed, dark: true)
            let container = hct(scheme.tertiaryContainer)
            let roles = scheme.about
            guard container.tone > SchemeTones.darkAboutMaxContainerTone else {
                XCTAssertEqual(roles.container, scheme.tertiaryContainer)
                continue
            }
            calmed += 1
            let paper = hct(roles.container), ink = hct(roles.content), mark = hct(roles.mark)
            XCTAssertEqual(paper.tone, 26, accuracy: 1)
            XCTAssertEqual(ink.tone, 90, accuracy: 1)
            XCTAssertEqual(mark.tone, 82, accuracy: 1)
            XCTAssertLessThanOrEqual(paper.chroma, 30.5)
            XCTAssertLessThanOrEqual(ink.chroma, 20.5)
            XCTAssertLessThanOrEqual(mark.chroma, 32.5)
            XCTAssertGreaterThanOrEqual(SchemeTones.contrast(roles.content, roles.container), 7)
            XCTAssertGreaterThan(SchemeTones.contrast(roles.content, roles.container),
                                 SchemeTones.contrast(scheme.onTertiaryContainer, scheme.tertiaryContainer))
        }
        // SPEC_2025's dark tertiary container is bright for these seeds (the reason for the fix).
        XCTAssertGreaterThan(calmed, 0)
    }

    // MARK: Note save glow (Android ActionGlowTest.should_skipNoteSaveGlow_when_noteLandsOnPreviousSong)

    func test_should_skipNoteSaveGlow_when_noteLandsOnPreviousSong() {
        let one = NoteTarget(provider: "spotify", rawId: "track-1", title: "One", artist: "A")
        let two = NoteTarget(provider: "spotify", rawId: "track-2", title: "Two", artist: "A")
        let otherService = NoteTarget(provider: "subsonic", rawId: "track-1", title: "One", artist: "A")
        XCTAssertTrue(NoteTarget.shouldGlowNoteSave(target: one, current: one))
        XCTAssertTrue(NoteTarget.shouldGlowNoteSave(target: nil, current: two))
        XCTAssertFalse(NoteTarget.shouldGlowNoteSave(target: one, current: two))
        XCTAssertFalse(NoteTarget.shouldGlowNoteSave(target: otherService, current: one))
    }

    // MARK: Clear rating (Android RatingClearSlot)

    func test_should_stayNeutralWhileHeld_and_turnRedOnlyOverTheButton() {
        let scheme = CoverScheme(seedArgb: seeds[0], dark: false)
        let faces = RatingClear.Faces(scheme, starred: false)
        XCTAssertEqual(faces.armedFill, scheme.surfaceContainerHighest)
        XCTAssertEqual(faces.armedInk, scheme.onSurfaceVariant)
        XCTAssertEqual(faces.overFill, scheme.error)
        XCTAssertEqual(faces.overInk, scheme.onError)
        XCTAssertEqual(faces.heart, scheme.tertiaryContainer)
        XCTAssertEqual(RatingClear.Faces(scheme, starred: true).heart, scheme.tertiary)
    }

    // MARK: Retry (Android YoinRetrySymbol, offline_retry)

    func test_should_offerRetryDownloadWithReplay_when_downloadFailed() {
        XCTAssertEqual(OfflineDownloads.rowIcon(.failed), "replay")
        XCTAssertEqual(OfflineDownloads.rowIcon(.none), "download")
        XCTAssertEqual(OfflineDownloads.rowLabel(.failed), loc("Retry download"))
        XCTAssertNotNil(UIImage(named: "yoin.replay"), "the replay symbol is in the asset catalog")
    }

    func test_should_translateRetryDownloadAsAndroidDoes() throws {
        let path = try XCTUnwrap(Bundle.main.path(forResource: "zh-Hans", ofType: "lproj"))
        let zh = try XCTUnwrap(Bundle(path: path))
        XCTAssertEqual(zh.localizedString(forKey: "Retry download", value: nil, table: nil), "重新下载")
    }

    // MARK: Phone shelves (Android HomeShelfCoverPhone)

    func test_should_sizePhoneShelfCoversOnJumpBackInsRhythm() {
        XCTAssertEqual(Tokens.home.RECENTLY_ADDED_ALBUM_COVER, 108)
    }
}
