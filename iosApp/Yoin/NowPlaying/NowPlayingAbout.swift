import SwiftUI
import YoinShared

/// What the server says about a song: labelled facts in a fixed order.
///
/// Android fills About from Gemini only (creation time, place, lyricist,
/// composer, producer, a review: `SongAboutEntry.CANONICAL_ORDER`). iOS does
/// too once a key is saved (`SongAboutLoader`); without one, or for a song
/// Gemini isn't asked about, the page reads the server's own record of the
/// song (`getSong`) in Android's About language: label over value.
struct SongFacts: Equatable {
    struct Fact: Equatable, Identifiable {
        var label: String
        var value: String
        var id: String { label }
    }

    var facts: [Fact]
    /// False when the server couldn't be asked: ask again next time.
    var complete = true
    /// What the Now Playing spine reads from the server's record (Subsonic only).
    var spine: SpineSourceFacts?

    /// From the queue entry alone (Apple Music, or the server unreachable): its album, artist and length.
    init(_ t: PlayableTrack, complete: Bool = true) {
        var f: [Fact] = []
        Self.add(&f, String(localized: "Album"), t.album)
        Self.add(&f, String(localized: "Artist"), t.artist)
        if t.durationSec > 0 { Self.add(&f, String(localized: "Length"), Self.duration(Int(t.durationSec.rounded()))) }
        facts = f
        self.complete = complete
    }

    /// The mock snapshot (screenshots without a server).
    init(album: Album, track: Track) {
        var f: [Fact] = []
        Self.add(&f, String(localized: "Album"), album.title)
        Self.add(&f, String(localized: "Artist"), album.artist)
        if album.year > 0 { Self.add(&f, String(localized: "Year"), String(album.year)) }
        Self.add(&f, String(localized: "Length"), Self.duration(track.durationSec))
        facts = f
    }

    /// From the server's record (Subsonic `getSong`): Android's receipt, everything the server says about
    /// the song (`SpineSourceFacts.receiptRows`), the queue entry's length when the server gives none.
    @MainActor
    init(_ s: SongInfo, fallback t: PlayableTrack) {
        var spine = SpineSourceFacts(s)
        if spine.durationSec == nil, t.durationSec > 0 { spine.durationSec = Int(t.durationSec.rounded()) }
        facts = spine.receiptRows(.localized)
        self.spine = spine
    }

    private static func add(_ f: inout [Fact], _ label: String, _ value: String?) {
        guard let v = value?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty else { return }
        f.append(Fact(label: label, value: v))
    }

    /// Android `formatDuration`: 245 → "4:05", an hour or more → "1:02:05".
    static func duration(_ sec: Int) -> String {
        sec >= 3600 ? String(format: "%d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60)
            : String(format: "%d:%02d", sec / 60, sec % 60)
    }
}

/// The song About asks Gemini about (title, artist, album as playing).
struct AboutSong: Equatable {
    var title: String
    var artist: String
    var album: String

    var key: SongAboutStore.Entry.SongKey { SongAboutStore.key(title: title, artist: artist, album: album) }
    /// Android asks only with a title and an artist.
    var askable: Bool {
        !title.trimmingCharacters(in: .whitespaces).isEmpty && !artist.trimmingCharacters(in: .whitespaces).isEmpty
    }
    /// The song on other sites (YOI-154, YOI-169, `:shared` YoinAboutLinks): their search pages. None without a title.
    func links(language: String = AboutLinks.currentLanguage) -> [YoinAboutLink] {
        YoinAboutLinks.shared.forSong(title: title, artist: artist, language: language)
    }
}

extension AboutSong {
    init(_ t: PlayableTrack) { self.init(title: t.title, artist: t.artist, album: t.album) }

    /// The song About links to on other sites: [t], unless it is a podcast episode (Android `isSpotifyNonSong`).
    @MainActor
    static func linked(_ t: PlayableTrack) -> AboutSong? { SpotifyEpisodes.isEpisode(t) ? nil : AboutSong(t) }
}

extension NowPlayingData {
    /// The About page's state (Android `AboutUiState`, plus the server's facts).
    enum AboutState: Equatable {
        /// The server's facts are on the way.
        case loading
        /// The server's facts (no Gemini for this song).
        case ready(SongFacts)
        /// Gemini is being asked (Android `Loading`), carrying any already-available server facts.
        case searching(SongFacts? = nil)
        /// A key is saved and nothing is cached yet: ask now, carrying any already-available server facts.
        case pending(AboutSong, SongFacts? = nil)
        /// Gemini's rows for the song (Android `Ready`), with the server's
        /// facts beside them when it has any (Android always shows both).
        case gemini([SongAboutStore.Entry], SongFacts? = nil)
        /// No Gemini key (Android `ApiKeyMissing`), over the server's facts.
        case noKey(SongFacts?)
        /// Android `Error`: the message and a retry.
        case failed(String, AboutSong)

