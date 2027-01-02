import QuartzCore
import SwiftUI
import UIKit
import YoinShared

/*
 * What was just added flies from the panel to its place on the Inbox's wall (Android InboxRecognizeFlight.kt). The wall
 * says where that is and what stands there (`InboxLandings`), and keeps the place free until it is there.
 */

/// Where what was just added lands. The Inbox's stage sets all three; the flight reads its place every frame.
@MainActor
final class InboxLandings {
    static let shared = InboxLandings()

    /// A piece's picture on screen, and how it leans there (degrees).
    struct Place: Equatable {
        var rect: CGRect
        var lean: Double = 0
    }

    /// Where [the entry]'s picture is this frame; nil while it has none.
    var place: (String) -> Place? = { _ in nil }
    /// [the entry] as the wall draws it.
    var piece: (String) -> InboxPiece? = { _ in nil }
    /// [the entry] is there: brought by its flight (true), or by nothing.
    var arrived: (String, Bool) -> Void = { _, _ in }

    /// The place asked for, only while it is in sight.
    func now(_ id: String) -> Place? {
        guard let at = place(id) else { return nil }
        guard let window = LastWindow.window?.bounds else { return at }
        return window.contains(CGPoint(x: at.rect.midX, y: at.rect.midY)) ? at : nil
    }
}

/// What leaves the panel: a cover, or a picture, which becomes a print on the way. [start]: its own rectangle on screen.
struct InboxPanelFlight: Equatable {
    var key: String
    var kind: InboxKind
    var palette: CoverPalette
    var image: UIImage?
    /// The cover as it showed where it leaves, when that wasn't one of the app's own covers.
    var cover: UIImage?
    var start: CGRect
    var corner: CGFloat = 8

    var print: Bool { image != nil }

    /// The recognised song's cover in the listening stage.
    static let recognized = "recognized"
    /// 粘贴's own place: where a copied picture comes from.
    static let pasteKey = "paste"
}

/// One flight's place, on the settling spring, after a target that may itself still move.
@MainActor @Observable
final class InboxFlightPath {
    struct Now: Equatable {
        var rect: CGRect
        var turn: Double = 0
        /// How much of a print it is by now, and how much of it is left (it goes where there is no place for it).
        var formed: CGFloat = 0
        var whole: CGFloat = 1
    }

    private(set) var now: Now
    @ObservationIgnored private let x: AddValue
    @ObservationIgnored private let y: AddValue
    @ObservationIgnored private let w: AddValue
    @ObservationIgnored private let h: AddValue
    @ObservationIgnored private let lean = AddValue(0)
    @ObservationIgnored private let formed = AddValue(0)
    @ObservationIgnored private let whole = AddValue(1)
    @ObservationIgnored private let start: CGRect
    @ObservationIgnored private let print: Bool
    /// Its place when it last had one.
    @ObservationIgnored private var settled: InboxLandings.Place?
    @ObservationIgnored private var stillFor = 0.0
    @ObservationIgnored private var waited = 0.0
    @ObservationIgnored private var over = false
    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private var last: CFTimeInterval?
    /// The entry whose place it goes to, once there is one.
    @ObservationIgnored var target: () -> InboxLandings.Place? = { nil }
    /// Its entry is there, so its place can only be a moment away.
    @ObservationIgnored var known: () -> Bool = { false }
    @ObservationIgnored var onLanded: () -> Void = {}
    /// It reached its place; else there was none, and it faded.
    @ObservationIgnored private(set) var met = false
    @ObservationIgnored var window: () -> CGSize = { LastWindow.window?.bounds.size ?? .zero }

    /// How long the piece may take to show up once its entry is there; past this it goes in where it is.
    static let giveUp = 1.4
    /// How long the piece's place must hold before the flight counts as landed.
    static let still = 0.06
    private static let spring = AddSpring(damping: Tokens.motion.recognitionSettle.damping, stiffness: Tokens.motion.recognitionSettle.stiffness)

