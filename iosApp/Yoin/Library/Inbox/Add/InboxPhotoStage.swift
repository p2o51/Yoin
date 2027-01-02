import SwiftUI

/// Where the brackets are: their middle from the stage's, their size, their tilt in degrees.
struct InboxBracketPose: Equatable {
    var x: CGFloat
    var y: CGFloat
    var w: CGFloat
    var h: CGFloat
    var tilt: CGFloat = 0

    static let air: CGFloat = 32

    /// Around [corners] (0…1 across a stage of [size]): a little air, never more than an eighth turned.
    static func around(_ corners: [CGPoint], _ size: CGSize) -> InboxBracketPose? {
        guard corners.count == 4 else { return nil }
        let at = corners.map { CGPoint(x: $0.x * size.width, y: $0.y * size.height) }
        let mx = at.map(\.x).reduce(0, +) / 4, my = at.map(\.y).reduce(0, +) / 4
        let across = CGPoint(x: (at[1].x - at[0].x + at[2].x - at[3].x) / 2, y: (at[1].y - at[0].y + at[2].y - at[3].y) / 2)
        let down = CGPoint(x: (at[3].x - at[0].x + at[2].x - at[1].x) / 2, y: (at[3].y - at[0].y + at[2].y - at[1].y) / 2)
        var tilt = atan2(across.y, across.x) * 180 / .pi
        var w = hypot(across.x, across.y), h = hypot(down.x, down.y)
        while tilt > 45 || tilt < -45 {
            tilt += tilt > 0 ? -90 : 90
            swap(&w, &h)
        }
        return InboxBracketPose(x: mx - size.width / 2, y: my - size.height / 2, w: w + air, h: h + air, tilt: tilt)
    }
}

/// What 拍照 grows into: the camera, then the photo taken there (or the picture picked). Four corners rest on it, take hold
/// of a code, and look the photo over while its songs are looked for (Android InboxPhotoStage).
struct InboxPhotoStage: View {
    var state: AddPanelState
    var key: AddKey
    var finder: InboxFinderState
    var live: Bool
    var shot: InboxShot?
    var looking: Bool
    /// The photo is somewhere else: on the results page, or on its way to the wall.
    var away: InboxPhotoAway
    var onSight: (InboxPictureCode?) -> Void

    @State private var held: InboxSighting?
    @State private var pose = InboxBracketPose(x: 0, y: 0, w: 190, h: 190)
    @State private var flash: Double = 0
    @State private var arrived = false

    /// A code has to stay this long before the brackets take it, and be gone this long before they let go.
    private static let hold: Duration = .milliseconds(160), letGo: Duration = .milliseconds(500)
    /// Where the brackets go while a photo is looked at, across the stage: x, y, side.
    private static let wander: [(CGFloat, CGFloat, CGFloat)] = [
        (-0.2, -0.2, 0.42), (0.2, -0.06, 0.36), (-0.12, 0.2, 0.46), (0.16, 0.14, 0.4), (0, 0, 0.62),
    ]

    private var size: CGSize { CGSize(width: state.stageSize.width, height: max(state.tall, 1)) }
    private var idle: InboxBracketPose { InboxBracketPose(x: 0, y: 0, w: size.width * 0.46, h: size.width * 0.46) }
    private var locked: InboxBracketPose? { live ? held.flatMap { InboxBracketPose.around($0.corners, size) } : nil }
    private var seenCode: InboxPictureCode? { finder.sighting?.code }

    private func spring(_ s: Animation) -> Animation? { state.reduced ? nil : s }

    var body: some View {
        let shows = live || (shot != nil && !arrived)
        ZStack {
            // Until the first real frame, the key's own colour.
            if shows, let source = finder.source {
                source.view
                    .opacity(finder.lit ? 1 : 0)
                    .animation(Yoin.effects, value: finder.lit)
                    .accessibilityElement()
                    .accessibilityLabel(InboxAddCopy.viewfinder)
                    .accessibilityIdentifier("inbox-viewfinder")
                    .accessibilityHidden(finder.still)
            }
            if let shot {
                Color.clear
                    .overlay { Image(uiImage: shot.picture.image).resizable().scaledToFill() }
                    .clipped()
                    .modifier(InboxPhotoThere(away: away, arrived: arrived))
                    .onAppear { withAnimation(Yoin.effects) { arrived = true } }
                    .accessibilityElement()
                    .accessibilityLabel(InboxImageCopy.photo)
                    .accessibilityHidden(away.page)
            }
            Color.white.opacity(flash).allowsHitTesting(false)
            brackets
        }
        .frame(width: size.width, height: size.height)
        .modifier(InboxReveal(state: state, key: key, size: size))
        .onChange(of: finder.taking) { _, taking in
            guard taking, !state.reduced else { return }
            flash = 0.9
            withAnimation(Yoin.slowEffects) { flash = 0 }
        }
        .onChange(of: shot?.picture.id) { arrived = false }
        // The code held: seen for a moment, let go once gone for a moment.
        .task(id: SightKey(code: seenCode, live: live)) {
            guard live, seenCode != held?.code else { return }
            try? await Task.sleep(for: seenCode == nil ? Self.letGo : Self.hold)
            guard !Task.isCancelled else { return }
            held = finder.sighting
            if held != nil { AddHaptics.tick() }
            onSight(held?.code)
        }
        .onChange(of: finder.sighting) { _, seen in if live, let seen, seen.code == held?.code { held = seen } }
        .onChange(of: live) { _, live in if !live { held = nil } }
        .onChange(of: locked ?? idle, initial: true) { _, next in
            if !looking { withAnimation(spring(Yoin.spatial)) { pose = next } }
        }
        .task(id: looking) {
            guard looking else { return withAnimation(spring(Yoin.spatial)) { pose = locked ?? idle } }
            var i = 0
            while !Task.isCancelled, !state.reduced {
                let (x, y, side) = Self.wander[i % Self.wander.count]
                i += 1
                let w = size.width
                withAnimation(Yoin.spatial) {
                    pose = InboxBracketPose(x: x * w, y: y * state.stageSize.height, w: side * w, h: side * w)
                }
                try? await Task.sleep(for: .milliseconds(Int(460 / LaunchConfig.animationSpeed)))
            }
        }
    }

