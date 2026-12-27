import SwiftUI

/// What the Inbox draws over the whole Library page: the wash and the opened pieces, and the pictures in the air
/// (Android InboxOverlay.kt). Laid over Library, header and all.
struct InboxStageLayer: View {
    var stage: InboxStage
    var scheme: CoverScheme
    var now: Date

    @Environment(\.layoutDirection) private var direction

    var body: some View {
        GeometryReader { outer in
            let safe = outer.safeAreaInsets
            GeometryReader { geo in
                let frame = geo.frame(in: .global)
                let room = room(geo.size, safe)
                ZStack(alignment: .topLeading) {
                    if !stage.cards.isEmpty {
                        Wash(stage: stage, color: scheme.surfaceContainerLow)
                            .contentShape(.rect)
                            .onTapGesture {
                                guard let open = stage.open else { return }
                                UISelectionFeedbackGenerator().selectionChanged()
                                stage.close(open)
                            }
                            .allowsHitTesting(stage.open != nil)
                            .accessibilityLabel(InboxWallCopy.close)
                            .accessibilityAddTraits(.isButton)
                    }
                    ForEach(stage.cards) { card in
                        if let actions = stage.cardActions {
                            InboxCardView(card: card, stage: stage, room: room, origin: frame.origin, scheme: scheme,
                                          piece: stage.pieces[card.entryId], now: now, actions: actions)
                                .environment(\.layoutDirection, direction)
                        }
                    }
                    ForEach(stage.flying) { node in
                        InboxInTheAir(node: node, stage: stage, scheme: scheme, origin: frame.origin, direction: direction)
                    }
                    if let open = stage.open { BackEdge(card: open, stage: stage, width: geo.size.width, rtl: direction == .rightToLeft) }
                }
                .environment(\.layoutDirection, .leftToRight)
            }
            .ignoresSafeArea()
        }
        .allowsHitTesting(!stage.cards.isEmpty)
    }

    private func room(_ size: CGSize, _ safe: EdgeInsets) -> InboxCardRoom {
        let top = safe.top, bottom = size.height - safe.bottom - 8
        return InboxCardRoom(size: size, top: top, bottom: bottom,
                             middle: size.width >= InboxCardRoom.inTheMiddle ? CGPoint(x: size.width / 2, y: size.height / 2) : nil)
    }

    private struct Wash: View {
        var stage: InboxStage
        var color: Color
        var body: some View { color.opacity(0.7 * (stage.cards.map(\.shade).max() ?? 0)) }
    }
}

/// The system's back gesture, for a piece that is no page: from the leading edge the card draws back with the finger,
/// and goes when that is let go of. (SwiftUI's own drag: a UIKit pan isn't asked for touches that begin at the edge
/// of a navigation stack.)
private struct BackEdge: View {
    var card: InboxCard
    var stage: InboxStage
    var width: CGFloat
    var rtl: Bool

    @GestureState private var held = false

    var body: some View {
        Color.clear
            .frame(width: 20)
            .contentShape(.rect)
            .gesture(DragGesture(minimumDistance: 8, coordinateSpace: .global)
                .updating($held) { _, held, _ in held = true }
                .onChanged { drag in
                    let p = (rtl ? -1 : 1) * drag.translation.width / max(1, min(width, 400) * 0.6)
                    card.back.snap(min(1, max(0, p)))
                }
                .onEnded { drag in
                    let velocity = (rtl ? -1 : 1) * drag.velocity.width
                    if card.back.value > 0.35 || (velocity > 500 && card.back.value > 0.02) { stage.close(card) } else { home() }
                })
            // Taken out of the hand.
            .onChange(of: held) { _, held in if !held, stage.open === card { home() } }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: rtl ? .trailing : .leading)
            .accessibilityHidden(true)
    }

    private func home() { card.back.go(0, stage.springs.place) }
}

/// A picture on its way: drawn round its middle, wherever that is now.
private struct InboxInTheAir: View {
    var node: InboxWallNode
    var stage: InboxStage
    var scheme: CoverScheme
    var origin: CGPoint
    var direction: LayoutDirection

    var body: some View {
        let piece = node.piece
        let share = InboxPictureSpot.share(piece)
        let flight = node.flight, departure = node.departure
        if flight != nil || departure != nil {
            let side = max(1, departure.map { $0.from.width / share } ?? node.k.value)
            let own = InboxPictureSpot.coverCorner
            InboxPictureView(
                piece: piece, side: side, scheme: scheme,
                shape: { departure?.shape.value ?? node.shape.value },
                corner: {
                    if let flight { return flight.corner(own: own) / max(0.01, flight.scale) }
                    if let departure, departure.from.corner > 0 { return departure.from.corner }
                    return own
                },
                lean: {
                    let lean = InboxPictureSpot.lean(piece)
                    return departure.map { lean * (1 - $0.straight.value) } ?? lean
                },
                playing: node.playing,
                peeks: flight != nil && node.near)
                .environment(\.layoutDirection, direction)
                .modifier(Air(node: node, stage: stage, flight: flight, departure: departure, side: side,
                              middle: InboxPictureSpot.middle(piece, rtl: node.rtl), origin: origin))
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }

    private struct Air: ViewModifier {
        var node: InboxWallNode
        var stage: InboxStage
        var flight: InboxFlight?
        var departure: InboxDeparture?
        var side: CGFloat
        var middle: CGPoint
        var origin: CGPoint

        func body(content: Content) -> some View {
            let at = center
            let anchor = UnitPoint(x: middle.x, y: middle.y)
            content
                .scaleEffect(max(0, scale), anchor: anchor)
                .rotationEffect(.degrees(turn), anchor: anchor)
                .offset(x: at.x - origin.x - middle.x * side, y: at.y - origin.y - middle.y * side)
        }

        private var center: CGPoint {
            if let flight {
                let home = stage.place(node).center
                return CGPoint(x: home.x + flight.dx.value, y: home.y + flight.dy.value)
            }
            guard let departure else { return .zero }
            let from = departure.from.center
            let to = departure.target(stage) ?? from
            return CGPoint(x: from.x + (to.x - from.x) * departure.across.value, y: from.y + (to.y - from.y) * departure.down.value)
        }

        private var scale: CGFloat {
            if let flight { return flight.scale }
            guard let departure else { return 1 }
            return exp(departure.zoom.value * log(max(0.01, departure.small / max(1, departure.from.width))))
                * max(0, 1 - departure.swallowed.value)
        }

        private var turn: CGFloat {
            if let flight { return flight.lean.value }
            return departure.map { $0.turn * (1 - $0.straight.value) } ?? 0
        }
    }
}

// MARK: - Undo

/// The last piece that left, beside the add button, to call back (Android InboxUndoPill): it slides out from behind
/// the button with the cover on it, and a tap sends that cover back to its place. Laid under the button, at its start.
struct InboxUndoPill: View {
    var undo: InboxUndo?
    var stage: InboxStage
    var scheme: CoverScheme
    /// Behind the button for now (it is its panel); out again if there is still time after it.
    var tucked = false
    var onUndo: (InboxUndo) -> Void