    init(_ flight: InboxPanelFlight) {
        start = flight.start
        print = flight.print
        now = Now(rect: flight.start)
        x = AddValue(flight.start.midX, near: 0.05)
        y = AddValue(flight.start.midY, near: 0.05)
        w = AddValue(flight.start.width, near: 0.05)
        h = AddValue(flight.start.height, near: 0.05)
    }

    func run() {
        formed.animate(to: 1, .move)
        guard link == nil else { return }
        let l = CADisplayLink(target: InboxFlightTicker(self), selector: #selector(InboxFlightTicker.tick(_:)))
        l.add(to: .main, forMode: .common)
        link = l
    }

    func stop() {
        link?.invalidate()
        link = nil
    }

    /// It couldn't be kept: it fades where it is.
    func fade() { whole.animate(to: 0, .fade) }

    fileprivate func tick(_ link: CADisplayLink) {
        let dt = last.map { min(max(link.targetTimestamp - $0, 0), 0.05) } ?? 0
        last = link.targetTimestamp
        advance(dt * LaunchConfig.animationSpeed)
    }

    func advance(_ dt: Double) {
        let place = target()
        // Its piece joining one kept before can be off the wall for a moment: it holds its course.
        let course = place ?? settled
        let to = course?.rect ?? hover
        for (v, t) in [(x, to.midX), (y, to.midY), (w, to.width), (h, to.height), (lean, CGFloat(course?.lean ?? 0))] {
            v.animate(to: t, Self.spring)
            v.step(dt)
        }
        formed.step(dt)
        whole.step(dt)
        let size = CGSize(width: max(w.value, 1), height: max(h.value, 1))
        now = Now(rect: CGRect(x: x.value - size.width / 2, y: y.value - size.height / 2, width: size.width, height: size.height),
                  turn: Double(lean.value), formed: addUnit(formed.value), whole: addUnit(whole.value))
        guard !over else {
            if whole.value < 0.01 { land() }
            return
        }
        if let place {
            // The place can still change after it first appears: the flight follows, and lands once it has held still.
            stillFor = settled.map { abs($0.rect.minX - to.minX) < 1 && abs($0.rect.minY - to.minY) < 1 } == true ? stillFor + dt : 0
            settled = place
            waited = 0
            let there = [(x, to.midX), (y, to.midY), (w, to.width), (h, to.height)].allSatisfy {
                abs($0.value - $1) < 1.5 && abs($0.velocity) < 18
            }
            if stillFor >= Self.still, there {
                met = true
                land()
            }
        } else if known() {
            waited += dt
            if waited > Self.giveUp {
                over = true
                fade()
            }
        }
    }

    private func land() {
        stop()
        let done = onLanded
        onLanded = {}
        done()
    }

    /// A picture waiting for its place: a print in the middle of the window, a little above its half.
    private var hover: CGRect {
        guard print else { return start }
        let size = window()
        let side = min(size.width, size.height) * 0.44
        return CGRect(x: (size.width - side) / 2, y: size.height * 0.44 - side / 2, width: side, height: side)
    }
}

@MainActor
private final class InboxFlightTicker: NSObject {
    weak var path: InboxFlightPath?
    init(_ path: InboxFlightPath) { self.path = path }
    @objc func tick(_ link: CADisplayLink) {
        guard let path else { return link.invalidate() }
        path.tick(link)
    }
}

/// [flight] drawn over everything, in the window's own coordinates. On its way it becomes what the wall has in that place:
/// a print, or a cover with its colour's shape grown out from behind it, so nothing changes as the wall takes over. What
/// the wall hears meanwhile (the link read, its song the one that plays) turns here as it does there (`InboxCoverOnShape`).
struct InboxAddFlight: View {
    var flight: InboxPanelFlight
    var path: InboxFlightPath
    /// As the wall draws it, once it is there.
    var piece: InboxPiece?

