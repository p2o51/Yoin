import SwiftUI
import YoinShared

/// What an opened piece can do, besides leaving.
struct InboxCardActions {
    var play: (_ id: String) -> Void
    var playOn: (_ id: String, _ profileId: String) -> Void
    var research: (_ id: String, _ profileId: String) -> Void
    var addTo: (_ id: String, _ profileId: String) -> Void
    var openInYoin: (InboxEntry) -> Void
    /// What an entry's own audio offers.
    var original: InboxOriginalActions
    var leave: (InboxWallNode, Int) -> Void
}

/// The layer the card lies on: its [size], what the top bars take ([top]) and where the page's own bar begins
/// ([bottom]). [middle] is where the card's own middle rests; nil on a phone, where it lies at the bottom.
struct InboxCardRoom: Equatable {
    var size: CGSize
    var top: CGFloat
    var bottom: CGFloat
    var middle: CGPoint?

    /// From this wide on, an opened piece lies in the middle of the window; narrower, at the bottom (Android #60358b735).
    static let inTheMiddle: CGFloat = 600
}

/// Where the card's parts rest, in the layer (Android cardPlaces).
struct InboxCardPlaces: Equatable {
    var ground: CGRect
    var cover: CGRect
    var small: CGRect
    var words: CGRect
    var smallWords: CGRect
    var keysTop: CGFloat
    var keysWidth: CGFloat
    var rtl: Bool

    static let width: CGFloat = 404
    static let inset: CGFloat = 8
    static let corner: CGFloat = 40
    static let key: CGFloat = 64
    static let gap: CGFloat = 4
    static let smallCover: CGFloat = 72
    static let smallCoverCorner: CGFloat = 16

    init(_ room: InboxCardRoom, text: CGFloat, rtl: Bool) {
        let inset = Self.inset, air: CGFloat = 16, pad: CGFloat = 16
        let width = min(room.size.width - 2 * inset, Self.width)
        let keys = Self.key + inset
        let most = room.middle.map { 2 * (min($0.y - room.top, room.bottom - $0.y) - air) } ?? (room.bottom - room.top - air)
        // The picture fills the card's top, from edge to edge; in a short window it is a strip of itself.
        let picture = max(min(140, width), min(width, most - keys - text))
        let height = picture + text + keys
        let left = min(max((room.middle?.x ?? room.size.width / 2) - width / 2, inset), max(inset, room.size.width - inset - width))
        let top = room.middle.map { $0.y - height / 2 } ?? (room.bottom - height)
        let small = Self.smallCover
        let smallLeft = rtl ? left + width - 2 * inset - small : left + 2 * inset
        ground = CGRect(x: left, y: top, width: width, height: height)
        cover = CGRect(x: left, y: top, width: width, height: picture)
        self.small = CGRect(x: smallLeft, y: top + 2 * inset, width: small, height: small)
        words = CGRect(x: left + inset + pad, y: top + picture, width: width - 2 * (inset + pad), height: text)
        let from = rtl ? left + inset + pad : smallLeft + small + pad
        let to = rtl ? smallLeft - pad : left + width - inset - pad
        smallWords = CGRect(x: from, y: top + 2 * inset, width: max(1, to - from), height: small)
        keysTop = top + height - keys
        keysWidth = width - 2 * inset
        self.rtl = rtl
    }
}

private func mix(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }
private func mix(_ a: CGRect, _ b: CGRect, _ t: CGFloat) -> CGRect {
    CGRect(x: mix(a.minX, b.minX, t), y: mix(a.minY, b.minY, t), width: mix(a.width, b.width, t), height: mix(a.height, b.height, t))
}
private func step(_ from: CGFloat, _ to: CGFloat, _ x: CGFloat) -> CGFloat {
    let t = min(1, max(0, (x - from) / (to - from)))
    return t * t * (3 - 2 * t)
}

/// Where each part of an opened piece is now: between its place on the wall, wherever that is by now, and the card.
@MainActor
private struct InboxCardMotion {
    let card: InboxCard
    let stage: InboxStage
    let places: InboxCardPlaces
    let room: InboxCardRoom
    /// The layer's own corner on the screen.
    let origin: CGPoint
    /// The lines as they are set: the card's and the wall's.
    let titleLine: CGFloat, bylineLine: CGFloat, wallTitleLine: CGFloat, wallBylineLine: CGFloat
    let hasMore: Bool

