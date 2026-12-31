import SwiftUI

/// What a row, a print or a key of the page asks for.
@MainActor
struct ImageRowsDo {
    var page: InboxImagePageModel
    /// The song's menu.
    var menu: (String) -> Void
    /// The row a song was picked at: it goes to its place from there.
    var picked: (ImageHitUI, Int) -> Void
}

/// How much of a row is there, 0 … 1.
extension EnvironmentValues {
    @Entry var imageRowShown: CGFloat = 1
}

/// The songs under the picture's keys, what a song may be, or the playlists; under them the prints. Each row comes, goes and
/// moves on its own (Android ImageRows).
struct InboxImageRows: View {
    var state: InboxImageScreenState
    var rows: [ImageRow]
    var prints: [ImageSongUI]
    var rowHeight: CGFloat
    var printsHeight: CGFloat
    var looks: ImageLooks
    var falling: ImageFalling
    /// The row a song was picked at.
    var landedFrom: Int
    var does: ImageRowsDo

    @State private var swipes = SwipePulls()
    @State private var opened = false
    @State private var scroll = ScrollPosition(edge: .top)
    @State private var stirring: String?

    private static let first = 0.07, next = 0.04, each = 0.034

    private var kind: Int { rows.first { $0.id != "clip" }.map { row in
        switch row {
        case .hit: 1
        case .list: 2
        default: 0
        }
    } ?? 0 }

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { i, row in
                    let lands = state.landed.map(ImageRow.song) == row.id
                    let falls = falling.rows.contains(row.id)
                    Arriving(wait: (opened ? Self.next : Self.first) + Double(min(i, 8)) * Self.each,
                             from: lands ? CGFloat(landedFrom - i) * rowHeight : nil, springs: looks.springs) {
                        ImageRowContent(row: row, looks: looks, swipes: swipes, does: does, at: i)
                    }
                    .frame(height: rowHeight)
                    .opacity(falls ? 0 : 1)
                    .scaleEffect(stirring == row.id ? 0.96 : 1)
                    .transition(.asymmetric(insertion: .identity, removal: .opacity.animation(looks.springs.animation(looks.springs.close))))
                }
                if !prints.isEmpty {
                    ImagePrints(songs: prints, nudged: state.nudged, height: printsHeight, looks: looks, does: does)
                        .transition(.opacity.combined(with: .offset(y: 20)))
                }
            }
            .animation(looks.springs.animation(looks.springs.place), value: rows.map(\.id))
            .animation(looks.springs.animation(looks.springs.place), value: prints.map(\.key))
        }
        .scrollPosition($scroll)
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize)
        .clipShape(.rect(cornerRadius: 24, style: .continuous))
        .onAppear {
            Task { opened = true }
            guard !state.added.isEmpty else { return }
            // The list comes back with the new ones in sight: on top; or, not sure or not there, as prints under it.
            if !rows.contains(where: { row in state.added.contains { ImageRow.song($0) == row.id } }) {
                Task { withAnimation(looks.springs.animation(looks.springs.place)) { scroll.scrollTo(edge: .bottom) } }
            }
        }
        .onChange(of: kind) { _, now in if now != 0 { scroll.scrollTo(edge: .top) } }
        .onChange(of: state.dropped) { withAnimation(looks.springs.animation(looks.springs.place)) { scroll.scrollTo(edge: .top) } }
        .onChange(of: state.nudged) { _, beat in
            guard let beat, let i = rows.firstIndex(where: { $0.id == ImageRow.song(beat.key) }) else { return }
            withAnimation(looks.springs.animation(looks.springs.place)) { scroll.scrollTo(y: max(0, CGFloat(i) * rowHeight - rowHeight)) }
            guard !looks.springs.reduced else { return }
            withAnimation(looks.springs.animation(looks.springs.quick)) { stirring = rows[i].id }
            Task {
                await GlideClock.shared.beat(160)
                withAnimation(looks.springs.animation(looks.springs.place)) { stirring = nil }
            }
        }
        .accessibilityIdentifier("inboxImageRows")
    }

    /// A row on its way in: up from a little under its place, or from where it was picked.
    private struct Arriving<Content: View>: View {
        var wait: Double
        var from: CGFloat?
        var springs: InboxSprings
        @ViewBuilder var content: Content
        @State private var shown: CGFloat
        @State private var off: CGFloat

        init(wait: Double, from: CGFloat?, springs: InboxSprings, @ViewBuilder content: () -> Content) {
            self.wait = wait
            self.from = from
            self.springs = springs
            self.content = content()
            _shown = State(initialValue: from == nil ? 0 : 1)
            _off = State(initialValue: from ?? 20)
        }

        var body: some View {
            content
                .environment(\.imageRowShown, shown)
                .opacity(shown)
                .offset(y: springs.reduced && from == nil ? 0 : off)
                .onAppear {
                    withAnimation(springs.animation(springs.place, delay: from != nil || springs.reduced ? 0 : wait)) {
                        shown = 1
                        off = 0
                    }
                }
        }
    }
}