        /// Gemini's answers where there are any, else Android's order of
        /// error → rows → loading, with the server's facts standing in.
        @MainActor
        static func compose(server: AboutState, song: AboutSong,
                            loader: SongAboutLoader = .shared) -> AboutState {
            guard song.askable else { return server }
            let key = song.key
            let entries = loader.store.entries(key).filter {
                !$0.answerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
            let facts: SongFacts? = if case .ready(let f) = server { f } else { nil }
            switch loader.phase(key) {
            case .failed(let message):
                return .failed(message, song)
            case _ where !entries.isEmpty:
                return .gemini(entries, facts)
            case .loading:
                return .searching(facts)
            case .noKey:
                return .noKey(facts)
            case .idle:
                if loader.settings.hasKey, !loader.store.hasCanonical(key) { return .pending(song, facts) }
                // Asked, and Gemini found nothing: the server's facts.
                return server
            }
        }
    }
}

/// The About page in both sizes (Android `SongInfoDisplay` in the small
/// window, `AboutFullscreenPane` expanded): the facts as a receipt (the label
/// small on the left, the value on the right, a dashed rule between; expanded,
/// on a surfaceContainerLow card), then the review and the answers as
/// paragraphs under a primary heading. Small: one column the finger scrolls.
/// Expanded: the page scrolls, its foot fading out.
///
/// Expanded, Gemini's rows and the listener's own answer a long-press
/// (owner-approved prototype v3, 2026-11-02): `AboutEntrySheet` offers the
/// row in its album's scrapbook and, for Gemini's, a fresh answer; a row
/// being written again shows thinking dots in place of its text.
struct NowPlayingAboutView: View {
    var state: NowPlayingData.AboutState
    var expanded: Bool
    var scheme: CoverScheme
    var bottomPadding: CGFloat = 56
    /// The credits the lyrics source wrote into the lyrics (Android `credits`): they answer lyricist,
    /// composer and producer before Gemini, with or without it; expanded, the rest sit behind "N more".
    var credits: SongCredits? = nil
    /// The song Gemini's review links to on other sites (YOI-154), expanded only; nil for no link (a podcast episode).
    var linkedSong: AboutSong? = nil
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.openURL) private var openURL
    @Environment(\.dynamicTypeSize) private var typeSize
    /// The long-pressed row whose sheet is up.
    @State private var menuFor: AboutEntrySheet.Target?
    @State private var pressed = 0
    /// The lyrics' other credits are open (Android AboutReceipt `expanded`, per credits).
    @State private var allCredits = false
    @State private var compactBoxHeight: CGFloat = 0
    @State private var compactContentHeight: CGFloat = 0
    /// The collapsed About's scroll: which ends still have more beyond them (flips only, never per frame).
    @State private var compactMore = CompactMore()
    @State private var compactPosition = ScrollPosition(edge: .top)

    /// The collapsed About's edge fades, only while there is more beyond that edge (Android
    /// `CollapsedAboutFade`, `verticalEdgeFadeOnScroll`).
    static let compactOverflowFade: CGFloat = 24

    struct CompactMore: Equatable {
        var above = false
        var below = false
    }

    /// Whether lyric credits or server facts already yield displayable rows before AI answers (`5145074a9`).
    static func hasSourceRows(facts: SongFacts?, credits: SongCredits?) -> Bool {
        !rows(entries: [], facts: facts, expanded: false, credits: credits).isEmpty
    }

    static func compactOverflows(containerHeight: CGFloat, contentHeight: CGFloat) -> Bool {
        containerHeight > 0 && contentHeight > containerHeight + 0.5
    }

    private var loader: SongAboutLoader { .shared }

    /// The state as shown (DEBUG `-aboutDemo`: the mock song's demo rows).
    private var shown: NowPlayingData.AboutState {
        #if DEBUG
        // `-aboutDemo empty`: ready with nothing to show (no credits, facts or answers).
        if SongAboutDemo.mode == "empty", case .ready(var facts) = state {
            facts.facts = []
            return .ready(facts)
        }
        if case .gemini = state { return state }
        // `-aboutDemo reveal`: the AI still writing, until the demo files its rows.
        if SongAboutDemo.writing { return .searching(nil) }
        if let rows = SongAboutDemo.rows(), !rows.isEmpty { return .gemini(rows, nil) }
        #endif
        return state
    }

    var body: some View {
        let state = shown
        ZStack(alignment: .topLeading) {
            if let about = AboutBody.of(state, expanded: expanded, credits: credits) {
                // Asking, asked and answered are one view (Android `AboutBody`, PR #390): while the AI writes, the
                // page holds its own footprint (what is already known, real; the rest as shimmering lines) and its
                // answer draws itself in over it — a reveal, not a crossfade of the page. No "Searching…" line.
                list(about.items, generating: about.generating, source: about.source)
                    .task(id: about.ask?.key) {
                        guard let song = about.ask else { return }
                        await SongAboutLoader.shared.ensure(title: song.title, artist: song.artist, album: song.album)
                    }
                    .transition(.opacity)
            } else {
                switch state {
                case .loading:
                    Text("Loading")
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                        .transition(.opacity)
                case .noKey(let facts):
                    list(Self.rows(entries: [], facts: facts, expanded: expanded, credits: credits), header: AnyView(noKey))
                        .transition(.opacity)
                case .failed(let message, let song):
                    failed(message, song).transition(.opacity)
                case .ready, .searching, .pending, .gemini:
                    EmptyView()
                }
            }
        }
        .animation(Yoin.effects, value: state)
        .sheet(item: $menuFor) { target in
            AboutEntrySheet(target: target, scheme: scheme)
                .reportsSheetRise()
                .ySolidSheet(scheme.surfaceContainerLow)
        }
        // The song can move on while a row's sheet is up: the sheet goes with
        // its row, so Manage never pairs one song's row with the next song's album.
        .onChange(of: shown) { _, now in
            guard let open = menuFor else { return }
            guard case .gemini(let rows, _) = now, rows.contains(where: { $0.ref == open.entry.ref }) else {
                menuFor = nil
                return
            }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: pressed)
        .onChange(of: credits) { allCredits = false }
        #if DEBUG
        .task {
            // `-aboutDemo sheet`: the question's sheet, as a long-press opens it.
            guard expanded, SongAboutDemo.mode == "sheet", case .gemini(let rows, _) = shown,
                  let ask = rows.first(where: { $0.kind == SongAboutStore.Kind.ask }) else { return }
            try? await Task.sleep(for: .seconds(1.5))
            menuFor = .init(entry: ask, label: ask.heading ?? "")
        }
        #endif
    }

