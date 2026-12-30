import SwiftUI
import YoinShared

/// What a piece of the wall can be asked.
struct InboxWallActions {
    var open: (InboxWallNode) -> Void
    /// Let go of to a side (-1 adds to the Library, 1 archives), at [velocity] points a second on the screen.
    var leave: (InboxWallNode, Int, CGFloat) -> Void
    var delete: (InboxWallNode) -> Void
    var play: (InboxWallNode) -> Void
}

/// The Inbox's wall (Android InboxWall.kt): days of covers, newest first, in columns that keep their pieces. What moves
/// a piece is [InboxWallState]; this draws it, inside Library's own scroll.
struct InboxWall<Tool: View, Foot: View>: View {
    /// What is listed, newest first, as the Inbox chip's kinds leave it.
    var pieces: [InboxPiece]
    /// The piece that rolls off next, in a full Inbox.
    var oldest: String?
    var now: Date
    var stage: InboxStage
    var scheme: CoverScheme
    var width: CGFloat
    /// The height of the page's window onto it.
    var height: CGFloat
    var actions: InboxWallActions
    /// At the end of the first day's line.
    @ViewBuilder var tool: () -> Tool
    @ViewBuilder var foot: () -> Foot

    @Environment(\.horizontalSizeClass) private var hSize
    @Environment(\.verticalSizeClass) private var vSize
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .body) private var titleLine = Tokens.type.titleSmall.lineHeight.cg
    @ScaledMetric(relativeTo: .body) private var bylineLine = Tokens.type.bodySmall.lineHeight.cg
    @ScaledMetric(relativeTo: .body) private var headingLine = Tokens.type.titleLarge.lineHeight.cg
    /// How far the page is scrolled, in steps: what is drawn follows it, not every frame.
    @State private var band = 0
    @State private var before: CGFloat?

    /// This far past the window, pieces are kept ready.
    private static var reach: CGFloat { 600 }
    private static var step: CGFloat { 200 }

    private var wall: InboxWallState { stage.wall }

    private var metrics: InboxWallMetrics {
        .of(width: width, height: height, title: titleLine, byline: bylineLine, heading: headingLine,
            wide: hSize == .regular || width >= 600, compactHeight: vSize == .compact, rtl: direction == .rightToLeft)
    }

    private struct Arrangement: Equatable {
        var metrics: InboxWallMetrics
        var days: [Date]
        var ids: [[String]]
        var today: Date
    }

    private func days(_ shown: [InboxPiece]) -> [InboxDay] { InboxDays.group(shown.map(\.row)) }

    private var seen: ClosedRange<CGFloat> {
        let top = CGFloat(band) * Self.step - Self.reach
        return top...(top + max(height, 1) + 2 * Self.reach + Self.step)
    }

    var body: some View {
        let shown = pieces.filter { !wall.gone.contains($0.id) }
        let days = days(shown)
        let byId = Dictionary(pieces.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        let arrangement = Arrangement(metrics: metrics, days: days.map(\.key), ids: days.map { $0.rows.map(\.id) },
                                      today: Calendar.current.startOfDay(for: now))
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .topLeading) {
                Color.clear
                InboxHeadings(plan: wall.plan, counts: Dictionary(uniqueKeysWithValues: days.map { ($0.key, $0.rows.count) }),
                              now: now, scheme: scheme, direction: direction)
                tool()
                    .environment(\.layoutDirection, direction)
                    .frame(width: max(0, width - 32), alignment: direction == .rightToLeft ? .leading : .trailing)
                    .offset(x: 16, y: (wall.plan?.headings.first?.y ?? metrics.top) - 8)
                // Pills lie under every piece: a pulled one opens the room for its own.
                ForEach(pills) { InboxPill(node: $0, scheme: scheme) }
                ForEach(drawn) { node in
                    InboxWallPieceView(node: node, stage: stage, actions: actions, scheme: scheme,
                                       words: metrics.words, rollsOff: node.entryId == oldest, direction: direction)
                        .zIndex(node === wall.pulled ? 1 : 0)
                }
            }
            // The plan's places are the screen's own, mirrored already where the layout reads the other way.
            .environment(\.layoutDirection, .leftToRight)
            .modifier(WallLength(long: wall.long))
            .onGeometryChange(for: CGPoint.self) { $0.frame(in: .global).origin } action: { at in
                stage.wallOrigin = at
                let next = Int(((stage.pageFrame.minY - at.y) / Self.step).rounded(.down))
                if next != band { band = next }
            }
            foot().modifier(WallFoot(foot: wall.foot, long: wall.long))
        }
        .accessibilityHidden(stage.open != nil)
        .onChange(of: arrangement, initial: true) { _, next in take(next, byId) }
        .onChange(of: pieces) { _, _ in
            wall.refresh(byId)
            // The list has dropped it: back from Undo it is a piece like any other.
            wall.gone.formIntersection(byId.keys)
        }
        // What was let go of is out of the plan at once; it is taken back if the list still has it a while later.
        .onChange(of: wall.gone.intersection(byId.keys), initial: true) { _, still in
            guard !still.isEmpty else { return }
            Task {
                try? await Task.sleep(for: .seconds(3))
                wall.gone.subtract(still)
            }
        }
        .onChange(of: reduceMotion, initial: true) { _, reduced in stage.springs = .of(reduced: reduced) }
    }

    private var pills: [InboxWallNode] { wall.swung + wall.leaving.filter { node in !wall.swung.contains { $0 === node } } }

    private var drawn: [InboxWallNode] {
        let seen = seen, span = metrics.words
        func inside(_ y: CGFloat, _ k: CGFloat) -> Bool { y + k + span > seen.lowerBound && y < seen.upperBound }
        return wall.pieces.filter { inside($0.slot.y, $0.slot.k) || inside($0.y.glimpse, $0.k.glimpse) }
            + wall.leaving.filter { !$0.away }
    }

    private func take(_ next: Arrangement, _ byId: [String: InboxPiece]) {
        let plan = InboxWallPlan.make(next.metrics, days: Array(zip(next.days, next.ids)).map { (day: $0.0, ids: $0.1) },
                                      today: next.today, shelves: wall.shelves)
        stage.springs = .of(reduced: reduceMotion)
        // A page that opens, or a window that changed its width: nothing moves.
        let still = before == nil || before != next.metrics.width
        before = next.metrics.width
        wall.take(plan, byId, still: still, seen: seen, stage: stage)
    }
}

