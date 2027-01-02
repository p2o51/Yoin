import SwiftUI

/// Artist page, ported from Android ui/detail/ArtistDetailScreen.kt
/// (Compact): fixed header (back, name, year span, follow star), the open
/// ring hero (51, 2026-11-06: a thick round-capped ring around the round
/// portrait, its gap at the upper right with a dot in it, turning with scroll
/// and breaking up into fine dots as the hero scrolls away), Most Played, and the discography with kind chips and a year
/// column. One plain scroll: no pull-up, no ratings on this page.
/// Colors: the newest release's cover scheme for the name, star, arms and
/// "Show all"; the ring in the cover's primary, its dot in its tertiary; the
/// app scheme for everything else.
struct ArtistDetailView: View {
    var ref: ArtistRef
    /// The tip page's demo phone: this made-up page as given (nothing read from the account, played or
    /// followed), and ← tells [onDemoBack].
    var demo: ArtistPage? = nil
    var onDemoBack: () -> Void = {}
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @State private var kindFilter: ReleaseMarks.Filter = .all
    @State private var showAll = false
    @State private var scroll = ArtistScrollModel()
    @State private var scrollPosition = ScrollPosition(edge: .top)

    /// The server's page when signed in (releases, Most Played by play
    /// count), else the mock artist.
    private var page: ArtistPage { demo ?? model.artistPage(ref) }
    private var isMock: Bool { demo != nil || page.id.provider == "mock" }
    private var artist: String { page.name }
    private var following: Bool { model.store.isStarred(artist: page) }
    /// The discography: one row per explicit / clean pair ([AppModel.discography]).
    private var releases: [Album] { model.discography(page) }
    private var hero: Album {
        releases.first ?? (isMock ? MockLibrary.allAlbums[0]
            : Album(id: page.id, title: "", artist: page.name, year: 0, palette: page.palette, tracks: []))
    }
    private var s: CoverScheme { CoverScheme(album: hero, dark: colorScheme == .dark) }

