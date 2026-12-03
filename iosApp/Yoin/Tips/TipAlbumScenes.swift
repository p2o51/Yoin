import SwiftUI
import YoinShared

/*
 * An album page on the demo phone (Android ui/tips/TipLibraryScenes.kt `DemoAlbumPage`): the app's own page
 * (`AlbumDetailView(album:demo:)`) over a made-up album, its track list pulled up, under the detail bar's
 * Play split. A song's hold raises the song sheet (TipSongSheet.swift).
 */

/// The album page with its track list up, and the bar's Play split over its foot.
struct DemoAlbumPage: View {
    var album: Album
    var demo: AlbumPageDemo
    /// ▾ beside Play was tapped (nil: the split is only looked at).
    var onPlayMenu: (() -> Void)? = nil

    init(album: Album, demo: AlbumPageDemo, onPlayMenu: (() -> Void)? = nil) {
        self.album = album
        self.demo = demo
        self.onPlayMenu = onPlayMenu
    }

    /// The track list up, a song's hold told.
    init(album: Album, onLongPress: @escaping (Int) -> Void) {
        self.init(album: album, demo: AlbumPageDemo(notedTrack: TipDemo.notedTrack, onLongPress: onLongPress))
    }

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            AlbumDetailView(album: album, demo: demo)
                .safeAreaPadding(.top, DemoPhoneMetrics.statusBar)
            DemoPlaySplit(album: album, onMenu: onPlayMenu)
                .padding(.leading, 14)
                .padding(.bottom, DemoHomeMetrics.barBottom)
        }
    }
}

/// The detail bar's Play split (ShellBar.playSplit: 156 wide, 2 apart, inner corners 4, the cover's primary in
/// both halves' glass), as it floats over an album page with nothing playing. Looked at, not pressed.
struct DemoPlaySplit: View {
    var album: Album
    /// ▾'s tap (nil: the split is only looked at).
    var onMenu: (() -> Void)? = nil
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let s = CoverScheme(album: album, dark: colorScheme == .dark)
        let tint = s.primary.opacity(0.85)
        let inner = Tokens.bar.SPLIT_INNER_CORNER.cg
        GlassEffectContainer(spacing: 0) {
            HStack(spacing: Tokens.bar.SPLIT_GAP.cg) {
                HStack(spacing: 8) {
                    YoinIcon("play_filled", size: 20)
                    Text("Play").font(.gsf(16, .medium))
                }
                .foregroundStyle(s.onPrimary)
                .padding(.horizontal, 16)
                .frame(maxWidth: .infinity)
                .frame(height: 60)
                .yGlassEffect(.regular.tint(tint), solid: tint,
                             in: UnevenRoundedRectangle(topLeadingRadius: 30, bottomLeadingRadius: 30,
                                                        bottomTrailingRadius: inner, topTrailingRadius: inner))
                YoinIcon("chevron_down", size: 22)
                    .foregroundStyle(s.onPrimary)
                    .padding(.horizontal, 14)
                    .frame(height: 60)
                    .contentShape(.rect)
                    .onTapGesture { onMenu?() }
                    .yGlassEffect(.regular.tint(tint), solid: tint,
                                 in: UnevenRoundedRectangle(topLeadingRadius: inner, bottomLeadingRadius: inner,
                                                            bottomTrailingRadius: 30, topTrailingRadius: 30))
                    .demoTarget("playMenu")
            }
        }
        .frame(width: Tokens.bar.SPLIT_WIDTH.cg, height: 60)
        .allowsHitTesting(onMenu != nil)
    }
}

// MARK: - Song quick actions