/// What a row is, whatever moves it.
struct ImageRowContent: View {
    var row: ImageRow
    var looks: ImageLooks
    var swipes: SwipePulls
    var does: ImageRowsDo
    var at = 0

    private var page: InboxImagePageModel { does.page }

    var body: some View {
        switch row {
        case .song(let song, let now, let playing):
            ImageSongRow(song: song, now: now, playing: playing, looks: looks, swipe: swipes[song.key], does: does)
        case .clip: ImageClipRow(looks: looks) { page.pasted($0) }
        case .trouble(let trouble):
            switch trouble {
            case .noAccount: ImageWayOnRow(text: InboxImageCopy.unlooked, key: InboxImageCopy.addAccount, looks: looks) { page.addAccount() }
            case .reconnect: ImageWayOnRow(text: InboxImageCopy.unlooked, key: String(localized: "Reconnect"), looks: looks) { page.reconnect() }
            case .offline: ImageWayOnRow(text: InboxImageCopy.offline, key: InboxImageCopy.lookAgain, looks: looks) { page.lookAgain() }
            case .unreachable: ImageWayOnRow(text: InboxImageCopy.unlooked, key: InboxImageCopy.lookAgain, looks: looks) { page.lookAgain() }
            }
        case .unread: ImageWayOnRow(text: InboxImageCopy.notRead, key: InboxImageCopy.reread, looks: looks) { page.readUnread() }
        case .hit(let hit): ImageHitRow(hit: hit, looks: looks, onHear: { page.hear(hit) }) { does.picked(hit, at) }
        case .list(let list): ImageListRow(list: list, looks: looks) { page.addToPlaylist(list.key) }
        case .said(let text):
            Text(text)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(looks.scheme.onSurfaceVariant)
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .padding(.horizontal, 24)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .seeking:
            RowLoader(shown: true, looks: looks)
                .padding(.leading, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }
    }
}

// MARK: - A song

/// A song of the list. Found: a tap plays it (the cover turns while it does) and pauses it, a long press opens its menu; its
/// key keeps it, and while it plays one more swaps it. Pulled to the start it is kept too, to the end it is swapped. Still
/// being looked for, it has its words and the shape the cover will grow out of.
private struct ImageSongRow: View {
    var song: ImageSongUI
    var now: Bool
    var playing: Bool
    var looks: ImageLooks
    var swipe: SwipePull
    var does: ImageRowsDo

    @State private var pressing = false

    private var page: InboxImagePageModel { does.page }