    @Environment(\.addColors) private var colors
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.layoutDirection) private var direction
    /// Its cover was on its way when its place was there: the turning shape stood in for it.
    @State private var sought = false
    /// The cover grown out of that shape again.
    @State private var found = Glide(1)

    /// The link is still being read, or what it named has no cover to show yet.
    private var seeking: Bool {
        guard let piece else { return false }
        return piece.seeking || (sought && !(piece.palette.cover.map { CoverArtwork.shared.image($0) != nil || CoverArtwork.shared.failed($0) } ?? true))
    }

    var body: some View {
        let now = path.now
        ZStack(alignment: .topLeading) {
            Color.clear
            Group {
                if let image = flight.image {
                    InboxPrintedPhoto(image: image, border: InboxPictureSpot.printBorder / InboxPictureSpot.printShare * now.formed,
                                      top: now.formed)
                        .clipShape(.rect(cornerRadius: addMix(flight.corner, InboxPictureSpot.printCorner, now.formed)))
                } else {
                    cover(now)
                }
            }
            .frame(width: now.rect.width, height: now.rect.height)
            .rotationEffect(.degrees(now.turn))
            .opacity(now.whole)
            .position(x: now.rect.midX, y: now.rect.midY)
        }
        .environment(\.layoutDirection, .leftToRight)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: seeking, initial: true) { _, seeks in
            let springs = InboxSprings.now
            if seeks { sought = true }
            if sought { found.go(seeks ? 0 : 1, seeks ? springs.close : springs.quick) }
        }
        .onAppear { path.run() }
        .onDisappear { path.stop() }
    }

    private func cover(_ now: InboxFlightPath.Now) -> some View {
        let kind = piece?.kind ?? flight.kind, palette = piece?.palette ?? flight.palette
        let plays = piece?.row.playState ?? .idle
        let corner = addMix(flight.corner, InboxPictureSpot.coverCorner, now.formed)
        let shape: AnyShape = kind == .artist ? AnyShape(Circle()) : AnyShape(.rect(cornerRadius: corner, style: .continuous))
        let side = now.rect.width / InboxPictureSpot.coverShare
        let there = sought ? found.value : 1
        return ZStack {
            if kind != .artist {
                // The cover sits in the far lower corner of its square, wherever that is; its shape grows out from it.
                let off = (side - now.rect.width) / 2
                MaterialOutlineShape(outline: InboxOutline.of(kind, playing: plays != .idle))
                    .fill(InboxGround(palette, kind: kind, scheme: colors.scheme, dark: colorScheme == .dark).color)
                    .animation(Yoin.spatial, value: plays != .idle)
                    .frame(width: side, height: side)
                    .offset(x: direction == .rightToLeft ? off : -off, y: -off)
                    .scaleEffect(seeking && !sought ? 0 : max(0, now.formed * there))
            }
            if seeking || sought {
                InboxSeekingShape(shown: seeking, color: colors.scheme.primary).frame(width: now.rect.width, height: now.rect.height)
            }
            Group {
                if let cover = flight.cover {
                    Color.clear
                        .overlay { Image(uiImage: cover).resizable().scaledToFill() }
                } else {
                    // What the panel drew turns into what the wall draws, where the two aren't the same.
                    CoverArt(palette: flight.palette, cornerRadius: 0)
                        .overlay { if palette != flight.palette { CoverArt(palette: palette, cornerRadius: 0).opacity(now.formed) } }
                }
            }
            // Its own size: a stack gives everything in it the room its largest part takes.
            .frame(width: now.rect.width, height: now.rect.height)
            .clipShape(shape)
            .opacity(sought ? max(1 - now.formed, addUnit(there)) : 1)
            ZStack { InboxCoverPlayMark(state: plays, scheme: colors.scheme) }
                .animation(Yoin.effects, value: plays)
                .scaleEffect(max(0, now.formed * there))
        }
        .frame(width: now.rect.width, height: now.rect.height)
    }
}
