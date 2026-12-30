import SwiftUI

/// The oldest piece of a full Inbox breaking up into dots from its leading edge, breathing slowly: it rolls off next
/// (Android inboxEdgeDissolve). Coming and going on the slow fade; held still under Reduce Motion.
struct InboxRollOff: ViewModifier {
    var on: Bool
    var size: CGSize
    /// How far what it draws reaches out of [size]: an effect, also while it does nothing, is cut at the bounds of what is
    /// drawn as they are before anything turns, and a print leans over them.
    var room: CGFloat

    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var amount: Glide

    init(on: Bool, size: CGSize, room: CGFloat = 0) {
        self.on = on
        self.size = size
        self.room = room
        _amount = State(initialValue: Glide(on ? 1 : 0))
    }

    /// One breath, and where it stands when nothing moves.
    private static let loop: Double = 4.2
    private static let stillPhase: Double = 0.9

    func body(content: Content) -> some View {
        let there = on || amount.running
        // One tree whether it dissolves or not, so the cover under it is never made again.
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !there || reduceMotion)) { time in
            let phase = reduceMotion ? Self.stillPhase
                : (time.date.timeIntervalSinceReferenceDate / Self.loop * 2 * .pi).truncatingRemainder(dividingBy: 2 * .pi)
            content.padding(room).background(room > 0 ? Color.black.opacity(0.004) : .clear).colorEffect(
                ShaderLibrary.yoinInboxEdgeDissolve(.float2(size), .float(room), .float(amount.value), .float(phase),
                                                    .float(direction == .rightToLeft ? 1 : 0)),
                isEnabled: there)
                .padding(-room)
        }
        .onChange(of: on) { _, now in amount.go(now ? 1 : 0, InboxSprings.now.fade) }
    }
}
