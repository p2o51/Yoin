import SwiftUI

/*
 * The column bar: one form for the rating bar and Sing's vocal bar (Android RatingSlider.kt `columnBarTrack` /
 * `ColumnBarFill` / `ColumnBarLabel`, PR #395; design.md 「评分列里的跟唱条 = 评分条」, owner 2026-11-28:
 * 「这两个东西应该是长得一模一样的」). The same 48 pt track in the same slot, the same capsule fill from the
 * bottom, and a label slot at the top (the rating's number, Sing's microphone) drawn twice: in the track's ink, and
 * in the fill's where the fill runs behind it, split along the fill's own edge.
 *
 * The fill is a Shape whose height is its animatable data, so a spring moves the fill (and the label's split, which
 * masks with the same shape) without re-rendering the bar's body each frame.
 */
enum ColumnBar {
    /// The label slot's distance from the bar's top, and its line box (titleLarge, 28 pt).
    static let labelTop: CGFloat = 8
    static let labelLine: CGFloat = 28

    /// The fill's height for [fraction] (0…1) of a bar [length] long whose fill sits [inset] inside the track.
    /// [cap]: a rated score's fill is never thinner than the bar is wide (its rounded cap), nil for none.
    static func fillHeight(fraction: Double, length: CGFloat, inset: CGFloat, cap: CGFloat?) -> CGFloat {
        let inner = max(0, length - inset * 2)
        let f = CGFloat(min(max(fraction, 0), 1))
        let h = inner * f
        guard let cap else { return h }
        return min(inner, max(cap - inset * 2, h))
    }
}

/// The bar's fill: a capsule of its own from the bottom, [height] tall inside the track inset by [inset]. Shorter
/// than the bar is wide, the capsule simply gets rounder (Android: the track's clip trims it).
struct ColumnBarFillShape: Shape {
    var height: CGFloat
    var inset: CGFloat

    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { AnimatablePair(height, inset) }
        set {
            height = newValue.first
            inset = newValue.second
        }
    }

    func path(in rect: CGRect) -> Path {
        let inner = rect.insetBy(dx: inset, dy: inset)
        let h = min(max(0, height), inner.height)
        guard h > 0.01, inner.width > 0 else { return Path() }
        return Capsule().path(in: CGRect(x: inner.minX, y: inner.maxY - h, width: inner.width, height: h))
    }
}

/// The bar's track: the rating track's glass (Glass Lab "ratingTrack", held = the iOS 26 slider lift), or World's
/// tonal slot (RatingLift) whose glass lives in the column.
struct ColumnBarTrack: View {
    var scheme: CoverScheme
    var held: Bool

    var body: some View {
        if GlassLab.shared.extra("liftInFlow") > 0.5 {
            RatingLift(lifted: held, scheme: scheme)
        } else {
            Capsule().fill(.clear)
                .npGlass("ratingTrack", scheme: scheme, auto: scheme.surfaceVariant, held: held, in: Capsule())
        }
    }
}

/// The bar's label slot at the top of the bar, drawn twice: [trackInk] over the track, [fillInk] where the fill
/// ([fillHeight], [inset]) runs behind it.
struct ColumnBarLabel<Label: View>: View {
    var fillHeight: CGFloat
    var inset: CGFloat
    var trackInk: Color
    var fillInk: Color
    @ViewBuilder var label: (Color) -> Label

    var body: some View {
        ZStack(alignment: .top) {
            slot(label(trackInk))
            slot(label(fillInk))
                .mask { ColumnBarFillShape(height: fillHeight, inset: inset) }
                .accessibilityHidden(true)
        }
    }

    /// One copy over the whole bar, so the mask lines up with the bar's own frame.
    private func slot(_ content: Label) -> some View {
        content
            .padding(.top, ColumnBar.labelTop)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }
}