    private var node: InboxWallNode { card.node }

    var fromGround: CGRect { stage.square(node).offsetBy(dx: -origin.x, dy: -origin.y) }
    var fromCover: CGRect {
        let square = fromGround
        let mid = InboxPictureSpot.middle(node.piece, rtl: places.rtl)
        let side = square.width * InboxPictureSpot.share(node.piece)
        return CGRect(x: square.minX + square.width * mid.x - side / 2, y: square.minY + square.height * mid.y - side / 2,
                      width: side, height: side)
    }

    var slack: CGFloat { card.slack.value * card.more.value }
    /// In the middle, the other side's height is taken off both ends: the card stays there.
    var dropped: CGFloat { card.pull.value - (room.middle == nil ? 0 : slack / 2) }
    var groundRest: CGRect {
        let g = places.ground
        return CGRect(x: g.minX, y: g.minY + slack + dropped, width: g.width, height: max(1, g.height - slack))
    }
    var ground: CGRect { mix(fromGround, groundRest, card.open.value) }

    var cover: CGRect {
        let small = places.small.offsetBy(dx: 0, dy: card.slack.value)
        let large = mix(places.cover, small, card.more.value).offsetBy(dx: 0, dy: dropped)
        return mix(fromCover, large, card.cover.value)
    }
    /// The cover's corners, above and below.
    var coverCorners: (CGFloat, CGFloat) {
        let small = InboxCardPlaces.smallCoverCorner
        let from = node.piece.kind == .artist ? fromCover.width / 2 : InboxPictureSpot.coverCorner
        // Large, the picture is the card's top: its corners there, square against the words.
        return (mix(from, mix(InboxCardPlaces.corner, small, card.more.value), card.cover.value),
                mix(from, mix(0, small, card.more.value), card.cover.value))
    }

    private var wordsHome: CGRect { mix(places.words, places.smallWords.offsetBy(dx: 0, dy: card.slack.value), card.more.value) }

    /// One of the two lines: its top left, its scale and the width it has at that scale.
    func words(_ line: Int) -> (at: CGPoint, scale: CGFloat, width: CGFloat) {
        let t = card.text.value
        var rest = wordsHome
        let spare: CGFloat = hasMore ? 56 : 0
        rest = CGRect(x: rest.minX + (places.rtl ? spare : 0), y: rest.minY, width: max(1, rest.width - spare), height: rest.height)
        let block = titleLine + bylineLine + 4
        let top = rest.minY + dropped + (rest.height - block) / 2 + (line == 0 ? 0 : titleLine + 4)
        let square = fromGround
        let size = InboxWordsScale.of(node.big.value)
        let ratio = line == 0 ? Self.titleRatio : Self.bylineRatio
        let own = line == 0 ? wallTitleLine : wallBylineLine
        let above = line == 0 ? 0 : wallTitleLine * size
        let mine = line == 0 ? titleLine : bylineLine
        let from = square.maxY + InboxWallMetrics.wordsGap + above + (own * size - mine * ratio * size) / 2
        return (CGPoint(x: mix(square.minX, rest.minX, t), y: mix(from, top, t)), mix(ratio * size, 1, t),
                max(1, mix(square.width / (ratio * size), rest.width, min(1, max(0, t)))))
    }

    static let titleRatio = Tokens.type.titleSmall.size.cg / Tokens.type.titleLarge.size.cg
    static let bylineRatio = Tokens.type.bodySmall.size.cg / Tokens.type.bodyLarge.size.cg

    /// How much of a line's ink the ground under it has given it.
    func inked(_ line: Int) -> CGFloat {
        let top = words(line).at.y
        return step(top + 2, top + 22, ground.maxY)
    }

    /// The way to the other side keeps to the card's own edge while that is still on its way.
    var moreKey: (at: CGPoint, alpha: CGFloat) {
        let rest = wordsHome
        let t = card.text.value
        let g = ground, home = groundRest
        let side: CGFloat = 48
        let x = places.rtl ? rest.minX - 12 + g.minX - home.minX : rest.maxX - side + 12 + g.maxX - home.maxX
        let y = rest.minY + dropped + (rest.height - side) / 2 + (1 - t) * 16 + g.maxY - home.maxY
        return (CGPoint(x: x, y: y), step(0.5, 1, min(t, card.open.value)))
    }