/// Long-press a song on an album: its sheet (Play next, Add to queue, Favorite, Share on top). A tap above
/// the sheet sends it down.
struct SongMenuDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var open = false
    @State private var row = SongMenuDemo.heldRow

    /// The row the demo holds.
    static let heldRow = 2
    private let album = TipDemo.albumPage

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            open = false
            try await DemoTiming.delay(300)
            try await finger.moveTo("row\(Self.heldRow)", fx: 0.45)
            try await finger.hold {
                row = Self.heldRow
                open = true
            }
            try await finger.lift()
            try await DemoTiming.delay(1_800)
            // On the page above the sheet.
            try await finger.moveTo("row0", fx: 0.5)
            try await finger.tap { open = false }
            try await DemoTiming.delay(500)
        }) {
            DemoSheetStage(open: open, onDismiss: { open = false }) {
                DemoAlbumPage(album: album) { i in
                    row = i
                    open = true
                }
            } sheet: {
                DemoSongSheet(track: PlaylistEntry(album: album, track: album.tracks[min(row, album.tracks.count - 1)]),
                              scheme: scheme) { open = false }
            }
        }
    }
}

// MARK: - Offline downloads

/// A Subsonic song's Download in its sheet: long-press a song, tap Download, and the next time the sheet
/// says Remove download (the sheet's own row and words, OfflineDownloads.rowLabel).
struct DownloadsDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var open = false
    @State private var downloaded = false
    @State private var row = SongMenuDemo.heldRow

    private let album = TipDemo.albumPage
    private var status: OfflineDownloads.Status { downloaded ? .downloaded : .none }

    /// The sheet is up and laid out before the finger looks for a row in it.
    private func sheetUp() async throws { try await DemoTiming.delay(DemoTiming.springMs) }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            open = false
            downloaded = false
            try await DemoTiming.delay(300)
            try await finger.moveTo("row\(SongMenuDemo.heldRow)", fx: 0.45)
            try await finger.hold {
                row = SongMenuDemo.heldRow
                open = true
            }
            try await sheetUp()
            try await finger.moveTo(DemoSongSheetRows.offlineTarget(.none), fx: 0.4)
            try await DemoTiming.delay(250)
            try await finger.tap {}
            // The row answers first; the sheet goes down once the dot has left it.
            withAnimation(Yoin.effects) { downloaded = true }
            try await finger.lift()
            open = false
            try await DemoTiming.delay(900)
            try await finger.moveTo("row\(SongMenuDemo.heldRow)", fx: 0.45)
            try await finger.hold { open = true }
            try await sheetUp()
            try await finger.moveTo(DemoSongSheetRows.offlineTarget(.downloaded), fx: 0.4)
            try await DemoTiming.delay(300)
            try await finger.lift()
            try await DemoTiming.delay(1_800)
            // Close on the page above the sheet, not on the sheet's song.
            try await finger.moveTo(x: 0.5, y: 0.12)
            try await finger.tap { open = false }
            finger.hide()
            try await DemoTiming.delay(500)
        }) {
            DemoSheetStage(open: open, onDismiss: { open = false }) {
                DemoAlbumPage(album: album) { i in
                    row = i
                    open = true
                }
            } sheet: {
                DemoSongSheet(track: PlaylistEntry(album: album, track: album.tracks[min(row, album.tracks.count - 1)]),
                              scheme: scheme, offline: status,
                              onOffline: { withAnimation(Yoin.effects) { downloaded.toggle() } }) { open = false }
            }
        }
    }
}

// MARK: - Album notes

