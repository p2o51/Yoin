import SwiftUI
import YoinShared

/// The wall's springs, all of them the app's own tokens (Android InboxSprings): [place] a piece going to its place,
/// [quick] what a finger does to it, [slow] a piece flying off, [close] what follows the finger or gets out of the
/// way, [fade] a wash. Reduce Motion: everything goes straight there, without a bounce.
struct InboxSprings {
    let place: Spring
    let quick: Spring
    let slow: Spring
    let close: Spring
    let fade: Spring
    let reduced: Bool

    @MainActor
    static func of(reduced: Bool) -> InboxSprings {
        let calm = Spring(Tokens.motion.expressiveDefaultEffects)
        let fade = Spring(Tokens.motion.expressiveSlowEffects)
        if reduced { return InboxSprings(place: calm, quick: calm, slow: calm, close: calm, fade: fade, reduced: true) }
        return InboxSprings(place: Spring(Tokens.motion.expressiveDefaultSpatial),
                            quick: Spring(Tokens.motion.expressiveFastSpatial),
                            slow: Spring(Tokens.motion.expressiveSlowSpatial),
                            close: Spring(Tokens.motion.standardFastSpatial), fade: fade, reduced: false)
    }
}

/// Where a picture is seen, on the screen: its middle, its width, its corner and its lean.
struct InboxSeen: Equatable {
    var center: CGPoint
    var width: CGFloat
    var corner: CGFloat = 0
    var lean: CGFloat = 0
}

/// A piece's picture on its way through the air, over everything: how far it still is from its place, how much larger
/// than there ([zoom], the logarithm of the scale) and its extra lean. It is always drawn against the place as it is
/// now, so a wall still closing up never makes it miss.
@MainActor
final class InboxFlight {
    let dx: Glide
    let dy: Glide
    let zoom: Glide
    let lean: Glide
    private let corner: CGFloat
    private let zoomAt: CGFloat
    private let far: CGFloat

    init(from: InboxSeen, to: InboxSeen) {
        dx = Glide(from.center.x - to.center.x, near: 0.1)
        dy = Glide(from.center.y - to.center.y, near: 0.1)
        zoomAt = log(max(0.01, from.width / max(1, to.width)))
        zoom = Glide(zoomAt)
        lean = Glide(from.lean - to.lean, near: 0.02)
        corner = from.corner
        far = max(1, hypot(from.center.x - to.center.x, from.center.y - to.center.y))
    }

    func go(_ spring: Spring) { [dx, dy, zoom, lean].forEach { $0.go(0, spring) } }
    func stop() { [dx, dy, zoom, lean].forEach { $0.snap(0) } }

    private var distance: CGFloat { hypot(dx.value, dy.value) }
    /// 1 where it set out, 0 at its place.
    var left: CGFloat { distance / far }
    var scale: CGFloat { exp(zoom.value) }
    /// At its place and at rest to the eye, well before its springs are done.
    var settled: Bool {
        distance < 0.5 && hypot(dx.velocity, dy.velocity) < 15 && abs(zoom.value) < 0.003 && abs(zoom.velocity) < 0.1
            && abs(lean.value) < 0.1
    }

    /// The corner on the way: the one it set out with, turning into the place's own.
    func corner(own: CGFloat) -> CGFloat {
        let t = abs(zoomAt) < 0.001 ? left : zoom.value / zoomAt
        return own + (corner - own) * min(1, max(0, t))
    }
}

/// A piece leaving through the air: into one of Library's chips, or sinking where it was.
@MainActor
final class InboxDeparture {
    let from: InboxSeen
    /// Its lean as it was let go.
    let turn: CGFloat
    /// How wide its picture is where it goes.
    let small: CGFloat
    /// Where it goes, as that is now; nil while it can't be said.
    let target: (InboxStage) -> CGPoint?

    /// 0 where it was, 1 there (across, and down: the two springs make the arc).
    let across = Glide(0)
    let down = Glide(0)
    let zoom = Glide(0)
    let swallowed = Glide(0)
    let shape = Glide(1)
    let straight = Glide(0)