    var body: some View {
        let scheme = looks.scheme
        let looking = song.state == .looking
        let keep = SwipePillAction(look: look("library_add", armed: "library_added", InboxImageCopy.save, InboxImageCopy.saved),
                                   enabled: song.found && !song.saved, ends: .returns) { page.save(song.key) }
        let other = SwipePillAction(look: look("repeat", armed: "repeat", InboxImageCopy.swap, InboxImageCopy.swap, glyph: .swap),
                                    enabled: !looking, ends: .returns) { page.openWords(song.key) }
        let ink = now ? scheme.onPrimaryContainer : scheme.onSurface
        SwipePillFrame(swipe: swipe, toStart: keep, toEnd: other) {
            ZStack {
                HStack(spacing: 0) {
                    // Read as the row itself: what a tap on it does.
                    HStack(spacing: 0) {
                        lead.frame(width: 48, height: 48).padding(.leading, 8)
                        RowText(title: song.title, line: song.artist ?? "", ink: ink, line2: now ? ink.opacity(0.78) : scheme.onSurfaceVariant)
                            .padding(.leading, 16)
                    }
                    .contentShape(.accessibility, .rect)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel([song.title, song.artist ?? ""].filter { !$0.isEmpty }.joined(separator: ", "))
                    .accessibilityValue(song.state == .looking ? InboxImageCopy.lookingOne : song.state == .unlooked ? InboxImageCopy.unlooked : "")
                    .accessibilityHint(song.found ? (playing ? InboxOriginalCopy.pause : InboxOriginalCopy.play) : song.state == .unlooked ? InboxImageCopy.lookAgain : "")
                    .accessibilityAddTraits(now ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { page.play(song.key) }
                    .accessibilityActions {
                        if song.found { Button(InboxImageCopy.more) { does.menu(song.key) } }
                        if song.state != .looking { Button(InboxImageCopy.swap) { page.openWords(song.key) } }
                        Button(InboxImageCopy.remove) { page.remove(song.key) }
                    }
                    .accessibilityIdentifier("inboxImageSong-\(song.key)")
                    if song.found {
                        // Whoever hears the wrong song looks here: the row that plays says it can be another.
                        if now {
                            RowKey(icon: .swap, tint: scheme.onPrimaryContainer, label: "\(InboxImageCopy.swap) \(song.title)", id: "swap") {
                                page.openWords(song.key)
                            }
                            .transition(.scale(scale: 0.4).combined(with: .opacity))
                        }
                        RowKey(icon: .yoin(song.saved ? "library_added" : "library_add"),
                               tint: now ? scheme.onPrimaryContainer : song.saved ? scheme.primary : scheme.onSurfaceVariant,
                               label: "\(song.saved ? InboxImageCopy.saved : InboxImageCopy.save) \(song.title)", id: "save") {
                            page.save(song.key)
                        }
                        .disabled(song.saved)
                        .padding(.trailing, 8)
                    } else {
                        Color.clear.frame(width: 24)
                    }
                }
            }
            .frame(maxHeight: .infinity)
            .background {
                Capsule().fill(scheme.surfaceContainerLow)
                    .overlay { Capsule().fill(scheme.onSurface.opacity(pressing ? 0.06 : 0)) }
                    .overlay { Capsule().fill(scheme.primaryContainer).opacity(now ? 1 : 0) }
            }
            .animation(looks.springs.animation(looks.springs.close), value: now)
            .animation(Yoin.effects, value: pressing)
            .contentShape(.capsule)
            .onSecondaryClick { if song.found { does.menu(song.key) } }
            .onTapGesture {
                guard !looking else { return }
                ImageFeel.tick()
                page.play(song.key)
            }
            .onLongPressGesture(minimumDuration: 0.4) {
                guard song.found else { return }
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                does.menu(song.key)
            } onPressingChanged: { pressing = $0 && !looking }
            .accessibilityElement(children: .contain)
        }
    }

    private func look(_ icon: String, armed: String, _ label: String, _ done: String, glyph: ImageIcon? = nil) -> SwipePillLook {
        SwipePillLook(icon: icon, armedIcon: armed, glyph: glyph, solidAdded: glyph == nil, label: label, doneLabel: done, container: looks.quiet,
                      onContainer: looks.scheme.onSurface, armedContainer: looks.scheme.primary, onArmedContainer: looks.scheme.onPrimary)
    }

    /// The cover grows out of the shape that was looking.
    private var lead: some View {
        ZStack {
            RowLoader(shown: song.state == .looking, looks: looks)
            if song.state == .unlooked {
                YoinIcon("cloud", size: 24).foregroundStyle(looks.scheme.onSurfaceVariant).transition(.scale(scale: 0.4).combined(with: .opacity))
            } else if song.state != .looking, let palette = song.palette {
                RowCover(palette: palette, held: now, turning: playing, looks: looks).transition(.scale(scale: 0.01))
            }
        }
        .animation(looks.springs.animation(looks.springs.place), value: song.state)
    }
}

/// A cover at the row's start: square at rest, round and turning while it plays.
private struct RowCover: View {
    var palette: CoverPalette
    var held = false
    var turning = false
    var looks: ImageLooks

    @Environment(\.imageRowShown) private var shown

    var body: some View {
        Turning(on: turning && !looks.springs.reduced, held: held, springs: looks.springs) {
            CoverArt(palette: palette, cornerRadius: 0, maxPixel: 160)
                .frame(width: 48, height: 48)
                .clipShape(.rect(cornerRadius: held ? 24 : 8, style: held ? .circular : .continuous))
                .animation(looks.springs.animation(looks.springs.close), value: held)
        }
        .scaleEffect(0.6 + 0.4 * shown)
    }