/// Album notes (Android AlbumStickiesDemo): a tap on the scrapbook's bare paper pins a new sticky and opens it
/// as its editor; the words go in and it stays on the page beside the one already there. Built from the
/// scrapbook's own pieces (dot paper, cover, review clipping, ScrapStickyCard / ScrapStickyEditor /
/// DashedSticky, the shared tilts). The demo's editor never takes the focus, so no keyboard comes up over the
/// tip; a sticky the user writes in the phone stays for the visit.
struct AlbumStickiesDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @Environment(\.colorScheme) private var colorScheme
    @State private var notes: [AlbumNote] = [AlbumStickiesDemo.note(0, AlbumStickiesDemo.first)]
    @State private var open = false
    @State private var draft = ""

    /// Android's demo words (TipScrapbookScenes.kt), note text rather than UI copy.
    static let review = "Late summer, windows down."
    static let first = "Bought the vinyl at the harbour market"
    static let second = "Side B is for 2 a.m."

    private let album = TipDemo.albums[0]

    private static func note(_ i: Int, _ words: String) -> AlbumNote {
        AlbumNote(id: "tip-an-\(i)", provider: TipDemo.provider, albumId: TipDemo.albums[0].id.rawId, content: words,
                  createdAt: Int64(i + 1), updatedAt: Int64(i + 1), albumName: TipDemo.albums[0].title,
                  artist: TipDemo.albums[0].artist)
    }

    private func tilt(_ key: String) -> Double {
        Double(ScrapbookTilt.shared.tilt(seed: album.id.rawId, key: key, set: ScrapbookTilt.shared.PAPER))
    }

    private func save() {
        let words = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        withAnimation(Yoin.spatial) {
            if !words.isEmpty { notes.append(Self.note(notes.count, words)) }
            open = false
        }
    }

    private func startNew() {
        guard !open else { return }
        draft = ""
        withAnimation(Yoin.spatial) { open = true }
    }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            open = false
            draft = ""
            notes = [Self.note(0, Self.first)]
            try await DemoTiming.delay(900)
            // Bare paper under the page's pieces.
            try await finger.moveTo("scrapPaper", fx: 0.5, fy: 0.88)
            try await finger.tap { startNew() }
            try await DemoTiming.delay(700)
            try await finger.lift()
            for c in Self.second {
                draft.append(c)
                try await DemoTiming.delay(55)
            }
            try await DemoTiming.delay(900)
            save()
            try await DemoTiming.delay(2_400)
        }) {
            GeometryReader { g in
                page(width: g.size.width)
            }
        }
    }

    private func page(width: CGFloat) -> some View {
        let dark = colorScheme == .dark
        let s = CoverScheme(album: album, dark: dark)
        let cover = Tokens.detail.SCRAPBOOK_COVER.cg
        let reviewTilt = tilt("review")
        let stickies = ScrapStickyRules.stickies(notes, reviewTilt: reviewTilt) { tilt($0) }
        return VStack(alignment: .leading, spacing: 4) {
            CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                .frame(width: cover, height: cover)
                .clipShape(.rect(cornerRadius: Tokens.shape.HERO.cg, style: .continuous))
                .rotationEffect(.degrees(Double(ScrapbookTilt.shared.tilt(seed: album.id.rawId, key: "cover",
                                                                           set: ScrapbookTilt.shared.COVER))))
                .padding(.bottom, 12)
            NoteMarkupText(text: Self.review, size: 15, mentionColor: s.onPrimaryContainer, glyphColor: s.primary)
                .foregroundStyle(s.onPrimaryContainer)
                .padding(.horizontal, 16).padding(.vertical, 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(s.primaryContainer, in: .rect(cornerRadius: Tokens.shape.CARD.cg, style: .continuous))
                .rotationEffect(.degrees(reviewTilt))
            VStack(alignment: .leading, spacing: 10) {
                ForEach(stickies) { sticky in
                    ScrapStickyCard(text: sticky.text, scheme: s)
                        .rotationEffect(.degrees(sticky.tilt))
                }
                if open {
                    ScrapStickyEditor(text: $draft, scheme: s, autoFocus: false, onSave: save,
                                      onCancel: { withAnimation(Yoin.spatial) { open = false } })
                        .rotationEffect(.degrees(0.6 * 0.4))
                } else {
                    DashedSticky(scheme: s, action: startNew)
                }
            }
            .frame(width: min(0.72 * max(0, width - 32), Tokens.detail.SCRAPBOOK_STICKY_MAX_WIDTH.cg), alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .trailing)
            .padding(.top, -Tokens.detail.SCRAPBOOK_STICKY_TUCK.cg)
        }
        .padding(.horizontal, 16)
        .padding(.top, DemoPhoneMetrics.statusBar + 16)
        .frame(width: width, alignment: .topLeading)
        .frame(maxHeight: .infinity, alignment: .top)
        .background {
            DotPaper(color: s.outlineVariant.opacity(dark ? 0.35 : 0.45))
                .contentShape(.rect)
                .onTapGesture { startNew() }
        }
        .background(s.surface)
        .demoTarget("scrapPaper")
    }
}

