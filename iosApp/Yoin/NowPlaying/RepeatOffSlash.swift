import SwiftUI

/// Android `repeatOffSlash`: the line across a play-mode symbol for repeat off, `progress` of it drawn
/// from the top-left. The numbers are the shared `YoinTokens.RepeatOffSlash`.
struct RepeatOffLine: Shape {
    var progress: CGFloat

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        guard progress > 0 else { return Path() }
        let inset = min(rect.width, rect.height) * Tokens.repeatOffSlash.INSET.cg
        let line = rect.insetBy(dx: inset, dy: inset)
        let p = min(progress, 1)
        return Path {
            $0.move(to: line.origin)
            $0.addLine(to: CGPoint(x: line.minX + line.width * p, y: line.minY + line.height * p))
        }
    }

    /// The line's width across a symbol `side` wide.
    static func width(_ side: CGFloat) -> CGFloat { side * Tokens.repeatOffSlash.STROKE.cg }
}

extension View {
    /// Strikes a play-mode symbol `side` wide through while `off`. The line cuts a gap in the symbol, not
    /// in the glass behind it, and draws in and out on the caller's animation (the effects spring).
    func repeatOffSlash(_ off: Bool, side: CGFloat) -> some View {
        let line = RepeatOffLine(progress: off ? 1 : 0)
        let width = RepeatOffLine.width(side)
        return overlay {
            line.stroke(style: StrokeStyle(lineWidth: width * Tokens.repeatOffSlash.HALO.cg, lineCap: .round))
                .frame(width: side, height: side)
                .blendMode(.destinationOut)
        }
        .compositingGroup()
        .overlay {
            line.stroke(style: StrokeStyle(lineWidth: width, lineCap: .round))
                .frame(width: side, height: side)
        }
    }
}
