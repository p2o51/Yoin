import SwiftUI
import YoinShared

/*
 * What a piece of the wall looks like in its square (Android InboxWallPieces.kt): a cover on the shape of its kind, a
 * picture as a print on white paper with its found songs peeking out below, and the shape that keeps turning while
 * something is still being looked for.
 */

/// Where the picture (the cover, the print) lies in a piece's square, as shares of its side.
enum InboxPictureSpot {
    static let coverShare: CGFloat = 0.76
    static let coverCorner: CGFloat = 8
    static let printInset: CGFloat = 0.03
    static let printShare: CGFloat = 0.94
    static let printBorder: CGFloat = 0.034
    static let printCorner: CGFloat = 4

    /// The picture's middle; [rtl]: a cover sits in the square's far lower corner, wherever that is.
    static func middle(_ piece: InboxPiece, rtl: Bool) -> CGPoint {
        if piece.isPrint { return CGPoint(x: printInset + printShare / 2, y: printShare / 2) }
        if piece.kind == .artist { return CGPoint(x: 0.5, y: 0.5) }
        return CGPoint(x: rtl ? coverShare / 2 : 1 - coverShare / 2, y: 1 - coverShare / 2)
    }

    static func share(_ piece: InboxPiece) -> CGFloat {
        if piece.isPrint { return printShare }
        return piece.kind == .artist ? 1 : coverShare
    }

    /// A print's lean, always the same for the same picture: 1.6° to 2.2°, either way. Nothing else leans.
    static func lean(_ piece: InboxPiece) -> CGFloat {
        guard piece.isPrint else { return 0 }
        // Stable across launches (Swift's own hash is not).
        let hash = piece.id.unicodeScalars.reduce(UInt32(7)) { $0 &* 31 &+ $1.value }
        return (1.6 + CGFloat(hash / 2 % 4) * 0.2) * (hash % 2 == 0 ? 1 : -1)
    }
}

enum InboxOutline {
    /// The shape a cover stands on: its kind's, or the triangle while it is what plays.
    static func of(_ kind: InboxKind, playing: Bool) -> MaterialOutline {
        if playing, kind != .artist { return .triangle }
        return switch kind {
        case .song, .artist, .image: .circle
        case .album: .bun
        case .playlist: .ghostish
        }
    }
}

/// The colour a piece stands on, and what is written on it.
@MainActor
struct InboxGround {
    let color: Color
    let ink: Color

    /// The cover's own colour; a playlist with no cover takes its letter cover's.
    init(_ piece: InboxPiece, scheme: CoverScheme, dark: Bool) {
        self.init(piece.palette, kind: piece.kind, scheme: scheme, dark: dark)
    }

    init(_ palette: CoverPalette, kind: InboxKind, scheme: CoverScheme, dark: Bool) {
        let base: Color
        if kind == .playlist, palette.showsLetter, let name = palette.letterName {
            base = LetterCover.colors(LetterCover.letter(name), scheme: LetterTheme.shared.scheme(dark: dark)).backdrop
        } else if palette.cover != nil, palette.cover.flatMap({ CoverArtwork.shared.colors($0) }) == nil {
            // Not read yet: a quiet tone, not the placeholder's.
            base = scheme.secondaryContainer
        } else {
            base = BackdropColors(palette).base
        }
        color = base
        ink = Self.ink(on: base)
    }

    /// Nearly white, or nearly black where white would not read, with a breath of the ground.
    static func ink(on ground: Color) -> Color {
        let c = ground.resolve(in: EnvironmentValues())
        let light = 0.2126 * Double(c.linearRed) + 0.7152 * Double(c.linearGreen) + 0.0722 * Double(c.linearBlue)
        return 1.05 / (light + 0.05) > 4.2
            ? ground.mix(with: .white, by: 0.93, in: .device)
            : ground.mix(with: Color(red: 0x10 / 255, green: 0x0E / 255, blue: 0x22 / 255), by: 0.84, in: .device)
    }
}

// MARK: - Values read as they are drawn

/// Scales with [value], read here alone: what is scaled is not made again each frame.
struct GlideScale: ViewModifier {
    var value: () -> CGFloat
    var anchor: UnitPoint = .center

    func body(content: Content) -> some View {
        let s = max(0, value())
        content.scaleEffect(s, anchor: anchor).opacity(s < 0.002 ? 0 : 1)
    }
}