    // MARK: States

    /// What the page shows for asking, asked and answered (one view, so the answer reveals in place).
    struct AboutBody {
        /// The rows once written (or, while writing, what is already known: they become the content's first rows).
        var items: [Item]
        /// The AI is writing the About.
        var generating: Bool
        /// While writing: the rows already known (the lyrics' credits, the server's facts), shown for real above the
        /// shimmering lines.
        var source: [Item]
        /// A key is saved and nothing is cached: ask now.
        var ask: AboutSong?

        @MainActor
        static func of(_ state: NowPlayingData.AboutState, expanded: Bool, credits: SongCredits?) -> AboutBody? {
            switch state {
            case .ready(let facts):
                return AboutBody(items: rows(entries: [], facts: facts, expanded: expanded, credits: credits),
                                 generating: false, source: [], ask: nil)
            case .gemini(let entries, let facts):
                return AboutBody(items: rows(entries: entries, facts: facts, expanded: expanded, credits: credits),
                                 generating: false, source: [], ask: nil)
            case .searching(let facts):
                let known = rows(entries: [], facts: facts, expanded: expanded, credits: credits)
                return AboutBody(items: known, generating: true, source: known, ask: nil)
            case .pending(let song, let facts):
                let known = rows(entries: [], facts: facts, expanded: expanded, credits: credits)
                return AboutBody(items: known, generating: true, source: known, ask: song)
            case .loading, .noKey, .failed:
                return nil
            }
        }
    }

    /// Nothing at all to show (no credits, facts or answers): a line that says so, in both sizes (Android
    /// 2026-11-27, `detail_scrap_about_empty`), instead of a blank page that reads as stuck.
    private func isEmptyPage(_ items: [Item]) -> Bool {
        items.isEmpty && (credits?.others.isEmpty ?? true) && (credits?.notices.isEmpty ?? true)
    }

