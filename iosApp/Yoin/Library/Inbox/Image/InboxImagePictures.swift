import SwiftUI
import YoinShared

/// A song's name on the picture: the marker's strokes, in the picture's own pixels.
struct NameMark: Hashable, Identifiable {
    var key: String
    var boxes: [TiltedBox]
    var id: String { key }

    static func of(_ picture: ImagePictureUI, _ songs: [ImageSongUI]) -> [NameMark] {
        songs.compactMap { song in
            guard let places = song.places[picture.id] else { return nil }
            let boxes = ImageWords.spans(picture.lines, places).map { ImageWords.mark(picture.lines[$0.line], $0) }
            return boxes.isEmpty ? nil : NameMark(key: song.key, boxes: boxes)
        }
    }
}

/// What the picture page's parts are drawn with.
struct ImageLooks {
    var scheme: CoverScheme
    var dark: Bool
    var springs: InboxSprings
    var quiet: Color { scheme.imageQuiet(dark: dark) }
    /// The primary as it is on a light page: a picture is as light or dark as it is, whatever the theme.
    var onPicture: Color { dark ? scheme.inversePrimary : scheme.primary }
}

/// The pictures, one in view (`ImageStage` has the touches), and the dots under them.
struct InboxImagePictures: View {
    var state: InboxImageScreenState
    var plan: ImagePlan
    var space: ImageSpace
    var stage: ImageStage
    var looks: ImageLooks
    var big: Bool
    /// Where the picture was tapped to be enlarged, a share of its height: that stays in sight.
    var looked: CGFloat?

    var body: some View {
        // Beside the list they stop short of it.
        let beside = space.sideBySide && !plan.folds
        let wide = beside ? plan.columnLeft - 8 : space.width
        ZStack(alignment: .topLeading) {
            ForEach(Array(state.pictures.enumerated()), id: \.element.id) { i, picture in
                Near(stage: stage, place: i, current: i == state.at) {
                    InboxImagePicture(state: state, picture: picture, place: i, plan: plan, space: space, stage: stage, looks: looks,
                                      big: big, looked: looked)
                }
                .transition(.scale(scale: 0.86).combined(with: .opacity).animation(looks.springs.animation(looks.springs.close)))
                // A long one reaches out of its window, unseen, over the list.
                .allowsHitTesting(false)
            }
            ImageTouches(stage: stage).frame(width: wide, height: plan.pictureHeight)
        }
        .frame(width: wide, height: plan.pictureHeight, alignment: .topLeading)
        .modifier(StopsAt(beside: beside, stage: stage))
        .offset(y: plan.pictureTop)
        if state.several {
            Dots(count: state.pictures.count, stage: stage, scheme: looks.scheme)
                .position(x: plan.middle, y: plan.dotsY)
        }
    }

    /// Only the picture in view and those on their way past it are drawn.
    private struct Near<Content: View>: View {
        var stage: ImageStage
        var place: Int
        var current: Bool
        @ViewBuilder var content: Content
        var body: some View { if current || abs(CGFloat(place) - stage.at.value) < 1 { content } }
    }

    /// Ends where the list begins; while they move, what goes past there is gone by the last of it.
    private struct StopsAt: ViewModifier {
        var beside: Bool
        var stage: ImageStage

        func body(content: Content) -> some View {
            content.mask {
                if beside {
                    let moving = stage.at.value != stage.at.value.rounded()
                    HStack(spacing: 0) {
                        Color.black
                        LinearGradient(colors: [.black, .black.opacity(moving ? 0 : 1)], startPoint: .leading, endPoint: .trailing).frame(width: 24)
                    }
                    .padding(.vertical, -40)
                } else {
                    Color.black.padding(-200)
                }
            }
        }
    }

    /// Where one is among the pictures: a dot for each, the one in view a little longer. Many of them go by at the ends.
    private struct Dots: View {
        var count: Int
        var stage: ImageStage
        var scheme: CoverScheme

