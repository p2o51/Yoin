import SwiftUI
import YoinShared

/// One of Library's chips as a shelf a cover can fly into: where it is on the screen, and the hop it does as it
/// swallows it.
@MainActor
@Observable
final class InboxShelf {
    @ObservationIgnored var frame: CGRect?
    /// A kick that rings out on the quick spring; the chip grows with it.
    let hop = Glide(0)
}

/// What the Inbox draws over the whole Library page (Android InboxStage): pieces on their way to a chip, to their
/// place, or opened. The page lends its places ([wallOrigin], the chips); [InboxStageLayer] draws. Everything on it is
/// placed on the screen as the page is now, so a page still moving never leaves a flight behind.
@MainActor
@Observable
final class InboxStage {
    @ObservationIgnored let wall = InboxWallState()
    @ObservationIgnored var springs = InboxSprings.of(reduced: false)

    /// The wall's top left and the page's scrolling area, on the screen.
    var wallOrigin: CGPoint = .zero
    @ObservationIgnored var pageFrame: CGRect = .zero

    /// Opened pieces: the one open and any still on its way back.
    private(set) var cards: [InboxCard] = []
    /// Pieces in the air over the page: on their way in or out.
    private(set) var flying: [InboxWallNode] = []

    /// Asks Library's chip row to bring a chip into view ([InboxShelfKey], nil: nothing asked).
    var shelfAsked: String?
    @ObservationIgnored private var shelves: [String: InboxShelf] = [:]

    /// What the list says of each piece now, and what the opened one can do.
    var pieces: [String: InboxPiece] = [:]
    @ObservationIgnored var cardActions: InboxCardActions?

    /// True for a piece whose picture is still on its way from the add panel: its place is kept free until it is there.
    @ObservationIgnored var landing: ((InboxWallNode) -> Bool)?
    /// How far the page is scrolled down its wall.
    @ObservationIgnored var scrolled: () -> CGFloat = { 0 }
    /// The page is on its way to its top for a landing: the flight makes for the place as it will be there.
    @ObservationIgnored private var rising = false

    static let inboxShelf = "inbox"

    func shelf(_ name: String) -> InboxShelf {
        if let s = shelves[name] { return s }
        let s = InboxShelf()
        shelves[name] = s
        return s
    }

    var open: InboxCard? { cards.last { !$0.closing } }

    // MARK: Places on the screen

    func fromWall(_ point: CGPoint) -> CGPoint { CGPoint(x: wallOrigin.x + point.x, y: wallOrigin.y + point.y) }

    /// [node]'s square as it is now, pushed aside as it may be.
    func square(_ node: InboxWallNode) -> CGRect {
        CGRect(origin: fromWall(CGPoint(x: node.x.value + node.push.value, y: node.y.value)),
               size: CGSize(width: node.k.value, height: node.k.value))
    }

    private func picture(_ node: InboxWallNode, _ square: CGRect) -> InboxSeen {
        let mid = InboxPictureSpot.middle(node.piece, rtl: node.rtl)
        return InboxSeen(center: CGPoint(x: square.minX + mid.x * square.width, y: square.minY + mid.y * square.height),
                         width: InboxPictureSpot.share(node.piece) * square.width, lean: InboxPictureSpot.lean(node.piece))
    }

    /// Where [node]'s picture is seen now, pulled as it is.
    func seen(_ node: InboxWallNode) -> InboxSeen { picture(node, square(node).offsetBy(dx: node.drag, dy: 0)) }
    /// The same for its place, pull or no pull.
    func place(_ node: InboxWallNode) -> InboxSeen { picture(node, square(node)) }

    /// The middle of [name]'s chip, or the Inbox's own, or over the top edge: a piece always has somewhere to go.
    func shelfPoint(_ name: String) -> CGPoint {
        for key in [name, Self.inboxShelf] {
            if let f = shelves[key]?.frame { return CGPoint(x: f.midX, y: f.midY) }
        }
        return CGPoint(x: pageFrame.midX, y: -pageFrame.width / 8)
    }

    // MARK: What the add panel sends