    init(from: InboxSeen, turn: CGFloat, small: CGFloat, target: @escaping (InboxStage) -> CGPoint?) {
        self.from = from
        self.turn = turn
        self.small = small
        self.target = target
    }
}

/// One piece of the wall and everything that moves on it.
@MainActor
@Observable
final class InboxWallNode: Identifiable {
    /// The entry's id; the node's own identity is the object (a piece called back is another node than the one leaving).
    @ObservationIgnored let entryId: String
    var piece: InboxPiece
    var slot: InboxSlot

    let x: Glide
    let y: Glide
    let k: Glide
    let big: Glide

    /// 0 → 1: the piece growing in, its colour's shape and its words.
    let grown: Glide
    let shape: Glide
    let words = Glide(1)

    /// Pushed aside by a neighbour's pull (points on the screen), and lifted by its own.
    let push = Glide(0, near: 0.1)
    let lift = Glide(0)
    let press = Glide(0)

    /// Its own pull; it counts toward the end, [drag] is where that is on the screen.
    let pull = SwipePull()
    var rtl = false
    var drag: CGFloat { rtl ? -pull.offset.value : pull.offset.value }
    /// The side a hand pulled it to last (-1 the start, 1 the end): the spring home may swing past, the pill doesn't.
    var side = -1
    /// How far it is pulled to that side.
    var pulled: CGFloat { max(0, pull.offset.value * CGFloat(side)) }
    @ObservationIgnored var held = false
    /// Where the pull was when the hand took it.
    @ObservationIgnored fileprivate var grabbedAt: CGFloat = 0

    var flight: InboxFlight?
    /// At its place, or a [flight] about to land there.
    var near = true
    var departure: InboxDeparture?
    /// Let go: its picture leaves from where it was pulled, its place stays for the pill.
    var leaving = false
    /// How far it was pulled as it was let go.
    var letAt: CGFloat = 0
    /// Its picture is somewhere else now (the opened card has it).
    var away = false
    /// On its way here from the add panel: its place is kept free for it.
    var awaited = false

    /// Whether its shape is the playing one's as the opened card was told, so the two are one shape when it lands.
    private var toldPlaying = false
    var playing: Bool { away ? toldPlaying : piece.row.playState != .idle }
    func tellPlaying() { toldPlaying = piece.row.playState != .idle }

    init(_ piece: InboxPiece, _ slot: InboxSlot, arriving: Bool, rtl: Bool) {
        entryId = piece.id
        self.piece = piece
        self.slot = slot
        self.rtl = rtl
        x = Glide(slot.x, near: 0.1)
        y = Glide(slot.y, near: 0.1)
        k = Glide(slot.k, near: 0.1)
        big = Glide(slot.hero ? 1 : 0)
        grown = Glide(arriving ? 0 : 1)
        shape = Glide(arriving ? 0 : 1)
        pull.width = max(1, slot.k)
    }

    nonisolated var id: ObjectIdentifier { ObjectIdentifier(self) }

    /// Nothing of it is on the wall now.
    var elsewhere: Bool { away || flight != nil || departure != nil || awaited }
    /// It can be pulled, tapped, held.
    var live: Bool { !elsewhere && !leaving }

    func snap(_ slot: InboxSlot) {
        x.snap(slot.x)
        y.snap(slot.y)
        k.snap(slot.k)
        big.snap(slot.hero ? 1 : 0)
    }

    var moving: Bool { x.running || y.running || k.running }

    /// Grows in where it is.
    func grow(_ springs: InboxSprings) {
        grown.go(1, springs.place)
        shape.go(1, springs.quick)
    }

    /// Here now: whole at once where the panel's flight brought it ([met]), growing in where nothing did.
    func arrive(met: Bool, _ springs: InboxSprings) {
        guard met else {
            awaited = false
            return grow(springs)
        }
        snap(slot)
        grown.snap(1)
        shape.snap(1)
        words.snap(0)
        awaited = false
        words.go(1, springs.place)
    }
}

/// The Inbox's wall: the pieces, where they are and what moves them. Pieces follow the plan ([take]) on the place
/// spring; a pull pushes the row's others aside; a piece let go past the line leaves ([InboxStage] flies it).
@MainActor
@Observable
final class InboxWallState {
    @ObservationIgnored private var nodes: [String: InboxWallNode] = [:]
    @ObservationIgnored let shelves = InboxShelves()

