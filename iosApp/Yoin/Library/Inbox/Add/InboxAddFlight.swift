import QuartzCore
import SwiftUI
import UIKit
import YoinShared

/*
 * What was just added flies from the panel to its place in the Inbox (Android InboxRecognizeFlight.kt). The Inbox's list
 * or wall says where that is (`InboxLandings`), and keeps the piece itself out of sight until it is there.
 */

/// Where what was just added lands. The wall (or today's rows) sets [place]; the flight reads it every frame.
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

    private var rows: [String: Place] = [:]

    fileprivate func set(_ id: String, _ place: Place?) { rows[id] = place }
    /// The place asked for, wherever it is known, and only while it is in sight.
    func now(_ id: String) -> Place? {
        guard let at = place(id) ?? rows[id] else { return nil }
        guard let window = LastWindow.window?.bounds else { return at }
        return window.contains(CGPoint(x: at.rect.midX, y: at.rect.midY)) ? at : nil
    }
}

/// A row's picture is where its entry lands; the row is out of sight until the flight is there.
private struct InboxLandingRow: ViewModifier {
    var id: String
    var lean: Double

    func body(content: Content) -> some View {
        let awaited = InboxAddModel.shared.awaits(id)
        content
            .opacity(awaited ? 0 : 1)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { rect in
                InboxLandings.shared.set(id, .init(rect: rect, lean: lean))
            }
            .onDisappear { InboxLandings.shared.set(id, nil) }
    }
}

extension View {
    /// This is [id]'s picture in the Inbox: what is added flies to it from the add panel.
    func inboxLandingPlace(_ id: String, lean: Double = 0) -> some View { modifier(InboxLandingRow(id: id, lean: lean)) }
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
    @ObservationIgnored private var settled: CGRect?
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
        let to = place?.rect ?? hover
        for (v, t) in [(x, to.midX), (y, to.midY), (w, to.width), (h, to.height), (lean, CGFloat(place?.lean ?? 0))] {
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
        if place != nil {
            // The place can still change after it first appears: the flight follows, and lands once it has held still.
            stillFor = settled.map { abs($0.minX - to.minX) < 1 && abs($0.minY - to.minY) < 1 } == true ? stillFor + dt : 0
            settled = to
            waited = 0
            let there = [(x, to.midX), (y, to.midY), (w, to.width), (h, to.height)].allSatisfy {
                abs($0.value - $1) < 1.5 && abs($0.velocity) < 18
            }
            if stillFor >= Self.still, there { land() }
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

/// [flight] drawn over everything, in the window's own coordinates.
struct InboxAddFlight: View {
    var flight: InboxPanelFlight
    var path: InboxFlightPath

    var body: some View {
        let now = path.now
        ZStack(alignment: .topLeading) {
            Color.clear
            Group {
                if let image = flight.image {
                    InboxPrintedPhoto(image: image, border: inboxPaperEdge * now.formed, top: now.formed)
                        .clipShape(.rect(cornerRadius: addMix(flight.corner, 4, now.formed)))
                } else if let cover = flight.cover {
                    Color.clear
                        .overlay { Image(uiImage: cover).resizable().scaledToFill() }
                        .clipShape(.rect(cornerRadius: addMix(flight.corner, 8, now.formed)))
                } else {
                    InboxFoundCover(kind: flight.kind, palette: flight.palette, corner: addMix(flight.corner, 8, now.formed))
                }
            }
            .frame(width: now.rect.width, height: now.rect.height)
            .rotationEffect(.degrees(now.turn))
            .opacity(now.whole)
            .position(x: now.rect.midX, y: now.rect.midY)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear { path.run() }
        .onDisappear { path.stop() }
    }
}