    /// It keeps the turn it stopped at while it is held, and is straight again once it isn't.
    private struct Turning<Content: View>: View {
        var on: Bool
        var held: Bool
        var springs: InboxSprings
        @ViewBuilder var content: Content
        /// A record's own, degrees a second.
        private static var speed: Double { 80 }
        @State private var turned: Double = 0
        @State private var since: Date?

        var body: some View {
            TimelineView(.animation(paused: !on)) { time in
                content.rotationEffect(.degrees(held ? angle(time.date) : 0))
            }
            .onChange(of: on, initial: true) { _, now in
                if now { since = .now } else if let was = since {
                    turned += Date.now.timeIntervalSince(was) * Self.speed * LaunchConfig.animationSpeed
                    since = nil
                }
            }
            .onChange(of: held) { _, now in
                guard !now else { return }
                turned = turned.truncatingRemainder(dividingBy: 360)
                withAnimation(springs.animation(springs.close)) { turned = 0 }
            }
        }

        private func angle(_ now: Date) -> Double {
            turned + (since.map { max(0, now.timeIntervalSince($0)) * Self.speed * LaunchConfig.animationSpeed } ?? 0)
        }
    }
}

private struct RowLoader: View {
    var shown: Bool
    var looks: ImageLooks
    var body: some View { InboxSeekingShape(shown: shown, color: looks.scheme.primary).frame(width: 36, height: 36).frame(width: 48, height: 48) }
}

private struct RowText: View {
    var title: String
    var line = ""
    var ink: Color
    var line2: Color

    @Environment(\.imageRowShown) private var shown

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).yoinRole(Tokens.type.titleSmall).foregroundStyle(ink)
            if !line.isEmpty { Text(line).yoinRole(Tokens.type.bodySmall).foregroundStyle(line2) }
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity, alignment: .leading)
        .offset(x: (1 - shown) * -12)
        .accessibilityHidden(true)
    }
}

/// A key at a row's end.
private struct RowKey: View {
    var icon: ImageIcon
    var tint: Color
    var label: String
    var id: String
    var action: () -> Void

    var body: some View {
        Button {
            ImageFeel.done()
            action()
        } label: {
            ImageTurningGlyph(icon: icon, tint: tint).frame(width: 48, height: 48).contentShape(.circle)
        }
        .buttonStyle(ImagePress()).pointerHighlight()
        .accessibilityLabel(label)
        .accessibilityIdentifier("inboxImageRow-\(id)")
    }
}

// MARK: - The other rows

/// Something copied in another app. What it is is only known once the system's own Paste is pressed.
private struct ImageClipRow: View {
    var looks: ImageLooks
    var onPaste: (String) -> Void

    var body: some View {
        HStack(spacing: 0) {
            ImageGlyph(icon: .paste)
                .foregroundStyle(looks.scheme.onSurface)
                .frame(width: 48, height: 48)
                .background(looks.quiet, in: .circle)
                .padding(.leading, 8)
            RowText(title: InboxImageCopy.addToList, ink: looks.scheme.onSurface, line2: looks.scheme.onSurfaceVariant)
                .padding(.leading, 16)
            InboxPasteKey(tint: looks.scheme.onPrimary, ground: looks.scheme.primary, wordsOnly: true) { _, text in onPaste(text ?? "") }
                .frame(width: 48, height: 48)
                .padding(.trailing, 8)
        }
        .frame(maxHeight: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("inboxImageClip")
    }
}

/// What is wrong in a few words, and the key that helps.
private struct ImageWayOnRow: View {
    var text: String
    var key: String
    var looks: ImageLooks
    var action: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Text(text)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(looks.scheme.onSurfaceVariant)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                ImageFeel.tick()
                action()
            } label: {
                Text(key)
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(looks.scheme.onSurface)
                    .lineLimit(1)
                    .padding(.horizontal, 20)
                    .frame(minHeight: 48)
                    .background(looks.quiet, in: .capsule)
            }
            .buttonStyle(ImagePress(by: 0.04))
            .accessibilityIdentifier("inboxImageWayOn")
        }
        .padding(.leading, 24)
        .padding(.trailing, 8)
        .frame(maxHeight: .infinity)
    }
}

/// A row that is one key: what it says, and what it does.
private struct TapRow<Content: View>: View {
    var ground: Color
    var looks: ImageLooks
    var action: () -> Void
    @ViewBuilder var content: Content
    @State private var pressed = false