    /// What is on the wall, in the plan's order.
    private(set) var pieces: [InboxWallNode] = []
    /// Pieces gone from the plan but still seen (shrinking away, or flying off).
    private(set) var leaving: [InboxWallNode] = []
    /// Entries just let go of: out of the plan at once, before the list says so. Taken back if the list still has them
    /// a while later (what was asked for didn't happen), or as soon as it has dropped them.
    var gone: Set<String> = []
    /// Where the next arrival of an entry comes from (the undo's cover, the add panel's find).
    @ObservationIgnored private var origins: [String: InboxSeen] = [:]
    /// The piece pulled last: it lies over the others.
    private(set) var pulled: InboxWallNode?
    /// Every piece out of its place by a pull, in a hand or on its way home: their pills are seen.
    private(set) var swung: [InboxWallNode] = []
    @ObservationIgnored private var pusher: InboxWallNode?

    private(set) var plan: InboxWallPlan?
    /// How long the page is, and where what lies under the wall is on its way to.
    let long = Glide(0, near: 0.1)
    let foot = Glide(0, near: 0.1)
    @ObservationIgnored private var footless = true

    subscript(id: String) -> InboxWallNode? { nodes[id] }

    /// Pieces whose place is kept free for what the add panel sends.
    var awaited: [InboxWallNode] { nodes.values.filter(\.awaited) }

    /// [id] next appears from [seen] instead of growing in its place.
    func comesFrom(_ id: String, _ seen: InboxSeen) { origins[id] = seen }

    private static let maxStagger = 5
    private static let stagger: Double = 22
    /// The wall closes up a beat after a piece has been let go.
    static let closeUp: Double = 110

    /// Takes [next] over: nodes for what is new, the kept ones off to their places, what is gone starts to leave.
    /// [still]: the first plan and a window that changed its width, where nothing should move. [seen]: the stretch of
    /// the wall that is on the screen; what is neither there now nor will be goes at once.
    func take(_ next: InboxWallPlan, _ all: [String: InboxPiece], still: Bool, seen: ClosedRange<CGFloat>, stage: InboxStage) {
        let springs = stage.springs
        let first = plan == nil
        var fresh: [InboxWallNode] = []
        let wait = pulled?.leaving == true && !springs.reduced ? Self.closeUp : 0
        var order: [InboxWallNode] = []
        for slot in next.slots {
            guard let piece = all[slot.id] else { continue }
            guard let node = nodes[slot.id] else {
                let node = InboxWallNode(piece, slot, arriving: !still, rtl: next.metrics.rtl)
                nodes[slot.id] = node
                order.append(node)
                fresh.append(node)
                continue
            }
            order.append(node)
            if node.piece != piece { node.piece = piece }
            if node.rtl != next.metrics.rtl { node.rtl = next.metrics.rtl }
            let was = node.slot
            if was == slot, node.x.target == slot.x, node.y.target == slot.y, node.k.target == slot.k { continue }
            node.slot = slot
            let span = slot.k + next.metrics.words
            let visible = (slot.y + span > seen.lowerBound && slot.y < seen.upperBound)
                || (node.y.value + span > seen.lowerBound && node.y.value < seen.upperBound)
            if !visible || still {
                node.snap(slot)
                continue
            }
            let beat = wait + (slot.y < was.y && !springs.reduced ? Double(min(slot.row, Self.maxStagger)) * Self.stagger : 0)
            func move() {
                node.x.go(slot.x, springs.place)
                node.y.go(slot.y, springs.place)
                node.k.go(slot.k, springs.place)
                node.big.go(slot.hero ? 1 : 0, springs.place)
            }
            if beat > 0 {
                Task {
                    await GlideClock.shared.beat(beat)
                    // A newer plan took over while this one waited.
                    if node.slot == slot { move() }
                }
            } else {
                move()
            }
        }
        let kept = Set(next.slots.map(\.id))
        let left = nodes.filter { !kept.contains($0.key) }
        for id in left.keys { nodes[id] = nil }
        if order.map(\.id) != pieces.map(\.id) { pieces = order }
        if next != plan { plan = next }

        for (i, node) in fresh.enumerated() {
            if stage.landing?(node) == true {
                node.awaited = true
            } else if let from = origins.removeValue(forKey: node.entryId), !still {
                stage.fly(node, from: from)
            } else if !still {
                Task {
                    await GlideClock.shared.beat(18 * Double(min(i, 8)))
                    node.grow(springs)
                }
            }
        }
        for node in left.values where node.departure == nil && !node.leaving {
            // Gone from the list in the middle of a pull: what made way for it comes back.
            push(node, 0, springs.place)
            node.leaving = true
            node.letAt = node.drag
            leave(node) { await node.grown.run(0, springs.close) }
        }

        // The page takes a longer length at once; what lies under the wall goes there on the pieces' own spring.
        if still || first || next.height > long.value { long.snap(next.height) } else { long.go(next.height, springs.place) }
        if next.slots.isEmpty {
            footless = true
        } else if still || footless {
            footless = false
            foot.snap(next.height)
        } else {
            foot.go(next.height, springs.place)
        }
    }

