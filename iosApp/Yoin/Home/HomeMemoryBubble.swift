import SwiftUI
import UIKit
import YoinShared

/// The Memories entry on Home (Android HomeMemoryBubble.kt, owner 2026-10-04
/// → 10-17): a chevron in the safe area just under the Dynamic Island, and a
/// speech bubble the header's small title turns into when it has something to
/// say. Speaking: the Yoin mark blooms at the title's left and pushes it
/// right, holds a beat, then rolls a full turn to the bubble's bottom-right
/// corner while the bubble unrolls behind it from the title's place; the tail
/// rises last, its tip holding the chevron. Spoken, it flies back up into the
/// arrow and the title slides home. It speaks on news (something written
/// since it last spoke, per account) or when Home is left alone a few seconds;
/// any touch anywhere tucks it away.
@MainActor
@Observable
final class MemoryBubbleController {
    /// The two beats of speaking (0 → 1) and the flight home (0 → 1).
    private(set) var markIn: CGFloat = 0
    private(set) var unroll: CGFloat = 0
    private(set) var flyAway: CGFloat = 0
    /// Flying away, the place it left from (it flies into the arrow it left).
    private(set) var flight: BubbleGeometry?
    private(set) var turn = BubbleTurn()
    /// What it is saying, picked as it starts: kept while it tucks away.
    private(set) var say: HomeMemoryPill.Latest?
    private(set) var saidNotesOnly = false
    /// Or a tip (Android `BubbleSay.Tip`): then there is no memory line.
    private(set) var sayTip: Tip?

    /// Home can be read right now (the overlay keeps it current; its timers read it here).
    @ObservationIgnored var canSpeak = false
    /// Home's greeting is still up beside the title (HomeGreetingLine): the first idle wait is the shorter
    /// `BubbleTiming.greetingIdleRange` (Android `greetingUp`).
    @ObservationIgnored var greetingUp = false
    /// What it can say right now (kept current by the overlay).
    @ObservationIgnored var pill: HomeMemoryPill?

    /// The header's title and free span (global), written by HomeView.
    var titleFrame: CGRect = .zero
    var freeEnd: CGFloat = .infinity
    /// Taps on the arrow / the bubble, in global space (the window watcher skips them).
    @ObservationIgnored var arrowFrame: CGRect = .zero
    @ObservationIgnored var bubbleFrame: CGRect = .zero

    @ObservationIgnored private let markSpring = SpringRunner()
    @ObservationIgnored private let unrollSpring = SpringRunner()
    @ObservationIgnored private let flySpring = SpringRunner()
    @ObservationIgnored private var settleTask: Task<Void, Never>?
    @ObservationIgnored private var lastTouch = Date()
    @ObservationIgnored let seen: MemoryBubbleSeenStore

    @ObservationIgnored let tips: TipReadStore
    /// Memories and tips take turns while there are memories to recall (Android `idleTurns`).
    @ObservationIgnored private var idleTurns = 0

    init(seen: MemoryBubbleSeenStore = .shared, tips: TipReadStore = .shared) {
        self.seen = seen
        self.tips = tips
    }

    var speaking: Bool { turn.reason != nil }

    /// The screen's camera cutout when the bubble speaks out of it (HomeIslandBubble.swift);
    /// nil: it unrolls from the header's title, a plain capsule.
    var cutout: IslandCutout?
    /// How far Home steps down for the grown island at rest (the overlay writes it).
    @ObservationIgnored var islandRoom: CGFloat = 0
    /// The island's morph: the unroll, less the flight home.
    var islandT: CGFloat { cutout == nil ? 0 : min(max(unroll * (1 - flyAway), 0), 1) }
    /// Home's step down under the grown island (the reference pushes the page to make room).
    var islandPush: CGFloat { islandRoom * islandT }
    /// Anything of it is drawn.
    var composed: Bool { speaking || markIn > 0.01 || unroll > 0.01 }

    // MARK: Cues