    var body: some View {
        Button {
            ImageFeel.done()
            action()
        } label: { content.frame(maxHeight: .infinity) }
            .buttonStyle(ImagePressing(pressed: $pressed))
            .background { Capsule().fill(ground).overlay { Capsule().fill(looks.scheme.onSurface.opacity(pressed ? 0.06 : 0)) } }
            .animation(Yoin.effects, value: pressed)
            .animation(looks.springs.animation(looks.springs.close), value: ground)
    }
}

/// A song it may be: a tap takes it, its cover lets it be heard first.
private struct ImageHitRow: View {
    var hit: ImageHitUI
    var looks: ImageLooks
    var onHear: () -> Void
    var onTake: () -> Void

    var body: some View {
        let scheme = looks.scheme
        TapRow(ground: scheme.surfaceContainerLow, looks: looks, action: onTake) {
            HStack(spacing: 0) {
                Color.clear.frame(width: 72)
                RowText(title: hit.title, line: hit.line, ink: scheme.onSurface, line2: scheme.onSurfaceVariant)
                if hit.current {
                    YoinIcon("check", size: 24).foregroundStyle(scheme.primary).padding(.horizontal, 20)
                } else if let length = hit.length {
                    Text(length).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant).monospacedDigit().padding(.horizontal, 20)
                }
            }
        }
        .accessibilityLabel([hit.title, hit.line, hit.current ? InboxImageCopy.current : ""].filter { !$0.isEmpty }.joined(separator: ", "))
        .accessibilityHint(InboxImageCopy.confirm)
        .accessibilityIdentifier("inboxImageHit-\(hit.key)")
        .overlay(alignment: .leading) {
            Button {
                ImageFeel.tick()
                onHear()
            } label: {
                RowCover(palette: hit.palette, held: hit.heard, turning: hit.heard, looks: looks)
                    .padding(.leading, 8)
                    .frame(width: 64)
                    .frame(maxHeight: .infinity)
                    .contentShape(.rect)
            }
            .buttonStyle(ImagePress(by: 0.12))
            .accessibilityLabel("\(hit.heard ? InboxOriginalCopy.pause : InboxOriginalCopy.play) \(hit.title)")
            .accessibilityIdentifier("inboxImageHear-\(hit.key)")
        }
    }
}

/// A playlist they can go into; once they are, a check and its colour.
private struct ImageListRow: View {
    var list: ImageListUI
    var looks: ImageLooks
    var action: () -> Void

    var body: some View {
        let scheme = looks.scheme
        TapRow(ground: list.on ? looks.quiet : scheme.surfaceContainerLow, looks: looks, action: action) {
            HStack(spacing: 0) {
                RowCover(palette: list.palette ?? CoverPalette(a: .gray, b: .gray, c: .gray, letterName: list.name), looks: looks).padding(.leading, 8)
                RowText(title: list.name, ink: scheme.onSurface, line2: scheme.onSurfaceVariant).padding(.leading, 16)
                ImageTurningGlyph(icon: .yoin(list.on ? "check" : "add"), tint: list.on ? scheme.primary : scheme.onSurfaceVariant)
                    .padding(.horizontal, 20)
            }
        }
        .accessibilityLabel(list.name)
        .accessibilityValue(list.on ? InboxImageCopy.inList : "")
        .accessibilityHint(InboxImageCopy.addAll)
        .accessibilityIdentifier("inboxImageList-\(list.key)")
    }
}

// MARK: - The prints

/// The songs that aren't sure or not there, as playlist matching pins them up: the words as the picture has them, and what
/// they may be. The newest stands first.
private struct ImagePrints: View {
    var songs: [ImageSongUI]
    var nudged: ImageBeat?
    var height: CGFloat
    var looks: ImageLooks
    var does: ImageRowsDo