    /// Android ArtistDetailUiState: the server's page loaded (or cached) is
    /// content, also while it revalidates; before that the body is quiet
    /// blocks, or Retry once the request failed. The header stays throughout.
    private enum BodyState: Equatable { case content, loading, failed }
    private var state: BodyState {
        guard demo == nil, model.store.isReal, let id = ref.id, model.store.artistPage(id) == nil else { return .content }
        return model.store.phase("artist:\(id)") == .failed ? .failed : .loading
    }
    /// Follow is a favorite: Apple Music and Plex have none (Android supportsFavorites),
    /// and there is nothing to follow before the page has loaded.
    private var showFollow: Bool {
        demo == nil && state == .content && page.id.provider != AppleMusicMapping.provider
            && page.id.provider != PlexSource.provider
    }
    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let portrait = min(Tokens.detail.ARTIST_PORTRAIT_WIDTH_FRACTION.cg * w, Tokens.detail.ARTIST_PORTRAIT_MAX.cg)
            ZStack(alignment: .top) {
                background
                if state != .content {
                    pendingBody(portrait: portrait)
                        .padding(.top, headerHeight)
                        .transition(.opacity)
                } else {
                ScrollView {
                    VStack(spacing: 0) {
                        ArtistRingHero(scroll: scroll,
                                       w: w,
                                       portrait: portrait,
                                       primary: s.primary,
                                       tertiary: s.tertiary,
                                       coverPalette: isMock ? hero.palette : page.palette,
                                       coverSeed: hero.seed + 3)
                        Spacer().frame(height: 32)
                        VStack(alignment: .leading, spacing: 0) {
                            mostPlayed.padding(.bottom, 32)
                            discography
                        }
                        .padding(.horizontal, 16)
                        .frame(maxWidth: 720)
                        // Android pads the column 120 above the nav bar
                        // (ArtistDetailScreen.kt:112): the last release clears the bar.
                        Spacer().frame(height: Tokens.detail.ARTIST_BOTTOM_PADDING.cg)
                    }
                }
                // From the top at rest (the offset starts at minus the top inset, as on Home and Search):
                // the top blur, the ring's turn and its dissolve all count from there, as Android's
                // scrollState does.
                .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
                    scroll.y = y
                }
                .scrollPosition($scrollPosition)
                .task {
                    // `-screen artist-bottom`: the default anchor settled short of
                    // the end, so scroll there once the page has laid out.
                    // `-artistScroll 160`: that far down (screenshots of the top).
                    let y = UserDefaults.standard.double(forKey: "artistScroll")
                    guard LaunchConfig.screen == "artist-bottom" || y > 0 else { return }
                    try? await Task.sleep(for: .milliseconds(300))
                    if y > 0 { scrollPosition.scrollTo(y: y) } else { scrollPosition.scrollTo(edge: .bottom) }
                }
                .scrollEdgeEffectStyle(.soft, for: [.top, .bottom])
                // The header (which stays while the page loads, outside the scroll view) as a bar, as on the album
                // page: content scrolls up under it into the system's soft edge.
                .scrollEdgeEffectHidden(demo != nil || SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces,
                                                                            reduceTransparency: reduceTransparency),
                                        for: .top)
                .safeAreaBar(edge: .top, spacing: 0) { AlbumScrapbookView.edgeBar(height: headerHeight) }
                .transition(.opacity)
                }
                header
                    .background {
                        // The album page's top, exactly (51, 2026-11-16: the denser, longer band of 11-15 read
                        // as a slab over the ring; line it up with the album page), coming in as content goes
                        // under it.
                        ArtistTopEdge(scroll: scroll,
                                      page: PageEdgeColor(top: topTint, below: app.background,
                                                          reach: (geo.size.height + geo.safeAreaInsets.top
                                                                  + geo.safeAreaInsets.bottom) / 2),
                                      lines: 4...(headerHeight - 6), demo: demo != nil, blurIn: Self.blurIn)
                    }
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        // Loading → content / Retry: an alpha change, the effects spring.
        .animation(Yoin.effects, value: state)
        .task(id: "\(model.store.generation)|\(ref.id ?? ref.name)") {
            guard demo == nil, let id = ref.id, model.store.isReal else { return }
            await model.store.loadArtist(id)
            // The activity log's visit (Android recordArtistVisit).
            if let page = model.store.artistPage(id) { model.store.recordArtistVisit(page) }
        }
    }

    /// 4 top + the title column (headlineSmall 32 + bodyMedium 20 line boxes,
    /// taller than the 48 buttons) + 6 bottom.
    private var headerHeight: CGFloat {
        4 + max(48, Tokens.type.headlineSmall.lineHeight.cg + (yearSpan == nil ? 0 : Tokens.type.bodyMedium.lineHeight.cg)) + 6
    }

    /// The page's top colour (the album page's `topTint`): the background starts with it, the top blur is it.
    private var topTint: Color { app.surfaceContainer.mix(with: s.primary, by: 0.18, in: .perceptual) }
    /// How far content scrolls under the header before the top blur is all the way in.
    private static let blurIn: CGFloat = 24

    private var background: some View {
        LinearGradient(colors: [topTint,
                                app.background, app.surfaceContainerLow],
                       startPoint: .top, endPoint: .bottom)
            .ignoresSafeArea()
    }

    // MARK: Header

    private var yearSpan: String? {
        let years = releases.map(\.year).filter { $0 > 0 }
        guard let lo = years.min(), let hi = years.max() else { return nil }
        // Plain digits: an Int in a localized string comes out grouped ("2,021").
        return lo == hi ? String(lo) : "\(String(lo)) – \(String(hi))"
    }

    private var header: some View {
        HStack(spacing: 0) {
            Button { if demo != nil { onDemoBack() } else { model.back() } } label: {
                YoinIcon("back", size: 22)
                    .foregroundStyle(app.onSurface)
                    .frame(width: 40, height: 40)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            .yGlassEffect(.regular.interactive(), in: .circle)
            .frame(width: 48, height: 48)
            .accessibilityLabel("Back")
            Spacer().frame(width: Tokens.detail.HEADER_TITLE_GAP.cg)
            VStack(alignment: .leading, spacing: 0) {
                // A long name scrolls rather than ending in "…" (YOI-71, Android ArtistTopHeader's MarqueeText).
                MarqueeText.card(artist, role: Tokens.type.headlineSmall, color: s.primary, limit: AlbumDetailView.headerTextLimit)
                if let yearSpan {
                    Text(yearSpan).lineLimit(1)
                        .yoinRole(Tokens.type.bodyMedium, limit: AlbumDetailView.headerTextLimit)
                        .foregroundStyle(app.onSurface)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if showFollow {
            Button {
                withAnimation(Yoin.effects) { model.store.toggleStar(artist: page) }
            } label: {
                // M3 IconButton: 24 icon in a 40 box; tint primary-of-cover on,
                // onSurfaceVariant off. The tap pops it (tween 90 ms up, spring back), not under Reduce Motion.
                YoinIcon(following ? "star_filled" : "star", size: 24)
                    .foregroundStyle(following ? s.primary : app.onSurfaceVariant)
                    .keyframeAnimator(initialValue: 1.0, trigger: following) { v, k in
                        v.scaleEffect(reduceMotion ? 1 : k)
                    } keyframes: { _ in
                        LinearKeyframe(following ? 1.25 : 1.15, duration: 0.09)
                        SpringKeyframe(1.0, duration: 0.4, spring: .init(response: 0.35, dampingRatio: 0.6))
                    }
                    .frame(width: 40, height: 40)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            // Pinned header button over scrolling content: a glass circle.
            .yGlassEffect(.regular.interactive(), in: .circle)
            .frame(width: 48, height: 48)
            .accessibilityLabel(following ? String(localized: "Favorited") : String(localized: "Favorite"))
            .transition(.opacity)
            }
        }
        .padding(.leading, 8).padding(.trailing, 4).padding(.top, 4).padding(.bottom, 6)
    }

    // MARK: Loading / failed

    /// The body before the page has loaded (Android Loading / Error under the
    /// persistent header): the round portrait and a few rows as quiet blocks
    /// (LoadStates.swift), or Retry once the request failed.
    @ViewBuilder
    private func pendingBody(portrait: CGFloat) -> some View {
        if state == .failed {
            RetryRow(scheme: app, details: ref.id.flatMap { model.store.failureReports["artist:\($0)"] }, doodle: true) {
                guard let id = ref.id else { return }
                Task { await model.store.loadArtist(id, force: true) }
            }
            .frame(maxHeight: .infinity, alignment: .top)
        } else {
            VStack(spacing: 32) {
                SkeletonBlock(color: app.surfaceContainerHigh, cornerRadius: portrait / 2)
                    .frame(width: portrait, height: portrait)
                    .frame(height: portrait + Tokens.detail.ARTIST_BAND_EXTRA.cg)
                RowSkeleton(scheme: app, rows: 4)
                    .padding(.horizontal, 16)
            }
            .frame(maxHeight: .infinity, alignment: .top)
        }
    }

    // MARK: Most Played

    private func sectionHeader(_ title: String, _ trailing: String) -> some View {
        HStack(spacing: 0) {
            Text(title).underline()
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(app.onSurface)
            Spacer(minLength: 8)
            Text(trailing)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(app.onSurfaceVariant)
        }
        .padding(.horizontal, 8)
    }

    /// Android getArtistListening (ArtistDetailViewModel.loadPersonal): the
    /// listener's own plays in Yoin, not the server's counts. A play is the
    /// artist's when it came off one of their releases or carries their
    /// exact name; the top five songs by plays (the newest play breaks a
    /// tie), and the total over all of them. HistoryStore is observed, so a
    /// play made meanwhile shows up here. The mock keeps its hand-set list.
    private var listening: (total: Int, top: [(entry: PlaylistEntry, plays: Int)]) {
        if isMock {
            let rows = page.mostPlayed.map { (entry: $0, plays: $0.track.playCount ?? 0) }
            return (rows.map(\.plays).reduce(0, +), rows)
        }
        let store = model.store
        guard store.isReal, store.provider == page.id.provider else { return (0, []) }
        // Every release the service listed, both editions of a twin included.
        let releaseIds = Set(page.releases.map(\.id.rawId))
        let plays = store.history.plays(scope: store.historyScope, provider: store.provider).filter { p in
            p.albumId.map(releaseIds.contains) == true || (!artist.isEmpty && p.artist == artist)
        }
        guard !plays.isEmpty else { return (0, []) }
        var groups: [String: (count: Int, last: PlayEvent)] = [:]
        for p in plays {
            if let g = groups[p.songId] {
                groups[p.songId] = (g.count + 1, p.startedAt > g.last.startedAt ? p : g.last)
            } else {
                groups[p.songId] = (1, p)
            }
        }
        let ranked = groups.values.sorted {
            $0.count != $1.count ? $0.count > $1.count : $0.last.startedAt > $1.last.startedAt
        }.prefix(5)
        let x = store.historyInputs()
        let top = ranked.map { g -> (entry: PlaylistEntry, plays: Int) in
            let p = g.last
            let album = p.albumId.flatMap { x.details[$0] ?? x.resolve($0, p) }
                ?? Album(id: MediaId(provider: p.provider, rawId: "song:\(p.songId)"), title: p.album, artist: p.artist,
                         year: 0, palette: store.placeholderPalette(coverId: nil), tracks: [])
            let track = album.tracks.first { $0.id.rawId == p.songId }
                ?? Track(id: MediaId(provider: p.provider, rawId: p.songId), number: 1, title: p.title,
                         durationSec: max(1, Int(p.durationSec.rounded())), artist: p.artist)
            return (PlaylistEntry(album: album, track: track), g.count)
        }
        return (plays.count, top)
    }

    private var mostPlayed: some View {
        let listening = self.listening
        let entries = listening.top.map(\.entry)
        let picks: [(Album, Track, Int)] = listening.top.map { ($0.entry.album, $0.entry.track, $0.plays) }
        return VStack(alignment: .leading, spacing: 0) {
            if !picks.isEmpty {
            sectionHeader(String(localized: "Most Played"), listening.total == 1 ? String(localized: "1 play") : String(localized: "\(listening.total) plays"))
            Spacer().frame(height: 6)
            }
            ForEach(Array(picks.enumerated()), id: \.offset) { i, item in
                let (a, t, plays) = item
                Button {
                    if isMock {
                        withAnimation(Yoin.effects) {
                            model.playback.album = a
                            model.playback.track = t
                            model.playback.positionSec = 0
                        }
                    } else {
                        model.play(entries, startAt: i)
                    }
                } label: {
                    HStack(spacing: 12) {
                        Text("\(i + 1)").monospacedDigit()
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(app.onSurfaceVariant)
                            .frame(minWidth: 16, alignment: .trailing)
                        CoverArt(palette: a.palette, cornerRadius: 0, seed: a.seed)
                            .frame(width: 44, height: 44)
                            .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(t.title).lineLimit(1)
                                .yoinRole(Tokens.type.titleMedium)
                                .foregroundStyle(app.onSurface)
                            LibraryMetaLine(parts: [(a.title, false), (formatTime(t.durationSec), true)], scheme: app)
                                .monospacedDigit()
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        Text(plays == 1 ? String(localized: "1 play") : String(localized: "\(plays) plays")).monospacedDigit()
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(app.onSurfaceVariant)
                    }
                    .padding(8)
                    .contentShape(.rect(cornerRadius: Tokens.shape.LIST_ROW.cg))
                }
                .buttonStyle(PressScale())
                // Dragged onto the queue or a playlist, as a song row is.
                .yoinDraggable { YoinDrag.song(entries[i], model: model) }
            }
        }
    }

    // MARK: Discography

    private var discography: some View {
        // :shared's ReleaseKindFilter (Android PR #343, shared with Library's Albums): kinds from the service only,
        // an unknown kind only under All; offered for two or more kinds.
        let kinds = ReleaseMarks.offeredFilters(releases.map(\.releaseType))
        let active = kinds.contains(kindFilter) ? kindFilter : .all
        let shown = active == .all ? releases : releases.filter { active.accepts($0.releaseType) }
        let collapsed = Int(Tokens.detail.ARTIST_COLLAPSED_COUNT)
        let visible = showAll ? shown : Array(shown.prefix(collapsed))
        return VStack(alignment: .leading, spacing: 0) {
            sectionHeader(String(localized: "Discography"), releases.count == 1 ? String(localized: "1 release") : String(localized: "\(releases.count) releases"))
            if !kinds.isEmpty {
                // Full-bleed with the 16 page margin inside the scroll, so the
                // chips run off the screen edge instead of stopping mid-page
                // (owner rule; Android clips at the section padding with a fade).
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        ForEach(kinds, id: \.self) { k in
                            chip(k.label, on: active == k) { kindFilter = k }
                        }
                    }
                }
                .scrollIndicators(.hidden)
                .contentMargins(.horizontal, 16, for: .scrollContent)
                .padding(.horizontal, -16)
                .padding(.top, 12)
            }
            Spacer().frame(height: 8)
            if releases.isEmpty {
                // Android detail_artist_no_releases (ArtistDetailScreen.kt:1046):
                // bodyMedium in onSurfaceVariant, 8 × 8 padding. Only a loaded
                // page gets here; a loading one draws `pendingBody`.
                Text("No releases")
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(app.onSurfaceVariant)
                    .padding(8)
                    .transition(.opacity)
            }
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(Array(visible.enumerated()), id: \.element.id) { i, r in
                    releaseRow(r, firstOfYear: i == 0 || visible[i - 1].year != r.year, latest: r.id == releases.first?.id)
                }
            }
            if shown.count > collapsed {
                // M3 TextButton: 12 × 8 content padding, min height 40.
                Button {
                    withAnimation(Yoin.spatial) { showAll.toggle() }
                } label: {
                    Text(showAll ? String(localized: "Show fewer") : String(localized: "Show all \(shown.count)"))
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(s.primary)
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .frame(minHeight: 40)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
                .padding(.leading, Tokens.detail.ARTIST_YEAR_COLUMN.cg)
            }
        }
        .animation(Yoin.spatial, value: kindFilter)
        // A revalidated page that gained or lost its releases: the line fades.
        .animation(Yoin.effects, value: releases.isEmpty)
    }

    private func chip(_ title: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button { withAnimation(Yoin.effects) { action() } } label: {
            Text(title)
                .lineLimit(1)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(on ? app.onSecondaryContainer : app.onSurfaceVariant)
                .padding(.horizontal, 16).padding(.vertical, 10)
                .frame(minHeight: 44)
                // These chips scroll with the page, so they stay solid (not glass).
                // RoundedCornerShape(18): circular corners, not continuous.
                .background(on ? app.secondaryContainer : app.surfaceContainerHigh,
                            in: .rect(cornerRadius: 18, style: .circular))
        }
        .buttonStyle(PressScale())
    }

    /// Year column (48, first row of each year), 56 bare cover, title over
    /// MetaLine [Latest] [kind] [N songs].
    private func releaseRow(_ r: Album, firstOfYear: Bool, latest: Bool) -> some View {
        // The demo phone opens nothing of the app's: a release goes back to the album it came from.
        let open = { if demo != nil { onDemoBack() } else { model.open(r) } }
        return SecondaryEntityButton(target: .album(r), onOpen: open, onPrimaryTap: open) {
            HStack(spacing: 0) {
                Text(firstOfYear ? String(r.year) : "")
                    .monospacedDigit()
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(app.onSurfaceVariant)
                    .padding(.leading, 8)
                    .frame(width: Tokens.detail.ARTIST_YEAR_COLUMN.cg, alignment: .leading)
                EntityBackdrop(entity: .album, palette: r.palette, seed: r.seed, size: 56, stroke: app.primary)
                Spacer().frame(width: 12)
                VStack(alignment: .leading, spacing: 2) {
                    AlbumVersionTitle(album: r, scheme: app, explicitSize: Tokens.type.titleMedium.size.cg) { name in
                        Text(name).lineLimit(1)
                            .yoinRole(Tokens.type.titleMedium)
                            .foregroundStyle(app.onSurface)
                    }
                    // MetaLine (bodySmall): Kind groups in Medium (Latest in
                    // primary, the kind in onSurfaceVariant), then a Stat:
                    // the count Medium tabular onSurface, the unit at 60 %.
                    HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                        if latest {
                            Text("Latest").yoinRole(Tokens.type.bodySmall, weight: .medium).foregroundStyle(app.primary)
                        }
                        Text(r.kind.label).yoinRole(Tokens.type.bodySmall, weight: .medium)
                            .foregroundStyle(app.onSurfaceVariant)
                        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.INNER_GAP.cg) {
                            Text("\(r.trackCount)").monospacedDigit()
                                .yoinRole(Tokens.type.bodySmall, weight: .medium)
                                .foregroundStyle(app.onSurface)
                            Text(r.trackCount == 1 ? "song" : "songs")
                                .yoinRole(Tokens.type.bodySmall)
                                .foregroundStyle(app.onSurface.opacity(Tokens.metaLine.MUTED_ALPHA))
                        }
                    }
                    .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.trailing, 8).padding(.vertical, 8)
            .contentShape(.rect(cornerRadius: Tokens.shape.LIST_ROW.cg))
        }
        .buttonStyle(PressScale())
        .yoinDraggable { YoinDrag.album(r, model: model) }
    }
}