    /// Where the card's other side lies.
    var other: CGRect {
        let gap: CGFloat = 8
        let end = places.keysTop - gap
        let top = min(places.small.maxY + gap + card.slack.value, end)
        let lifted = ground.minY - groundRest.minY + dropped
        return CGRect(x: places.ground.minX, y: top + lifted + (1 - card.more.value) * gap * 3, width: places.ground.width,
                      height: max(0, end - top))
    }
}

/// An opened piece (Android InboxCard.kt): the shape behind its cover grows into the card, the cover grows on it, and
/// its words go along; it goes back the same way. A pull down closes it, a tap beside it and back too.
struct InboxCardView: View {
    var card: InboxCard
    var stage: InboxStage
    var room: InboxCardRoom
    var origin: CGPoint
    var scheme: CoverScheme
    /// What the list says of it now; nil once it has gone from there.
    var piece: InboxPiece?
    var now: Date
    var actions: InboxCardActions

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.layoutDirection) private var direction
    @ScaledMetric(relativeTo: .body) private var titleLine = Tokens.type.titleLarge.lineHeight.cg
    @ScaledMetric(relativeTo: .body) private var bylineLine = Tokens.type.bodyLarge.lineHeight.cg
    @ScaledMetric(relativeTo: .body) private var wallTitleLine = Tokens.type.titleSmall.lineHeight.cg
    @ScaledMetric(relativeTo: .body) private var wallBylineLine = Tokens.type.bodySmall.lineHeight.cg
    @State private var otherTall: CGFloat = 0

    private var shown: InboxPiece { piece ?? card.node.piece }

    var body: some View {
        let shown = shown
        let row = shown.row
        let ground = InboxGround(shown, scheme: scheme, dark: colorScheme == .dark)
        let hasMore = !row.accounts.isEmpty || row.original != nil
        let places = InboxCardPlaces(room, text: max(88, titleLine + bylineLine + 32), rtl: direction == .rightToLeft)
        let motion = InboxCardMotion(card: card, stage: stage, places: places, room: room, origin: origin,
                                     titleLine: titleLine, bylineLine: bylineLine, wallTitleLine: wallTitleLine,
                                     wallBylineLine: wallBylineLine, hasMore: hasMore)
        let keys = keys(row)
        ZStack(alignment: .topLeading) {
            Color.clear.allowsHitTesting(false)
            ZStack(alignment: .topLeading) {
                Color.clear
                // The card itself takes the touches on it (the wash under it closes), and the drag down.
                Color.clear
                    .contentShape(.rect)
                    .gesture(DownPan(enabled: !card.closing, changed: pulled, ended: released))
                    .modifier(Placed { motion.groundRest })
                    .accessibilityHidden(true)
                if hasMore {
                    InboxCardOther(card: card, row: row, ground: ground, scheme: scheme, now: now, actions: actions,
                                   onAdd: { account in
                                       account.isActive ? leave(-1) : actions.addTo(row.id, account.profileId)
                                   },
                                   onTall: { otherTall = $0 })
                        .environment(\.layoutDirection, direction)
                        .modifier(Placed { motion.other })
                        .modifier(GlideOpacity {
                            // Closing, it goes first: the cover and the words come back over where it was.
                            step(0.25, 0.9, card.more.value) * (card.closing ? step(0.8, 1, card.open.value) : 1)
                        })
                        .allowsHitTesting(card.turned)
                        .accessibilityHidden(!card.turned)
                }
                InboxCardKeys(keys: keys, card: card, ground: ground, first: places.keysWidth - CGFloat(keys.count - 1) * (InboxCardPlaces.key + InboxCardPlaces.gap),
                              rtl: places.rtl)
                    .modifier(KeysPlace(motion: motion))
            }
            .modifier(CardGround(card: card, motion: motion, color: ground.color,
                                 from: InboxOutline.of(shown.kind, playing: card.node.playing)))
            InboxCardCover(palette: shown.palette)
                .modifier(CoverPlace(motion: motion))
                .gesture(DownPan(enabled: !card.closing, changed: pulled, ended: released))
                .accessibilityHidden(true)
            // The mark of what plays is the piece's own: it goes as the cover grows, and is back before that lands.
            InboxCoverPlayMark(state: row.playState, scheme: scheme)
                .modifier(MarkPlace(motion: motion))
                .allowsHitTesting(false)
            line(shown.title, 0, Tokens.type.titleLarge, Tokens.type.titleSmall, scheme.onSurface, ground.ink, motion)
                .accessibilityAddTraits(.isHeader)
                .accessibilitySortPriority(2)
            line(shown.byline, 1, Tokens.type.bodyLarge, Tokens.type.bodySmall, scheme.onSurfaceVariant,
                 ground.ink.mix(with: ground.color, by: 0.2, in: .device), motion)
                .accessibilitySortPriority(1)
            if hasMore {
                Button { turn() } label: {
                    YoinIcon("chevron_down", size: 24)
                        .foregroundStyle(ground.ink)
                        .modifier(Turned(card: card, rtl: places.rtl))
                        .frame(width: 48, height: 48)
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .sensoryFeedback(.selection, trigger: card.turned)
                .accessibilityLabel(InboxCopy.matchesHeader)
                .accessibilityValue(card.turned ? String(localized: "Expanded") : String(localized: "Collapsed"))
                .accessibilityIdentifier("inboxCardMore")
                .modifier(MoreKeyPlace(motion: motion))
            }
        }
        .environment(\.layoutDirection, .leftToRight)
        .modifier(HeldCard(card: card, pivot: room.middle ?? CGPoint(x: room.size.width / 2, y: room.bottom), size: room.size))
        .disabled(card.closing)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape) { stage.close(card) }
        .accessibilityIdentifier("inboxCard")
        // Gone from the list while it was open (another device, the oldest rolled off): so does the card.
        .onChange(of: piece == nil, initial: true) { _, gone in if gone { stage.close(card, away: true) } }
        .task {
            // Nothing to play and nowhere to put it: what there is to do is on the other side.
            if hasMore, !(keys.first?.plays ?? false), !row.canAddHere { turn(to: true) }
        }
        .onChange(of: Tall(tall: otherTall, places: places, room: room), initial: true) { _, now in settle(now) }
    }

    // MARK: The other side

    private struct Tall: Equatable {
        var tall: CGFloat
        var places: InboxCardPlaces
        var room: InboxCardRoom
    }

    /// The card is as tall as its other side needs, up to what the window has.
    private func settle(_ it: Tall) {
        guard it.tall > 0 else { return }
        let gap: CGFloat = 8, air: CGFloat = 16
        let over = it.room.top + air - it.places.ground.minY
        let most = it.room.middle == nil ? over : 2 * max(over, it.places.ground.maxY - it.room.bottom + air)
        let slack = max(min(most, 0), it.places.keysTop - gap - (it.places.small.maxY + gap) - it.tall)
        if card.slack.value == 0, card.more.value < 0.1 { card.slack.snap(slack) } else { card.slack.go(slack, stage.springs.place) }
    }

    private func turn(to: Bool? = nil) {
        card.turned = to ?? !card.turned
        card.more.go(card.turned ? 1 : 0, stage.springs.place)
    }

    // MARK: The hand

    private func pulled(_ dy: CGFloat) {
        // Up, it only gives a little.
        card.pull.snap(dy < 0 ? dy * 0.12 : dy)
    }

    private func released(_ velocity: CGFloat) {
        let far = card.pull.value
        if far > 88 || (far > 24 && velocity > 500) {
            UISelectionFeedbackGenerator().selectionChanged()
            stage.close(card)
        } else {
            card.pull.go(0, stage.springs.place, velocity: velocity)
        }
    }

    private func leave(_ way: Int) { stage.leaveCard(card, way, actions.leave) }

    // MARK: Parts

    private func line(_ text: String, _ index: Int, _ role: YoinTokens.TypographyStyle, _ wall: YoinTokens.TypographyStyle,
                      _ from: Color, _ to: Color, _ motion: InboxCardMotion) -> some View {
        // Near the wall in the piece's own weight, and one turning into the other: nothing changes as the piece takes over.
        ZStack(alignment: .leading) {
            Text(text).yoinRole(role)
                .modifier(GlideOpacity { wall.weight == role.weight ? 1 : step(0, 0.3, card.text.value) })
            if wall.weight != role.weight {
                Text(text).yoinRole(role, weight: Font.Weight(gsf: wall.weight))
                    .modifier(GlideOpacity { 1 - step(0, 0.3, card.text.value) })
                    .accessibilityHidden(true)
            }
        }
            .lineLimit(1)
            .environment(\.layoutDirection, direction)
            .modifier(LinePlace(motion: motion, line: index, from: from, to: to, rtl: direction == .rightToLeft))
            .allowsHitTesting(false)
    }

    private func keys(_ row: InboxRowUI) -> [InboxCardKey] {
        var out = [primary(row)]
        if row.canAddHere { out.append(InboxCardKey(icon: "library_add", label: InboxCopy.addToLibrary) { leave(-1) }) }
        out.append(InboxCardKey(icon: "folder", label: InboxCopy.archive) { leave(1) })
        return out
    }

    /// What the wide key does: play it, or the nearest thing to that there is.
    private func primary(_ row: InboxRowUI) -> InboxCardKey {
        if row.playState == .playing {
            return InboxCardKey(icon: "pause_filled", label: InboxOriginalCopy.pause, plays: true) { actions.play(row.id) }
        }
        if row.canPlay {
            return InboxCardKey(icon: "play_filled", label: InboxOriginalCopy.play, plays: true) { actions.play(row.id) }
        }
        if row.entry.opensInYoin || row.entry.linkUrl != nil {
            return InboxCardKey(icon: "launch", label: InboxCopy.openInYoin, plays: row.accounts.isEmpty) { actions.openInYoin(row.entry) }
        }
        let account = row.accounts.first(where: \.isActive) ?? row.accounts.first
        let searching = account?.state == .searching
        return InboxCardKey(icon: "refresh", label: searching ? InboxCopy.searching : InboxCopy.notFound,
                            enabled: account != nil && !searching) {
            if let account { actions.research(row.id, account.profileId) }
        }
    }
}