struct GlideOpacity: ViewModifier {
    var value: () -> CGFloat
    func body(content: Content) -> some View { content.opacity(min(1, max(0, value()))) }
}

/// One of the app's springs as this device has them.
extension InboxSprings {
    @MainActor static var now: InboxSprings { .of(reduced: UIAccessibility.isReduceMotionEnabled) }
}

// MARK: - The picture

/// An entry's picture filling a square [side] large: its cover on its shape, or its print.
struct InboxPictureView: View {
    var piece: InboxPiece
    var side: CGFloat
    var scheme: CoverScheme
    /// 0 → 1: the shape grown out from behind the cover.
    var shape: () -> CGFloat = { 1 }
    var corner: () -> CGFloat = { InboxPictureSpot.coverCorner }
    var lean: (() -> CGFloat)?
    var playing = false
    /// Found covers may peek out from behind a print.
    var peeks = true
    /// False while it is on its way: what looks for a print's songs peeks out once it is here.
    var landed = true

    var body: some View {
        if let pictures = piece.pictures, let image = pictures.shown.first {
            InboxPrint(piece: piece, pictures: pictures, image: image, side: side, scheme: scheme, lean: lean, peeks: peeks, landed: landed)
        } else {
            InboxCoverOnShape(piece: piece, side: side, scheme: scheme, shape: shape, corner: corner, playing: playing)
        }
    }
}

/// A cover on its shape. Still being read there is no cover yet: a shape that keeps turning into the next stands in,
/// and the cover grows out of it.
struct InboxCoverOnShape: View {
    var piece: InboxPiece
    var side: CGFloat
    var scheme: CoverScheme
    var shape: () -> CGFloat
    var corner: () -> CGFloat
    var playing: Bool

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.layoutDirection) private var direction
    /// It was being looked for when it came up: its cover waits until it can be shown.
    @State private var began: Bool
    @State private var waited = false
    @State private var found: Glide

    init(piece: InboxPiece, side: CGFloat, scheme: CoverScheme, shape: @escaping () -> CGFloat,
         corner: @escaping () -> CGFloat, playing: Bool) {
        self.piece = piece
        self.side = side
        self.scheme = scheme
        self.shape = shape
        self.corner = corner
        self.playing = playing
        _began = State(initialValue: piece.seeking)
        _found = State(initialValue: Glide(piece.seeking ? 0 : 1))
    }

    private var looking: Bool { piece.seeking || (began && !waited && !coverRead) }
    private var coverRead: Bool {
        guard let cover = piece.palette.cover else { return true }
        return CoverArtwork.shared.image(cover) != nil || CoverArtwork.shared.failed(cover)
    }

    var body: some View {
        let share = InboxPictureSpot.coverShare
        let looking = looking
        ZStack(alignment: .topLeading) {
            Color.clear
            if piece.kind == .artist {
                CoverArt(palette: piece.palette, cornerRadius: 0, maxPixel: 512)
                    .frame(width: side, height: side)
                    .clipShape(.circle)
                    .overlay { InboxCoverPlayMark(state: piece.row.playState, scheme: scheme) }
            } else {
                let rtl = direction == .rightToLeft
                let x = rtl ? share / 2 : 1 - share / 2
                MaterialOutlineShape(outline: InboxOutline.of(piece.kind, playing: playing))
                    .fill(InboxGround(piece, scheme: scheme, dark: colorScheme == .dark).color)
                    .animation(Yoin.spatial, value: playing)
                    .frame(width: side, height: side)
                    .modifier(GlideScale(value: { shape() * found.value }, anchor: UnitPoint(x: x, y: 1 - share / 2)))
                InboxSeekingShape(shown: looking, color: scheme.primary)
                    .frame(width: side * share, height: side * share)
                    .offset(x: side * (1 - share) / 2, y: side * (1 - share) / 2)
                CoverArt(palette: piece.palette, cornerRadius: 0, maxPixel: 640)
                    .frame(width: side * share, height: side * share)
                    .modifier(GlideCorner(corner: corner))
                    .overlay { InboxCoverPlayMark(state: piece.row.playState, scheme: scheme) }
                    .modifier(GlideScale(value: { found.value }))
                    .offset(x: rtl ? 0 : side * (1 - share), y: side * (1 - share))
            }
        }
        .environment(\.layoutDirection, .leftToRight)
        .frame(width: side, height: side)
        .animation(Yoin.effects, value: piece.row.playState)
        .onChange(of: looking) { _, now in
            let springs = InboxSprings.now
            found.go(now ? 0 : 1, now ? springs.close : springs.quick)
            if now { began = true }
        }
        .task(id: piece.seeking) {
            guard began, !piece.seeking else { return }
            // A cover that never answers doesn't keep it turning.
            try? await Task.sleep(for: .seconds(8))
            if !Task.isCancelled { waited = true }
        }
        .accessibilityHidden(true)
    }
}

