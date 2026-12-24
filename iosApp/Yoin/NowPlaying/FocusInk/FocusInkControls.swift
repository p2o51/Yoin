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
        s.onSurface = title
        s.onSurfaceVariant = dim
        return s
    }
}

extension View {
    /// Reports where these letters stand (global) for the ground the picture's ink makes under them.
    func focusInkReport(_ report: @escaping (CGRect) -> Void) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { report($0) }
    }
}