@MainActor
@Observable
final class ArtistScrollModel {
    var y: CGFloat = 0
}

private struct ArtistTopEdge: View {
    var scroll: ArtistScrollModel
    var page: PageEdgeColor
    var lines: ClosedRange<CGFloat>
    var demo: Bool
    var blurIn: CGFloat

    var body: some View {
        PageTopEdge(page: page, lines: lines, washOverhang: 48, demo: demo)
            .opacity(min(1, max(0, scroll.y / blurIn)))
    }
}

/// Android ArtistOpenRing (DetailBackdrops.kt), Compact: isolated from `ArtistDetailView.body`
/// so 120Hz scroll frames only update the ring canvas and dissolve shader.
private struct ArtistRingHero: View {
    var scroll: ArtistScrollModel
    var w: CGFloat
    var portrait: CGFloat
    var primary: Color
    var tertiary: Color
    var coverPalette: CoverPalette
    var coverSeed: Int

    var body: some View {
        ZStack {
            ArtistOpenRingCanvas(scroll: scroll, portrait: portrait, primary: primary, tertiary: tertiary)
            // Mock: the newest cover; server: the artist's image (else that cover).
            CoverArt(palette: coverPalette, cornerRadius: portrait / 2, seed: coverSeed)
                .frame(width: portrait, height: portrait)
                .clipShape(.circle)
        }
        .frame(width: w, height: portrait + Tokens.detail.ARTIST_BAND_EXTRA.cg)
    }
}