    /// Every change of what it says goes through the rules (BubbleTurn.after).
    func cue(_ what: BubbleCue, pill: HomeMemoryPill?) {
        let next = turn.after(what)
        if let starts = next.reason, starts != turn.reason {
            // Nothing left to say (every tip read, no memory): it stays quiet.
            guard let line = nextSay(starts, pill: pill) else { return }
            switch line {
            case .memory:
                let t = starts == .idle && pill?.recall.isEmpty == false ? seen.nextRecallTurn(pill?.scope ?? "") : 0
                say = HomeMemories.subject(pill, reason: starts, turn: t)
                saidNotesOnly = say == nil
                sayTip = nil
            case .tip(let tip):
                say = nil
                saidNotesOnly = false
                sayTip = tip
            }
        }
        let was = speaking
        turn = next
        if speaking != was {
            // Gone quiet: the idle wait starts over from now.
            if !speaking { lastTouch = Date() }
            settle(speaking: speaking)
        }
    }

    /// What it starts to say: news is a memory; idle, memories and unread tips in turn (Android `nextIdleSay`).
    private func nextSay(_ reason: BubbleReason, pill: HomeMemoryPill?) -> BubbleSay? {
        if reason == .news { return pill?.hasSomethingToSay == true ? .memory : nil }
        let unread = tips.unread
        let hasMemory = pill?.hasSomethingToSay == true
        let memory = (BubbleSayPlan.isMemoryTurn(idleTurns) || unread.isEmpty) && hasMemory
        idleTurns += 1
        let tipTurn = memory || unread.isEmpty ? 0 : seen.nextTipTurn()
        return BubbleSayPlan.idle(hasMemory: hasMemory, sayMemory: memory, tipTurn: tipTurn, unread: unread)
    }

    func touched(pill: HomeMemoryPill?) {
        lastTouch = Date()
        if speaking { cue(.touch, pill: pill) }
    }

    var idleSince: Date { lastTouch }

    /// The idle clock starts over (it has just spoken).
    func resetIdle() { lastTouch = Date() }

    /// The app went to the background: away at once, unseen.
    func backgrounded() {
        turn = turn.after(.backgrounded)
        settleTask?.cancel()
        [markSpring, unrollSpring, flySpring].forEach { $0.stop() }
        markIn = 0; unroll = 0; flyAway = 0; flight = nil
    }

    /// Said in full: out, at rest, not flying.
    var fullySaid: Bool { unroll >= 1 && !unrollSpring.isRunning && flyAway <= 0 && !flySpring.isRunning }

    // MARK: Motion

    private func settle(speaking: Bool) {
        settleTask?.cancel()
        let reduced = UIAccessibility.isReduceMotionEnabled
        settleTask = Task { [weak self] in
            guard let self else { return }
            let out = Spring.yoin(Tokens.motion.expressiveDefaultSpatial)
            let back = Spring.yoin(Tokens.motion.standardDefaultSpatial)
            let fly = Spring.yoin(Tokens.motion.standardSlowSpatial)
            if reduced {
                self.markIn = speaking ? 1 : 0; self.unroll = speaking ? 1 : 0; self.flyAway = 0; self.flight = nil
                return
            }
            if speaking {
                // Caught flying away: start over from the title.
                if self.flyAway > 0 {
                    self.flySpring.stop(); self.flight = nil
                    self.unroll = 0; self.markIn = 0; self.flyAway = 0
                }
                if self.unroll <= 0 {
                    guard await self.markSpring.animate(from: self.markIn, to: 1, spring: out, apply: { [weak self] in self?.markIn = $0 })
                    else { return }
                    try? await Task.sleep(for: .seconds(BubbleTiming.markHold / LaunchConfig.animationSpeed))
                    guard !Task.isCancelled else { return }
                } else {
                    self.markSpring.run(from: self.markIn, to: 1, velocity: 0, spring: out) { [weak self] in self?.markIn = $0 }
                }
                guard await self.unrollSpring.animate(from: self.unroll, to: 1, spring: out, apply: { [weak self] in self?.unroll = $0 })
                else { return }
                self.unroll = 1; self.markIn = 1
            } else if self.unroll >= BubbleMetrics.flyAwayFrom, let g = self.geometry {
                // Spoken: it flies off into the arrow and the title comes back.
                self.flight = g
                guard await self.flySpring.animate(from: self.flyAway, to: 1, spring: fly, apply: { [weak self] in self?.flyAway = $0 })
                else { self.flight = nil; return }
                self.unroll = 0; self.markIn = 0; self.flyAway = 0; self.flight = nil
            } else {
                // Only the mark beside the title: it folds away.
                guard await self.unrollSpring.animate(from: self.unroll, to: 0, spring: back, apply: { [weak self] in self?.unroll = $0 })
                else { return }
                guard await self.markSpring.animate(from: self.markIn, to: 0, spring: back, apply: { [weak self] in self?.markIn = $0 })
                else { return }
                self.unroll = 0; self.markIn = 0
            }
        }
    }

