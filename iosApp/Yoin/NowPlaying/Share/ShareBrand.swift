import SwiftUI
import YoinShared

/*
 * Yoin's brand on share images (Android ShareBrand.kt): the mark, the tide code whose anchor it is (YOI-246,
 * docs/tidecode-prototype.md), "Yoin" and "From Yoin". Everything is a path filled at its final transform, never a
 * bitmap enlarged afterwards: a reader needs the thin drawing sharp.
 */

enum ShareBrandMetrics {
    /// The mark's (and the code's) height in a card's foot.
    static let footCode: CGFloat = 22
    /// The code's height on a story's backdrop: larger, so a photo of a screen reads it from farther away. The mark
    /// alone keeps [footCode].
    static let storyCode: CGFloat = 28
    /// The code's width at [footCode], the mark's box and the dots after it.
    static var footCodeWidth: CGFloat { footCode * TideCode.shared.V2_WIDTH.cg / TideCode.shared.HEIGHT.cg }
    /// The dot paper's blank around the code: about the distance between two of its dots.
    static let clearing: CGFloat = 4
    /// Between a poster foot's lines.
    static let footLineGap: CGFloat = 10
    /// Between a Story's card and the brand row under it.
    static let storyBrandGap: CGFloat = 16
    /// Between the poster's song and a code under it: the translation line's distance.
    static let posterCodeGap: CGFloat = 14
}

/// The mark alone, or the whole code: [TideCode]'s layout filling the height, the mark's box first, its paper reaching a
/// little past the top and bottom. Fill it even–odd (the mark is a line drawing); the dots touch neither it nor each other.
struct TideCodeShape: Shape {
    /// nil: the mark alone, exactly as a code draws it.
    var id: Int64?

    /// How wide it is for its height.
    static func aspect(_ id: Int64?) -> CGFloat {
        (id == nil ? TideCode.shared.MARK_SIZE.cg : TideCode.shared.V2_WIDTH.cg) / TideCode.shared.HEIGHT.cg
    }

    func path(in rect: CGRect) -> Path {
        let code = TideCode.shared
        let s = rect.height / code.HEIGHT.cg
        let side = code.MARK_SIZE.cg * s
        let grown = side * YoinMonochromeMark.glyphScale
        var path = YoinMonochromeMark().path(in: CGRect(x: rect.minX + (side - grown) / 2,
                                                        y: rect.minY + code.MARK_TOP.cg * s + (side - grown) / 2,
                                                        width: grown, height: grown))
        guard let id else { return path }
        for dot in code.encode(id: id, format: .v2).dots {
            let d = dot.diameter.cg * s
            path.addEllipse(in: CGRect(x: rect.minX + dot.x.cg * s - d / 2, y: rect.minY + dot.y.cg * s - d / 2, width: d, height: d))
        }
        return path
    }
}

/// Where the image's code stands; nil without one: the dot paper is blank there (`ShareDotPaper`).
struct ShareCodePlace: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}

/// The app's mark, as tall as a [height]-tall code's dots would be.
struct ShareMark: View {
    var tint: Color
    var height: CGFloat = ShareBrandMetrics.footCode

    var body: some View {
        TideCodeShape(id: nil).fill(tint, style: FillStyle(eoFill: true))
            .frame(width: height * TideCodeShape.aspect(nil), height: height)
    }
}

/// The tide code [id]: the mark, then its dots.
struct ShareTideCode: View {
    var id: Int64
    var ink: Color
    var height: CGFloat = ShareBrandMetrics.footCode

    var body: some View {
        TideCodeShape(id: id).fill(ink, style: FillStyle(eoFill: true))
            .frame(width: height * TideCodeShape.aspect(id), height: height)
            .anchorPreference(key: ShareCodePlace.self, value: .bounds) { $0 }
    }
}

/// The code, [codeHeight] tall, when the image has one, else the mark.
struct ShareCodeOrMark: View {
    var id: Int64?
    var ink: Color
    var codeHeight: CGFloat = ShareBrandMetrics.footCode

    var body: some View {
        if let id { ShareTideCode(id: id, ink: ink, height: codeHeight) } else { ShareMark(tint: ink) }
    }
}

/// "Yoin" beside the mark, in the rounded cut.
struct ShareWordmark: View {
    let ctx: ShareCtx
    var ink: Color

    var body: some View {
        let style = Tokens.type.labelLarge
        ctx.text(ShareStrings.brand, ctx.rounded(style.size.cg), size: style.size.cg, lineHeight: style.lineHeight.cg,
                 color: ink, tracking: style.letterSpacing.cg, lines: 1)
            .fixedSize()
    }
}

/// "From Yoin" / 「来自 Yoin」: the words regular, "Yoin" as the wordmark.
struct ShareFromBrand: View {
    let ctx: ShareCtx
    var ink: Color

    var body: some View {
        let style = Tokens.type.labelLarge
        Text(words(size: style.size.cg))
            .tracking(style.letterSpacing.cg)
            .foregroundStyle(ink)
            .lineLimit(1)
            .homeLine(style.size.cg, style.lineHeight.cg)
            .fixedSize()
    }

