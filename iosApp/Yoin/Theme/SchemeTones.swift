import SwiftUI
import YoinShared
import os

/*
 * Roles re-toned through the shared HCT for the dark theme, where SPEC_2025's tertiary container is a bright tone
 * (Android ui/component/HighlighterInk.kt and ui/detail/AlbumAboutCard.kt `albumAboutRoles`).
 */

extension CoverScheme {
    /// A dark scheme: its surface reads under half luminance (Android `surface.luminance() < 0.5`).
    var isDark: Bool { SchemeTones.luminance(surface) < 0.5 }

    /// The marker pen behind a search hit (Library search's tiles, the scrapbook's mention clippings), under text in
    /// the page's own on-surface colour (Android `searchHighlighterInk`). Light: the tertiary container. Dark: that
    /// container's hue and chroma at T30, a dark marker the light text reads on (owner 2026-12-03).
    var searchHighlighterInk: Color {
        guard isDark else { return tertiaryContainer }
        return SchemeTones.cached(tertiaryContainer, kind: 0) { hct in
            SchemeTones.color(hue: hct.hue, chroma: hct.chroma, tone: SchemeTones.darkHighlighterTone)
        }
    }

    /// The album About family's roles on this scheme ([AlbumAboutRoles]).
    var about: AlbumAboutRoles { AlbumAboutRoles(self) }
}

/// The album About family's roles (Android `AlbumAboutRoles`): the About card, the Ask cards, the fact tags and the
/// About sheet. Tertiary, except in a dark theme whose tertiary container is brighter than T45: then the container
/// is calmed to T26 (chroma ≤ 30), its text T90 (chroma ≤ 20) and its marks T82 (chroma ≤ 32), same hue.
struct AlbumAboutRoles: Equatable, Sendable {
    var container: Color
    var content: Color
    var mark: Color

    init(container: Color, content: Color, mark: Color) {
        self.container = container
        self.content = content
        self.mark = mark
    }

    init(_ scheme: CoverScheme) {
        if scheme.isDark,
           let calm = SchemeTones.calmAbout(scheme.tertiaryContainer) {
            self = calm
        } else {
            self.init(container: scheme.tertiaryContainer, content: scheme.onTertiaryContainer, mark: scheme.tertiary)
        }
    }
}

enum SchemeTones {
    /// The dark marker's HCT tone: M3's classic dark container tone, well under on-surface (~T90).
    static let darkHighlighterTone = 30.0
    static let darkAboutMaxContainerTone = 45.0
    static let darkAboutContainerTone = 26.0
    static let darkAboutMaxChroma = 30.0
    static let darkAboutInkTone = 90.0
    static let darkAboutInkMaxChroma = 20.0
    static let darkAboutMarkTone = 82.0
    static let darkAboutMarkMaxChroma = 32.0

    /// The calm dark About roles for [tertiaryContainer], or nil when it is already dark enough (T45 or under).
    static func calmAbout(_ tertiaryContainer: Color) -> AlbumAboutRoles? {
        let key = CoverScheme.argb(of: tertiaryContainer)
        if let hit = aboutCache.withLock({ $0[key] }) { return hit }
        let hct = Hct.companion.fromInt(argb: Int32(truncatingIfNeeded: key))
        let roles: AlbumAboutRoles? = hct.tone > darkAboutMaxContainerTone
            ? AlbumAboutRoles(
                container: color(hue: hct.hue, chroma: min(hct.chroma, darkAboutMaxChroma), tone: darkAboutContainerTone),
                content: color(hue: hct.hue, chroma: min(hct.chroma, darkAboutInkMaxChroma), tone: darkAboutInkTone),
                mark: color(hue: hct.hue, chroma: min(hct.chroma, darkAboutMarkMaxChroma), tone: darkAboutMarkTone))
            : nil
        aboutCache.withLock { $0[key] = .some(roles) }
        return roles
    }

    /// sRGB relative luminance (Compose `Color.luminance()`).
    static func luminance(_ color: Color) -> Double {
        let argb = CoverScheme.argb(of: color)
        func lin(_ c: Int) -> Double {
            let v = Double(c) / 255
            return v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin((argb >> 16) & 0xFF) + 0.7152 * lin((argb >> 8) & 0xFF) + 0.0722 * lin(argb & 0xFF)
    }

    /// WCAG contrast ratio of two colours.
    static func contrast(_ a: Color, _ b: Color) -> Double {
        let la = luminance(a), lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    static func color(hue: Double, chroma: Double, tone: Double) -> Color {
        CoverScheme.color(Int(UInt32(bitPattern: Hct.companion.from(hue: hue, chroma: chroma, tone: tone).toInt())))
    }

    /// Views read these on every body pass: the HCT solve runs once per (colour, kind).
    private struct Key: Hashable { let argb: Int; let kind: Int }
    private static let cache = OSAllocatedUnfairLock<[Key: Color]>(initialState: [:])
    private static let aboutCache = OSAllocatedUnfairLock<[Int: AlbumAboutRoles?]>(initialState: [:])

    fileprivate static func cached(_ base: Color, kind: Int, _ make: (Hct) -> Color) -> Color {
        let key = Key(argb: CoverScheme.argb(of: base), kind: kind)
        if let hit = cache.withLock({ $0[key] }) { return hit }
        let made = make(Hct.companion.fromInt(argb: Int32(truncatingIfNeeded: key.argb)))
        cache.withLock { $0[key] = made }
        return made
    }
}