    /// Where it lands now (the overlay writes it as it lays out).
    @ObservationIgnored var geometry: BubbleGeometry?
}

// MARK: - The overlay

/// The arrow, the bubble and its mark, laid over Home (full screen, taking
/// taps only on the arrow and the speaking bubble). Its timers live here:
/// news, the idle reminder, the dwell.
struct MemoryBubbleOverlay: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var bubble: MemoryBubbleController
    var memories: MemoriesPresentation
    var pill: HomeMemoryPill?
    var scheme: CoverScheme
    /// The feed's scroll distance (the arrow fades out over the first 48 pt).
    var scroll: HomeScrollState
    /// Extra cover condition from Home (e.g. Spotify's header pill); Now Playing / Search / path
    /// are read here so opening them never invalidates the whole `HomeView.body`.
    var extraCovered = false
    /// Home being edited: the bubble keeps quiet and the arrow fades over P's first half.
    var edit: HomeEditController

    private var covered: Bool {
        extraCovered || !model.path.isEmpty || model.npExpanded || model.np.mounted || model.searchActive
    }

    private var editing: Bool { edit.isEditing }
    private var editProgress: CGFloat { edit.progress }

    private var hint: CGFloat { min(max(1 - memories.fraction, 0), 1) }

    /// It may only speak where it can be read.
    /// Reads only the boolean `scroll.pastArrowZone` so scrolling within `0...48pt` or `49...3000pt`
    /// never invalidates `MemoryBubbleOverlay.body`.
    private var canSpeak: Bool {
        !covered && !editing && !scroll.pastArrowZone && hint <= 0.01 && scenePhase == .active
    }

    var body: some View {
        // The outer reader keeps the safe area (the status bar's height); the
        // inner one covers the screen, as the arrow sits in the safe area.
        GeometryReader { outer in
            let safeTop = outer.safeAreaInsets.top
            GeometryReader { geo in
                content(geo, safeTop: safeTop)
            }
            .ignoresSafeArea()
        }
        // News: told once Home is up and readable, then remembered for this account.
        .task(id: "\(pill?.scope ?? "")#\(pill?.newsKey ?? "")") { await tellNews() }
        // "不动就出现": quiet, readable and untouched for a fresh 4–5 s pick, it speaks.
        .task(id: pill?.scope ?? "") { await idleLoop() }
        // Said in full, it holds, then flies home on its own.
        .task(id: "\(bubble.turn.reason.map { "\($0)" } ?? "-")#\(bubble.say?.albumId ?? bubble.sayTip?.id ?? "")") { await dwell() }
        .onChange(of: pill, initial: true) { _, p in bubble.pill = p }
        .onChange(of: canSpeak, initial: true) { _, can in
            bubble.canSpeak = can
            if !can { bubble.cue(.outOfReach, pill: pill) }
        }
        .onChange(of: scenePhase) { _, phase in if phase == .background { bubble.backgrounded() } }
        #if DEBUG
        // `-bubbleReset YES`: forget what it has said (QA of the news path).
        .onAppear { if UserDefaults.standard.bool(forKey: "bubbleReset"), let scope = pill?.scope { bubble.seen.markSeen(scope, "") } }
        #endif
        .background(WindowTouchWatcher { point in
            guard !bubble.arrowFrame.contains(point), !bubble.bubbleFrame.contains(point) else { return }
            bubble.touched(pill: pill)
        })
    }

    private func content(_ geo: GeometryProxy, safeTop: CGFloat) -> some View {
        let origin = geo.frame(in: .global).origin
        let layout = place(geo.size, safeTop: safeTop, origin: origin)
        // The island is placed in the window's space: Home can bleed past the screen's sides
        // (iPhone 17e: a 402 pt page 6 pt off each side of 390), so the page's own width and
        // origin are not the screen's.
        let windowWidth = geo.size.width + 2 * min(origin.x, 0)
        let fullWidth = origin.x <= 0.5 && origin.x > -40
        let cutout = IslandCutout.detect(pageWidth: windowWidth, fullWidth: fullWidth, safeTop: safeTop)
        return ZStack(alignment: .topLeading) {
            if bubble.composed {
                if let cutout {
                    islandLayer(cutout, size: CGSize(width: windowWidth, height: geo.size.height))
                        .offset(x: -min(origin.x, 0))
                } else {
                    bubbleLayer(layout, size: geo.size)
                }
            }
            arrow(layout)
        }
        .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
        .onAppear { bubble.geometry = layout.geometry }
        .onChange(of: layout.geometry) { _, g in bubble.geometry = g }
        .onChange(of: cutout, initial: true) { _, c in
            bubble.cutout = c
            bubble.islandRoom = c.map { max(0, $0.grown(pageWidth: windowWidth).maxY + 10 - safeTop) } ?? 0
        }
    }

    // MARK: The island

    private func islandLayer(_ cutout: IslandCutout, size: CGSize) -> some View {
        let dark = CoverScheme.brand(dark: true)
        let grown = cutout.grown(pageWidth: size.width)
        return IslandBubbleLayer(cutout: cutout, t: bubble.islandT, size: size, reduceMotion: reduceMotion) { room in
            BubbleLine(latest: bubble.say, tip: bubble.sayTip, notesOnly: bubble.saidNotesOnly, scheme: dark, room: room)
                .frame(width: room, alignment: .leading)
        } mark: {
            BubbleMark(markIn: bubble.markIn, scheme: dark)
                .rotationEffect(.degrees(360 * Double(bubble.unroll)))
        }
        .overlay(alignment: .topLeading) {
            if bubble.speaking && !editing {
                Color.clear
                    .contentShape(.rect)
                    .frame(width: grown.width, height: grown.height)
                    .offset(x: grown.minX, y: grown.minY)
                    .onTapGesture { tapBubble() }
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { bubble.bubbleFrame = $0 }
                    .onDisappear { bubble.bubbleFrame = .zero }
                    .accessibilityLabel(bubble.sayTip.map { String(localized: "Tip: \($0.shownTitle)") } ?? bubble.say.map { String(localized: "Latest memory: \($0.albumName)") } ?? String(localized: "Memories"))
                    .accessibilityAddTraits(.isButton)
            }
        }
    }

    // MARK: Timers

    private func tellNews() async {
        guard let pill else { return }
        let last = bubble.seen.lastSeen(pill.scope)

        guard HomeMemories.isNews(pill, lastSeen: last) else {
            // A deletion moved the key back: remember the lower one quietly.
            if !pill.newsKey.isEmpty, pill.newsKey != last { bubble.seen.markSeen(pill.scope, pill.newsKey) }
            return
        }
        try? await Task.sleep(for: .seconds(BubbleTiming.newsDelay))
        // Waiting to be readable, it must stay so, untouched, a beat first.
        while !Task.isCancelled {
            // Not over the cold-start bloom (HomeIntro): the mark finishes first.
            if bubble.canSpeak && !HomeIntro.shared.running && Date().timeIntervalSince(bubble.idleSince) > 0.3 { break }
            try? await Task.sleep(for: .milliseconds(100))
        }
        guard !Task.isCancelled else { return }
        bubble.cue(.news, pill: pill)
        bubble.seen.markSeen(pill.scope, pill.newsKey)
    }

    private func idleLoop() async {
        let pinned = UserDefaults.standard.double(forKey: "bubbleIdleSeconds")
        while !Task.isCancelled {
            // While Home's greeting is still up, about 3 s (owner 2026-11-30).
            let wait = pinned > 0 ? pinned : Double.random(in: BubbleTiming.idleRange(greetingUp: bubble.greetingUp))
            while !Task.isCancelled {
                if bubble.speaking || !bubble.canSpeak {
                    try? await Task.sleep(for: .seconds(0.8))
                    continue
                }
                let remaining = wait - Date().timeIntervalSince(bubble.idleSince)
                if remaining <= 0 {
                    bubble.cue(.idleElapsed, pill: bubble.pill)
                    // Gone again, the clock starts over.
                    bubble.resetIdle()
                    break
                }
                try? await Task.sleep(for: .seconds(min(max(remaining, 0.2), 1.0)))
            }
        }
    }

    private func dwell() async {
        guard let reason = bubble.turn.reason else { return }
        while !Task.isCancelled && !bubble.fullySaid { try? await Task.sleep(for: .milliseconds(50)) }
        let hold = reason == .news ? BubbleTiming.newsDwell : Double.random(in: BubbleTiming.chatterDwellRange)
        try? await Task.sleep(for: .seconds(hold))
        guard !Task.isCancelled else { return }
        bubble.cue(.dwellOver, pill: bubble.pill)
    }

    // MARK: Layout

    fileprivate struct Placed: Equatable {
        var arrow: CGPoint
        var geometry: BubbleGeometry
    }

    /// The arrow under the island (or the status bar), the bubble from the title to just past it.
    private func place(_ size: CGSize, safeTop: CGFloat, origin: CGPoint) -> Placed {
        let title = bubble.titleFrame == .zero
            ? CGRect(x: 16, y: safeTop + 12, width: 120, height: 60)
            : bubble.titleFrame.offsetBy(dx: -origin.x, dy: -origin.y)
        let freeEnd = min(bubble.freeEnd - origin.x, size.width - BubbleMetrics.edgeMargin)
        // The Dynamic Island (or a notch) centred on a full-width page: its bottom, approximately.
        let screen = UIScreen.main.bounds.width
        let fullWidth = abs(origin.x) < 1 && abs(size.width - screen) < 1
        let cutoutBottom: CGFloat? = !fullWidth ? nil : safeTop >= 55 ? 48 : safeTop >= 40 ? 31 : nil
        let (x, under) = BubbleLayout.arrowCenterX(cutoutCenterX: cutoutBottom == nil ? nil : size.width / 2,
                                                    pageCentre: size.width / 2, titleLeft: title.minX, freeEnd: freeEnd)
        let y = (under ? cutoutBottom! : safeTop) + BubbleMetrics.arrowBelowCutout + BubbleMetrics.arrowIcon / 2
        return Placed(arrow: CGPoint(x: x, y: y), geometry: BubbleLayout.geometry(titleFrame: title, arrowX: x, arrowCenterY: y))
    }

    // MARK: The arrow

    private func arrow(_ p: Placed) -> some View {
        MemoryBubbleArrowView(
            placed: p,
            bubble: bubble,
            memories: memories,
            pill: pill,
            scheme: scheme,
            scroll: scroll,
            hint: hint,
            editing: editing,
            editProgress: editProgress
        )
    }

    // MARK: The bubble

    private func bubbleLayer(_ p: Placed, size: CGSize) -> some View {
        let g = bubble.flight ?? p.geometry
        let s = bubble.unroll
        let body = g.body(at: s)
        let fill = bubble.say.map { scheme.surfaceContainerHigh.mix(with: BackdropColors($0.album.palette).base, by: 0.30, in: .perceptual) }
            ?? scheme.surfaceContainerHigh
        let fly = bubble.flyAway
        let inset = BubbleMetrics.lineInset(tip: bubble.sayTip != nil)
        let markHalf = BubbleMetrics.markSize / 2
        let markAt = CGPoint(x: lerpf(g.markStart.x, g.markEnd.x, s) - (1 - bubble.markIn) * BubbleMetrics.markSqueeze,
                             y: lerpf(g.markStart.y, g.markEnd.y, s))
        return ZStack(alignment: .topLeading) {
            // The surface: the body at the unroll.
            Canvas { gc, _ in
                gc.opacity = Double(smoothstep(0.04, 0.3, s))
                // Without a cutout to come out of, just a capsule (51: "形状只要一个胶囊就行"),
                // no tail up to the arrow.
                gc.fill(BubbleOutline(body: body, radius: body.height / 2, tailX: nil).path(in: .zero), with: .color(fill))
            }
            .frame(width: size.width, height: size.height)
            BubbleLine(latest: bubble.say, tip: bubble.sayTip, notesOnly: bubble.saidNotesOnly, scheme: scheme,
                       room: max(0, g.body.width - inset - BubbleMetrics.trail))
                .frame(width: max(0, g.body.width - inset - BubbleMetrics.trail), alignment: .leading)
                .frame(height: g.body.height)
                .offset(x: g.body.minX + inset, y: g.body.minY)
                .opacity(Double(smoothstep(0.55, 0.95, s)))
                // Never past the body's right end as it unrolls.
                .mask(alignment: .topLeading) {
                    Rectangle().frame(width: max(0, body.maxX), height: size.height)
                }
            BubbleMark(markIn: bubble.markIn, scheme: scheme)
                .frame(width: BubbleMetrics.markSize, height: BubbleMetrics.markSize)
                .rotationEffect(.degrees(360 * Double(s)))
                .opacity(Double(smoothstep(0.1, 0.35, bubble.markIn)))
                .offset(x: markAt.x - markHalf, y: markAt.y - markHalf)
        }
        .frame(width: size.width, height: size.height, alignment: .topLeading)
        // Flying away: shrinks about the tail's tip, lifts and fades.
        .scaleEffect(1 - BubbleMetrics.flyShrink * fly, anchor: UnitPoint(x: g.tailX / max(size.width, 1), y: g.tailTop / max(size.height, 1)))
        .offset(y: -BubbleMetrics.flyLift * fly)
        .opacity(Double(BubbleLayout.flightAlpha(fly)))
        .allowsHitTesting(false)
        .overlay(alignment: .topLeading) {
            // The tap target: the speaking body (and the mark on its corner).
            if bubble.speaking && !editing {
                Color.clear
                    .contentShape(.rect)
                    .frame(width: g.body.width, height: g.body.maxY - g.tailTop)
                    .offset(x: g.body.minX, y: g.tailTop)
                    .onTapGesture { tapBubble() }
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { bubble.bubbleFrame = $0 }
                    .onDisappear { bubble.bubbleFrame = .zero }
                    .accessibilityLabel(bubble.sayTip.map { String(localized: "Tip: \($0.shownTitle)") } ?? bubble.say.map { String(localized: "Latest memory: \($0.albumName)") } ?? String(localized: "Memories"))
                    .accessibilityAddTraits(.isButton)
            }
        }
    }

    private func tapBubble() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        // A tip opens on its own page, where it can be read in full and marked read (Android TipActivity).
        if let tip = bubble.sayTip {
            bubble.cue(.touch, pill: pill)
            model.open(.tip(tip.id))
            return
        }
        let focus = bubble.say?.albumId ?? pill?.latest?.albumId
        bubble.cue(.touch, pill: pill)
        memories.open(focus: focus)
    }
}