    private var emptyLine: some View {
        Text("Nothing about this song yet.")
            .yoinRole(expanded ? Tokens.type.bodyLarge : Tokens.type.bodyMedium)
            .foregroundStyle(scheme.onSurfaceVariant)
            .padding(.horizontal, expanded ? 4 : 0)
            .padding(.vertical, expanded ? 12 : 0)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The page while the AI writes it (Android `AboutWritingPlaceholder` / `CollapsedWritingPlaceholder`): what is
    /// already known is the real receipt; with nothing known, the receipt as shimmering lines (in its card when
    /// expanded); then a paragraph's worth of lines where the review will be. All in the generated text's tertiary,
    /// every line where the final page puts it (no "Searching for song info…" line, no tab-row indicator: PR #390
    /// review).
    @ViewBuilder
    private func writingPlaceholder(_ source: [Item]) -> some View {
        let knows = !source.isEmpty || !(credits?.others.isEmpty ?? true) || !(credits?.notices.isEmpty ?? true)
        VStack(alignment: .leading, spacing: 0) {
            if expanded {
                if knows {
                    receiptCard(source)
                } else {
                    VStack(alignment: .leading, spacing: 0) {
                        ForEach(0..<Self.writingReceiptLines, id: \.self) { i in
                            if i > 0 { rule }
                            receiptLinePlaceholder(i)
                        }
                    }
                    .padding(.horizontal, 16).padding(.vertical, 6)
                    .background(scheme.surfaceContainerLow, in: .rect(cornerRadius: Self.receiptCorner, style: .continuous))
                }
                paragraphPlaceholder(lines: 5)
                    .padding(.horizontal, 4).padding(.vertical, 14)
            } else {
                if !source.isEmpty {
                    ForEach(Array(source.enumerated()), id: \.element.id) { i, item in
                        if i > 0 { rule }
                        receiptLine(item)
                    }
                } else {
                    ForEach(0..<Self.collapsedWritingLines, id: \.self) { i in
                        if i > 0 { rule }
                        receiptLinePlaceholder(i)
                    }
                }
                paragraphPlaceholder(lines: 3).padding(.top, 12)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// One receipt line as shimmering lines: a short label, a value against the end edge.
    private func receiptLinePlaceholder(_ i: Int) -> some View {
        let ink = scheme.tertiary
        return HStack(alignment: .top, spacing: 0) {
            AboutPlaceholderLines(lines: 1, color: ink, lengths: [Self.placeholderLabelLengths[i % 4]]) {
                $0.yoinRole(Tokens.type.labelMedium)
            }
            .padding(.top, 2).padding(.trailing, 12)
            .frame(width: Self.receiptLabelWidth, alignment: .leading)
            AboutPlaceholderLines(lines: 1, color: ink, lengths: [Self.placeholderValueLengths[i % 4]], alignEnd: true) {
                $0.yoinRole(Tokens.type.bodyMedium)
            }
        }
        .padding(.vertical, 8)
    }

    /// A paragraph as shimmering lines: a short heading, then [lines] lines of body text.
    private func paragraphPlaceholder(lines: Int) -> some View {
        let ink = scheme.tertiary
        return VStack(alignment: .leading, spacing: 0) {
            AboutPlaceholderLines(lines: 1, color: ink, lengths: [0.22]) { $0.yoinRole(Tokens.type.labelLarge) }
            AboutPlaceholderLines(lines: lines, color: ink) { $0.yoinRole(Tokens.type.bodyMedium) }
                .padding(.top, 6)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Android `WritingReceiptLines` / `CollapsedWritingLines`, `PlaceholderLabelLengths` / `PlaceholderValueLengths`.
    private static let writingReceiptLines = 4
    private static let collapsedWritingLines = 3
    private static let placeholderLabelLengths: [CGFloat] = [0.62, 0.5, 0.7, 0.55]
    private static let placeholderValueLengths: [CGFloat] = [0.46, 0.6, 0.38, 0.52]

    /// Android ApiKeyMissing: "No <service> API key" (the AI service in use) and a Settings button.
    private var noKey: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(verbatim: AiProviderName.noKey(AiProviderName.current))
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
            textButton(String(localized: "Settings")) {
                let model = AppModel.shared
                if model.npExpanded { model.setNowPlaying(expanded: false) }
                if model.npPanel { withAnimation(Yoin.spatial) { model.npPanel = false } }
                if !model.path.contains(.settings) { model.openSettings() }
            }
        }
        .padding(.vertical, expanded ? 12 : 3)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Android Error: the message, then Retry. A plain line, not alarm red (#440, owner 2026-12-02): the way out
    /// is the button under it.
    private func failed(_ message: String, _ song: AboutSong) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(message)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
            textButton(String(localized: "Retry")) {
                Task { await SongAboutLoader.shared.ensure(title: song.title, artist: song.artist, album: song.album, retry: true) }
            }
        }
        .padding(.vertical, expanded ? 12 : 0)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// M3 TextButton (labelLarge, 12 in, 40 tall) on the NP pills' primary
    /// glass (51, 2026-11-04: every Ask Gemini control is glass). With a
    /// visible capsule, the capsule (not the text) lines up with the page edge.
    private func textButton(_ title: String, action: @escaping () -> Void) -> some View {
        let surfaceId = GlassLab.shared.oneAccentPerLayer ? "npFloating" : "npPills"
        let ink = GlassLab.shared.usesAccentOnColor(surfaceId, dark: colorScheme == .dark)
            ? scheme.onPrimary : Color.white
        return Button(action: action) {
            Text(title)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(ink)
                .labContrast("transportPrimary")
                .padding(.horizontal, 12)
                .frame(minHeight: 40)
                // World: the pills went neutral glass; these keep the accent.
                .npPillGlass(surfaceId, tint: scheme.primary, in: Capsule())
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .padding(.top, 4)
    }

    // MARK: Rows

    struct Item: Identifiable {
        var label: String
        var value: String
        /// Android's small window sets the review 8 lower with its own heading gap.
        var gapAbove: CGFloat = 0
        /// Gemini's or the listener's row (nil: the server's facts, or the lyrics' credits).
        var entry: SongAboutStore.Entry? = nil
        /// Part of the receipt (who wrote it, when and where, the server's facts); false for the review
        /// and the asks under it. The lyrics' other credits and notices close the receipt.
        var receipt = true
        var id: String { entry.map { "\($0.kind)/\($0.entryKey)" } ?? label + "\u{1}" + value }
    }

    /// Android's receipt order (`aboutReceiptRows`): who wrote it (the
    /// lyrics' credits first, then Gemini's canonical rows, blank ones
    /// skipped; the arranger only from the lyrics) and when and where
    /// (Gemini), then everything the server says, then the review, then the
    /// asks and the listener's own entries (every one expanded under a 20
    /// gap, the latest only in the small window under a 12 gap). The
    /// server's facts show whenever there are any, whatever else is on the page.
    static func rows(entries: [SongAboutStore.Entry], facts: SongFacts?, expanded: Bool,
                     credits: SongCredits? = nil) -> [Item] {
        let canonical = entries.filter { $0.kind == SongAboutStore.Kind.canonical }
        func row(_ key: String) -> Item? {
            canonical.first { $0.entryKey == key }.map {
                Item(label: label(key, expanded: true), value: $0.answerText, entry: $0)
            }
        }
        /// Android `credited`: the lyrics' names for the role (the server's composer after them), else
        /// Gemini's row.
        func credited(_ key: String) -> Item? {
            let server = key == SongAboutStore.Canon.composer ? facts?.spine?.composer : nil
            if let names = credits?.names(forAboutKey: key) ?? server {
                return Item(label: label(key, expanded: true), value: names)
            }
            return row(key)
        }
        var out = [credited(SongAboutStore.Canon.lyricist), credited(SongAboutStore.Canon.composer)]
            .compactMap { $0 }
        if let arranger = credits?.arranger { out.append(Item(label: String(localized: "Arranger"), value: arranger)) }
        out += [credited(SongAboutStore.Canon.producer), row(SongAboutStore.Canon.creationTime),
                row(SongAboutStore.Canon.creationLocation)].compactMap { $0 }
        out += (facts?.facts ?? []).map { Item(label: $0.label, value: $0.value) }
        if var review = row(SongAboutStore.Canon.review) {
            review.gapAbove = expanded ? 0 : 8
            review.receipt = false
            out.append(review)
        }
        let asks = entries.filter { $0.kind != SongAboutStore.Kind.canonical }
        for (i, ask) in asks.enumerated() {
            out.append(Item(label: ask.heading ?? "", value: ask.answerText,
                            gapAbove: i == 0 ? (expanded ? 20 : 12) : 0, entry: ask, receipt: false))
        }
        return out
    }

    /// Android `np_about_*` (expanded) and `cmp_song_info_*` (small) labels.
    static func label(_ key: String, expanded: Bool) -> String {
        switch key {
        case SongAboutStore.Canon.creationTime: expanded ? String(localized: "Creation Time") : String(localized: "Created")
        case SongAboutStore.Canon.creationLocation: expanded ? String(localized: "Creation Location") : String(localized: "Location")
        case SongAboutStore.Canon.lyricist: String(localized: "Lyricist")
        case SongAboutStore.Canon.composer: String(localized: "Composer")
        case SongAboutStore.Canon.producer: String(localized: "Producer")
        case SongAboutStore.Canon.review: String(localized: "About")
        default: key
        }
    }

    /// Android `markdownBoldAnnotatedString`: **bold** spans, the rest as is.
    static func markdown(_ text: String) -> AttributedString {
        (try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)))
            ?? AttributedString(text)
    }

    @ViewBuilder
    private func list(_ items: [Item], header: AnyView? = nil, generating: Bool = false, source: [Item] = []) -> some View {
        let inner = VStack(alignment: .leading, spacing: 0) {
            if let header { header }
            // The reveal sits inside the scroll view: what it masks is plain SwiftUI.
            AboutReveal(generating: generating) {
                writingPlaceholder(source)
            } content: {
                written(items)
            }
        }
        if expanded {
            let column = VStack(alignment: .leading, spacing: 0) {
                inner
                Spacer().frame(height: bottomPadding)
            }
            .padding(.top, 8)
            // A scroll view takes exactly the height it is given (the small
            // window holds still; the page scrolls).
            ScrollView(.vertical, showsIndicators: false) { column }
                .mask(Self.fade(top: 0, bottom: 64))
        } else {
            // The collapsed About (owner 2026-11-27, Android CollapsedAboutList): one column the finger scrolls
            // directly, the whole paragraph, no auto paging. Content that fits sits centred; content that
            // doesn't starts at the top, and each end fades only while there is more beyond it. A tap still
            // opens the page (the window's own tap); sideways drags stay the pager's.
            let overflows = Self.compactOverflows(containerHeight: compactBoxHeight, contentHeight: compactContentHeight)
            let column = inner
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { compactContentHeight = $0 }
                .frame(maxWidth: .infinity, minHeight: overflows || compactBoxHeight <= 0 ? nil : compactBoxHeight,
                       alignment: overflows ? .topLeading : .center)
            let more = overflows ? compactMore : CompactMore()
            ScrollView(.vertical, showsIndicators: false) { column }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { compactBoxHeight = $0 }
                .scrollPosition($compactPosition)
                .scrollDisabled(!overflows)
                .scrollBounceBehavior(.basedOnSize, axes: .vertical)
                .onScrollGeometryChange(for: CompactMore.self) { g in
                    let y = g.contentOffset.y + g.contentInsets.top
                    let end = g.contentSize.height - g.containerSize.height + g.contentInsets.top + g.contentInsets.bottom
                    return CompactMore(above: y > 0.5, below: y < end - 0.5)
                } action: { _, now in compactMore = now }
                .mask {
                    Self.fade(top: more.above ? Self.compactOverflowFade : 0,
                              bottom: more.below ? Self.compactOverflowFade : 0)
                }
                .animation(Yoin.effects, value: more)
                // A new song (or new rows) starts at the top.
                .onChange(of: state) { compactPosition.scrollTo(edge: .top) }
        }
    }

    /// The written page (Android `ReadyContent` / `CollapsedAboutList`, owner 2026-11-05): the short facts read like a
    /// receipt, one line each with a dashed rule between, the label small on the left and the value on the right;
    /// expanded, the receipt sits on its own card with the lyrics' other credits and notices at its foot. The review
    /// and the asks follow as paragraphs. Or the line that says there is nothing yet.
    @ViewBuilder
    private func written(_ items: [Item]) -> some View {
        let receipt = items.filter(\.receipt)
        let paragraphs = items.filter { !$0.receipt }
        VStack(alignment: .leading, spacing: 0) {
            if expanded {
                receiptCard(receipt)
                if isEmptyPage(items) { emptyLine }
                ForEach(Array(paragraphs.enumerated()), id: \.element.id) { i, item in
                    if i > 0 { rule.padding(.horizontal, 4) }
                    paragraphView(item)
                        .padding(.horizontal, 4)
                        .padding(.vertical, 14)
                }
            } else if isEmptyPage(items) {
                emptyLine
            } else {
                ForEach(Array(receipt.enumerated()), id: \.element.id) { i, item in
                    if i > 0 { rule }
                    receiptLine(item)
                }
                ForEach(Array(paragraphs.enumerated()), id: \.element.id) { i, item in
                    paragraphView(item)
                        .padding(.top, i == 0 && receipt.isEmpty ? 0 : 12)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Android `DashedRule`: 1 pt, 4 on, 3 off, in outlineVariant.
    private var rule: some View { LedgerDashedRule(color: scheme.outlineVariant) }

    /// Android `ReceiptLabelWidth` (the label's column, its 12 end gap included) and the card's corners.
    static let receiptLabelWidth: CGFloat = 96
    static let receiptCorner: CGFloat = 16

    /// Android `AboutReceipt`: the receipt card (surfaceContainerLow, 16 corners) with the lyrics' other credits
    /// behind "N more" and the copyright notices at its foot. Nothing when there is nothing to put on it.
    @ViewBuilder
    private func receiptCard(_ rows: [Item]) -> some View {
        let others = credits?.others ?? []
        let notices = credits?.notices ?? []
        if !(rows.isEmpty && others.isEmpty && notices.isEmpty) {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { i, item in
                    if i > 0 { rule }
                    receiptLine(item)
                }
                if let credits { creditsFoot(credits, afterRows: !rows.isEmpty) }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(scheme.surfaceContainerLow, in: .rect(cornerRadius: Self.receiptCorner, style: .continuous))
        }
    }

    /// Android `ReceiptLine`: the label (labelMedium, onSurfaceVariant) in a 96 pt column on the left, the value
    /// (bodyMedium, onSurface) against the end edge. A row the AI writes again shimmers in place.
    /// At the accessibility sizes the value stands under its label, which the column broke inside a word.
    private func receiptLine(_ item: Item) -> some View {
        let thinking = item.entry.map { loader.regenerating.contains($0.ref) } ?? false
        let stacked = typeSize.isAccessibilitySize
        let layout = stacked ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0))
            : AnyLayout(HStackLayout(alignment: .top, spacing: 0))
        return layout {
            Text(item.label)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
                .padding(.trailing, 12)
                .frame(width: stacked ? nil : Self.receiptLabelWidth, alignment: .topLeading)
            AboutReveal(generating: thinking) {
                AboutPlaceholderLines(lines: 1, color: scheme.tertiary, lengths: [0.55], alignEnd: !stacked) {
                    $0.yoinRole(Tokens.type.bodyMedium)
                }
            } content: {
                Text(Self.markdown(item.value))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurface)
                    .multilineTextAlignment(stacked ? .leading : .trailing)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: stacked ? .leading : .trailing)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 8)
        .contentShape(.rect)
        .modifier(RowMenu(entry: expanded ? item.entry : nil, label: item.label) { target in
            pressed += 1
            menuFor = target
        })
        .accessibilityElement(children: .combine)
    }

    /// Where [item] links to: Gemini's review on the expanded page, not its answers, the listener's own
    /// entries or the small window's read-only rows.
    static func links(_ item: Item, song: AboutSong?, expanded: Bool) -> [YoinAboutLink] {
        guard expanded, item.entry?.kind == SongAboutStore.Kind.canonical,
              item.entry?.entryKey == SongAboutStore.Canon.review else { return [] }
        return song?.links() ?? []
    }

    /// Android `AboutParagraphSection`: the paragraph, ending in 「Genius ↗」 and the others where it has links.
    private func paragraphView(_ item: Item) -> some View {
        let thinking = item.entry.map { loader.regenerating.contains($0.ref) } ?? false
        return VStack(alignment: .leading, spacing: 0) {
            paragraphText(item, thinking: thinking)
            let links = Self.links(item, song: linkedSong, expanded: expanded)
            if !links.isEmpty {
                // Beside the text's own reveal, so VoiceOver reads each as a button of its own; they come and go with it.
                AboutReveal(generating: thinking) { Color.clear.frame(height: 0) } content: {
                    SyncMetaFlow(spacing: 16) { ForEach(links, id: \.id) { linkButton($0) } }.padding(.top, 8)
                }
            }
        }
    }

    /// labelLarge in the primary; a finger may land 8 beside it and 12 over and under.
    private func linkButton(_ link: YoinAboutLink) -> some View {
        Button { URL(string: link.url).map { openURL($0) } } label: {
            HStack(spacing: 2) {
                Text(verbatim: link.name).yoinRole(Tokens.type.labelLarge)
                // The font has no ↗ of its own: the symbol, turned to point out.
                YoinIcon("north_west", size: 16).scaleEffect(x: -1)
            }
            .foregroundStyle(scheme.primary)
            .padding(.horizontal, 8).padding(.vertical, 12)
            .contentShape(.rect)
            .contentShape(.hoverEffect, RoundedRectangle(cornerRadius: 8, style: .continuous).inset(by: 4))
        }
        .buttonStyle(.plain).pointerHighlight()
        .padding(.horizontal, -8).padding(.vertical, -12)
        .accessibilityIdentifier("np.about.\(link.id)")
    }

    /// A small heading (labelLarge, primary) over the text (bodyMedium, onSurface).
    private func paragraphText(_ item: Item, thinking: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(item.label)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.primary)
            AboutReveal(generating: thinking) {
                AboutPlaceholderLines(lines: 3, color: scheme.tertiary) { $0.yoinRole(Tokens.type.bodyMedium) }
                    .padding(.top, 6)
            } content: {
                Text(Self.markdown(item.value))
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurface)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 6)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect)
        .modifier(RowMenu(entry: expanded ? item.entry : nil, label: item.label) { target in
            pressed += 1
            menuFor = target
        })
        .accessibilityElement(children: .combine)
    }

    /// Android AboutReceipt's foot: the lyrics' other credits behind "N more" (the first roles quieter beside it, a
    /// free-form line as "Note"), then the copyright notices, small and centred, each after a dashed rule.
    @ViewBuilder
    private func creditsFoot(_ credits: SongCredits, afterRows: Bool) -> some View {
        if !credits.others.isEmpty {
            if afterRows { rule }
            if allCredits {
                ForEach(Array(credits.others.enumerated()), id: \.offset) { _, credit in
                    if credit.role.isEmpty {
                        Text(credit.names)
                            .yoinRole(Tokens.type.bodySmall)
                            .foregroundStyle(scheme.onSurface)
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.vertical, 8)
                    } else {
                        receiptLine(Item(label: credit.role, value: credit.names))
                    }
                    rule
                }
            }
            Button {
                withAnimation(Yoin.spatial) { allCredits.toggle() }
            } label: {
                HStack(spacing: 8) {
                    Text(allCredits ? String(localized: "Show less") : String(localized: "\(credits.others.count) more"))
                        .yoinRole(Tokens.type.labelMedium)
                        .foregroundStyle(scheme.primary)
                        .lineLimit(1)
                    if !allCredits {
                        let note = String(localized: "lyricCredits.note", defaultValue: "Note")
                        Text(credits.others.prefix(3).map { $0.role.isEmpty ? note : $0.role }.joined(separator: "、") + "…")
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                }
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
        if !credits.notices.isEmpty {
            rule
            VStack(spacing: 2) {
                ForEach(Array(credits.notices.enumerated()), id: \.offset) { _, notice in
                    Text(notice)
                        .yoinRole(Tokens.type.labelSmall)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, 10)
        }
    }

    /// A vertical mask: clear at the edges, solid between.
    static func fade(top: CGFloat, bottom: CGFloat) -> some View {
        VStack(spacing: 0) {
            if top > 0 {
                LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: top)
            }
            Color.black
            LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom).frame(height: bottom)
        }
    }
}

/// Android `AskGeminiBar` (the expanded About page's accessory): a 56 pt
/// primaryContainer pill, the 28 pt primary dot then "Ask Gemini" in
/// titleMedium. Tap → the open bar (`AskGeminiField`, over the keyboard).
/// Loading: Gemini's heading beside a spinner, the pill lightened 45 %
/// toward the page. Error: the message in error; a tap clears it.
struct AskGeminiBar: View {
    var state: SongAboutLoader.AskBarState
    var scheme: CoverScheme
    var onFocus: () -> Void
    var onDismissError: () -> Void

    static let height: CGFloat = 56
    static let corner: CGFloat = 28

    private var loading: Bool { if case .loading = state { true } else { false } }

    var body: some View {
        HStack(spacing: 16) {
            switch state {
            case .loading(let title, _):
                ProgressView()
                    .controlSize(.regular)
                    .tint(scheme.primary)
                    .frame(width: 28, height: 28)
                label(title.isEmpty ? AiProviderName.ask(AiProviderName.current) : title, color: onGlass)
            case .error(let message):
                AskGeminiBar.dot(scheme)
                label(message, color: scheme.error)
            case .idle, .focused:
                AskGeminiBar.dot(scheme)
                label(AiProviderName.ask(AiProviderName.current), color: onGlass)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .frame(maxWidth: .infinity, minHeight: Self.height, maxHeight: Self.height)
        // Glass (51, 2026-11-04): it floats over the page as it scrolls.
        // Loading thins the tint 45 % (Android lightens the fill toward the page).
        .npPillGlass("npFloating", tint: scheme.primaryContainer, strength: loading ? 0.55 : 1,
                     in: RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
        .pointerHighlight()
        .onTapGesture {
            switch state {
            case .error: onDismissError()
            case .loading: break
            default: onFocus()
            }
        }
        .animation(Yoin.effects, value: state)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(loading ? [] : .isButton)
        .accessibilityIdentifier("np.askBar")
    }

    /// The bar is tinted primaryContainer, so its words are onPrimaryContainer, in light and dark,
    /// on glass and solid (Android AskGeminiBar: label, typed question, placeholder at 60 %). The
    /// cover schemes' dark primaryContainer is a light tone, where the fixed white this replaced
    /// read at about 2.5:1.
    static func ink(_ scheme: CoverScheme) -> Color { scheme.onPrimaryContainer }

    private var onGlass: Color { Self.ink(scheme) }

    private func label(_ text: String, color: Color) -> some View {
        Text(text)
            .yoinRole(Tokens.type.titleMedium, limit: 1.5)
            .foregroundStyle(color)
            .lineLimit(1)
            .truncationMode(.tail)
            .contentTransition(.opacity)
    }

    /// Android `StaticIndicator`: a 28 pt primary dot.
    static func dot(_ scheme: CoverScheme) -> some View {
        Circle().fill(scheme.primary).frame(width: 28, height: 28)
    }
}

/// Android `AskGeminiBar` focused: the 252 pt card (28 corners), the dot,
/// then the question field (titleMedium, "Ask Gemini" placeholder at 60 %).
/// Return sends (Android ImeAction.Send); an empty question isn't sent.
/// While the field is empty the quick questions not yet asked about the song
/// ([prompts]) sit at its foot, scrolling out to the card's edges; one fills
/// the field (owner 2026-11-02).
/// The top line also carries what is attached to the question (YOI-94): small chips (a tap takes one off)
/// and, at its end, the @ button whose menu attaches the song's lyrics or the listener's notes. It stays as
/// tall as the dot, so the card's layout is the same with or without them.
struct AskGeminiField: View {
    var scheme: CoverScheme
    @Binding var text: String
    var focus: FocusState<Bool>.Binding
    var prompts: [String] = []
    /// What the song has to attach (lyrics only when it has some); empty hides the @ button.
    var attachable: Set<AskAttachment> = []
    @Binding var attached: Set<AskAttachment>
    var onSubmit: (String) -> Void

    static let height: CGFloat = 252

    /// As on the bar: onPrimaryContainer.
    private var onGlass: Color { AskGeminiBar.ink(scheme) }
    private var showsPrompts: Bool { text.isEmpty && !prompts.isEmpty }

    var body: some View {
        let card = RoundedRectangle(cornerRadius: AskGeminiBar.corner, style: .continuous)
        // Only the top and bottom are padded, so the quick questions can scroll edge to edge (Android).
        VStack(alignment: .leading, spacing: 0) {
            header
                .padding(.horizontal, 20)
                .padding(.bottom, 12)
            TextField(text: $text, prompt: Text(verbatim: AiProviderName.ask(AiProviderName.current))
                .foregroundStyle(onGlass.opacity(0.6)), axis: .vertical) {
                Text(verbatim: AiProviderName.ask(AiProviderName.current))
            }
            .yoinRole(Tokens.type.titleMedium)
            .foregroundStyle(onGlass)
            .tint(onGlass)
            .submitLabel(.send)
            .focused(focus)
            .onChange(of: text) { _, now in
                // A vertical field types the return key in: send instead.
                guard now.contains("\n") else { return }
                text = now.replacingOccurrences(of: "\n", with: "")
                submit()
            }
            .onSubmit(submit)
            .accessibilityIdentifier("np.askField")
            .padding(.horizontal, 20)
            .frame(maxHeight: .infinity, alignment: .topLeading)
            if showsPrompts {
                QuickPromptsRow(prompts: prompts, container: scheme.surface, content: scheme.onSurface,
                                inset: 20) { prompt in
                    text = prompt
                    focus.wrappedValue = true
                }
                .padding(.top, 8)
                .transition(.opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, minHeight: Self.height, maxHeight: Self.height, alignment: .topLeading)
        .animation(Yoin.spatial, value: showsPrompts)
        // The card clips what scrolls in it, as Android's Surface does.
        .clipShape(card)
        .npPillGlass("npFloating", tint: scheme.primaryContainer, in: card)
    }

    private func submit() {
        let q = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        focus.wrappedValue = false
        onSubmit(q)
    }

    /// The dot, the attached chips, and the @ button at the end (Android `AskHeader`).
    private var header: some View {
        HStack(spacing: 8) {
            AskGeminiBar.dot(scheme)
            ForEach(AskAttachment.allCases.filter { attached.contains($0) }, id: \.self) { item in
                chip(item)
            }
            Spacer(minLength: 0)
            if !attachable.isEmpty {
                Menu {
                    ForEach(AskAttachment.allCases.filter { attachable.contains($0) }, id: \.self) { item in
                        Button {
                            if attached.contains(item) { attached.remove(item) } else { attached.insert(item) }
                        } label: {
                            // An attached item shows a check; picking it again takes it off.
                            if attached.contains(item) {
                                Label { Text(Self.menuLabel(item)) } icon: { Image("yoin.check") }
                            } else {
                                Label { Text(Self.menuLabel(item)) } icon: { Image(Self.icon(item)) }
                            }
                        }
                        .accessibilityIdentifier("np.askAttach.\(item.rawValue)")
                    }
                } label: {
                    YoinIcon("at", size: 22)
                        .foregroundStyle(onGlass)
                        // A 28 pt slot whose 40 pt touch target overhangs it, so the line keeps the dot's height.
                        .frame(width: 40, height: 40)
                        .contentShape(.circle)
                        .frame(width: 28, height: 28)
                }
                .menuOrder(.fixed)
                .accessibilityLabel(Text("Attach lyrics or notes"))
                .accessibilityIdentifier("np.askAttach")
            }
        }
        .frame(height: 28)
        .animation(Yoin.effects, value: attached)
    }

    /// An attached item: its name and an x; a tap takes it off the question.
    private func chip(_ item: AskAttachment) -> some View {
        let label = Self.chipLabel(item)
        return Button {
            attached.remove(item)
        } label: {
            HStack(spacing: 4) {
                Text(label)
                    .yoinRole(Tokens.type.labelLarge, weight: .medium)
                    .lineLimit(1)
                YoinIcon("close", size: 16)
            }
            .foregroundStyle(scheme.onSurface)
            .padding(.leading, 12)
            .padding(.trailing, 8)
            .frame(height: 28)
            .background(scheme.surface, in: .capsule)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(String(format: String(localized: "Remove %@"), label)))
        .accessibilityIdentifier("np.askAttached.\(item.rawValue)")
        .transition(.opacity.combined(with: .scale(scale: 0.9)))
    }

    private static func menuLabel(_ item: AskAttachment) -> String {
        switch item {
        case .lyrics: String(localized: "Attach lyrics")
        case .notes: String(localized: "Attach notes")
        }
    }

    private static func chipLabel(_ item: AskAttachment) -> String {
        switch item {
        case .lyrics: String(localized: "Lyrics")
        case .notes: String(localized: "Notes")
        }
    }

    private static func icon(_ item: AskAttachment) -> String {
        switch item {
        case .lyrics: "yoin.lyrics"
        case .notes: "yoin.note"
        }
    }
}

/// An About row's long-press, or a right-click: opens its sheet (only Gemini's rows and the
/// listener's own, and only on the expanded page).
private struct RowMenu: ViewModifier {
    var entry: SongAboutStore.Entry?
    var label: String
    var open: (AboutEntrySheet.Target) -> Void

    func body(content: Content) -> some View {
        if let entry {
            content
                .onSecondaryClick { open(.init(entry: entry, label: label)) }
                .onLongPressGesture(minimumDuration: 0.4) { open(.init(entry: entry, label: label)) }
                .accessibilityAction(named: "Options for this entry") { open(.init(entry: entry, label: label)) }
        } else {
            content
        }
    }
}