// MARK: - Mention in notes

/// Type @ in a note or review to mention a song, album, or artist.
struct NoteMentionsTipDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var picked = false

    private let album = TipDemo.albums[0]

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            picked = false
            try await DemoTiming.delay(800)
            try await finger.moveTo("mentionPick")
            try await finger.tap { withAnimation(Yoin.spatial) { picked = true } }
            try await finger.lift()
            try await DemoTiming.delay(2_200)
        }) {
            VStack(alignment: .leading, spacing: 12) {
                Text(picked ? "Play right after @\(album.title)" : "Play right after @Har")
                    .font(.gsf(15))
                    .foregroundStyle(scheme.onPrimaryContainer)
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(scheme.primaryContainer, in: .rect(cornerRadius: 16, style: .continuous))

                if !picked {
                    Button { withAnimation(Yoin.spatial) { picked = true } } label: {
                        HStack(spacing: 10) {
                            CoverArt(palette: album.palette, cornerRadius: 0, seed: album.seed)
                                .frame(width: 36, height: 36)
                                .clipShape(.rect(cornerRadius: 6, style: .continuous))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(album.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
                                Text(album.artist).yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                            }
                            Spacer()
                        }
                        .padding(10)
                        .background(scheme.surfaceContainerHigh, in: .rect(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .demoTarget("mentionPick")
                }
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.top, DemoPhoneMetrics.statusBar + 20)
            .background(scheme.surface)
        }
    }
}

// MARK: - Mentioned in

/// Scroll to the bottom of an album's Scrapbook to see notes and reviews that mention it.
struct MentionedInDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var focusedLink = false

    private let here = TipDemo.albums[1]
    private let from = TipDemo.albums[0]

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            focusedLink = false
            try await DemoTiming.delay(900)
            try await finger.moveTo("backlinkRow")
            try await finger.tap { withAnimation(Yoin.spatial) { focusedLink = true } }
            try await finger.lift()
            try await DemoTiming.delay(2_200)
        }) {
            VStack(alignment: .leading, spacing: 12) {
                Text(String(localized: "Mentioned in"))
                    .yoinRole(Tokens.type.titleSmall)
                    .foregroundStyle(scheme.onSurfaceVariant)
                Button { withAnimation(Yoin.spatial) { focusedLink.toggle() } } label: {
                    HStack(spacing: 10) {
                        CoverArt(palette: from.palette, cornerRadius: 0, seed: from.seed)
                            .frame(width: 40, height: 40)
                            .clipShape(.rect(cornerRadius: 8, style: .continuous))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(from.title).yoinRole(Tokens.type.titleSmall).foregroundStyle(scheme.onSurface)
                            Text("Play it right after \(here.title)").yoinRole(Tokens.type.bodySmall).foregroundStyle(scheme.onSurfaceVariant)
                        }
                        Spacer()
                    }
                    .padding(12)
                    .background(focusedLink ? scheme.primaryContainer : scheme.surfaceContainerHigh,
                                in: .rect(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)
                .demoTarget("backlinkRow")
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.top, DemoPhoneMetrics.statusBar + 24)
            .background(scheme.surface)
        }
    }
}

// MARK: - Jump to an artist