private struct ArtistOpenRingCanvas: View {
    var scroll: ArtistScrollModel
    var portrait: CGFloat
    var primary: Color
    var tertiary: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let reach: CGFloat = 0.84
        let room = portrait * (reach - 0.5)
        let stroke = room * 0.59
        let radius = portrait / 2 + room * 0.41 + stroke / 2
        let opening: CGFloat = 0.9 * 180 / .pi
        let y = scroll.y
        let degrees = reduceMotion ? 0 : y * 3 * Tokens.detail.ARTIST_MARK_DEGREES_PER_PX.cg
        let leaving = reduceMotion ? 0 : min(1, max(0, y / 220))
        let leave = leaving * leaving * (3 - 2 * leaving)
        Canvas { gc, size in
            gc.translateBy(x: size.width / 2, y: size.height / 2)
            gc.rotate(by: .degrees(degrees))
            // Clockwise on screen from the opening's end round to its start.
            var arc = Path()
            arc.addRelativeArc(center: .zero, radius: radius,
                               startAngle: .degrees(-45 + opening / 2), delta: .degrees(360 - opening))
            gc.stroke(arc, with: .color(primary), style: StrokeStyle(lineWidth: stroke, lineCap: .round))
            let a = -45 * CGFloat.pi / 180
            let dot = stroke * 0.45
            gc.fill(Path(ellipseIn: CGRect(x: cos(a) * radius - dot, y: sin(a) * radius - dot,
                                           width: dot * 2, height: dot * 2)),
                    with: .color(tertiary))
        }
        .dotDissolve(leave)
        .allowsHitTesting(false)
    }
}