    private func words(size: CGFloat) -> AttributedString {
        var text = AttributedString(ShareStrings.fromBrand())
        text.font = ctx.gsf(size)
        if let brand = text.range(of: ShareStrings.brand) { text[brand].font = ctx.rounded(size) }
        return text
    }
}

/// Under a Story's card, on the backdrop: the code (or the mark) at the start, "From Yoin" at the end; as tall with a
/// code as without.
struct StoryBrandRow: View {
    let ctx: ShareCtx
    var ink: Color

    static let height = ShareBrandMetrics.storyCode

    var body: some View {
        HStack(spacing: 0) {
            ShareCodeOrMark(id: ctx.code, ink: ink, codeHeight: ShareBrandMetrics.storyCode)
            Spacer(minLength: ShareMetrics.signGap)
            ShareFromBrand(ctx: ctx, ink: ink)
        }
        .frame(height: Self.height)
    }
}

/// A poster story's foot (the layout is the whole image, no backdrop): the code's place (or the code) on the first line;
/// the sign at that line's end when it fits there on one line, else on the next, right-aligned, after "From Yoin" when
/// that fits too, else on a line of its own. Nothing moves when a code prints: without one the mark keeps its width.
struct PosterFoot: View {
    let ctx: ShareCtx
    var sign: AnyView?
    var ink: Color

    var body: some View {
        PosterFootLayout {
            ShareCodeOrMark(id: ctx.code, ink: ink)
                .frame(width: ShareBrandMetrics.footCodeWidth, alignment: .leading)
            ShareFromBrand(ctx: ctx, ink: ink)
            if let sign { sign }
        }
        .frame(maxWidth: .infinity)
    }
}

/// [PosterFoot]'s lines: the code, "From Yoin" and, when there is one, the sign.
struct PosterFootLayout: Layout {
    private struct Placed { var frames: [CGRect]; var height: CGFloat }

    private func arrange(_ views: Subviews, width: CGFloat) -> Placed {
        let gap = ShareMetrics.signGap, lineGap = ShareBrandMetrics.footLineGap
        let code = views[0].sizeThatFits(.unspecified), brand = views[1].sizeThatFits(.unspecified)
        guard views.count > 2 else {
            return Placed(frames: [CGRect(origin: .zero, size: code), CGRect(origin: CGPoint(x: 0, y: code.height + lineGap), size: brand)],
                          height: code.height + lineGap + brand.height)
        }
        let whole = views[2].sizeThatFits(.unspecified).width
        let besideCode = whole <= width - code.width - gap
        let besideBrand = !besideCode && whole <= width - brand.width - gap
        let sign = besideCode || besideBrand ? views[2].sizeThatFits(.unspecified)
            : views[2].sizeThatFits(ProposedViewSize(width: width, height: nil))
        let first = max(code.height, besideCode ? sign.height : 0)
        let second = max(brand.height, besideBrand ? sign.height : 0)
        let secondTop = first + lineGap
        let below = secondTop + second + lineGap
        let signTop = besideCode ? (first - sign.height) / 2 : besideBrand ? secondTop + (second - sign.height) / 2 : below
        return Placed(frames: [CGRect(origin: CGPoint(x: 0, y: (first - code.height) / 2), size: code),
                               CGRect(origin: CGPoint(x: 0, y: secondTop + (second - brand.height) / 2), size: brand),
                               CGRect(origin: CGPoint(x: width - sign.width, y: signTop), size: sign)],
                      height: besideCode || besideBrand ? secondTop + second : below + sign.height)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions(by: ShareMetrics.storyFrame).width
        return CGSize(width: width, height: arrange(subviews, width: width).height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, arrange(subviews, width: bounds.width).frames) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }
}

/// The lyrics poster's song with, at the row's end, the mark, or the code when the image has one. The code is wider: a
/// title or an artist that needs its room keeps the row, and the code goes under it, at the start.
struct PosterSongLayout: Layout {
    private func arrange(_ views: Subviews, width: CGFloat) -> (song: CGRect, code: CGRect, height: CGFloat) {
        let code = views[1].sizeThatFits(.unspecified)
        let room = max(width - code.width - ShareMetrics.signGap, 0)
        let beside = views[0].sizeThatFits(.unspecified).width <= room
        let song = views[0].sizeThatFits(ProposedViewSize(width: beside ? room : width, height: nil))
        guard beside else {
            let top = song.height + ShareBrandMetrics.posterCodeGap
            return (CGRect(origin: .zero, size: song), CGRect(origin: CGPoint(x: 0, y: top), size: code), top + code.height)
        }
        let height = max(song.height, code.height)
        return (CGRect(origin: CGPoint(x: 0, y: (height - song.height) / 2), size: song),
                CGRect(origin: CGPoint(x: width - code.width, y: (height - code.height) / 2), size: code), height)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions(by: ShareMetrics.storyFrame).width
        return CGSize(width: width, height: arrange(subviews, width: width).height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let placed = arrange(subviews, width: bounds.width)
        for (view, frame) in zip(subviews, [placed.song, placed.code]) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }
}