/// Leaf arrow view that observes `scroll.arrowScrolled` (clamped to `0...49pt`) so scrolling Home
/// never invalidates `MemoryBubbleOverlay`, its `GeometryReader`, or `IslandCutout` detection.
private struct MemoryBubbleArrowView: View {
    var placed: MemoryBubbleOverlay.Placed
    var bubble: MemoryBubbleController
    var memories: MemoriesPresentation
    var pill: HomeMemoryPill?
    var scheme: CoverScheme
    var scroll: HomeScrollState
    var hint: CGFloat
    var editing: Bool
    var editProgress: CGFloat

    var body: some View {
        let fade = min(max(1 - scroll.arrowScrolled / BubbleMetrics.arrowScrollFade, 0), 1)
        let speakingInk = bubble.unroll * (1 - BubbleLayout.arrowHomecoming(bubble.flyAway))
        let rest = 0.62 + 0.38 * max(hint, min(max(speakingInk, 0), 1))
        var at = placed.arrow
        if let f = bubble.flight {
            let left = CGPoint(x: f.tailX, y: f.tailTop + BubbleMetrics.tipAboveChevron)
            let h = BubbleLayout.arrowHomecoming(bubble.flyAway)
            at = CGPoint(x: lerpf(left.x, placed.arrow.x, h), y: lerpf(left.y, placed.arrow.y, h))
        }
        let enabled = fade > 0 && !editing
        let t = BubbleMetrics.arrowTouch
        let frame = CGRect(x: at.x - t / 2, y: at.y - t / 2, width: t, height: t)
        let editFade: CGFloat = 1 - smoothstep(0, 0.5, editProgress)
        let islandFade: CGFloat = 1 - smoothstep(0, 0.3, bubble.islandT)
        let alpha = Double(rest * fade * editFade * islandFade)
        return YoinIcon("chevron_down", size: BubbleMetrics.arrowIcon)
            .foregroundStyle(scheme.onSurfaceVariant)
            .offset(y: hint * BubbleMetrics.arrowPullNudge + bubble.islandPush)
            .opacity(alpha)
            .frame(width: t, height: t)
            .contentShape(.rect)
            .pointerHighlight()
            .onTapGesture {
                guard enabled else { return }
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                bubble.cue(.touch, pill: pill)
                memories.open()
            }
            .allowsHitTesting(enabled)
            .accessibilityLabel("Memories")
            .accessibilityAddTraits(.isButton)
            .accessibilityHidden(!enabled)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { bubble.arrowFrame = $0 }
            .position(x: frame.midX, y: frame.midY)
    }
}