    /// This wall is where the panel's finds land.
    func takeLandings(_ awaits: @escaping (String) -> Bool) {
        landing = { awaits($0.entryId) }
        InboxLandings.shared.place = { [weak self] in self?.landingPlace($0) }
        InboxLandings.shared.piece = { [weak self] id in self.flatMap { $0.wall[id]?.piece ?? $0.pieces[id] } }
        InboxLandings.shared.arrived = { [weak self] id, met in
            guard let self, let node = wall[id], node.awaited || node.grown.target < 1 else { return }
            node.arrive(met: met, springs)
        }
    }

    private func landingPlace(_ id: String) -> InboxLandings.Place? {
        guard let node = wall[id] else { return nil }
        // Where it will stand: one kept before may still be on its way to the top, unseen.
        let slot = node.slot
        let square = CGRect(origin: fromWall(CGPoint(x: slot.x, y: slot.y)), size: CGSize(width: slot.k, height: slot.k))
        var seen = picture(node, square)
        if node.piece.seeking {
            // The shape that stands in for a cover turns in the square's middle.
            seen.center = CGPoint(x: square.midX, y: square.midY)
        }
        if rising {
            let left = scrolled()
            if left < 0.5 { rising = false }
            seen.center.y += left
        }
        return .init(rect: CGRect(x: seen.center.x - seen.width / 2, y: seen.center.y - seen.width / 2, width: seen.width, height: seen.width),
                     lean: Double(seen.lean))
    }

    /// [id] is on its way here (nil: nothing is). Its place is on top; the page goes there ([toTop]).
    func expect(_ id: String?, awaits: @escaping (String) -> Bool, toTop: () -> Void) {
        // What nothing brings any more is simply there.
        for node in wall.awaited where !awaits(node.entryId) { node.arrive(met: false, springs) }
        guard let id, awaits(id) else { return }
        // Let go of a moment ago, and added again.
        wall.gone.remove(id)
        if scrolled() > 0.5 {
            rising = true
            toTop()
        }
        // Here already: it draws in, and comes back from the panel at the front.
        if let node = wall[id], !node.awaited, node.flight == nil {
            Task {
                await node.grown.run(0, springs.close)
                if awaits(id) { node.awaited = true } else if node.grown.target < 1 { node.grow(springs) }
            }
        }
    }

    // MARK: Flights

    private static let nearShare: CGFloat = 0.22
    private static let wordsAfter: Double = 40
    private static let swallow: CGFloat = 14
    private static let hopKick: CGFloat = 26
    private static let rowBack: Double = 1_100

    /// A new piece, from where it was found to its own place: the bare cover crosses the page; just before it lands
    /// its colour grows out from behind it and its words come in.
    func fly(_ node: InboxWallNode, from: InboxSeen) {
        let flight = InboxFlight(from: from, to: place(node))
        node.shape.snap(0)
        node.words.snap(0)
        node.grown.snap(1)
        node.near = false
        node.flight = flight
        node.away = false
        if !flying.contains(where: { $0 === node }) { flying.append(node) }
        flight.go(springs.place)
        Task {
            await GlideClock.shared.until { flight.left < Self.nearShare }
            node.near = true
            node.shape.go(1, springs.quick)
            Task {
                await GlideClock.shared.beat(Self.wordsAfter)
                node.words.go(1, springs.place)
            }
            // Over to the wall as soon as nobody can tell.
            await GlideClock.shared.until { flight.settled }
            flight.stop()
            guard node.flight === flight else { return }
            node.flight = nil
            flying.removeAll { $0 === node }
        }
    }