/// Rounded corners whose radius is read as they are drawn.
struct GlideCorner: ViewModifier {
    var corner: () -> CGFloat
    func body(content: Content) -> some View { content.clipShape(.rect(cornerRadius: max(0, corner()), style: .continuous)) }
}

/// A picture as a print: white paper by day and by night, the picture in it, and up to three found covers peeking out
/// below. While it is being read a turning shape peeks out where the first cover will be. Several pictures are a small pile
/// of prints: the next ones lie under the first, each turned a little further.
struct InboxPrint: View {
    var piece: InboxPiece
    var pictures: InboxPictures
    var image: InboxImage
    var side: CGFloat
    var scheme: CoverScheme
    var lean: (() -> CGFloat)?
    var peeks = true
    var landed = true

    @Environment(AppModel.self) private var model
    @State private var outs: [Glide]

    private static let peekCount = 3
    private static let peekShare: CGFloat = 0.285
    private static let peekTop: CGFloat = 0.835
    private static let peekHidden: CGFloat = 0.6
    /// How many of the other pictures lie behind the first: enough to say there are several.
    private static let behind = 2

    init(piece: InboxPiece, pictures: InboxPictures, image: InboxImage, side: CGFloat, scheme: CoverScheme, lean: (() -> CGFloat)? = nil,
         peeks: Bool = true, landed: Bool = true) {
        self.piece = piece
        self.pictures = pictures
        self.image = image
        self.side = side
        self.scheme = scheme
        self.lean = lean
        self.peeks = peeks
        self.landed = landed
        let count = peeks && landed ? pictures.found.count : 0
        _outs = State(initialValue: (0..<Self.peekCount).map { Glide($0 < count ? 1 : 0) })
    }

    private var ready: Int { peeks && landed ? min(Self.peekCount, pictures.found.count) : 0 }

    var body: some View {
        let spot = InboxPictureSpot.self
        let paper = side * spot.printShare
        ZStack(alignment: .topLeading) {
            Color.clear
            ForEach(Array(pictures.shown.dropFirst().prefix(Self.behind).enumerated()).reversed(), id: \.element.id) { i, under in
                // White on white is one sheet: each lies a little deeper in the dark.
                sheet(under)
                    .overlay { RoundedRectangle(cornerRadius: spot.printCorner, style: .continuous).fill(.black.opacity(0.1 * Double(i + 1))) }
                    .frame(width: paper, height: paper)
                    .rotationEffect(.degrees(i % 2 == 0 ? 4.5 : -4))
                    .offset(x: side * spot.printInset)
                    .transition(.opacity)
            }
            InboxSeekingShape(shown: pictures.reading == .working && landed && peeks, color: scheme.primary)
                .frame(width: side * Self.peekShare, height: side * Self.peekShare)
                .offset(x: Self.left(0) * side, y: (Self.peekTop - 0.06) * side)
            ForEach(Array(pictures.found.prefix(Self.peekCount).enumerated()), id: \.element.key) { i, song in
                CoverArt(palette: ImageSongCovers.palette(song, store: model.store, activeId: model.profiles.activeId),
                         cornerRadius: 0, maxPixel: 160)
                    .frame(width: side * Self.peekShare, height: side * Self.peekShare)
                    .clipShape(.rect(cornerRadius: spot.coverCorner, style: .continuous))
                    .modifier(Peek(out: outs[i], index: i, side: side))
            }
            sheet(image).frame(width: paper, height: paper)
                .offset(x: side * spot.printInset)
        }
        .environment(\.layoutDirection, .leftToRight)
        .frame(width: side, height: side)
        .modifier(Lean(lean: lean ?? { InboxPictureSpot.lean(piece) }))
        .onChange(of: ready) { _, count in slide(count) }
        .animation(Yoin.effects, value: pictures.shown.count)
        .accessibilityHidden(true)
    }