/// Jump to an artist (Android AlbumArtistLinkDemo): on the album page the artist name under the title is a link; a
/// tap and the artist's own page comes in from the side with their albums, the one this was and the other.
struct AlbumArtistLinkDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var onArtist = false

    private let album = TipDemo.pageAlbum(0)

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            withAnimation(Yoin.effects) { onArtist = false }
            try await DemoTiming.delay(1_100)
            try await finger.moveTo("artistName", fx: 0.4)
            try await DemoTiming.delay(350)
            try await finger.tap { withAnimation(Yoin.spatial) { onArtist = true } }
            try await finger.lift()
            try await DemoTiming.delay(3_000)
        }) {
            GeometryReader { geo in
                ZStack {
                    if onArtist {
                        ArtistDetailView(ref: ArtistRef(album.artist), demo: TipDemo.artistPage(of: album),
                                         onDemoBack: { withAnimation(Yoin.spatial) { onArtist = false } })
                            .safeAreaPadding(.top, DemoPhoneMetrics.statusBar)
                            .transition(.asymmetric(insertion: .offset(x: geo.size.width / 3).combined(with: .opacity),
                                                    removal: .opacity))
                    } else {
                        DemoAlbumPage(album: album, demo: AlbumPageDemo(
                            hero: true, review: (TipDemo.artistReview, nil),
                            onArtist: { withAnimation(Yoin.spatial) { onArtist = true } }))
                            .transition(.asymmetric(insertion: .opacity,
                                                    removal: .offset(x: -geo.size.width / 6).combined(with: .opacity)))
                    }
                }
            }
        }
    }
}

// MARK: - Album links

/// Link duplicate albums (Android AlbumLinksDemo): on the album page ▾ beside Play holds Link to…; it lists the
/// albums you left records on, the likely other version first. A pick links the two, and the page now shows that
/// copy's score, review and last play.
struct AlbumLinksTipDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @State private var menu = false
    @State private var picker = false
    @State private var linked = false

    private let album = TipDemo.pageAlbum(0)
    /// The linked copy's last play: two days ago, so the page reads the same every loop.
    private static var linkedAt: Int64 { Int64(Date().timeIntervalSince1970 * 1000) - 2 * 86_400_000 }

    private var page: AlbumPageDemo {
        guard linked else { return AlbumPageDemo(hero: true) }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        return AlbumPageDemo(hero: true, score: TipDemo.linkedScore,
                             review: (TipDemo.linkedReview, HomeHistory.relativeDay(Self.linkedAt, now: now)),
                             lastPlay: HomeHistory.lastPlayLabels(Self.linkedAt, now: now))
    }

    private func pick() {
        withAnimation(Yoin.spatial) { picker = false }
        withAnimation(Yoin.effects) { linked = true }
    }

    var body: some View {
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            menu = false
            picker = false
            linked = false
            try await DemoTiming.delay(1_000)
            try await finger.moveTo("playMenu")
            try await DemoTiming.delay(250)
            try await finger.tap { withAnimation(Yoin.spatialFast) { menu = true } }
            try await DemoTiming.delay(650)
            try await finger.moveTo("menuLinkTo", fx: 0.4)
            try await DemoTiming.delay(250)
            try await finger.tap {
                withAnimation(Yoin.effects) { menu = false }
                withAnimation(Yoin.spatial) { picker = true }
            }
            try await DemoTiming.delay(1_300)
            try await finger.moveTo("linkRow.\(TipDemo.linkPickerRows[0].id)", fx: 0.45)
            try await DemoTiming.delay(300)
            try await finger.tap { pick() }
            try await finger.lift()
            try await DemoTiming.delay(3_200)
        }) {
            DemoSheetStage(open: picker, onDismiss: { withAnimation(Yoin.spatial) { picker = false } }) {
                ZStack(alignment: .bottomLeading) {
                    DemoAlbumPage(album: album, demo: page, onPlayMenu: { withAnimation(Yoin.spatialFast) { menu.toggle() } })
                    if menu {
                        Color.clear.contentShape(.rect)
                            .onTapGesture { withAnimation(Yoin.effects) { menu = false } }
                        DemoPlayMenu(scheme: scheme) {
                            withAnimation(Yoin.effects) { menu = false }
                            withAnimation(Yoin.spatial) { picker = true }
                        }
                        .padding(.leading, 14)
                        .padding(.bottom, DemoHomeMetrics.barBottom + 60 + 10)
                        .transition(.scale(scale: 0.6, anchor: .bottomLeading).combined(with: .opacity))
                    }
                }
            } sheet: {
                DemoSystemSheet(scheme: scheme, heightShare: 0.7) {
                    AlbumLinkPickerSheet(album: album, demo: AlbumLinkPickerDemo(rows: TipDemo.linkPickerRows) { _ in pick() })
                }
            }
        }
    }
}

