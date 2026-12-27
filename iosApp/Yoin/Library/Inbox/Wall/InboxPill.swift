import SwiftUI

/// What a pull uncovers (Android InboxPill.kt). The pill lies under the piece, in the piece's own square: pulled away,
/// the piece slides off it, its near edge still hidden underneath. Pale until the line, past it the accent and the
/// done mark; let go, it fills the square, says what was done, and folds.
struct InboxPill: View {
    var node: InboxWallNode
    var scheme: CoverScheme

    /// How much of it may be hidden under the piece, and how wide the drop is when it is as tall as the pill.
    private static let under: CGFloat = 44
    private static let round: CGFloat = 64

    var body: some View {
        // The hand's side, not the offset's: home on a spring swings past its place, and that is no pull the other way.
        let toStart = node.side < 0
        // The room is on the side the piece leaves: a pull to the left opens the right.
        let opensRight = toStart != node.rtl
        let k = node.k.value
        let pulled = node.pulled
        let hidden = min(Self.under, pulled, max(0, k - pulled))
        let wide = pulled + hidden
        // A drop that grows into the pill: as tall as it is wide where it starts, never a line as tall as the piece.
        let open = min(1, max(0, pulled / Self.round))
        let high = min(k, pulled + (k - pulled) * open * open * (3 - 2 * open))
        let fold = node.pull.collapse.value
        Filling(node: node, look: look(toStart), opensRight: opensRight, hidden: hidden, wide: wide, high: high)
            .id(toStart)
            .frame(width: max(0, wide), height: max(0, high))
            .opacity(min(1, pulled / 2) * (1 - fold))
            .scaleEffect(1 - 0.3 * fold)
            .offset(x: node.x.value + (opensRight ? k - wide : 0), y: node.y.value + (k - high) / 2)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    private func look(_ toStart: Bool) -> SwipePillLook {
        guard toStart else { return .archive(scheme) }
        return node.piece.playlistAdd == .review ? .checkSongs(scheme) : .addToLibrary(scheme)
    }

    private struct Filling: View {
        var node: InboxWallNode
        var look: SwipePillLook
        var opensRight: Bool
        var hidden: CGFloat
        var wide: CGFloat
        var high: CGFloat

        private static let icon: CGFloat = 24
        private static let gap: CGFloat = 4
        private static let air: CGFloat = 8
        private static let lean: CGFloat = 4

        @State private var words = Glide(0)
        @State private var wordsWide: CGFloat = 0

        var body: some View {
            let pull = node.pull
            let armed = pull.armed
            let said = min(1, max(0, words.value))
            let speaks = armed && wordsWide > 0 && abs(pull.offset.value) >= wordsWide + Self.icon + Self.air + Self.lean
            // Centred on what is seen of the pill, not on all of it. Only just room for the words: the air is all at
            // the outer edge.
            let content = Self.icon + wordsWide * max(0, words.value)
            let room = wide - hidden
            let centred = (room - content) / 2
            let tight = min(centred, max(0, room - content - Self.air))
            let near = centred + (tight - centred) * said
            let mark = min(0.6 + 0.4 * pull.pull, 1.15 - 0.15 * said) * min(1, node.pulled / (Self.icon + Self.air))
            ZStack(alignment: .topLeading) {
                Capsule()
                    .fill(armed ? look.armedContainer : look.container)
                    .animation(Yoin.effects, value: armed)
                HStack(spacing: 0) {
                    SwipePillIcon(look: look, armed: armed).scaleEffect(max(0, mark))
                    label
                        .fixedSize()
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { wordsWide = $0 }
                        .scaleEffect(0.6 + 0.4 * words.value, anchor: node.rtl ? .trailing : .leading)
                        .opacity(min(1, max(0, (words.value - 0.3) / 0.6)))
                        // The mark moves over for the words as they grow out from beside it; never cut.
                        .frame(width: wordsWide * max(0, words.value), alignment: .leading)
                }
                .environment(\.layoutDirection, node.rtl ? .rightToLeft : .leftToRight)
                .frame(width: max(1, content), height: max(0, high))
                .offset(x: opensRight ? hidden + near : room - near - content)
            }
            .clipShape(.capsule)
            .onChange(of: speaks) { _, now in words.go(now ? 1 : 0, InboxSprings.now.quick) }
        }

        private var label: some View {
            let done = node.pull.committed != 0
            return Text(done ? look.doneLabel : look.label)
                .yoinRole(Tokens.type.labelLarge)
                .lineLimit(1)
                .foregroundStyle(node.pull.armed ? look.onArmedContainer : look.onContainer)
                .contentTransition(.opacity)
                .animation(Yoin.effects, value: done)
                .padding(.leading, Self.gap)
        }
    }
}