/// What the bubble says: the memory's cover and album; with room, when it was
/// written, and its own title over the album (Android BubbleMemoryLine).
private struct BubbleLine: View {
    var latest: HomeMemoryPill.Latest?
    /// A tip instead of a memory: its symbol in a round tile where the cover sits, and its title.
    var tip: Tip?
    var notesOnly: Bool
    var scheme: CoverScheme
    var room: CGFloat

    /// The album, scrolling rather than ending in "…" (YOI-71, Android BubbleMemoryLine's MarqueeText).
    private func bubbleAlbum(_ name: String) -> some View {
        HomeCardTitle(text: name, size: Tokens.type.titleMedium.size.cg,
                      lineHeight: Tokens.type.titleMedium.lineHeight.cg,
                      font: .gsf(Tokens.type.titleMedium.size.cg, .semibold),
                      tracking: Tokens.type.titleMedium.letterSpacing.cg, color: scheme.onSurface)
    }

    var body: some View {
        HStack(spacing: BubbleMetrics.coverTitleGap) {
            if let tip {
                YoinIcon(tip.icon, size: 22)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: BubbleMetrics.coverSize, height: BubbleMetrics.coverSize)
                    .background(scheme.secondaryContainer, in: .circle)
                Text(tip.shownTitle).homeType(Tokens.type.titleMedium, .semibold).foregroundStyle(scheme.onSurface)
                    .lineLimit(1)
            } else if let latest {
                CoverArt(palette: latest.album.palette, cornerRadius: Tokens.shape.THUMB.cg, seed: latest.album.seed)
                    .frame(width: BubbleMetrics.coverSize, height: BubbleMetrics.coverSize)
                let wide = room - BubbleMetrics.coverSize - BubbleMetrics.coverTitleGap >= BubbleMetrics.saysMoreFrom
                let ago = latest.writtenAt.map { HomeHistory.timeAgo($0, now: Int64(Date().timeIntervalSince1970 * 1000)) }
                ViewThatFits(in: .horizontal) {
                    if wide, let title = latest.memoryTitle {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(title).homeType(Tokens.type.titleMedium, .semibold).foregroundStyle(scheme.onSurface)
                            HStack(spacing: BubbleMetrics.agoGap) {
                                Text(latest.albumName).homeType(Tokens.type.bodyMedium).foregroundStyle(scheme.onSurfaceVariant)
                                if let ago { Text(ago).homeType(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant) }
                            }
                        }
                        .fixedSize()
                    }
                    if wide, let ago {
                        VStack(alignment: .leading, spacing: 0) {
                            bubbleAlbum(latest.albumName)
                            Text(ago).homeType(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                        }
                    }
                    bubbleAlbum(latest.albumName)
                }
            } else if notesOnly {
                Text("Memories").homeType(Tokens.type.titleMedium, .semibold).foregroundStyle(scheme.onSurfaceVariant)
                    .padding(.leading, BubbleMetrics.coverTitleGap)
            }
        }
        .frame(maxHeight: .infinity)
    }
}