/// ▾ beside Play, as the system draws its menu (ShellBar's play split): the album's rows down to Link to….
/// The app's menu is a system menu (a window of its own), so the phone draws it in its own words.
struct DemoPlayMenu: View {
    var scheme: CoverScheme
    var onLinkTo: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            row(String(localized: "Shuffle play"))
            Divider().opacity(0.5)
            row(String(localized: "Play next"))
            Divider().opacity(0.5)
            row(String(localized: "Add to queue"))
            Rectangle().fill(scheme.outlineVariant.opacity(0.35)).frame(height: 8)
            Button(action: onLinkTo) { row(String(localized: "Link to…")) }
                .buttonStyle(.plain)
                .demoTarget("menuLinkTo")
        }
        .frame(width: 250)
        .yGlassEffect(.regular.tint(scheme.surfaceContainerHigh.opacity(0.85)), in: .rect(cornerRadius: 24, style: .continuous),
                      solid: scheme.surfaceContainerHigh)
    }

    private func row(_ label: String) -> some View {
        Text(label)
            .font(.gsf(17))
            .foregroundStyle(scheme.onSurface)
            .padding(.horizontal, 18)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .contentShape(.rect)
    }
}

/// A system sheet on the phone (as DemoSongSheet floats): the grabber, glass, [heightShare] of the screen tall.
struct DemoSystemSheet<Content: View>: View {
    var scheme: CoverScheme
    var heightShare: CGFloat
    @ViewBuilder var content: () -> Content

    var body: some View {
        GeometryReader { geo in
            content()
                .padding(.top, 14)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .overlay(alignment: .top) {
                    Capsule()
                        .fill(scheme.onSurfaceVariant.opacity(0.4))
                        .frame(width: DemoSheetMetrics.grabber.width, height: DemoSheetMetrics.grabber.height)
                        .padding(.top, DemoSheetMetrics.grabberTop)
                }
                .background(scheme.surfaceContainerLow)
                .clipShape(.rect(cornerRadius: DemoSheetMetrics.corner, style: .continuous))
                .padding(.horizontal, DemoSheetMetrics.inset)
                .padding(.bottom, DemoSheetMetrics.inset)
                .frame(height: geo.size.height * heightShare)
                .frame(maxHeight: .infinity, alignment: .bottom)
        }
    }
}

// MARK: - Album About

/// Album About (Android AlbumAboutDemo): the scrapbook's About card holds what is known of the record. A tap opens
/// its sheet (AlbumAboutSheetBody: the credits as a receipt, the paragraph), and the question field under them asks
/// a follow-up: it is asked (the dots think) and answered on a card of its own.
struct AlbumAboutTipDemo: View {
    var playing: Bool
    var scheme: CoverScheme
    @Environment(\.colorScheme) private var colorScheme
    @State private var sheet = false
    @State private var asking: [String] = []
    @State private var asks: [AlbumAboutAsk] = []