/// As long as the wall is now.
private struct WallLength: ViewModifier {
    var long: Glide
    func body(content: Content) -> some View { content.frame(height: max(0, long.value), alignment: .topLeading) }
}

/// The wall takes a longer length at once; what lies under it goes there on the pieces' own spring.
private struct WallFoot: ViewModifier {
    var foot: Glide
    var long: Glide
    func body(content: Content) -> some View { content.offset(y: foot.value - long.value) }
}

/// The days' headings at their places: one that comes in fades in, one whose day is empty fades away.
private struct InboxHeadings: View {
    var plan: InboxWallPlan?
    var counts: [Date: Int]
    var now: Date
    var scheme: CoverScheme
    var direction: LayoutDirection

    @MainActor
    private final class Line: Identifiable {
        let day: Date
        let y: Glide
        let alpha: Glide
        var count = 0
        init(_ day: Date, y: CGFloat, alpha: CGFloat) {
            self.day = day
            self.y = Glide(y, near: 0.1)
            self.alpha = Glide(alpha)
        }
        nonisolated var id: ObjectIdentifier { ObjectIdentifier(self) }
    }

    @State private var lines: [Line] = []
    @State private var width: CGFloat?

    var body: some View {
        ForEach(lines) { line in
            let label = InboxDays.label(line.day, now: now)
            let count = counts[line.day] ?? 0
            Text(label)
                .yoinRole(Tokens.type.titleLarge)
                .foregroundStyle(scheme.onSurface)
                .lineLimit(1)
                .environment(\.layoutDirection, direction)
                .padding(.horizontal, 16)
                .frame(width: plan?.metrics.width, alignment: direction == .rightToLeft ? .trailing : .leading)
                .accessibilityLabel(count > 0 ? "\(label), \(InboxImageCopy.dayCount(count))" : label)
                .accessibilityAddTraits(.isHeader)
                .accessibilityHidden(count == 0)
                .modifier(Place(y: line.y, alpha: line.alpha))
        }
        .onChange(of: plan, initial: true) { old, next in follow(next, first: lines.isEmpty && old == next) }
    }

    private func follow(_ plan: InboxWallPlan?, first: Bool) {
        guard let plan else { return }
        let springs = InboxSprings.now
        let still = first || width != plan.metrics.width
        width = plan.metrics.width
        for heading in plan.headings {
            if let line = lines.first(where: { $0.day == heading.day }) {
                still ? line.y.snap(heading.y) : line.y.go(heading.y, springs.place)
                line.alpha.go(1, springs.fade)
            } else {
                let line = Line(heading.day, y: heading.y, alpha: still ? 1 : 0)
                lines.append(line)
                line.alpha.go(1, springs.fade)
            }
        }
        for line in lines where !plan.headings.contains(where: { $0.day == line.day }) {
            Task {
                if await line.alpha.run(0, springs.fade) { lines.removeAll { $0 === line } }
            }
        }
    }

    private struct Place: ViewModifier {
        var y: Glide
        var alpha: Glide
        func body(content: Content) -> some View { content.offset(y: y.value).opacity(min(1, max(0, alpha.value))) }
    }
}