/// The Yoin mark that says it: its arms bloom open on [markIn], one beat apart
/// (scale about the hub, a −80° turn unwinding), launcher colours.
private struct BubbleMark: View {
    var markIn: CGFloat
    var scheme: CoverScheme

    var body: some View {
        let colors = [scheme.tertiary, scheme.primary, scheme.secondary]
        Canvas { gc, size in
            let s = min(size.width, size.height) / YoinMarkPaths.viewBox
            gc.scaleBy(x: s, y: s)
            let hub = YoinMarkPaths.hub
            for i in 0..<3 {
                let p = BubbleLayout.armProgress(markIn, arm: i)
                guard p > 0.001 else { continue }
                var g = gc
                g.translateBy(x: hub.x, y: hub.y)
                g.rotate(by: .degrees(Double((1 - p) * -80)))
                g.scaleBy(x: p, y: p)
                g.translateBy(x: -hub.x, y: -hub.y)
                let a = YoinMarkPaths.arms[i]
                g.fill(a.fill, with: .color(colors[i]))
                if a.lineWidth > 0 {
                    g.stroke(a.line, with: .color(.white), style: StrokeStyle(lineWidth: a.lineWidth, lineCap: .round))
                } else {
                    g.fill(a.line, with: .color(.white))
                }
            }
        }
    }
}