        static let dot: CGFloat = 6, long: CGFloat = 8, step: CGFloat = 12, most = 9

        var body: some View {
            let at = stage.at.value
            Canvas { context, size in
                let now = min(CGFloat(count - 1), max(0, at))
                let half = CGFloat(min(count, Self.most) - 1) / 2
                let middle = min(CGFloat(count - 1) - half, max(half, now))
                for i in 0..<count {
                    let away = abs(CGFloat(i) - middle)
                    // The last ones in sight are smaller while there are more beyond them.
                    let part = count <= Self.most ? 1 : min(1, max(0, half + 1 - away))
                    guard part > 0 else { continue }
                    let lit = max(0, 1 - abs(CGFloat(i) - now))
                    // The longer one pushes those after it on.
                    let pushed = Self.long * min(1, max(-1, now - CGFloat(i))) / -2
                    let x = size.width / 2 + (CGFloat(i) - middle) * Self.step + pushed
                    let high = Self.dot * (0.5 + 0.5 * part), wide = high + Self.long * lit
                    let shape = Path(roundedRect: CGRect(x: x - wide / 2, y: (size.height - high) / 2, width: wide, height: high), cornerRadius: high / 2)
                    context.fill(shape, with: .color(scheme.onSurfaceVariant.opacity((0.32 + 0.68 * lit) * part)))
                }
            }
            .frame(width: CGFloat(Self.most) * Self.step + Self.long, height: Self.step)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

/// A picture in its window: its songs' names marked in their covers' colours; while words are chosen, the words.
private struct InboxImagePicture: View {
    var state: InboxImageScreenState
    var picture: ImagePictureUI
    var place: Int
    var plan: ImagePlan
    var space: ImageSpace
    var stage: ImageStage
    var looks: ImageLooks
    var big: Bool
    var looked: CGFloat?

    static let corner: CGFloat = 32

    private var current: Bool { place == state.at }

    var body: some View {
        let live = stage[picture.id]
        let frame = plan.frame(picture.ratio)
        let marks = NameMark.of(picture, state.songs)
        let words = state.words?.on[picture.id]
        let spots = words.map { ImageWords.spots(picture.lines, $0.tiles) } ?? []
        let pan = PanTo(height: frame.height, image: frame.imageHeight, seen: seen(marks, frame), zooms: state.words != nil, current: current)
        ZStack(alignment: .topLeading) {
            ImageFace(url: InboxImages.shared.url(picture.image), frame: frame, own: CGFloat(picture.image.width), live: live, scheme: looks.scheme)
            if picture.working { ReadingLight(picture: picture, frame: frame, live: live, color: looks.onPicture) }
            SongMarks(state: state, picture: picture, marks: marks, looks: looks, stage: stage)
            WordsOn(state: state, picture: picture, words: words, spots: spots, color: looks.onPicture, springs: looks.springs, stage: stage)
        }
        .frame(width: frame.width, height: frame.imageHeight, alignment: .topLeading)
        .compositingGroup()
        .modifier(Moved(live: live, room: frame.height, whole: frame.height, image: frame.imageHeight))
        .frame(width: frame.width, height: frame.height, alignment: .topLeading)
        .background(looks.scheme.surfaceContainerHigh)
        .clipShape(.rect(cornerRadius: Self.corner, style: .continuous))
        .modifier(Said(state: state, picture: picture, place: place, current: current, grows: plan.grows(picture.ratio), big: big, stage: stage))
        .position(x: plan.middle, y: plan.pictureHeight / 2)
        .modifier(Turned(stage: stage, place: place, step: plan.step, fades: space.wide))
        .animation(looks.springs.animation(looks.springs.place), value: place)
        .onAppear {
            live.pan.snap(ImagePlan.pan(frame, pan.seen, now: live.pan.glimpse, zoom: pan.zooms ? live.zoom.glimpse : 1))
            if current { hand(marks, spots) }
        }
        .onChange(of: pan) { _, now in
            if !(now.zooms && now.current), live.zoom.target != 1 {
                live.shift.go(0, looks.springs.place)
                live.zoom.go(1, looks.springs.place)
            }
            live.pan.go(ImagePlan.pan(frame, now.seen, now: live.pan.target, zoom: now.zooms ? live.zoom.glimpse : 1), looks.springs.place)
        }
        .onChange(of: current) { _, now in if now { hand(marks, spots) } }
        .onChange(of: marks) { _, now in if current { stage.marks = now } }
        .onChange(of: spots) { _, now in if current { stage.spots = now } }
    }

    private func hand(_ marks: [NameMark], _ spots: [WordSpot]) {
        stage.marks = marks
        stage.spots = spots
    }

    private struct PanTo: Equatable {
        var height: CGFloat
        var image: CGFloat
        var seen: [CGFloat]?
        var zooms: Bool
        var current: Bool
    }

    /// What is to be seen of it, as places down the picture; nil: it stays where the finger left it.
    private func seen(_ marks: [NameMark], _ frame: PictureFrame) -> [CGFloat]? {
        let scale = picture.image.width > 0 ? frame.width / CGFloat(picture.image.width) : 1
        func places(_ marks: [NameMark]) -> [CGFloat] { marks.flatMap { $0.boxes.map { $0.center.y * scale } } }
        if big, current, let looked { return [looked * frame.imageHeight] }
        // Chosen by hand: the picture stays where the finger is.
        if state.mode == .words { return nil }
        if let words = state.words { return marks.first { $0.key == words.target }.map { places([$0]) } }
        let now = places(marks.filter { state.nowKey == nil || !state.playing || $0.key == state.nowKey })
        let all = now.isEmpty ? places(marks) : now
        return all.isEmpty ? nil : all
    }

    private struct Moved: ViewModifier, Animatable {
        var live: LivePicture
        /// The window's height, and the one it goes to: while it opens and folds the picture's end never comes above its
        /// foot, though the two don't start in the same frame.
        var room: CGFloat
        var whole: CGFloat
        var image: CGFloat

        nonisolated var animatableData: AnimatablePair<CGFloat, CGFloat> {
            get { .init(room, image) }
            set { (room, image) = (newValue.first, newValue.second) }
        }

        func body(content: Content) -> some View {
            let least = abs(room - whole) < 0.5 ? -.infinity : min(0, room - image * live.zoom.value)
            content.scaleEffect(live.zoom.value, anchor: .topLeading).offset(x: live.shift.value, y: max(least, live.pan.value))
        }
    }

    private struct Turned: ViewModifier {
        var stage: ImageStage
        var place: Int
        var step: CGFloat
        var fades: Bool
        func body(content: Content) -> some View {
            let away = CGFloat(place) - stage.at.value
            // Where the page is wider than the picture, the one beside it is let go rather than cut off.
            content.offset(x: away * step).opacity(fades ? 1 - imageStep(0.2, 1, abs(away)) : 1)
        }
    }

    /// What it is, for whoever can't see it: its name, its place among them, and why there is no song from it.
    private struct Said: ViewModifier {
        var state: InboxImageScreenState
        var picture: ImagePictureUI
        var place: Int
        var current: Bool
        var grows: Bool
        var big: Bool
        var stage: ImageStage

        func body(content: Content) -> some View {
            let where_ = state.several ? InboxImageCopy.place(place + 1, of: state.pictures.count) : nil
            let grow = grows && state.mode == .songs && !state.busy
            content
                .overlay {
                    if current {
                        Color.clear
                            .contentShape(.rect)
                            .allowsHitTesting(false)
                            .accessibilityElement()
                            .accessibilityLabel(InboxImageName.of(picture.image))
                            .accessibilityValue([where_, status].compactMap { $0 }.joined(separator: ", "))
                            .accessibilityAddTraits(.isImage)
                            .accessibilityIdentifier("inboxImagePicture")
                            .accessibilityActions {
                                if grow { Button(big ? InboxImageCopy.shrink : InboxImageCopy.enlarge) { stage.onBig(0.5) } }
                                if place < state.pictures.count - 1 { Button(InboxImageCopy.next) { stage.turn(place + 1) } }
                                if place > 0 { Button(InboxImageCopy.previous) { stage.turn(place - 1) } }
                            }
                            .accessibilitySortPriority(1)
                    }
                }
                .accessibilityHidden(!current)
        }

        private var status: String? {
            if state.found.contains(where: { $0.places[picture.id] != nil }) { return nil }
            return InboxImageName.state(InboxPictures([picture.image]))
        }
    }
}

/// The picture itself, read as large as it is shown, and again when it is made larger by hand. The wall's smaller one stands
/// there until then, never an empty box.
private struct ImageFace: View {
    var url: URL
    var frame: PictureFrame
    /// How wide the kept copy is.
    var own: CGFloat
    var live: LivePicture
    var scheme: CoverScheme

    @Environment(\.displayScale) private var scale
    @State private var image: UIImage?
    @State private var read = 0

    var body: some View {
        let zoomed = live.zoom.value > 1.01
        let px = frame.width * scale
        let wide = zoomed ? min(px * 3, max(px, own)) : px
        let long = Int((wide * max(1, frame.imageHeight / max(1, frame.width))).rounded(.up))
        Group {
            if let image = image ?? InboxPictureCache.shared.there(url) {
                Image(uiImage: image).resizable().transition(.identity)
            } else {
                scheme.surfaceContainerHigh
            }
        }
        .frame(width: frame.width, height: frame.imageHeight)
        .accessibilityHidden(true)
        .task(id: long) {
            // Only ever a larger one.
            guard long > read, let larger = await InboxPictureCache.shared.image(url, maxPixel: long) else { return }
            read = long
            image = larger
        }
    }
}

// MARK: - The songs' names

/// Names as if a marker in their covers' colours had gone over them; fuller while one plays, a line under one that isn't
/// sure or not there.
private struct SongMarks: View {
    var state: InboxImageScreenState
    var picture: ImagePictureUI
    var marks: [NameMark]
    var looks: ImageLooks
    var stage: ImageStage

    var body: some View {
        // One that comes in from the side is as it was left: its marks don't draw themselves anew.
        let drawn = !marksOpened && stage.fresh != picture.id
        let at = Dictionary(uniqueKeysWithValues: state.songs.enumerated().map { ($0.element.key, $0) })
        ForEach(marks) { mark in
            if let (i, song) = at[mark.key].map({ ($0.offset, $0.element) }) {
                SongMark(song: song, mark: mark, width: CGFloat(picture.image.width),
                         // Put right, a song's own words are what is lit; while more are chosen, those on the list keep theirs.
                         shown: state.mode != .fix, playing: state.nowKey == song.key && state.mode != .fix, looks: looks,
                         drawn: drawn, wait: 0.3 + 0.06 * Double(i), opened: marksOpened)
            }
        }
        .onAppear {
            Task {
                marksOpened = true
                stage.fresh = nil
            }
        }
    }

    /// The page has opened: one marked since comes at once.
    @State private var marksOpened = false
}

private struct SongMark: View {
    var song: ImageSongUI
    var mark: NameMark
    var width: CGFloat
    var shown: Bool
    var playing: Bool
    var looks: ImageLooks
    var drawn: Bool
    var wait: Double
    var opened: Bool

    @State private var way: CGFloat = 0

    var body: some View {
        let cover = song.palette.map { InboxGround($0, kind: .song, scheme: looks.scheme, dark: false).color }
        // Before there is a cover it keeps the colour its words were chosen in.
        let color = cover ?? looks.onPicture
        let sure: CGFloat = song.found || song.state == .looking ? 1 : 0
        ZStack {
            shape(sure).fill(color).opacity(0.9 * (1 - sure))
            // Ink on paper: the words stay as dark as they are; on a dark screenshot it is light that is added.
            shape(sure).fill(color).opacity((playing ? 0.85 : 0.42) * sure).blendMode(.multiply)
            shape(sure).fill(color).opacity((playing ? 0.32 : 0.26) * sure).blendMode(.screen)
        }
        .animation(looks.springs.animation(looks.springs.close), value: sure)
        .animation(looks.springs.animation(looks.springs.fade), value: playing)
        .animation(Yoin.effects, value: color)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear {
            guard shown, way == 0 else { return }
            if drawn { way = 1; return }
            withAnimation(looks.springs.animation(looks.springs.place, delay: opened || looks.springs.reduced ? 0 : wait)) { way = 1 }
        }
        .onChange(of: shown) { _, now in
            withAnimation(looks.springs.animation(now ? looks.springs.place : looks.springs.close)) { way = now ? 1 : 0 }
        }
    }

    private func shape(_ sure: CGFloat) -> MarkShape { MarkShape(boxes: mark.boxes, width: width, way: way, sure: sure) }
}

/// Strokes over [boxes] of a picture [width] wide, [way] of each drawn; not [sure], only a line under them.
private struct MarkShape: Shape {
    var boxes: [TiltedBox]
    var width: CGFloat
    var way: CGFloat
    var sure: CGFloat

    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { AnimatablePair(way, sure) }
        set { (way, sure) = (newValue.first, newValue.second) }
    }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard way > 0.001, width > 0 else { return path }
        let scale = rect.width / width
        let on = min(1, max(0, sure))
        for place in boxes {
            let box = place.rect
            let whole = box.height * scale
            let high = 3 + (whole - 3) * on
            let stroke = CGRect(x: box.minX * scale, y: box.maxY * scale - high, width: box.width * scale * way, height: high)
            path.addPath(Path(roundedRect: stroke, cornerRadius: min(high / 2, whole * 0.27, stroke.width / 2)),
                         transform: .turn(place.tilt, about: CGPoint(x: place.center.x * scale, y: place.center.y * scale)))
        }
        return path
    }
}

private extension CGAffineTransform {
    static func turn(_ degrees: CGFloat, about p: CGPoint) -> CGAffineTransform {
        degrees == 0 ? .identity : CGAffineTransform(translationX: p.x, y: p.y).rotated(by: degrees * .pi / 180).translatedBy(x: -p.x, y: -p.y)
    }
}

// MARK: - The words to be picked

private struct WordsShape: Shape {
    var spots: [WordSpot]
    var width: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let scale = width > 0 ? rect.width / width : 1
        for spot in spots {
            let box = spot.box.rect.applying(CGAffineTransform(scaleX: scale, y: scale))
            path.addPath(Path(roundedRect: box, cornerRadius: min(spot.corner * scale, box.width / 2, box.height / 2)),
                         transform: .turn(spot.box.tilt, about: CGPoint(x: box.midX, y: box.midY)))
        }
        return path
    }
}