    /// [node] let go of to a side (-1 adds to the Library, 1 archives), with [velocity] points a second on the
    /// screen. The wall closes up a beat later.
    func leave(_ node: InboxWallNode, _ direction: Int, velocity: CGFloat = 0) {
        guard !node.leaving, node.flight == nil else { return }
        let from = seen(node)
        let turn = InboxPieceTilt.turn(node.drag, node.k.value)
        node.side = direction
        wall.swing(node)
        // Let go from a button or by VoiceOver: its pill was never pulled, and opens all the same.
        node.pull.width = max(1, node.k.value)
        node.letAt = node.drag
        node.leaving = true
        let shelf = InboxShelfKey.of(node.piece.kind)
        let departure: InboxDeparture
        if direction < 0 {
            departure = InboxDeparture(from: from, turn: turn, small: 30) { $0.shelfPoint(shelf) }
        } else {
            departure = InboxDeparture(from: from, turn: turn, small: from.width * 0.12) { [weak node] stage in
                node.map { let s = stage.square($0); return CGPoint(x: s.midX, y: s.midY) }
            }
        }
        node.departure = departure
        if !flying.contains(where: { $0 === node }) { flying.append(node) }
        wall.leave(node) { [springs] in
            node.words.go(0, springs.close)
            async let pill: Bool = node.pull.commit(direction, slide: springs.place, fold: springs.close)
            if direction < 0 { await self.shelve(node, departure, shelf, velocity) } else { await self.sink(node, departure) }
            _ = await pill
        }
        wall.gone.insert(node.entryId)
        Task {
            if !springs.reduced { await GlideClock.shared.beat(InboxWallState.closeUp) }
            wall.push(node, 0, springs.place)
        }
    }

    /// Added to the Library: its picture flies to its category's chip, which swallows it with a hop. A chip scrolled
    /// out of the row is brought in first, and the row goes back after.
    private func shelve(_ node: InboxWallNode, _ departure: InboxDeparture, _ name: String, _ velocity: CGFloat) async {
        let shelf = shelves[name].flatMap { $0.frame == nil ? nil : $0 }
        if shelf != nil { shelfAsked = name }
        let span = max(1, abs((departure.target(self)?.x ?? departure.from.center.x) - departure.from.center.x))
        let toward: CGFloat = (departure.target(self)?.x ?? 0) >= departure.from.center.x ? 1 : -1
        departure.straight.go(1, springs.place)
        departure.shape.go(0.4, springs.place)
        departure.zoom.go(1, springs.slow)
        departure.across.go(1, springs.slow, velocity: min(4, max(-4, toward * velocity / span)))
        departure.down.go(1, springs.place)
        await GlideClock.shared.until {
            (abs(1 - departure.across.value) * span < Self.swallow && abs(1 - departure.down.value) < 0.04)
                || (!departure.across.running && !departure.down.running)
        }
        departure.swallowed.go(1, springs.close)
        if let shelf {
            shelf.hop.go(0, springs.quick, velocity: Self.hopKick)
            Task {
                await GlideClock.shared.beat(Self.rowBack)
                if shelfAsked == name { shelfAsked = Self.inboxShelf }
            }
        }
        await GlideClock.shared.until { departure.swallowed.value > 0.98 }
        landed(node)
    }

    /// Archived: its picture sinks into the pill that opened beside it, in its own place.
    private func sink(_ node: InboxWallNode, _ departure: InboxDeparture) async {
        departure.straight.go(1, springs.place)
        departure.shape.go(0, springs.place)
        departure.across.go(1, springs.place)
        departure.down.go(1, springs.place)
        departure.zoom.go(1, springs.place)
        await GlideClock.shared.until { departure.zoom.value > 0.8 }
        await departure.swallowed.run(1, springs.close)
        landed(node)
    }

    private func landed(_ node: InboxWallNode) {
        node.away = true
        node.departure = nil
        flying.removeAll { $0 === node }
    }

    // MARK: Opened pieces

    /// Opens [node]'s card; the one open now goes back meanwhile.
    func open(_ node: InboxWallNode) {
        guard node.live else { return }
        for card in cards where !card.closing { close(card) }
        let card = InboxCard(node)
        cards.append(card)
        node.tellPlaying()
        node.away = true
        card.open.go(1, springs.place)
        card.cover.go(1, springs.place)
        card.motion = Task { [springs] in
            if !springs.reduced { await GlideClock.shared.beat(24) }
            guard !card.closing else { return }
            card.text.go(1, springs.place)
            await GlideClock.shared.beat(86)
            for key in card.keys {
                guard !card.closing, !Task.isCancelled else { return }
                key.go(1, springs.place)
                await GlideClock.shared.beat(28)
            }
        }
    }