// MARK: - Places read as they are drawn

private struct Placed: ViewModifier {
    var rect: () -> CGRect
    init(_ rect: @escaping () -> CGRect) { self.rect = rect }
    func body(content: Content) -> some View {
        let r = rect()
        content.frame(width: max(0, r.width), height: max(0, r.height)).offset(x: r.minX, y: r.minY)
    }
}

private struct CardGround: ViewModifier {
    var card: InboxCard
    var motion: InboxCardMotion
    var color: Color
    var from: MaterialOutline

    func body(content: Content) -> some View {
        let at = motion.ground
        let path = outline(at)
        content
            .background(alignment: .topLeading) { path.fill(color).allowsHitTesting(false) }
            .clipShape(path)
    }

    private func outline(_ at: CGRect) -> Path {
        guard at.width >= 1, at.height >= 1 else { return Path() }
        let corner = InboxCardPlaces.corner
        guard !card.grown else { return Path(roundedRect: at, cornerRadius: min(corner, min(at.width, at.height) / 2), style: .continuous) }
        let to = MaterialOutline.roundedRect(motion.places.ground.size, corner: corner)
        return from.to(to, min(1, max(0, card.open.value * InboxCard.shapeGone))).path(in: at)
    }
}

private struct CoverPlace: ViewModifier {
    var motion: InboxCardMotion
    func body(content: Content) -> some View {
        let at = motion.cover
        let (top, bottom) = motion.coverCorners
        let most = min(at.width, at.height) / 2
        let side = max(1, at.width, at.height)
        // It always covers its window; what that has no room for is cut at both ends.
        content
            .frame(width: side, height: side)
            .frame(width: max(1, at.width), height: max(1, at.height))
            .clipShape(.rect(topLeadingRadius: min(top, most), bottomLeadingRadius: min(bottom, most),
                             bottomTrailingRadius: min(bottom, most), topTrailingRadius: min(top, most), style: .continuous))
            .contentShape(.rect)
            .offset(x: at.minX, y: at.minY)
    }
}