/// The header title through the bubble: it steps right for the mark and
/// gives way as the bubble unrolls (Android `memoryBubbleTitle`). Its own
/// view, so a frame of the bubble re-renders the title only.
struct BubbleTitleShift: ViewModifier {
    var bubble: MemoryBubbleController

    func body(content: Content) -> some View {
        // Out of the island, the title stays put (Home steps down for the island instead).
        let stay = bubble.cutout == nil ? 1 - bubble.flyAway : 0
        content
            .offset(x: (BubbleMetrics.markSize + BubbleMetrics.markTitleGap) * bubble.markIn * stay)
            .opacity(Double(1 - smoothstep(0, 0.45, bubble.unroll) * stay))
    }
}

/// Every touch that starts anywhere in the window (the bar's too), reported
/// without taking it: a recognizer that never claims a touch.
struct WindowTouchWatcher: UIViewRepresentable {
    var onTouch: (CGPoint) -> Void

    func makeUIView(context: Context) -> WatcherView { WatcherView(onTouch: onTouch) }
    func updateUIView(_ uiView: WatcherView, context: Context) { uiView.onTouch = onTouch }

    final class WatcherView: UIView {
        var onTouch: (CGPoint) -> Void
        private var recognizer: TouchDownRecognizer?

        init(onTouch: @escaping (CGPoint) -> Void) {
            self.onTouch = onTouch
            super.init(frame: .zero)
            isUserInteractionEnabled = false
        }

        required init?(coder: NSCoder) { fatalError() }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let r = recognizer { r.view?.removeGestureRecognizer(r) }
            recognizer = nil
            guard let window else { return }
            let r = TouchDownRecognizer { [weak self] p in self?.onTouch(p) }
            window.addGestureRecognizer(r)
            recognizer = r
        }
    }

    final class TouchDownRecognizer: UIGestureRecognizer, UIGestureRecognizerDelegate {
        let report: (CGPoint) -> Void

        init(report: @escaping (CGPoint) -> Void) {
            self.report = report
            super.init(target: nil, action: nil)
            cancelsTouchesInView = false
            delaysTouchesBegan = false
            delaysTouchesEnded = false
            delegate = self
        }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            if let t = touches.first, let w = view { report(t.location(in: w)) }
            state = .failed
        }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }
}
