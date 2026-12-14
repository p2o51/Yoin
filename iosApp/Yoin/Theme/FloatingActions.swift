import SwiftUI

/// A page's or sheet's own actions floating in a glass pill instead of a fixed, edge-attached bottom bar
/// (Android `FloatingActionsBar`, YOI-54, owner 2026-12-07): the floating bar's margins and capsule, at most
/// 560 wide and centred on a wide window, the content scrolling on under it. Put it in a
/// `.safeAreaBar(edge: .bottom)` so a scroll view runs under it with the system's soft scroll-edge effect.
/// [clearance]: what already floats at the window's foot under it (the shell's bar on a pushed page), so the
/// pill rides above that instead of on it.
struct FloatingActionsBar<Content: View>: View {
    var clearance: CGFloat = 0
    @ViewBuilder var content: () -> Content

    static var maxWidth: CGFloat { 560 }

    var body: some View {
        HStack(spacing: 8) { content() }
            .padding(6)
            .yGlassEffect(.regular, in: Capsule())
            .frame(maxWidth: Self.maxWidth)
            .padding(.horizontal, 14)
            .padding(.top, 8)
            .padding(.bottom, 8 + clearance)
            .frame(maxWidth: .infinity)
    }
}