private struct MarkPlace: ViewModifier {
    var motion: InboxCardMotion
    func body(content: Content) -> some View {
        let at = motion.cover
        content
            .frame(width: max(1, at.width), height: max(1, at.height))
            .opacity(1 - step(0, 0.35, motion.card.cover.value))
            .offset(x: at.minX, y: at.minY)
    }
}

private struct LinePlace: ViewModifier {
    var motion: InboxCardMotion
    var line: Int
    var from: Color
    var to: Color
    var rtl: Bool

    func body(content: Content) -> some View {
        let now = motion.words(line)
        content
            .foregroundStyle(from.mix(with: to, by: motion.inked(line), in: .device))
            .frame(width: now.width, alignment: rtl ? .trailing : .leading)
            .scaleEffect(now.scale, anchor: .topLeading)
            .offset(x: now.at.x, y: now.at.y)
    }
}

private struct MoreKeyPlace: ViewModifier {
    var motion: InboxCardMotion
    func body(content: Content) -> some View {
        let now = motion.moreKey
        content.opacity(now.alpha).offset(x: now.at.x, y: now.at.y)
    }
}

private struct KeysPlace: ViewModifier {
    var motion: InboxCardMotion
    func body(content: Content) -> some View {
        let g = motion.ground
        content
            .frame(width: motion.places.keysWidth, height: InboxCardPlaces.key, alignment: motion.places.rtl ? .trailing : .leading)
            .offset(x: g.midX - motion.places.keysWidth / 2, y: g.maxY - InboxCardPlaces.key - InboxCardPlaces.inset)
    }
}