    private struct SightKey: Equatable {
        var code: InboxPictureCode?
        var live: Bool
    }

    private var brackets: some View {
        let on: CGFloat = locked != nil ? 1 : 0
        let tide = if case .tide = held?.code { locked != nil } else { false }
        let there = addRamp(0.6, 1, state.now.moment.grow[key.rawValue])
        return InboxBrackets(pose: pose, hold: on)
            .stroke(tide ? Color(red: 0x26 / 255, green: 0x31 / 255, blue: 0x66 / 255) : .white, style: StrokeStyle(lineWidth: 4, lineCap: .round))
            .animation(spring(Yoin.spatialFast), value: on)
            .animation(Yoin.effects, value: tide)
            .opacity(live || looking ? (on == 1 ? 1 : 0.85) : 0)
            .animation(Yoin.effects, value: live || looking)
            .opacity(there)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// Only the photo reads whether it has left: that changes with the frames.
private struct InboxPhotoThere: ViewModifier {
    var away: InboxPhotoAway
    var arrived: Bool
    func body(content: Content) -> some View { content.opacity(away.now || !arrived ? 0 : 1) }
}

/// The stage opens as a circle out of the key's middle.
private struct InboxReveal: ViewModifier {
    var state: AddPanelState
    var key: AddKey
    var size: CGSize

    func body(content: Content) -> some View {
        let e = state.now.moment.grow[key.rawValue]
        let whole = hypot(size.width, size.height) / 2 + 28
        let r = e > 0.98 || state.reduced ? whole : addMix(12, whole, max(e, 0)) * addRamp(0, 0.12, e)
        content.clipShape(InboxCircle(radius: r))
    }
}

private struct InboxCircle: Shape {
    var radius: CGFloat
    func path(in rect: CGRect) -> Path {
        Path(ellipseIn: CGRect(x: rect.midX - radius, y: rect.midY - radius, width: radius * 2, height: radius * 2))
    }
}

/// Four rounded corners, no box between them.
struct InboxBrackets: Shape {
    var pose: InboxBracketPose
    /// 0: at rest; 1: holding something, tighter.
    var hold: CGFloat

    typealias Four = AnimatablePair<AnimatablePair<CGFloat, CGFloat>, AnimatablePair<CGFloat, CGFloat>>
    var animatableData: AnimatablePair<Four, AnimatablePair<CGFloat, CGFloat>> {
        get { .init(.init(.init(pose.x, pose.y), .init(pose.w, pose.h)), .init(pose.tilt, hold)) }
        set {
            pose = InboxBracketPose(x: newValue.first.first.first, y: newValue.first.first.second, w: newValue.first.second.first,
                                    h: newValue.first.second.second, tilt: newValue.second.first)
            hold = newValue.second.second
        }
    }

    func path(in rect: CGRect) -> Path {
        let t = addUnit(hold)
        let w = max(pose.w, 1) / 2, h = max(pose.h, 1) / 2
        let r = min(addMix(30, 16, t), min(w, h)), leg = addMix(10, 6, t)
        var path = Path()
        for i in [CGFloat(-1), 1] {
            for j in [CGFloat(-1), 1] {
                path.move(to: CGPoint(x: i * w, y: j * (h - r - leg)))
                path.addLine(to: CGPoint(x: i * w, y: j * (h - r)))
                path.addArc(tangent1End: CGPoint(x: i * w, y: j * h), tangent2End: CGPoint(x: i * (w - r), y: j * h), radius: r)
                path.addLine(to: CGPoint(x: i * (w - r - leg), y: j * h))
            }
        }
        return path.applying(CGAffineTransform(rotationAngle: pose.tilt * .pi / 180)
            .concatenating(CGAffineTransform(translationX: rect.midX + pose.x, y: rect.midY + pose.y)))
    }
}

/// The shutter: a ring that takes a photo. Once the viewfinder holds something it knows, the ring is that album's cover, its
/// name comes beside it, and the same press adds it (Android InboxShutter).
struct InboxShutter: View {
    var state: AddPanelState
    var sight: InboxSight
    var enabled: Bool
    var onTake: () -> Void
    var onAct: () -> Void
    @Environment(\.addColors) private var colors
    @Environment(\.dynamicTypeSize) private var typeSize
    /// Kept while the bar draws back together.
    @State private var last: InboxHit?
    @State private var lastFailed = false

    private var hit: InboxHit? { if case .found(_, let hit) = sight { hit } else { nil } }
    private var failed: Bool { if case .failed = sight { true } else { false } }
    private var looking: Bool { if case .looking = sight { true } else { false } }

    var body: some View {
        let now = state.now, a = now.moment.act
        let acts = hit != nil || failed
        let shownHit = hit ?? (failed ? nil : last)
        let shownFailed = failed || (hit == nil && lastFailed)
        let name = hit.map { "\(InboxCopy.sheetAdd) \($0.title)" } ?? (failed ? InboxRecognizeCopy.retry : InboxAddCopy.takePhoto)
        Button {
            state.tap {
                AddHaptics.tick()
                if acts { onAct() } else { onTake() }
            }
        } label: {
            // Over the bar whatever its width: what doesn't fit yet is cut, never pushed aside.
            Color.clear
                .overlay(alignment: .leading) {
                    ring(a, shownHit)
                        .offset(x: addMix((state.frame?.bar.w ?? AddPanelMetrics.button) / 2, 34, a) - 24)
                }
                .overlay(alignment: .trailing) {
                    HStack(spacing: 0) {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(shownHit?.title ?? (shownFailed ? InboxAddCopy.offline : ""))
                                .yoinRole(Tokens.type.titleSmall)
                                .foregroundStyle(colors.onButton)
                                .lineLimit(shownHit == nil ? 2 : 1)
                            if let line = shownHit?.line, !line.isEmpty, typeSize < .accessibility2 {
                                Text(line).yoinRole(Tokens.type.bodySmall).foregroundStyle(colors.onButton.opacity(0.78)).lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        YoinIcon(shownFailed ? "refresh" : "add", size: 24)
                            .foregroundStyle(colors.scheme.onPrimary)
                            .frame(width: 48, height: 48)
                            .background(colors.scheme.primary, in: .circle)
                            .scaleEffect(addMix(0.4, 1, a))
                            .padding(.trailing, 8)
                    }
                    .padding(.leading, shownHit != nil ? 66 : 24)
                    .opacity(addRamp(0.4, 0.9, a))
                }
        }
        .buttonStyle(AddPressStyle { state.pressShutter($0) })
        .opacity(addRamp(0.2, 0.7, now.moment.shutter) * (1 - addRamp(0, 0.4, now.split)))
        .allowsHitTesting(enabled)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(name)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { if acts { onAct() } else { onTake() } }
        .accessibilityIdentifier("inbox-shutter")
        .accessibilityHidden(!enabled)
        .onChange(of: sight) { _, next in
            switch next {
            case .found(_, let hit): (last, lastFailed) = (hit, false)
            case .failed: (last, lastFailed) = (nil, true)
            default: break
            }
            if acts { AccessibilityNotification.Announcement(name).post() }
        }
    }

    private func ring(_ a: CGFloat, _ shown: InboxHit?) -> some View {
        let t = addUnit(a)
        let line = 4 * (1 - t) * (looking ? 0.25 : 1)
        return ZStack {
            RoundedRectangle(cornerRadius: addMix(24, 8, t))
                .strokeBorder(colors.onButton, lineWidth: line)
                .opacity(line < 0.1 ? 0 : 1)
            AddLoader(size: 26, color: colors.onButton)
                .scaleEffect(looking ? 1 : 0.001)
            if let shown {
                InboxFoundCover(kind: shown.kind, palette: shown.palette, corner: 8)
                    .scaleEffect(max(min(a, 1.1), 0.001))
                    .opacity(state.taken == shown.key ? 0 : 1)
                    .addFlightStart(state, shown.key)
            }
        }
        .animation(state.reduced ? nil : Yoin.spatialFast, value: looking)
        .frame(width: 48, height: 48)
        .scaleEffect(addMix(1, 40 / 48, a) * addMix(0.3, 1, addUnit(state.now.moment.shutter)))
    }
}

/// A found cover as the panel draws it: a small-cornered square, an artist's round.
struct InboxFoundCover: View {
    var kind: InboxKind
    var palette: CoverPalette
    var corner: CGFloat = 8

    var body: some View {
        Color.clear
            .overlay { CoverArt(palette: palette, cornerRadius: 0) }
            .clipShape(kind == .artist ? AnyShape(Circle()) : AnyShape(.rect(cornerRadius: corner)))
            .accessibilityHidden(true)
    }
}