// MARK: - A piece

/// One piece on the wall: its picture, its two lines, and the hand on it.
struct InboxWallPieceView: View {
    var node: InboxWallNode
    var stage: InboxStage
    var actions: InboxWallActions
    var scheme: CoverScheme
    var words: CGFloat
    var rollsOff: Bool
    var direction: LayoutDirection

    @State private var menuOpen = false
    /// The hold opened the menu: the release that follows isn't a tap.
    @State private var held = false
    /// Run once the menu has gone.
    @State private var chosen: (() -> Void)?

    private var springs: InboxSprings { stage.springs }

    var body: some View {
        let piece = node.piece
        let k = node.k.value
        let elsewhere = node.elsewhere
        let live = node.live
        Button {
            if held { held = false; return }
            guard node.live, !node.held else { return }
            actions.open(node)
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                InboxPictureView(piece: piece, side: k, scheme: scheme, shape: { node.shape.value },
                                 playing: node.playing, peeks: node.near && !node.awaited, landed: !node.awaited)
                    .modifier(InboxRollOff(on: rollsOff, size: CGSize(width: k, height: k), room: piece.isPrint ? k * 0.2 : 0))
                    .modifier(PageSource(piece: piece, room: piece.isPrint ? k * 0.2 : 0))
                    .opacity(elsewhere ? 0 : 1)
                if !piece.isPrint {
                    InboxPieceWords(title: piece.title, byline: piece.byline, progress: piece.row.progress,
                                    width: k, big: node.big.value, scheme: scheme)
                        .modifier(WordsIn(node: node))
                }
            }
            .frame(width: k, alignment: .topLeading)
            .contentShape(.rect)
            .onSecondaryClick { if node.live { menuOpen = true } }
        }
        .buttonStyle(PiecePress(press: node.press))
        .disabled(!live && !node.leaving)
        .simultaneousGesture(LongPressGesture(minimumDuration: HoldReleaseRecognizer.hold).onEnded { _ in
            guard node.live, !node.held else { return }
            held = true
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            menuOpen = true
        }, isEnabled: live)
        .gesture(SwipePan(
            enabled: live && !menuOpen,
            began: { stage.wall.grab(node, springs) },
            changed: { stage.wall.drag(node, $0, springs) },
            ended: { velocity, cancelled in
                // Let go already, by whatever took it out of the hand.
                guard node.held else { return }
                let way = cancelled ? 0 : node.pull.release(node.rtl ? -velocity : velocity)
                if way != 0 { actions.leave(node, way, velocity) }
                stage.wall.letGo(node, springs, velocity: node.rtl ? -velocity : velocity)
            }))
        .sensoryFeedback(.selection, trigger: node.pull.armed) { old, now in now && !old && node.pull.committed == 0 }
        .overlay(alignment: .top) {
            if menuOpen {
                Color.clear
                    .frame(width: k, height: k)
                    .allowsHitTesting(false)
                    .popover(isPresented: $menuOpen, attachmentAnchor: .rect(.bounds), arrowEdge: .top) {
                        InboxPieceMenu(piece: piece, choose: { action in
                            chosen = { action(self.actions, node) }
                            menuOpen = false
                        })
                        .onDisappear {
                            held = false
                            chosen?()
                            chosen = nil
                        }
                    }
            }
        }
        .environment(\.layoutDirection, direction)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(piece.spoken)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { if node.live { actions.open(node) } }
        .accessibilityActions {
            if piece.row.canPlay {
                Button(piece.row.playState == .playing ? InboxOriginalCopy.pause : InboxOriginalCopy.play) { actions.play(node) }
            }
            if piece.addable {
                Button(piece.playlistAdd == .review ? InboxPlaylistCopy.check : InboxCopy.addToLibrary) { actions.leave(node, -1, 0) }
            }
            Button(InboxCopy.archive) { actions.leave(node, 1, 0) }
            Button(InboxWallCopy.delete) { actions.delete(node) }
        }
        .accessibilityIdentifier("inboxPiece-\(piece.id)")
        .modifier(Moved(node: node, words: words))
        // Taken out of the hand (scrolled away, opened): a drag cut off so never says it has ended.
        .onChange(of: live) { _, now in if !now, node.held, !node.leaving { stage.wall.letGo(node, springs) } }
        .onDisappear { if node.held { stage.wall.letGo(node, springs) } }
        .onChange(of: piece.addable, initial: true) { _, now in node.pull.allowStart = now }
    }

    /// Everything the springs do to it.
    private struct Moved: ViewModifier {
        var node: InboxWallNode
        var words: CGFloat

        func body(content: Content) -> some View {
            let k = max(1, node.k.value)
            let push = node.push.value
            let d = node.leaving ? node.letAt : node.drag
            let s = max(0, node.grown.value)
                * (1 + 0.035 * node.lift.value - 0.035 * node.press.value - 0.06 * min(1, abs(push) / 90))
            let pivot = UnitPoint(x: 0.5, y: min(1, k * 0.6 / (k + (node.piece.isPrint ? 0 : words))))
            content
                .scaleEffect(s, anchor: pivot)
                .rotationEffect(.degrees(InboxPieceTilt.turn(d, k)), anchor: pivot)
                .opacity(s < 0.002 ? 0 : 1)
                .offset(x: node.x.value + push + d, y: node.y.value)
        }
    }

    private struct WordsIn: ViewModifier {
        var node: InboxWallNode
        func body(content: Content) -> some View {
            let shown = node.away || node.awaited ? 0 : node.words.value
            content.opacity(min(1, max(0, shown))).offset(y: (1 - shown) * -14)
        }
    }

    /// The page a piece opens grows out of it: an album's is pushed by the shell, a picture's and a list's lie over it.
    /// (A playlist's and an artist's are pushed plainly: their page's own sideways pan and the zoom's don't agree.)
    private struct PageSource: ViewModifier {
        var piece: InboxPiece
        /// While the page goes back into it the system cuts it at its edges, and a print leans over its own.
        var room: CGFloat
        @Environment(\.zoomNamespace) private var shell
        @Environment(\.inboxZoom) private var own

        func body(content: Content) -> some View {
            if case let .detail(.album, provider, rawId) = piece.page {
                let album = InboxPane.album(piece.row.entry, provider: provider, rawId: rawId, palette: piece.palette)
                content.zoomSource(album.id, shell, tile: InboxZoom.source(piece.id))
            } else if let own, piece.page == .picture || piece.page == .songs {
                content.padding(room).matchedTransitionSource(id: InboxZoom.source(piece.id), in: own).padding(-room)
            } else {
                content
            }
        }
    }
}