private struct Turned: ViewModifier {
    var card: InboxCard
    var rtl: Bool
    func body(content: Content) -> some View {
        content.rotationEffect(.degrees((rtl ? 90 : -90) * (1 - card.more.value)))
    }
}

private struct HeldCard: ViewModifier {
    var card: InboxCard
    var pivot: CGPoint
    var size: CGSize
    func body(content: Content) -> some View {
        content
            .scaleEffect(card.held, anchor: UnitPoint(x: pivot.x / max(1, size.width), y: pivot.y / max(1, size.height)))
            .opacity(1 - min(1, max(0, card.gone.value)))
    }
}

/// The cover, the wall's own first and a finer one over it once that is read.
private struct InboxCardCover: View {
    var palette: CoverPalette
    var body: some View { CoverArt(palette: palette, cornerRadius: 0, maxPixel: 1_024) }
}

/// A pull down with a finger or a pointer; a sideways one is nobody's.
private struct DownPan: UIGestureRecognizerRepresentable {
    var enabled: Bool
    var changed: (CGFloat) -> Void
    var ended: (CGFloat) -> Void

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.isEnabled = enabled
        return pan
    }

    func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) {
        if pan.isEnabled != enabled { pan.isEnabled = enabled }
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        switch pan.state {
        case .began, .changed: changed(pan.windowTranslation.y)
        case .ended: ended(pan.windowVelocity.y)
        case .cancelled, .failed: ended(0)
        default: break
        }
    }
}

// MARK: - Keys

/// One of the card's keys. [plays]: it plays (its own pause and play turn into one another).
struct InboxCardKey {
    var icon: String
    var label: String
    var plays = false
    var enabled = true
    var action: () -> Void
}

/// The keys along the card's lower edge: the first as wide as is left, the others square.
private struct InboxCardKeys: View {
    var keys: [InboxCardKey]
    var card: InboxCard
    var ground: InboxGround
    var first: CGFloat
    var rtl: Bool

    var body: some View {
        HStack(spacing: InboxCardPlaces.gap) {
            ForEach(Array(keys.enumerated()), id: \.element.icon.keyID) { i, key in
                Button(action: key.action) {
                    InboxTurningIcon(name: key.icon, tint: i == 0 ? ground.color : ground.ink)
                        .frame(width: i == 0 ? max(InboxCardPlaces.key, first) : InboxCardPlaces.key, height: InboxCardPlaces.key)
                }
                .buttonStyle(InboxKeyPress(fill: i == 0 ? ground.ink : ground.color.mix(with: ground.ink, by: 0.16, in: .device),
                                           first: i == 0, last: i == keys.count - 1))
                .disabled(!key.enabled)
                .accessibilityLabel(key.label)
                .accessibilityIdentifier("inboxCardKey\(i)")
                .modifier(Coming(value: card.keys[min(i, card.keys.count - 1)]))
                .transition(.scale(scale: 0.5).combined(with: .opacity))
            }
        }
        .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
        // A key that comes or goes while the card is open (an account found it): the wide one makes room.
        .animation(Yoin.spatial, value: keys.count)
    }

    private struct Coming: ViewModifier {
        var value: Glide
        func body(content: Content) -> some View {
            let v = value.value
            content.scaleEffect(max(0, mix(0.5, 1, v))).opacity(step(0.1, 0.8, v))
        }
    }
}

/// A key: round at the card's ends, small corners between keys, opening up as it is pressed.
struct InboxKeyPress: ButtonStyle {
    var fill: Color
    var first: Bool
    var last: Bool

