import SwiftUI
import YoinShared

/// Add to playlist as Spotify's "Saved in" sheet (Android `PlaylistPickerSheet`, YOI-49; the Mac's popover is
/// the same staged model). The title row ("Saved in", a small loading mark beside it while Saved in is still
/// being read, New playlist at the end) and Find a playlist with Sort, both fixed over the list, so the field
/// typed in stays put as rows come and go; the heart's row (Liked Songs / Favorites) and the playlists that
/// already hold the song, checked; then every playlist the user can add to, each a toggle. Several at once. There is no Cancel or Done (owner 2026-12-07): leaving the sheet — a swipe down, a
/// tap outside, VoiceOver's escape — writes what was staged (`PlaylistActions.commitPicker`, from the host's
/// onDismiss), and the summary's Undo is the way back. One song shows checks; several (an album) only add.
///
/// iOS: the system sheet at full height on a phone; on an iPad the system form sheet (a centred column, as
/// Android's 560dp column on Medium and wider).
struct AddToPlaylistSheet: View {
    var session: PlaylistPickerSession

    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var naming = false
    @State private var name = ""
    @State private var ticks = 0
    @FocusState private var finding: Bool

    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) { items }
                .animation(Yoin.spatial, value: session.order)
                .animation(Yoin.spatial, value: session.list)
                .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: session.query)
        }
        .scrollDismissesKeyboard(.interactively)
        .contentMargins(.bottom, 24, for: .scrollContent)
        .sheetHead {
            VStack(spacing: 0) {
                titleRow
                findAndSort
            }
            .padding(.top, 12)
        }
        .presentationDetents([.large])
        .presentationSizing(.form)
        .presentationDragIndicator(.visible)
        .presentationContentInteraction(.scrolls)
        .sensoryFeedback(.selection, trigger: ticks)
        .alert("New playlist", isPresented: $naming) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Create") {
                ticks += 1
                session.stageCreate(name)
            }
            .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
    }

    // MARK: Rows

    @ViewBuilder private var items: some View {
        let query = session.query.trimmingCharacters(in: .whitespacesAndNewlines)
        let sections = session.sections
        let creates = session.creates
        ForEach(creates, id: \.self) { n in
            createdRow(n).id("new:\(n)")
        }
        if session.single, let liked = session.likedKind, query.isEmpty {
            likedRow(liked).id("liked")
        }
        if session.single {
            ForEach(sections.savedIn, id: \.self) { id in
                if let p = session.rows[id] { playlistRow(p) }
            }
        }
        let others = session.single ? sections.others : sections.savedIn + sections.others
        ForEach(others, id: \.self) { id in
            if let p = session.rows[id] { playlistRow(p) }
        }
        if let message = message(query: query, others: others, creates: creates) {
            Text(message)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(app.onSurfaceVariant)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 24)
                .padding(.vertical, 20)
                .transition(.opacity)
        }
    }

    private func message(query: String, others: [String], creates: [String]) -> String? {
        switch session.list {
        case .loading: return String(localized: "Loading playlists…")
        case .failed(let why): return why.isEmpty ? String(localized: "Couldn't load playlists") : why
        case .ready:
            if session.rows.isEmpty && creates.isEmpty { return String(localized: "No playlists you can add to yet") }
            if !query.isEmpty && others.isEmpty && creates.isEmpty { return String(localized: "No playlist called “\(query)”.") }
            return nil
        }
    }

    /// The sheet's head, fixed above the list.
    private var titleRow: some View {
        let large = typeSize.isAccessibilitySize
        // The largest sizes leave no room for the button beside the title.
        let layout = large ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: 0))
        return layout {
            Text(session.single ? "Saved in" : "Add to playlist")
                .yoinRole(Tokens.type.headlineSmall, weight: .semibold)
                .foregroundStyle(app.onSurface)
                .lineLimit(large ? 2 : 1)
                .accessibilityAddTraits(.isHeader)
            if session.checking {
                AboutMorphIndicator(color: app.primary, size: 26)
                    .padding(.leading, 12)
                    .transition(.opacity)
                    .accessibilityHidden(false)
                    .accessibilityLabel("Checking playlists")
            }
            if !large { Spacer(minLength: 8) }
            if session.canCreate {
                Button {
                    name = session.query.trimmingCharacters(in: .whitespacesAndNewlines)
                    naming = true
                } label: {
                    HStack(spacing: 6) {
                        YoinIcon("add", size: 20)
                        Text("New playlist").yoinRole(Tokens.type.titleSmall)
                    }
                    .foregroundStyle(app.primary)
                    .padding(.horizontal, large ? 0 : 12)
                    .frame(minHeight: 44)
                    .contentShape(.capsule)
                }
                .buttonStyle(PressScale()).pointerHighlight()
            }
        }
        .animation(Yoin.effects, value: session.checking)
        .padding(.leading, 24)
        .padding(.trailing, 12)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
    }

    private var findAndSort: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
                                                  : AnyLayout(HStackLayout(spacing: 8))
        return layout {
            HStack(spacing: 10) {
                YoinIcon("search", size: 20).foregroundStyle(app.onSurfaceVariant)
                TextField("Find a playlist", text: Bindable(session).query)
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(app.onSurface)
                    .tint(app.primary)
                    .submitLabel(.search)
                    .focused($finding)
                    .onSubmit { finding = false }
                if !session.query.isEmpty {
                    Button { session.query = "" } label: {
                        YoinIcon("close", size: 18).foregroundStyle(app.onSurfaceVariant)
                            .frame(width: 40, height: 40).contentShape(.circle)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.leading, 14)
            .padding(.trailing, 4)
            .frame(minHeight: 48)
            .background(app.surfaceContainerHighest, in: .capsule)
            sortButton
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 8)
    }

    private var sortButton: some View {
        Menu {
            ForEach([PlaylistPickerSort.recent, .alphabetical], id: \.self) { option in
                Button {
                    if option != session.sort {
                        ticks += 1
                        withAnimation(Yoin.spatial) { session.setSort(option) }
                    }
                } label: {
                    if option == session.sort {
                        Label { Text(Self.label(option)) } icon: { YoinIcon("check", size: 18) }
                    } else {
                        Text(Self.label(option))
                    }
                }
            }
        } label: {
            HStack(spacing: 6) {
                YoinIcon("sort", size: 18).foregroundStyle(app.onSurfaceVariant)
                Text(Self.label(session.sort)).yoinRole(Tokens.type.titleSmall).foregroundStyle(app.onSurface)
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .background(app.surfaceContainerHighest, in: .capsule)
            .contentShape(.capsule)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityLabel("Sort")
        .accessibilityValue(Self.label(session.sort))
    }

    private static func label(_ sort: PlaylistPickerSort) -> String {
        sort == .alphabetical ? String(localized: "Alphabetical") : String(localized: "Recently updated")
    }

    private func playlistRow(_ p: PlaylistActions.Pick) -> some View {
        // Android MetaLine: "Collaborative" in the accent, the count, then the update muted; groups 12 apart.
        var meta: [(String, Color?)] = []
        if p.collaborative { meta.append((String(localized: "Collaborative"), app.primary)) }
        if let n = p.songCount {
            meta.append((n == 1 ? String(localized: "1 song") : String(localized: "\(n) songs"), nil))
        }
        if let updated = PlaylistPickerSession.updatedLabel(p.updatedAt) {
            meta.append((updated, app.onSurfaceVariant.opacity(Tokens.metaLine.MUTED_ALPHA)))
        }
        return toggleRow(title: p.name, meta: meta, on: session.isOn(p.id), pending: session.isPending(p.id),
                         toggle: { session.toggle(p.id) }) {
            CoverArt(palette: p.palette, cornerRadius: 0)
        }
    }

    private func likedRow(_ kind: PlaylistPickerSession.LikedKind) -> some View {
        toggleRow(title: PlaylistPickerSession.likedName(kind), meta: [], on: session.picks.likedOn,
                  pending: session.picks.likedPending, toggle: { session.toggleLiked() }) {
            LinearGradient(colors: [app.tertiaryContainer, app.tertiaryContainer.mix(with: app.tertiary, by: 0.4)],
                           startPoint: .topLeading, endPoint: .bottomTrailing)
                .overlay { YoinIcon("favorite_filled", size: 22).foregroundStyle(app.onTertiaryContainer) }
        }
    }

    private func createdRow(_ name: String) -> some View {
        toggleRow(title: name, meta: [(String(localized: "New, made when you’re done"), nil)], on: true, pending: true,
                  toggle: { session.unstageCreate(name) }) {
            app.primaryContainer.overlay { YoinIcon("add", size: 24).foregroundStyle(app.onPrimaryContainer) }
        }
    }

    /// A row that is one checkbox to VoiceOver: a tap anywhere on it toggles.
    private func toggleRow<Leading: View>(title: String, meta: [(String, Color?)], on: Bool, pending: Bool,
                                          toggle: @escaping () -> Void,
                                          @ViewBuilder leading: () -> Leading) -> some View {
        Button {
            ticks += 1
            withAnimation(Yoin.spatial) { toggle() }
        } label: {
            HStack(spacing: 0) {
                leading()
                    .frame(width: 56, height: 56)
                    .clipShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.gsf(17, .regular))
                        .foregroundStyle(app.onSurface)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    if !meta.isEmpty {
                        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.GROUP_GAP.cg) {
                            ForEach(Array(meta.enumerated()), id: \.offset) { _, g in
                                Text(g.0).foregroundStyle(g.1 ?? app.onSurfaceVariant)
                            }
                        }
                        .yoinRole(Tokens.type.bodyMedium)
                        .lineLimit(1)
                    }
                }
                .padding(.horizontal, 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                PickerToggleMark(on: on, pending: pending, scheme: app)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(minHeight: 72)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale()).pointerHighlight()
        .transition(.opacity)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(on ? [.isToggle, .isSelected] : .isToggle)
        .accessibilityValue(pending ? Text("Changes when you’re done") : Text(""))
    }
}

/// The row's mark (the Mac's cookie toggle, Spotify's ⊕): off, an outlined circle with a plus; on, the circle
/// turns into the primary 12-lobed cookie on the spatial spring while the check grows in. A staged change
/// carries a tertiary dot.
struct PickerToggleMark: View {
    var on: Bool
    var pending: Bool
    var scheme: CoverScheme

    var body: some View {
        let p: CGFloat = on ? 1 : 0
        ZStack {
            MorphCookie(progress: p)
                .fill(scheme.primary.opacity(Double(p)))
                .rotationEffect(.degrees(30 * p))
                .frame(width: 26, height: 26)
            Circle()
                .strokeBorder(scheme.onSurfaceVariant.opacity(Double(1 - p)), lineWidth: 1.75)
                .frame(width: 26, height: 26)
            YoinIcon("add", size: 18)
                .foregroundStyle(scheme.onSurfaceVariant)
                .opacity(Double(1 - p))
            YoinIcon("check", size: 18)
                .foregroundStyle(scheme.onPrimary)
                .scaleEffect(0.4 + 0.6 * p)
                .opacity(Double(p))
        }
        .frame(width: 32, height: 32)
        .overlay(alignment: .topTrailing) {
            if pending {
                Circle().fill(scheme.tertiary)
                    .padding(1.5)
                    .background(scheme.surfaceContainerLow, in: .circle)
                    .frame(width: 10, height: 10)
                    .transition(.scale.combined(with: .opacity))
            }
        }
        .animation(Yoin.spatial, value: on)
        .animation(Yoin.effects, value: pending)
        .accessibilityHidden(true)
    }
}

/// A circle that grows its 12 lobes as [progress] goes 0 → 1 (Android's circle → Cookie12Sided morph).
private struct MorphCookie: Shape {
    var progress: CGFloat
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path { CookieShape(depth: 0.12 * progress).path(in: rect) }
}