    @State private var stirring: String?

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 12) {
                    ForEach(songs) { song in
                        let unsure = song.state == .review
                        InboxMatchPrint(
                            title: song.words, line: unsure ? InboxImageCopy.unsure : InboxImageCopy.notFound,
                            candidate: unsure ? song.palette.map { .init(title: song.title, artist: song.artist ?? "", palette: $0) } : nil,
                            seed: Int(song.key.utf8.reduce(UInt32(7)) { ($0 &* 31) &+ UInt32($1) } & 0xFFFF), titleLines: 2,
                            value: unsure ? InboxImageCopy.unsure : InboxImageCopy.notFound, hint: InboxImageCopy.swap, id: song.key,
                            scheme: looks.scheme, onSearch: { does.page.openWords(song.key) }, onTake: { does.page.confirm(song.key) },
                            onRemove: { does.page.remove(song.key) })
                            .scaleEffect(stirring == song.key ? 0.95 : 1)
                            .transition(.scale(scale: 0.6).combined(with: .opacity))
                    }
                }
                // The leaning corners reach past the row's own bounds.
                .padding(.horizontal, 8)
                .padding(.vertical, 16)
                .animation(looks.springs.animation(looks.springs.place), value: songs.map(\.key))
            }
            .scrollIndicators(.hidden)
            .frame(height: height)
            .onChange(of: nudged) { _, beat in
                guard let beat, songs.contains(where: { $0.key == beat.key }) else { return }
                withAnimation(looks.springs.animation(looks.springs.place)) { proxy.scrollTo(beat.key) }
                guard !looks.springs.reduced else { return }
                withAnimation(looks.springs.animation(looks.springs.quick)) { stirring = beat.key }
                Task {
                    await GlideClock.shared.beat(160)
                    withAnimation(looks.springs.animation(looks.springs.place)) { stirring = nil }
                }
            }
        }
    }
}

// MARK: - On its way down

/// Words just sent off with ↓, or brought from another app: into their rows where the list is, else into Done (Android
/// ImageFalling, ImageDropping).
struct ImageFalling: Hashable {
    /// The songs in the air.
    struct Drop: Hashable, Identifiable {
        var beat: ImageBeat
        var key: String
        /// Into the list; else into Done.
        var toList: Bool
        /// The songs of a text fall one just after the other.
        var order = 0
        var id: String { "\(beat.n):\(key)" }
    }
    /// So many of a text's songs fall; no screen shows more.
    static let most = 12
    static let next: TimeInterval = 0.034

    var drops: [Drop] = []
    /// The rows they fall into: they are not to be seen there yet.
    var rows: Set<String> { Set(drops.filter(\.toList).map { ImageRow.song($0.key) }) }

    /// All of [beat]: each into its row, or as one into Done.
    static func drops(_ beat: ImageBeat, toList: Bool) -> [Drop] {
        guard toList else { return [Drop(beat: beat, key: beat.key, toList: false)] }
        return beat.keys.prefix(most).enumerated().map { Drop(beat: beat, key: $1, toList: true, order: $0) }
    }
}

/// One of them, from the field ([from]) to where it goes ([to]).
struct ImageFallingDrop: View {
    var drop: ImageFalling.Drop
    /// Its row, where the list is.
    var row: ImageRow?
    var from: CGRect
    var to: CGRect
    var looks: ImageLooks
    var does: ImageRowsDo
    var direction: LayoutDirection
    var landed: () -> Void

    @State private var fall: CGFloat = 0
    @State private var swipes = SwipePulls()

    var body: some View {
        ZStack {
            Capsule().fill(looks.scheme.surfaceContainerHighest).opacity(row == nil ? 1 : 1 - fall)
            Group {
                if let row {
                    ImageRowContent(row: row, looks: looks, swipes: swipes, does: does)
                } else {
                    Text(drop.beat.words)
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(looks.scheme.onSurface)
                        .lineLimit(1)
                        .padding(.horizontal, 24)
                }
            }
            .environment(\.layoutDirection, direction)
        }
        .modifier(Falling(fall: fall, from: from, to: to))
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear {
            withAnimation(looks.springs.animation(looks.springs.place, delay: Double(drop.order) * ImageFalling.next), completionCriteria: .logicallyComplete) { fall = 1 } completion: { landed() }
        }
    }

    private struct Falling: ViewModifier, @preconcurrency Animatable {
        var fall: CGFloat
        var from: CGRect
        var to: CGRect
        var animatableData: CGFloat {
            get { fall }
            set { fall = newValue }
        }

        func body(content: Content) -> some View {
            func way(_ a: CGFloat, _ b: CGFloat) -> CGFloat { a + (b - a) * fall }
            return content
                .frame(width: max(0, way(from.width, to.width)), height: max(0, way(from.height, to.height)))
                .clipShape(.capsule)
                .position(x: way(from.midX, to.midX), y: way(from.midY, to.midY))
        }
    }
}