    @Environment(\.layoutDirection) private var direction
    @State private var shown: InboxUndo?
    @State private var out = Glide(0)
    @State private var cover: CGRect = .zero
    @State private var taken = false

    static let size = CGSize(width: 116, height: 64)
    /// The button it comes out of: its side, and the air between the two.
    static let button: CGFloat = 64
    static let air: CGFloat = 8
    private static let after: Double = 160
    private static let art: CGFloat = 40

    var body: some View {
        ZStack {
            if let shown { pill(shown) }
        }
        .frame(width: Self.size.width, height: Self.size.height)
        .task(id: Key(serial: undo?.serial, tucked: tucked)) { await follow() }
    }

    private struct Key: Hashable {
        var serial: Int?
        var tucked: Bool
    }

    private func follow() async {
        let springs = InboxSprings.now
        guard let undo else {
            if await out.run(0, springs.place) { shown = nil }
            return
        }
        if shown != nil, shown?.serial != undo.serial { await out.run(0, springs.close) }
        guard !Task.isCancelled else { return }
        taken = false
        shown = undo
        if tucked { return out.go(0, springs.close) }
        await GlideClock.shared.beat(Self.after)
        if !Task.isCancelled { out.go(1, springs.place) }
    }

    private func pill(_ undo: InboxUndo) -> some View {
        Button {
            let corner = InboxPictureSpot.coverCorner
            stage.wall.comesFrom(undo.id, InboxSeen(center: CGPoint(x: cover.midX, y: cover.midY), width: cover.width, corner: corner))
            taken = true
            onUndo(undo)
        } label: {
            HStack(spacing: 16) {
                art(undo)
                    .frame(width: Self.art, height: Self.art)
                    .clipShape(.rect(cornerRadius: InboxPictureSpot.coverCorner, style: .continuous))
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { cover = $0 }
                    .opacity(taken ? 0 : 1)
                YoinIcon("undo", size: 24).foregroundStyle(scheme.onSurface)
            }
            .modifier(GlideOpacity { (out.value - 0.45) / 0.45 })
            .padding(.leading, 16)
            .padding(.trailing, 20)
            .frame(width: Self.size.width, height: Self.size.height)
            .background(scheme.surfaceContainerHighest)
        }
        .buttonStyle(PressScale())
        .disabled(self.undo == nil || tucked)
        .accessibilityLabel("\(InboxCopy.undo), \(undo.done)")
        .accessibilityIdentifier("inboxUndo")
        .modifier(Out(out: out, rtl: direction == .rightToLeft))
        .onAppear { AccessibilityNotification.Announcement("\(undo.done). \(InboxCopy.undo)").post() }
    }

    @ViewBuilder private func art(_ undo: InboxUndo) -> some View {
        if let image = undo.piece.image {
            Color.clear.overlay(alignment: .top) {
                InboxPicture(url: InboxImages.shared.url(image), maxPixel: 900, scheme: scheme).scaledToFill()
            }
        } else {
            CoverArt(palette: undo.piece.palette, cornerRadius: 0)
        }
    }

    /// Out from behind the button: from under it to beside it, and never past the button's outer edge.
    private struct Out: ViewModifier {
        var out: Glide
        var rtl: Bool
        func body(content: Content) -> some View {
            let size = InboxUndoPill.size
            let whole = size.width + InboxUndoPill.air
            let behind = (1 - out.value) * whole
            let wide = min(size.width, max(0, whole + InboxUndoPill.button - behind))
            content
                .clipShape(UpTo(width: wide, rtl: rtl))
                .contentShape(UpTo(width: wide, rtl: rtl))
                .offset(x: rtl ? -behind : behind)
                .opacity(out.value < 0.01 ? 0 : 1)
        }
    }

    private struct UpTo: Shape {
        var width: CGFloat
        var rtl: Bool
        func path(in rect: CGRect) -> Path {
            Path(roundedRect: CGRect(x: rtl ? rect.maxX - width : rect.minX, y: rect.minY, width: width, height: rect.height),
                 cornerRadius: min(width, rect.height) / 2, style: .continuous)
        }
    }
}