    /// Android's demo words (TipScrapbookScenes.kt): demo credits and a demo answer, not UI copy.
    static let question = "Where was it recorded?"
    static let answerTitle = "Bayside, in three evenings"
    static let answer = "At Harbour Sound, a two-room studio by the water."
    static let blurb = "Recorded over three evenings in a two-room studio on the bay, warm tape synths under a borrowed acoustic guitar."

    /// Harbour Lights on its scrapbook: four songs, three scored, the second with a note.
    private static let album: Album = {
        var a = TipDemo.pageAlbum(0, tracks: 4)
        for (i, score) in [(0, 8.2), (1, 8.8), (3, 7.6)] { a.tracks[i].rating = score }
        return a
    }()

    private var content: AlbumAboutContent {
        let credits = AlbumAiCredits(label: ["Harbour Records"], producers: [Self.album.artist, "Theo Lind"],
                                     mastering: [], mixing: ["June Okafor"], recordedTime: "Spring 2024",
                                     recordedStudios: [], source: nil, firstReleased: nil)
        return AlbumAboutContent(credits: credits, blurb: Self.blurb, asks: asks, generated: true)
    }

    private func ask(_ question: String) {
        guard asking.isEmpty, asks.isEmpty else { return }
        withAnimation(Yoin.spatial) { asking = [question] }
        Task {
            try? await DemoTiming.delay(1_600)
            answer()
        }
    }

    private func answer() {
        guard !asking.isEmpty else { return }
        withAnimation(Yoin.spatial) {
            asking = []
            asks = [AlbumAboutAsk(question: Self.question, title: Self.answerTitle, answer: Self.answer)]
        }
    }

    var body: some View {
        let about = content
        DemoPhone(playing: playing, scheme: scheme, script: { finger in
            sheet = false
            asking = []
            asks = []
            try await DemoTiming.delay(1_000)
            try await finger.moveTo("aboutCard", fx: 0.45, fy: 0.45)
            try await DemoTiming.delay(250)
            try await finger.tap { withAnimation(Yoin.spatial) { sheet = true } }
            try await finger.lift()
            try await DemoTiming.delay(1_500)
            try await finger.moveTo("askField", fx: 0.4)
            try await DemoTiming.delay(300)
            try await finger.tap { withAnimation(Yoin.spatial) { asking = [Self.question] } }
            try await finger.lift()
            try await DemoTiming.delay(1_600)
            answer()
            try await DemoTiming.delay(3_000)
        }) {
            let s = CoverScheme(album: Self.album, dark: colorScheme == .dark)
            DemoSheetStage(open: sheet, onDismiss: { withAnimation(Yoin.spatial) { sheet = false } }) {
                AlbumScrapbookView(album: Self.album, settled: true, topInset: DemoPhoneMetrics.statusBar,
                                   pageWidth: DemoPhoneMetrics.screenWidth,
                                   demo: ScrapbookDemo(review: TipDemo.artistReview,
                                                       notes: [2: ("1:04", "The bass walks in here")],
                                                       about: about,
                                                       onOpenAbout: { withAnimation(Yoin.spatial) { sheet = true } }))
                    .background(s.surface)
            } sheet: {
                DemoSystemSheet(scheme: scheme, heightShare: 0.9) {
                    // One scroll for the whole sheet, kept at its foot as the answer comes in under the question.
                    ScrollView {
                        AlbumAboutSheetBody(album: Self.album, content: about,
                                            piece: AlbumAboutPiece.of(about, serviceNotes: nil, writing: false),
                                            credits: AlbumCredits.items(Self.album, ai: about.credits), scheme: s,
                                            regenerating: false, asking: asking, notice: nil,
                                            providerName: AiProviderName.current, onRegenerate: {}, onAsk: ask,
                                            scrolls: false, demoQuestion: Self.question)
                    }
                    .defaultScrollAnchor(.top, for: .initialOffset)
                    .defaultScrollAnchor(.bottom, for: .sizeChanges)
                    .scrollIndicators(.hidden)
                    .padding(.top, -14)
                }
            }
        }
    }
}