/// The words, each a place of its own for VoiceOver, drawn together.
private struct WordsOn: View {
    var state: InboxImageScreenState
    var picture: ImagePictureUI
    var words: ImagePicks?
    var spots: [WordSpot]
    var color: Color
    var springs: InboxSprings
    var stage: ImageStage

    static let rest: CGFloat = 0.16
    static let picked: CGFloat = 0.5
    static let lit: CGFloat = 0.6

    var body: some View {
        ZStack {
            if !spots.isEmpty {
                let picked = words?.picked ?? []
                // The words of a song on the list have its mark.
                let covered = state.mode == .words ? ImageWords.tiles(picture.lines, words?.tiles ?? [], in: state.songs.flatMap { song in
                    song.places[picture.id].map { ImageWords.spans(picture.lines, $0) } ?? []
                }) : []
                ZStack {
                    // As the marker's: ink on a light picture, light on a dark one.
                    drawn(picked, covered).blendMode(.multiply)
                    drawn(picked, covered).opacity(Self.lit).blendMode(.screen)
                }
                .transition(.opacity)
                places(picked)
            }
        }
        .animation(springs.animation(springs.close), value: spots.isEmpty)
        .allowsHitTesting(false)
    }

    private func drawn(_ picked: Set<Int>, _ covered: Set<Int>) -> some View {
        ZStack {
            WordsShape(spots: spots.filter { !covered.contains($0.index) }, width: CGFloat(picture.image.width)).fill(color.opacity(Self.rest))
            ForEach(spots.filter { picked.contains($0.index) }) { spot in
                // Over the word's own ground, together as full as a picked one is.
                WordsShape(spots: [spot], width: CGFloat(picture.image.width))
                    .fill(color.opacity(covered.contains(spot.index) ? Self.picked : (Self.picked - Self.rest) / (1 - Self.rest)))
                    .transition(.opacity)
            }
        }
        .animation(springs.animation(springs.close), value: picked)
        .compositingGroup()
        .accessibilityHidden(true)
    }

