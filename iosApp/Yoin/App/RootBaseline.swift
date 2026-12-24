import SwiftUI

/// The window's root takes all the room it is given and answers no text baseline.
///
/// When an iPad window is resized across the compact / regular line, UIKit sets the hosting view's frame and asks it for
/// its baselines at once, before SwiftUI has updated the shell it is swapping (PadShell / PhoneShell). The question went
/// down to stacks whose children were already gone, and AttributeGraph aborted. A window has no baseline worth asking for,
/// so it stops here.
struct RootBaselineStop: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for view in subviews {
            view.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
        }
    }

    func explicitAlignment(of guide: HorizontalAlignment, in bounds: CGRect, proposal: ProposedViewSize,
                           subviews: Subviews, cache: inout ()) -> CGFloat? { nil }

    func explicitAlignment(of guide: VerticalAlignment, in bounds: CGRect, proposal: ProposedViewSize,
                           subviews: Subviews, cache: inout ()) -> CGFloat? { nil }
}