    /// Rows change without the plan changing too (a cover found, a song read): the pieces follow.
    func refresh(_ all: [String: InboxPiece]) {
        for node in nodes.values { if let piece = all[node.entryId], node.piece != piece { node.piece = piece } }
    }

    /// Keeps [node] drawn while [block] lets it go, and forgets it once nothing of it is seen.
    func leave(_ node: InboxWallNode, _ block: @escaping @MainActor () async -> Void) {
        if !leaving.contains(where: { $0 === node }) { leaving.append(node) }
        Task {
            await block()
            leaving.removeAll { $0 === node }
            node.leaving = false
            still(node)
        }
    }

    // MARK: A pull

    /// [node] pulled by [d] points on the screen: the pieces beside it in its row, on the side it is pulled to, make
    /// way by as much, so the pull squeezes them instead of passing over them. 0 lets them back.
    func push(_ node: InboxWallNode, _ d: CGFloat, _ spring: Spring) {
        let pushing = abs(d) > 0.5
        if !pushing, let pusher, pusher !== node { return }
        pusher = pushing ? node : nil
        let a = node.slot
        for other in nodes.values {
            let b = other.slot
            let beside = other !== node && b.day == a.day && b.y < a.y + a.k && b.y + b.k > a.y && (d > 0 ? b.x > a.x : b.x < a.x)
            let to = pushing && beside ? d : 0
            if other.push.target != to { other.push.go(to, spring) }
        }
    }

    func grab(_ node: InboxWallNode, _ springs: InboxSprings) {
        node.held = true
        node.pull.width = max(1, node.k.value)
        node.grabbedAt = node.drag
        swing(node)
        node.lift.go(1, springs.quick)
    }

    /// [node]'s pill is seen from now on, and it lies over the others.
    func swing(_ node: InboxWallNode) {
        pulled = node
        if !swung.contains(where: { $0 === node }) { swung.append(node) }
    }

    /// The hand has moved [node] by [d] points on the screen since it took it.
    func drag(_ node: InboxWallNode, _ d: CGFloat, _ springs: InboxSprings) {
        guard node.held else { return }
        let to = node.grabbedAt + d
        node.pull.drag(to: node.rtl ? -to : to)
        if node.pull.offset.value != 0 { node.side = node.pull.offset.value < 0 ? -1 : 1 }
        push(node, node.drag, springs.close)
    }

    /// No hand holds [node] any more. Unless it leaves, it goes home with [velocity], and so does what it pushed.
    func letGo(_ node: InboxWallNode, _ springs: InboxSprings, velocity: CGFloat = 0) {
        node.held = false
        node.lift.go(0, springs.quick)
        if node.leaving || node.pull.committed != 0 { return }
        push(node, 0, springs.place)
        Task {
            if await node.pull.offset.run(0, springs.place, velocity: velocity) { still(node) }
        }
    }

    /// Nothing of [node]'s pull is seen any more.
    private func still(_ node: InboxWallNode) {
        swung.removeAll { $0 === node }
        if pulled === node { pulled = nil }
    }
}