    private func places(_ picked: Set<Int>) -> some View {
        GeometryReader { geo in
            let scale = geo.size.width / CGFloat(max(1, picture.image.width))
            ForEach(spots) { spot in
                let on = picked.contains(spot.index)
                Color.clear
                    .frame(width: max(1, spot.box.rect.width * scale), height: max(1, spot.box.rect.height * scale))
                    .accessibilityElement()
                    .accessibilityLabel(spot.text)
                    .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { stage.onPick([spot.index], !on) }
                    .accessibilityIdentifier("word-\(spot.index)")
                    .position(x: spot.box.center.x * scale, y: spot.box.center.y * scale)
            }
        }
    }
}

/// While it is read a light goes down over it; the words, once they are known, light up as it passes.
private struct ReadingLight: View {
    var picture: ImagePictureUI
    var frame: PictureFrame
    var live: LivePicture
    var color: Color

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private static let began = Date.now
    /// Its way down in a second, a round being a little more than one way.
    private static let speed = 1.05, round = 1.3
    private static let reach: CGFloat = 46

    var body: some View {
        if !reduceMotion {
            let words = picture.lines.isEmpty ? [] : ImageWords.spots(picture.lines, YoinInboxPictures.shared.words(text: picture.image.text ?? "", characters: false).map(ImageTile.init))
            TimelineView(.animation) { time in
                let gone = time.date.timeIntervalSince(Self.began) * LaunchConfig.animationSpeed * Self.speed
                let at = CGFloat(gone.truncatingRemainder(dividingBy: Self.round))
                Canvas { context, size in
                    let y = at * (frame.height + 60) - live.pan.glimpse - 30
                    let shades = [color.opacity(0), color.opacity(0.26), color.opacity(0)]
                    if words.isEmpty {
                        let band = CGRect(x: 0, y: y - Self.reach, width: size.width, height: 2 * Self.reach)
                        context.fill(Path(band), with: .linearGradient(Gradient(colors: shades), startPoint: CGPoint(x: 0, y: band.minY), endPoint: CGPoint(x: 0, y: band.maxY)))
                        return
                    }
                    let scale = size.width / CGFloat(max(1, picture.image.width))
                    for spot in words {
                        let near = 1 - abs(spot.box.center.y * scale - y) / Self.reach
                        guard near > 0 else { continue }
                        context.fill(WordsShape(spots: [spot], width: CGFloat(picture.image.width)).path(in: CGRect(origin: .zero, size: size)),
                                     with: .color(color.opacity(WordsOn.picked * near)))
                    }
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}
