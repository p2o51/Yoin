import SwiftUI

/*
 * Focus v15's inks on the app's own controls and type (Android rememberFocusKeyColors and rememberFocusTextColor):
 * the keys, the progress line, the title and the artist take the picture's ink as the stage comes in and give it back
 * as it goes. The surfaces stay the app's Liquid Glass; only their colours change hands.
 */

extension CoverScheme {
    /// This scheme with the roles the transport and the title read taken from the pool's own ink.
    func focusInked(_ keys: FocusInkKeys, title: Color, dim: Color) -> CoverScheme {
        var s = self
        s.primary = keys.strong.fill
        s.onPrimary = keys.strong.glyph
        s.primaryContainer = keys.middle.fill
        s.onPrimaryContainer = keys.middle.glyph
        s.secondary = keys.middle.fill
        s.onSecondary = keys.middle.glyph
        s.secondaryContainer = keys.quiet.fill
        s.onSecondaryContainer = keys.quiet.glyph
        s.tertiary = keys.strong.fill
        s.onTertiary = keys.strong.glyph
        s.tertiaryContainer = keys.quiet.fill
        s.onTertiaryContainer = keys.quiet.glyph
        s.surfaceContainerHighest = keys.quiet.fill
        // (the bar's undo chip over the keys and the lines)
        s.inverseSurface = keys.quiet.fill
        s.inverseOnSurface = keys.quiet.glyph
        s.onSurface = title
        s.onSurfaceVariant = dim
        return s
    }
}

/// What is drawn in two of the app's colours at once (a tag's letters and its block) as Focus's ink takes over or lets
/// go: the one pair fades out, then the other in. Turned colour by colour, or over one another, letters and block met
/// half-way and the tag was an empty box.
///
/// Both pairs stay in place. One view that changed its `id` crashed SwiftUI when an iPad window then went from wide to
/// narrow or back: the row it stood in was asked for its baseline with the old view already gone.
struct FocusInkPair<Content: View>: View {
    var inked: Bool
    /// The page's own colours, and the picture's (nil: Focus has not read a cover yet).
    var scheme: CoverScheme
    var ink: CoverScheme?
    @ViewBuilder var content: (CoverScheme) -> Content

    var body: some View {
        let overInk = inked && ink != nil
        layer(scheme, shown: !overInk)
            .overlay(alignment: .leading) { if let ink { layer(ink, shown: overInk) } }
    }

    private func layer(_ scheme: CoverScheme, shown: Bool) -> some View {
        content(scheme)
            .transaction { $0.animation = nil }
            .animation(shown ? .easeOut(duration: 0.12).delay(0.1) : .easeIn(duration: 0.1)) { $0.opacity(shown ? 1 : 0) }
            .accessibilityHidden(!shown)
    }
}

extension View {
    /// The solid ink of a key on Focus's paper, under its glass's rim: tinted glass alone let the paper through until the
    /// three strengths (FocusKeyInks) read as one.
    func focusKeyFill(_ ink: Color, on: Bool) -> some View {
        background(ink.opacity(on ? 0.88 : 0), in: Capsule())
    }

    /// Reports where these letters stand (global) for the ground the picture's ink makes under them.
    func focusInkReport(_ report: @escaping (CGRect) -> Void) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { report($0) }
    }
}