    func makeBody(configuration: Configuration) -> some View {
        let small: CGFloat = configuration.isPressed ? 24 : 8
        let shape = UnevenRoundedRectangle(topLeadingRadius: first ? 32 : small, bottomLeadingRadius: first ? 32 : small,
                                           bottomTrailingRadius: last ? 32 : small, topTrailingRadius: last ? 32 : small,
                                           style: .continuous)
        configuration.label
            .background(fill, in: shape)
            .contentShape(shape)
            .scaleEffect(configuration.isPressed ? 0.96 : 1)
            .animation(Yoin.spatialFast, value: configuration.isPressed)
    }
}

private extension String {
    /// Play and pause are one key, and so are the ways the first one can do.
    var keyID: String { ["library_add", "folder"].contains(self) ? self : "first" }
}

/// An icon that turns into the next one: the old shrinks away as the new grows out of it.
struct InboxTurningIcon: View {
    var name: String
    var tint: Color
    var size: CGFloat = 28

    var body: some View {
        ZStack {
            YoinIcon(name, size: size)
                .foregroundStyle(tint)
                .id(name)
                .transition(.scale(scale: 0.4).combined(with: .opacity))
        }
        .animation(Yoin.spatialFast, value: name)
    }
}

// MARK: - The other side

/// Where it is, account by account, and everything else the card can do.
private struct InboxCardOther: View {
    var card: InboxCard
    var row: InboxRowUI
    var ground: InboxGround
    var scheme: CoverScheme
    var now: Date
    var actions: InboxCardActions
    var onAdd: (InboxAccountUI) -> Void
    var onTall: (CGFloat) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let original = row.original {
                    InboxMarkLine(row: row, now: now, ink: ground.ink).padding(.horizontal, 16).padding(.vertical, 4)
                    InboxOriginalPanel(
                        row: row, original: original, scheme: scheme,
                        onPlayOriginal: { actions.original.playOriginal(row.id) },
                        onRename: { actions.original.rename(row.id, $0, $1) },
                        onDownload: { actions.original.download(row.id) },
                        onPlayOn: { actions.playOn(row.id, $0) },
                        onAdd: onAdd,
                        onOpenLink: original.type == .navidromeShare ? { actions.original.openLink(row.id) } : nil)
                } else {
                    ForEach(row.accounts) { account in
                        InboxAccountLine(account: account, row: row, ink: ground.ink, ground: ground.color,
                                         onAdd: { onAdd(account) },
                                         onResearch: { actions.research(row.id, account.profileId) },
                                         onPlay: { actions.playOn(row.id, account.profileId) })
                            .padding(.leading, 16)
                            .padding(.trailing, 8)
                    }
                    foot
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { onTall($0) }
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize)
    }

    /// The way it came in and how long ago, and, for one shared as a link, the way back to that.
    private var foot: some View {
        HStack(spacing: 0) {
            InboxMarkLine(row: row, now: now, ink: ground.ink).frame(maxWidth: .infinity, alignment: .leading)
            if row.entry.linkUrl != nil || row.entry.opensInYoin {
                Button { actions.openInYoin(row.entry) } label: {
                    HStack(spacing: 6) {
                        YoinIcon("launch", size: 18)
                        Text(InboxCopy.openInYoin).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(ground.ink)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 48)
                    .contentShape(.rect)
                }
                .buttonStyle(PressScale())
            }
        }
        .frame(minHeight: 40)
        .padding(.leading, 24)
        .padding(.trailing, 12)
    }
}

/// The tiny line: the way it came in and its age; for audio of its own, where that is from and whether it plays.
struct InboxMarkLine: View {
    var row: InboxRowUI
    var now: Date
    var ink: Color

    var body: some View {
        let muted = ink.opacity(0.8)
        let minutes = Int(max(0, now.timeIntervalSince1970 * 1000 - Double(row.entry.listedAt)) / 60_000)
        HStack(spacing: 0) {
            if let original = row.original {
                YoinIcon(original.icon, size: 13)
                Text(original.sourceLabel).padding(.leading, 4).layoutPriority(1)
                Text(original.stateLabel).padding(.leading, 6).layoutPriority(1)
                Text(InboxCopy.age(minutes: minutes)).padding(.leading, 8)
            } else {
                YoinIcon(InboxCopy.originIcon(row.entry.origin), size: 13)
                Text("\(InboxCopy.origin(row.entry.origin, service: row.entry.originService)) · \(InboxCopy.age(minutes: minutes))")
                    .padding(.leading, 4)
            }
        }
        .yoinRole(Tokens.type.labelSmall)
        .foregroundStyle(muted)
        .lineLimit(1)
        .accessibilityElement(children: .combine)
    }
}

