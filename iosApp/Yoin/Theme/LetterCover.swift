import SwiftUI
import UIKit
import YoinShared

/// The app's own colors, for what has no cover to read them from (Android's app theme): a playlist with no
/// artwork wears its letter cover in them, and its pages take their scheme from them. The seed is the app's accent
/// (`AppModel.accent`), handed over by the app's root; Yoin's own until then.
@Observable
final class LetterTheme: @unchecked Sendable {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = LetterTheme()

    private(set) var colors: CoverArtwork.Colors

    init(seedArgb: Int = 0xFF7B_3FE4) {
        colors = .init(seedArgb: seedArgb, lightArgb: nil, darkArgb: nil)
    }

    func set(seed: Color) {
        let argb = CoverScheme.argb(of: seed)
        if colors.seedArgb != argb { colors = .init(seedArgb: argb, lightArgb: nil, darkArgb: nil) }
    }

    func scheme(dark: Bool) -> CoverScheme { CoverScheme(seedArgb: colors.seedArgb, dark: dark) }
}

/// The cover of a playlist with no artwork (Android ui/component/LetterCover.kt): the first letter or digit of its
/// name on a face in one of the theme's containers, picked by that letter, so a name always wears the same cover.
/// The letter and its tone are the shared Kotlin (`YoinMonogram`, `YoinTokens.LetterCover`).
enum LetterCover {
    struct Colors: Sendable {
        var face: Color
        var ink: Color
        /// What sits behind the cover: Android's Ghostish shape, here the cover's tinted shadow.
        var backdrop: Color
    }

    /// The letter of [name], uppercased; "" when it has none (the cover then shows the playlist glyph).
    static func letter(_ name: String) -> String { YoinMonogram.shared.of(title: name, serviceName: nil) }

    /// Which of the three faces [letter] wears; 0 = no letter.
    static func tone(_ letter: String) -> Int { Int(Tokens.letterCover.tone(letter: letter)) }

    static func colors(_ letter: String, scheme s: CoverScheme) -> Colors {
        switch tone(letter) {
        case 0: Colors(face: s.secondaryContainer, ink: s.onSecondaryContainer, backdrop: s.secondaryContainer)
        case 1: Colors(face: s.primaryContainer, ink: s.onPrimaryContainer, backdrop: s.tertiaryContainer)
        case 2: Colors(face: s.tertiaryContainer, ink: s.onTertiaryContainer, backdrop: s.secondaryContainer)
        default: Colors(face: s.secondaryContainer, ink: s.onSecondaryContainer, backdrop: s.primaryContainer)
        }
    }

    /// The tint of the shadow under a cover: the letter cover's backdrop where there is no artwork at all (Android
    /// WidgetBackdropArtwork), else the cover's own color.
    static func shadow(_ palette: CoverPalette, dark: Bool) -> Color {
        guard palette.cover == nil, let name = palette.letterName else { return palette.a }
        return colors(letter(name), scheme: LetterTheme.shared.scheme(dark: dark)).backdrop
    }

    /// The letter cover as an image, for what draws covers itself (the album page's strips): square, no corner.
    @MainActor
    static func image(_ name: String, dark: Bool, side: CGFloat = 200) -> UIImage? {
        let key = "\(letter(name))|\(LetterTheme.shared.colors.seedArgb)|\(dark)|\(side)"
        if let hit = images[key] { return hit }
        let renderer = ImageRenderer(content: LetterCoverFace(name: name).frame(width: side, height: side)
            .environment(\.colorScheme, dark ? .dark : .light))
        renderer.scale = 1
        renderer.isOpaque = true
        let image = renderer.uiImage
        if images.count >= 32 { images.removeAll() }
        images[key] = image
        return image
    }

    @MainActor private static var images: [String: UIImage] = [:]
}

/// The letter cover's face, filling the square it is given (the caller clips it to the cover's shape). The letter is
/// art, sized by the cover: Dynamic Type doesn't grow it.
struct LetterCoverFace: View {
    var name: String
    /// nil: the app's own (`LetterTheme`).
    var scheme: CoverScheme? = nil
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let letter = LetterCover.letter(name)
        let colors = LetterCover.colors(letter, scheme: scheme ?? LetterTheme.shared.scheme(dark: colorScheme == .dark))
        Rectangle().fill(colors.face)
            .overlay {
                GeometryReader { geo in
                    let side = min(geo.size.width, geo.size.height)
                    Group {
                        if letter.isEmpty {
                            YoinIcon("playlist", size: side * Tokens.letterCover.GLYPH_FRACTION.cg)
                        } else {
                            Text(verbatim: letter)
                                .font(.gsf(side * Tokens.letterCover.LETTER_FRACTION.cg, .medium, display: true))
                                .lineLimit(1)
                                .fixedSize()
                        }
                    }
                    .foregroundStyle(colors.ink)
                    .frame(width: geo.size.width, height: geo.size.height)
                }
            }
            .clipped()
            .dynamicTypeSize(.large)
            .accessibilityHidden(true)
    }
}