/// The zoom's own name for a piece.
enum InboxZoom {
    static func source(_ id: String) -> String { "inbox|\(id)" }
}

extension EnvironmentValues {
    /// The pages the Inbox lays over the shell grow out of their pieces in this namespace.
    @Entry var inboxZoom: Namespace.ID?
}

/// Pressed, a piece gives a little on the quick spring.
private struct PiecePress: ButtonStyle {
    var press: Glide
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .onChange(of: configuration.isPressed) { _, now in press.go(now ? 1 : 0, InboxSprings.now.quick) }
    }
}

/// The two lines under a square; four squares large ([big] 1), the lines grow with it.
private struct InboxPieceWords: View {
    var title: String
    var byline: String
    var progress: InboxPlaylistProgress?
    var width: CGFloat
    var big: CGFloat
    var scheme: CoverScheme
    @Environment(\.layoutDirection) private var direction

    var body: some View {
        let scale = InboxWordsScale.of(big)
        HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Text(title)
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(scheme.onSurface)
                Text(byline)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
            }
            .lineLimit(1)
            // A link that has been read: its name comes in where the link's was.
            .contentTransition(.opacity)
            .animation(Yoin.effects, value: title)
            .animation(Yoin.effects, value: byline)
            .frame(maxWidth: .infinity, alignment: .leading)
            if let progress {
                InboxProgressRing(progress: progress, scheme: scheme)
                    .padding(.leading, 8)
                    .transition(.scale(scale: 0.4).combined(with: .opacity))
            }
        }
        .animation(Yoin.spatial, value: progress == nil)
        .frame(width: max(1, width / scale), alignment: .topLeading)
        .scaleEffect(scale, anchor: direction == .rightToLeft ? .topTrailing : .topLeading)
        .frame(width: width, alignment: .topLeading)
        .padding(.top, InboxWallMetrics.wordsGap)
    }
}

enum InboxWordsScale {
    /// A large piece's words are titleLarge's size to the small ones' titleSmall.
    static func of(_ big: CGFloat) -> CGFloat { 1 + big * (22.0 / 14 - 1) }
}

/// A playlist's songs being matched: how far that is.
private struct InboxProgressRing: View {
    var progress: InboxPlaylistProgress
    var scheme: CoverScheme

    var body: some View {
        let done = progress.total > 0 ? CGFloat(progress.done) / CGFloat(progress.total) : 0
        Circle()
            .stroke(scheme.surfaceContainerHighest, lineWidth: 3)
            .overlay {
                Circle().trim(from: 0, to: done)
                    .stroke(scheme.primary, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .animation(Yoin.effects, value: done)
            }
            .padding(1.5)
            .frame(width: 24, height: 24)
            .accessibilityLabel(InboxPlaylistCopy.progress(progress.done, progress.total))
    }
}