    private func sheet(_ image: InboxImage) -> some View {
        RoundedRectangle(cornerRadius: InboxPictureSpot.printCorner, style: .continuous)
            .fill(.white)
            .overlay {
                // The picture itself; a long screenshot shows its top.
                Color.clear
                    .overlay(alignment: .top) {
                        InboxPicture(url: InboxImages.shared.url(image), maxPixel: 900, scheme: scheme).scaledToFill()
                    }
                    .clipped()
                    .padding(side * InboxPictureSpot.printBorder)
            }
    }

    private static func left(_ i: Int) -> CGFloat { 0.065 + CGFloat(i) * 0.325 }

    private func slide(_ count: Int) {
        let springs = InboxSprings.now
        for (i, out) in outs.enumerated() {
            guard i < count else {
                out.go(0, springs.close)
                continue
            }
            Task {
                if out.value < 1 { await GlideClock.shared.beat(60 + 70 * Double(i)) }
                out.go(1, springs.quick)
            }
        }
    }

    private struct Lean: ViewModifier {
        var lean: () -> CGFloat
        func body(content: Content) -> some View {
            content.rotationEffect(.degrees(lean()), anchor: UnitPoint(
                x: InboxPictureSpot.printInset + InboxPictureSpot.printShare / 2, y: InboxPictureSpot.printShare / 2))
        }
    }

    /// One found cover, how far out from behind the print.
    private struct Peek: ViewModifier {
        var out: Glide
        var index: Int
        var side: CGFloat

        func body(content: Content) -> some View {
            let v = out.value
            let lean: CGFloat = [-4, 3, -3][index % 3]
            content
                .rotationEffect(.degrees(lean * v))
                .offset(x: InboxPrint.left(index) * side,
                        y: (InboxPrint.peekHidden + (InboxPrint.peekTop - InboxPrint.peekHidden) * v) * side)
                .opacity(v < 0.02 ? 0 : 1)
        }
    }
}

/// What is still being looked for: one shape that keeps turning into the next (Material's loading indicator, in the
/// Inbox's own row of shapes). It shrinks away as the find grows.
struct InboxSeekingShape: View {
    var shown: Bool
    var color: Color

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var size: Glide
    @State private var step = Self.beat
    /// All of them turn together: one flying in is the one that stands there.
    private static let began = Date.now
    private static var beat: Int { Int(-began.timeIntervalSinceNow * 1_000 * LaunchConfig.animationSpeed / every) }

    static let shapes: [MaterialOutline] = [.cookie12, .cookie4, .clover4, .cookie9, .circle]
    /// Every step a turn into the next shape, on Material's own spring for it.
    private static let every: Double = 650
    private static let spring = Animation.spring(Spring(mass: 1, stiffness: 200, damping: 0.6 * 2 * 200.0.squareRoot()))

    init(shown: Bool, color: Color) {
        self.shown = shown
        self.color = color
        _size = State(initialValue: Glide(shown ? 1 : 0))
    }

    var body: some View {
        Group {
            if shown || size.running || size.value > 0.002 {
                TimelineView(.animation(paused: !shown || reduceMotion)) { time in
                    let spin = reduceMotion ? 0 : time.date.timeIntervalSince(Self.began) / 4.666 * 360 * LaunchConfig.animationSpeed
                    MaterialOutlineShape(outline: Self.shapes[step % Self.shapes.count], turned: .degrees(Double(step) * 90))
                        .fill(color)
                        .rotationEffect(.degrees(spin))
                }
                .modifier(GlideScale(value: { size.value }))
                .task(id: shown) {
                    guard shown, !reduceMotion else { return }
                    while !Task.isCancelled {
                        let gone = -Self.began.timeIntervalSinceNow * 1_000 * LaunchConfig.animationSpeed
                        await GlideClock.shared.beat(Double(Self.beat + 1) * Self.every - gone + 1)
                        if Task.isCancelled { return }
                        withAnimation(Self.spring.speed(LaunchConfig.animationSpeed)) { step = Self.beat }
                    }
                }
            } else {
                Color.clear
            }
        }
        .onChange(of: shown) { _, now in
            let springs = InboxSprings.now
            size.go(now ? 1 : 0, now ? springs.quick : springs.close)
        }
        .accessibilityHidden(true)
    }
}