/// What one account has of an entry (Android InboxAccountRow): the account's emblem, the song as that account names it,
/// its artist and album, and the way into that library. A tap plays it there.
struct InboxAccountLine: View {
    var account: InboxAccountUI
    var row: InboxRowUI
    var ink: Color
    var ground: Color
    var onAdd: () -> Void
    var onResearch: () -> Void
    var onPlay: () -> Void

    var body: some View {
        let found = account.isFound
        HStack(spacing: 0) {
            Button { found ? onPlay() : onResearch() } label: {
                HStack(spacing: 0) {
                    InboxAccountEmblem(profileId: account.profileId, provider: account.provider, ink: ink, ground: ground)
                        .opacity(found ? 1 : 0.4)
                        .frame(width: 72)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title)
                            .yoinRole(Tokens.type.titleMedium)
                            .foregroundStyle(found ? ink : ink.mix(with: ground, by: 0.3, in: .device))
                        if !detail.isEmpty {
                            Text(detail).yoinRole(Tokens.type.bodyMedium).foregroundStyle(ink.mix(with: ground, by: 0.2, in: .device))
                        }
                    }
                    .lineLimit(1)
                    .contentTransition(.opacity)
                    .padding(.leading, 16)
                    .padding(.trailing, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(.rect)
            }
            .buttonStyle(PressScale())
            .disabled(account.state == .searching)
            .accessibilityLabel([account.name, title, detail].filter { !$0.isEmpty }.joined(separator: ", "))
            .accessibilityHint(found ? InboxOriginalCopy.playOn(account.name) : account.state == .notFound ? InboxWallCopy.again : "")
            end.frame(width: 56, height: 56)
        }
        .frame(minHeight: 68)
        .animation(Yoin.effects, value: account.state)
    }

    private var title: String {
        switch account.state {
        case let .found(title, _, _, _, _): title
        case .notFound: InboxWallCopy.none
        case .searching: InboxCopy.searching
        }
    }

    /// Artist and album of a song; artist, year and length of an album.
    private var detail: String {
        guard case let .found(_, detail, year, count, _) = account.state else { return "" }
        let parts: [String?] = row.entry.kind == .song ? [row.entry.artist, detail]
            : [detail ?? row.entry.artist, year.map(String.init), count.map(InboxCopy.tracks)]
        return parts.compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    @ViewBuilder private var end: some View {
        switch account.state {
        case let .found(_, _, _, _, inLibrary):
            if inLibrary {
                YoinIcon("library_added", size: 24).foregroundStyle(ink).accessibilityLabel(InboxCopy.inLibrary)
            } else if InboxLibraryRoute.of(row.entry.kind, provider: account.provider) != .unsupported {
                Button(action: onAdd) {
                    YoinIcon("library_add", size: 22)
                        .foregroundStyle(ink)
                        .frame(width: 44, height: 44)
                        .background(ground.mix(with: ink, by: 0.16, in: .device), in: .circle)
                        .frame(width: 48, height: 48)
                        .contentShape(.circle)
                }
                .buttonStyle(PressScale())
                .accessibilityLabel(InboxCopy.addToLibrary)
            }
        case .notFound:
            Button(action: onResearch) {
                YoinIcon("refresh", size: 24)
                    .foregroundStyle(ink.mix(with: ground, by: 0.3, in: .device))
                    .frame(width: 48, height: 48)
                    .contentShape(.circle)
            }
            .buttonStyle(PressScale())
            .accessibilityLabel(InboxWallCopy.again)
        case .searching:
            InboxSeekingShape(shown: true, color: ink).frame(width: 24, height: 24)
        }
    }
}

/// An account's face, or its service's mark where it has none.
struct InboxAccountEmblem: View {
    var profileId: String
    var provider: String
    var ink: Color
    var ground: Color
    var size: CGFloat = 44

    @Environment(AppModel.self) private var model

    var body: some View {
        if let profile = model.profiles.profiles.first(where: { $0.id == profileId }) {
            AccountAvatar(profile: profile, shape: model.profiles.avatarShapes[profile.id] ?? 0, ring: ground, size: size)
        } else {
            YoinIcon(InboxCovers.glyph(provider), size: size * 0.55)
                .foregroundStyle(ink)
                .frame(width: size, height: size)
                .background(ground.mix(with: ink, by: 0.16, in: .device), in: .circle)
        }
    }
}