    /// [card] back to its place on the wall, and [then]; [away]: that place is gone, it fades where it is. What is
    /// still opening turns round where it is, with the speed it has.
    func close(_ card: InboxCard, away: Bool = false, then: (() -> Void)? = nil) {
        guard !card.closing else { return }
        card.motion?.cancel()
        // The shape it goes back into is the one the piece has by now; not while the way out still shows the old one.
        if card.grown { card.node.tellPlaying() }
        card.closing = true
        Task { [springs] in
            if away {
                await card.gone.run(1, springs.close)
            } else {
                card.back.go(0, springs.place)
                card.keys.forEach { $0.go(0, springs.close) }
                card.more.go(0, springs.place)
                card.text.go(0, springs.place)
                card.pull.go(0, springs.place)
                card.cover.go(0, springs.place)
                await card.open.run(0, springs.place)
            }
            cards.removeAll { $0 === card }
            card.node.away = false
            then?()
        }
    }

    /// What [card] shows leaves: back to its place first, then from there as a pull past the line lets it go.
    func leaveCard(_ card: InboxCard, _ direction: Int, _ go: @escaping (InboxWallNode, Int) -> Void) {
        close(card) { go(card.node, direction) }
    }

    /// The page goes (another chip): what is open goes with it.
    func leftPage() {
        there = false
        if let open { close(open, away: true) }
    }
    /// The wall is on the page.
    @ObservationIgnored var there = false
}

/// The chip an entry's category has: a picture's songs go to Songs. The names are the chips' own (`libraryChip.…`).
enum InboxShelfKey {
    static func of(_ kind: InboxKind) -> String {
        switch kind {
        case .song, .image: LibraryKind.songs.rawValue
        case .album: LibraryKind.albums.rawValue
        case .playlist: LibraryKind.playlists.rawValue
        case .artist: LibraryKind.artists.rawValue
        }
    }
}

/// How far a pulled piece leans: 7° at its own width, a little further past it.
enum InboxPieceTilt {
    static func turn(_ d: CGFloat, _ k: CGFloat) -> CGFloat { min(1.5, max(-1.5, d / max(1, k))) * 7 }
}

/// A piece opened, or on its way back: where each part of it is between its place on the wall (0) and the card (1).
@MainActor
@Observable
final class InboxCard: Identifiable {
    @ObservationIgnored let node: InboxWallNode
    @ObservationIgnored let entryId: String

    let open = Glide(0)
    let cover = Glide(0)
    let text = Glide(0)
    let keys = (0..<3).map { _ in Glide(0) }
    /// Turned over to where it is and what else can be done with it.
    let more = Glide(0)
    var turned = false
    /// How much shorter the card is turned over: its other side is as tall as what is on it.
    let slack = Glide(0, near: 0.1)
    /// Dragged down (points), and held back by a back gesture (0 → 1).
    let pull = Glide(0, near: 0.1)
    let back = Glide(0)
    /// Its place on the wall is gone: it fades where it is (0 → 1).
    let gone = Glide(0)

    fileprivate(set) var closing = false
    @ObservationIgnored fileprivate var motion: Task<Void, Never>?

    init(_ node: InboxWallNode) {
        self.node = node
        entryId = node.entryId
    }

    nonisolated var id: ObjectIdentifier { ObjectIdentifier(self) }

    /// The ground is a card this much sooner than it is in its place.
    static let shapeGone: CGFloat = 1.7
    /// Its ground is all card: nothing of the piece's shape is left in it.
    var grown: Bool { open.value * Self.shapeGone >= 1 }
    /// How far the wash behind it has come.
    var shade: CGFloat { min(1, max(0, open.value)) * (1 - 0.2 * back.value) * (1 - gone.value) }
    /// A back gesture makes all of it smaller, and so does going where it is.
    var held: CGFloat { 1 - 0.1 * max(back.value, gone.value) }
}

/// What is open on the Inbox, for the Library that takes this one's place: iPad's one column and its two are different
/// shells, and turning it with a page or a card open would lose that.
@MainActor
final class InboxOpened {
    static let shared = InboxOpened()

    enum What: Equatable {
        case card(String), songs(String), picture(String)
    }

    private(set) var what: What?
    private var panes = 0

    func say(_ what: What?) { self.what = what }

    /// An Inbox has come: what was open on the one before.
    func came() -> What? {
        panes += 1
        return what
    }

    /// An Inbox has gone; with none in its place, nothing is open any more.
    func left() {
        panes -= 1
        Task {
            try? await Task.sleep(for: .milliseconds(600))
            if panes <= 0 { what = nil }
        }
    }
}
