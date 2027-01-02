import SwiftUI

/// What the service setup page opens on: a new account, or one account's page.
struct ServiceSetupRequest: Hashable, Identifiable {
    var id = UUID()
    /// nil: Add account (pick a service, connect it).
    var profileId: String?
    /// Adding: the service to open on (a cloud-only account's Add); nil starts on Subsonic.
    var service: Profile.Service?
}

/// Settings › Add account / an account's page, a pushed page (PushPage;
/// Android ui/settings/service ServiceSetupActivity): back (button or edge
/// swipe) → Settings. Adding: pick Subsonic or Apple Music, see what it does
/// (the only place that says so, Android ServiceIntro), and connect it. An
/// account's page: its connection, its sign-in (Subsonic), Remove.
///
/// Pixel style as ServerSettingsView: page surfaceContainer, primary group
/// labels, rows as surfaceBright segments (20 outer / 4 inner corners).
struct ServiceSetupView: View {
    var request: ServiceSetupRequest
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var service: Profile.Service = .subsonic
    @State private var address = ""
    @State private var username = ""
    @State private var password = ""
    @State private var working = false
    @State private var error: String?
    /// What the last Test connection found: nil error = the server answered.
    @State private var testResult: TestResult?
    @State private var confirmRemove = false
    @State private var transfer: TransferRoute?
    /// Spotify's Client ID (Settings › Spotify on Android), kept as typed until it is saved.
    @State private var clientId = SpotifyConfig.clientId ?? ""
    /// Android SpotifyDeveloperGroup: a one-time developer chore, open by itself only while it blocks.
    @State private var clientIdOpen = (SpotifyConfig.clientId ?? "").isEmpty
    @State private var showSpotifyGuide = false
    @State private var showNameRegionPicker = false
    @State private var plexSignIn: PlexSignIn?
    @FocusState private var focus: Field?

    private enum TestResult: Equatable { case testing, reachable, failed(String) }

    private enum Field: Hashable { case address, username, password, clientId }

    private var profiles: ProfileManager { model.profiles }
    private var apple: AppleMusicSource { model.appleMusic }
    /// The account this page is for (nil while adding).
    private var editing: Profile? { request.profileId.flatMap(profiles.profile) }
    private var adding: Bool { request.profileId == nil }
    private var isActive: Bool { editing != nil && editing?.id == profiles.activeId }
    /// An Apple Music account's page asked for while the account isn't (yet, or any more) in the list
    /// still reads as Apple Music's (the remove's dismissal, `-settingsOpenSetup apple`).
    private var shown: Profile.Service {
        editing?.service ?? (request.profileId == ProfileStore.appleMusicId ? .appleMusic : service)
    }
    private var appleAdded: Bool { profiles.profile(ProfileStore.appleMusicId) != nil }

    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }
    private var row: Color { app.surfaceBright }

    private var canSubmit: Bool {
        !working && !address.trimmingCharacters(in: .whitespaces).isEmpty && !username.isEmpty && !password.isEmpty
    }

    /// The fields differ from the saved sign-in (always, while adding).
    private var edited: Bool {
        guard let p = editing, let a = profiles.signIn(p.id) else { return true }
        return ServerSession.normalized(address) != a.baseUrl || username != a.username || password != a.password
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                Text(editing?.title ?? (adding ? String(localized: "Add account") : shown.name))
                    .yoinRole(Tokens.type.displaySmall)
                    .foregroundStyle(app.onSurface)
                    .padding(.horizontal, 8)
                    .padding(.top, 8)
                // Which server, which library: the only question on the page, in sight.
                if adding, plexSignIn?.isPicking != true {
                    servicePicker
                    intro
                }
                switch shown {
                case .subsonic: subsonicGroups
                case .appleMusic: appleGroups
                case .spotify: spotifyGroups
                case .plex: plexGroups
                }
                if let error {
                    Text(error)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.error)
                        .padding(.horizontal, 8)
                        .padding(.top, -16)
                        .transition(.opacity)
                }
                if shown == .subsonic, edited {
                    submitButton.transition(.opacity.combined(with: .scale(scale: 0.96)))
                }
                if shown == .appleMusic, adding { appleButton }
                if shown == .spotify, ServiceSetupRouting.showsSpotifySignIn(adding: adding, hasAccount: editing != nil) { spotifyButton }
                if shown == .plex, plexSignIn?.isPicking != true { plexButton }
                if let p = editing, plexSignIn?.isPicking != true {
                    transferGroup(p)
                    removeGroup
                }
                // What belongs to this service only, at the bottom of its page (51's rule).
                if shown == .subsonic, editing != nil {
                    SubsonicAccountSettings(app: app, row: row, showsDownloads: isActive)
                }
                if shown == .plex, editing != nil, plexSignIn?.isPicking != true {
                    SubsonicAccountSettings(app: app, row: row, showsDownloads: false, showsLeveling: false)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 40 + ShellBarMetrics.clearance)
            .animation(Yoin.spatial, value: service)
            .animation(Yoin.spatial, value: edited)
            .animation(Yoin.spatial, value: error)
            .animation(Yoin.spatial, value: plexSignIn?.state)
            .animation(Yoin.effects, value: model.session.state)
            .animation(Yoin.effects, value: apple.authorization)
            .animation(Yoin.effects, value: apple.subscription)
        }
        .scrollDismissesKeyboard(.interactively)
        .pageTopBar(app.surfaceContainer) { topBar }
        .background(app.surfaceContainer.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(item: $transfer) { TransferFlowView(model: $0.model) }
        .onAppear {
            if adding, let s = request.service { service = s }
            fill()
            // The page says how the server is: asked again when it didn't answer last time.
            model.session.recheck()
            apple.refreshAuthorization()
        }
        .onDisappear { if plexSignIn?.state != .done { plexSignIn?.cancel() } }
        .onChange(of: plexSignIn?.state) { _, now in if now == .done, adding { dismiss() } }
        .onChange(of: address) { error = nil; testResult = nil }
        .onChange(of: username) { error = nil; testResult = nil }
        .onChange(of: password) { error = nil; testResult = nil }
        .alert("Remove this account?", isPresented: $confirmRemove) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                guard let p = editing else { return }
                dismiss()
                profiles.remove(p.id)
            }
        } message: {
            Text(profiles.removalMessage(editing))
        }
    }

    // MARK: Adding: the service and what it does

    private var servicePicker: some View {
        group(String(localized: "Service")) {
            Profile.Service.allCases.map { AnyView(choiceRow($0)) }
        }
    }

    private func summary(_ s: Profile.Service) -> String {
        switch s {
        case .subsonic: String(localized: "Navidrome, Airsonic and other servers")
        case .appleMusic: appleAdded ? String(localized: "Added") : String(localized: "Your Apple Music library and catalog")
        case .spotify: String(localized: "Your Spotify library, played in the Spotify app")
        case .plex: String(localized: "Music from your Plex Media Server")
        }
    }

    private func choiceRow(_ s: Profile.Service) -> some View {
        let selected = service == s
        let tone = s.tone(dark: colorScheme == .dark)
        return Button {
            focus = nil
            error = nil
            plexSignIn?.cancel()
            service = s
        } label: {
            HStack(spacing: typeSize.isAccessibilitySize ? 8 : 16) {
                YoinIcon(s.glyph, size: 22)
                    .foregroundStyle(tone.onAccent)
                    .frame(width: 40, height: 40)
                    .background(tone.accent, in: AvatarShape(index: 0))
                VStack(alignment: .leading, spacing: 2) {
                    Text(s.name)
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(app.onSurface)
                        .lineLimit(1).minimumScaleFactor(0.6)
                    Text(summary(s))
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                }
                Spacer(minLength: typeSize.isAccessibilitySize ? 0 : 16)
                ZStack {
                    Circle().strokeBorder(selected ? app.primary : app.onSurfaceVariant, lineWidth: 2)
                    Circle().fill(app.primary).padding(5).scaleEffect(selected ? 1 : 0.01).opacity(selected ? 1 : 0)
                }
                .frame(width: 20, height: 20)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }

    private struct Highlight {
        var icon: String
        var title: String
        var body: String
    }

    /// Android ServiceIntro: a few highlights and what it takes. Not a support matrix.
    private func highlights(_ s: Profile.Service) -> [Highlight] {
        switch s {
        case .subsonic:
            [Highlight(icon: "equalizer", title: String(localized: "Playback"), body: String(localized: "Stream directly from your server")),
             Highlight(icon: "favorite", title: String(localized: "Favorites and ratings"), body: String(localized: "Synced with your server")),
             Highlight(icon: "playlist", title: String(localized: "Playlists"), body: String(localized: "Browse and edit your playlists")),
             Highlight(icon: "download", title: String(localized: "Downloads"), body: String(localized: "Keep albums and playlists on this device"))]
        case .appleMusic:
            [Highlight(icon: "search", title: String(localized: "Library and catalog"),
                       body: String(localized: "Browse your library and search the Apple Music catalog")),
             Highlight(icon: "play_filled", title: String(localized: "Playback"), body: String(localized: "Play catalog songs directly in Yoin"))]
        case .spotify:
            [Highlight(icon: "search", title: String(localized: "Library and search"),
                       body: String(localized: "Your saved albums, playlists, Liked Songs and Spotify's catalog")),
             Highlight(icon: "play_filled", title: String(localized: "Playback"), body: String(localized: "Plays through the Spotify app, controlled from Yoin")),
             Highlight(icon: "favorite", title: String(localized: "Liked Songs"), body: String(localized: "The heart saves to your Spotify library"))]
        case .plex:
            [Highlight(icon: "equalizer", title: String(localized: "Playback"), body: String(localized: "Stream directly from your server")),
             Highlight(icon: "star", title: String(localized: "Ratings and play counts"), body: String(localized: "Synced with your server")),
             Highlight(icon: "playlist", title: String(localized: "Playlists"), body: String(localized: "Browse and play your playlists"))]
        }
    }

    private func needs(_ s: Profile.Service) -> String {
        switch s {
        case .subsonic: String(localized: "Server address, username, password")
        case .appleMusic: String(localized: "Apple Music subscription")
        case .spotify: String(localized: "Spotify Premium, the Spotify app, and a Client ID from developer.spotify.com")
        case .plex: String(localized: "A Plex account and a server")
        }
    }

    private var intro: some View {
        VStack(alignment: .leading, spacing: 28) {
            group(String(localized: "What you get")) {
                highlights(service).map { h in
                    AnyView(HStack(spacing: 16) {
                        YoinIcon(h.icon, size: 20)
                            .foregroundStyle(app.onSecondaryContainer)
                            .frame(width: 40, height: 40)
                            .background(app.secondaryContainer, in: .circle)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(h.title)
                                .yoinRole(Tokens.type.bodyLarge)
                                .foregroundStyle(app.onSurface)
                            Text(h.body)
                                .yoinRole(Tokens.type.bodyMedium)
                                .foregroundStyle(app.onSurfaceVariant)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12))
                }
            }
            group(String(localized: "You need")) { [AnyView(infoRow(needs(service), nil))] }
        }
        .id(service)
        .transition(.opacity)
    }

    // MARK: Subsonic

    @ViewBuilder private var subsonicGroups: some View {
        if isActive {
            group(String(localized: "Connection")) {
                var rows: [AnyView] = [AnyView(infoRow(String(localized: "Status"), statusText, ink: statusInk))]
                if case .ready(let server) = model.session.state {
                    let name = [server.type?.capitalized, server.version].compactMap { $0 }.joined(separator: " ")
                    if !name.isEmpty { rows.append(AnyView(infoRow(String(localized: "Server"), name))) }
                }
                return rows
            }
        }
        group(adding ? String(localized: "Sign in") : String(localized: "Account")) {
            [AnyView(field(String(localized: "Server address"), placeholder: "https://music.example.com", text: $address,
                           field: .address, keyboard: .URL)),
             AnyView(field(String(localized: "Username"), placeholder: String(localized: "Your username"), text: $username, field: .username)),
             AnyView(field(String(localized: "Password"), placeholder: String(localized: "Password"), text: $password, field: .password, secure: true)),
             AnyView(testRow)]
        }
    }

    private var filled: Bool {
        !address.trimmingCharacters(in: .whitespaces).isEmpty && !username.isEmpty && !password.isEmpty
    }

    /// Android's Test: asks the server with what is typed and saves nothing.
    private var testRow: some View {
        let busy = testResult == .testing || working
        return Button(action: test) {
            VStack(alignment: .leading, spacing: 2) {
                Text(testResult == .testing ? String(localized: "Reaching your server…") : String(localized: "Test connection"))
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(filled && !busy ? app.primary : app.onSurface.opacity(0.38))
                switch testResult {
                case .reachable:
                    Text("Connected").yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.primary)
                case .failed(let message):
                    Text(message).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.error).lineLimit(2)
                default: EmptyView()
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .disabled(!filled || busy)
    }

    private func test() {
        focus = nil
        testResult = .testing
        Task {
            let failure = await profiles.testSubsonic(baseUrl: address, username: username, password: password)
            testResult = failure.map(TestResult.failed) ?? .reachable
        }
    }

    private var statusText: String {
        switch model.session.state {
        case .signedOut: String(localized: "Signed out")
        case .connecting: String(localized: "Connecting")
        case .ready: String(localized: "Connected")
        case .failed(let m): m
        }
    }

    private var statusInk: Color {
        if case .failed = model.session.state { return app.error }
        if case .ready = model.session.state { return app.primary }
        return app.onSurfaceVariant
    }

    private var submitButton: some View {
        Button(action: submit) {
            Text(working ? String(localized: "Reaching your server…") : adding ? String(localized: "Connect") : String(localized: "Save"))
                .yoinRole(Tokens.type.titleMedium)
                // MD3 disabled filled button: onSurface 38% on onSurface 12%, legible in dark too.
                .foregroundStyle(canSubmit ? app.onPrimary : app.onSurface.opacity(0.38))
                .contentTransition(.opacity)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(canSubmit ? app.primary : app.onSurface.opacity(0.12), in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .disabled(!canSubmit)
        .animation(Yoin.effects, value: canSubmit)
        .animation(Yoin.effects, value: working)
    }

    private func submit() {
        focus = nil
        working = true
        error = nil
        Task {
            // A new account becomes the account in use (Android finishWithNewProfile).
            let failure = await profiles.connectSubsonic(baseUrl: address, username: username, password: password,
                                                         editing: editing?.id, activate: adding)
            working = false
            if let failure {
                error = failure
            } else if adding {
                dismiss()
            } else {
                fill()
            }
        }
    }

    // MARK: Apple Music

    private var appleGroups: some View {
        VStack(alignment: .leading, spacing: 28) {
            appleConnectionGroup
            // The account's own choices, under its connection (Android appleMusicAccountContent).
            if let id = request.profileId { nameRegionGroup(id) }
        }
    }

    private var appleConnectionGroup: some View {
        group("Apple Music") {
            var rows: [AnyView] = [AnyView(infoRow(String(localized: "Status"), appleStatusText, ink: appleStatusInk))]
            if apple.isAuthorized, let sub = apple.subscription {
                rows.append(AnyView(infoRow(String(localized: "Subscription"), ServerSettingsView.subscriptionText(sub),
                                            ink: sub.canPlayCatalogContent ? app.primary : app.onSurfaceVariant)))
            }
            if !adding, apple.authorization == .denied || apple.authorization == .restricted {
                rows.append(AnyView(actionRow(String(localized: "Open Settings"), ink: app.primary, action: openSystemSettings)))
            }
            return rows
        }
    }

    /// Android AppleMusicNameRegionGroup: which storefront the account's songs and albums are named from.
    private func nameRegionGroup(_ profileId: String) -> some View {
        let selected = AppleMusicNameRegionStore.shared.region(profileId)
        let chosenStorefront = selected.storefrontOption
        return VStack(alignment: .leading, spacing: 8) {
            group(String(localized: "Song and artist names")) {
                [
                    AnyView(nameRegionRow(
                        title: Self.title(.off),
                        summary: Self.summary(.off),
                        selected: selected == .off,
                        alwaysClickable: false,
                        showChevron: false,
                    ) {
                        AppleMusicNameRegionStore.shared.set(.off, for: profileId)
                    }),
                    AnyView(nameRegionRow(
                        title: Self.title(.original),
                        summary: Self.summary(.original),
                        selected: selected == .original,
                        alwaysClickable: false,
                        showChevron: false,
                    ) {
                        AppleMusicNameRegionStore.shared.set(.original, for: profileId)
                    }),
                    AnyView(nameRegionRow(
                        title: String(localized: "From a specific region"),
                        summary: chosenStorefront.map {
                            String(localized: "Names from Apple Music's \($0.displayName()) storefront")
                        } ?? String(localized: "Choose an Apple Music storefront"),
                        selected: chosenStorefront != nil,
                        alwaysClickable: true,
                        showChevron: true,
                    ) {
                        showNameRegionPicker = true
                    }),
                ]
            }
            Text("Songs and albums from this account. A song the other storefront doesn't carry keeps the name it has.")
                .yoinRole(Tokens.type.bodySmall)
                .foregroundStyle(app.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 16)
        }
        .sensoryFeedback(.selection, trigger: selected)
        .animation(Yoin.effects, value: selected)
        .sheet(isPresented: $showNameRegionPicker) {
            NavigationStack {
                List(AppleMusicStorefrontOption.curated) { option in
                    let isSelected = option == chosenStorefront
                    Button {
                        AppleMusicNameRegionStore.shared.set(.storefront(option), for: profileId)
                        showNameRegionPicker = false
                    } label: {
                        HStack {
                            Text(option.displayName())
                                .foregroundStyle(isSelected ? app.primary : app.onSurface)
                            Spacer()
                            if isSelected {
                                YoinIcon("check", size: 18)
                                    .foregroundStyle(app.primary)
                            }
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                }
                .navigationTitle(String(localized: "Choose a region"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(String(localized: "Cancel")) { showNameRegionPicker = false }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    private func nameRegionRow(
        title: String,
        summary: String,
        selected: Bool,
        alwaysClickable: Bool,
        showChevron: Bool,
        onSelect: @escaping () -> Void,
    ) -> some View {
        Button {
            if alwaysClickable || !selected { onSelect() }
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle().strokeBorder(selected ? app.primary : app.onSurfaceVariant, lineWidth: 2)
                    Circle().fill(app.primary).padding(5).scaleEffect(selected ? 1 : 0.01).opacity(selected ? 1 : 0)
                }
                .frame(width: 20, height: 20)
                .animation(Yoin.spatial, value: selected)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(app.onSurface)
                    Text(summary)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                if showChevron {
                    YoinIcon("chevron_right", size: 20)
                        .foregroundStyle(app.onSurfaceVariant)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }

    static func title(_ region: AppleMusicNameRegion) -> String {
        switch region {
        case .off: String(localized: "As Apple Music shows them")
        case .original: String(localized: "In their original language")
        case .storefront: String(localized: "From a specific region")
        }
    }

    static func summary(_ region: AppleMusicNameRegion) -> String {
        switch region {
        case .off: String(localized: "Names from your own storefront")
        case .original: String(localized: "Each song keeps the name in its own language")
        case .storefront(let option):
            String(localized: "Names from Apple Music's \(option.displayName()) storefront")
        }
    }

    private var appleButton: some View {
        let blocked = apple.authorization == .denied || apple.authorization == .restricted
        let label = appleAdded ? String(localized: "Added") : blocked ? String(localized: "Open Settings")
            : apple.isAuthorized ? String(localized: "Add Apple Music") : working ? String(localized: "Working…") : String(localized: "Connect Apple Music")
        let enabled = !appleAdded && !working
        return Button(action: connectApple) {
            Text(label)
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(enabled ? app.onPrimary : app.onSurface.opacity(0.38))
                .contentTransition(.opacity)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(enabled ? app.primary : app.onSurface.opacity(0.12), in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .disabled(!enabled)
        .animation(Yoin.effects, value: label)
    }

    private func connectApple() {
        if apple.authorization == .denied || apple.authorization == .restricted { return openSystemSettings() }
        working = true
        error = nil
        Task {
            if !apple.isAuthorized { await apple.requestAuthorization() }
            working = false
            guard apple.isAuthorized else {
                error = String(localized: "Apple Music access is off for Yoin")
                return
            }
            if profiles.addAppleMusic(activate: true) {
                dismiss()
            } else {
                error = String(localized: "Up to \(ProfileStore.maxProfiles) accounts")
            }
        }
    }

    private var appleStatusText: String {
        switch apple.authorization {
        case .authorized: String(localized: "Authorized")
        case .denied: String(localized: "Denied")
        case .restricted: String(localized: "Restricted")
        case .notDetermined: String(localized: "Not connected")
        }
    }

    private var appleStatusInk: Color {
        switch apple.authorization {
        case .authorized: app.primary
        case .denied, .restricted: app.error
        case .notDetermined: app.onSurfaceVariant
        }
    }

    private func openSystemSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

    // MARK: Spotify

    private var needsSpotifySignIn: Bool { editing.map(profiles.needsSignIn) ?? false }

    private var spotifyGroups: some View {
        VStack(alignment: .leading, spacing: 28) {
            if let p = editing {
                group(String(localized: "Spotify")) {
                    let tokens = profiles.store.spotify(p.id)
                    // What the account's card says (Android ServiceSetupViewModel.accountIssue).
                    let issue = needsSpotifySignIn ? String(localized: "Sign in again") : SpotifyIssues.shared.issue(for: p.id)?.label
                    return [AnyView(infoRow(String(localized: "Account"), tokens?.displayName ?? tokens?.userId ?? String(localized: "Not signed in"))),
                            AnyView(infoRow(String(localized: "Status"), issue ?? String(localized: "Connected"),
                                            ink: issue != nil ? app.error : app.primary))]
                }
            }
            group(String(localized: "Developer setup")) { [AnyView(clientIdRow)] }
        }
        .onChange(of: clientId) { _, v in
            error = nil
            SpotifyConfig.setClientId(v)
        }
    }

    private var spotifyButton: some View {
        let ready = !clientId.trimmingCharacters(in: .whitespaces).isEmpty && !working
        return Button(action: connectSpotify) {
            Text(working ? String(localized: "Waiting for Spotify…") : adding ? String(localized: "Connect Spotify") : String(localized: "Sign in again"))
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(ready ? app.onPrimary : app.onSurface.opacity(0.38))
                .contentTransition(.opacity)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(ready ? app.primary : app.onSurface.opacity(0.12), in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .disabled(!ready)
        .animation(Yoin.effects, value: ready)
    }

    private func connectSpotify() {
        focus = nil
        working = true
        error = nil
        Task {
            let failure = await profiles.connectSpotify(activate: adding)
            working = false
            if let failure { error = failure } else if adding, profiles.profiles.contains(where: { $0.service == .spotify }) { dismiss() }
        }
    }

    // MARK: Plex

    private var plexNeedsSignIn: Bool { editing.map(profiles.needsSignIn) ?? false }

    @ViewBuilder private var plexGroups: some View {
        if let plexSignIn, plexSignIn.isPicking {
            PlexChoices(signIn: plexSignIn, scheme: app)
        } else if let p = editing, let plex = p.plex {
            group(String(localized: "Connection")) {
                [AnyView(infoRow(String(localized: "Status"), plexNeedsSignIn ? String(localized: "Sign in again") : String(localized: "Connected"),
                                 ink: plexNeedsSignIn ? app.error : app.primary)),
                 AnyView(infoRow(String(localized: "Server"), plex.serverName)),
                 AnyView(infoRow(String(localized: "Music library"), plex.libraryTitle))]
            }
        }
        if case .failed(let problem)? = plexSignIn?.state {
            Text(problem.text)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(app.error)
                .padding(.horizontal, 8)
                .transition(.opacity)
        }
    }

    private var plexButton: some View {
        let busy = plexSignIn?.isBusy == true
        let label = PlexSignInTexts.busy(plexSignIn?.state ?? .idle)
            ?? (adding ? String(localized: "Sign in to Plex") : String(localized: "Sign in again"))
        return Button(action: connectPlex) {
            Text(label)
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(busy ? app.onSurface.opacity(0.38) : app.onPrimary)
                .contentTransition(.opacity)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 16)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(busy ? app.onSurface.opacity(0.12) : app.primary, in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
        .disabled(busy)
        .animation(Yoin.effects, value: busy)
    }

    private func connectPlex() {
        focus = nil
        error = nil
        if adding, !profiles.store.canAdd {
            error = String(localized: "Up to \(ProfileStore.maxProfiles) accounts")
            return
        }
        let flow = plexSignIn ?? PlexSignIn(profiles: profiles, profileId: request.profileId, activate: { [adding] in adding })
        plexSignIn = flow
        flow.start()
    }

    // MARK: Transfer Memories

    /// 转移 Memories: copy this account's notes, ratings and reviews into another one. With one Spotify account beside
    /// it, an Apple Music account's page offers the way people come: from there into this one.
    private func transferGroup(_ p: Profile) -> some View {
        let from = Self.transferSource(into: p, among: profiles.profiles)
        return group(String(localized: "Memories")) {
            [AnyView(Button {
                transfer = TransferRoute(model: TransferFlowModel(args: from.map {
                    .init(sourceProfileId: $0.id, targetProfileId: p.id)
                } ?? .init(sourceProfileId: p.id)))
            } label: {
                SyncFlowKit(app: app, dark: colorScheme == .dark).item(
                    "forward",
                    from == nil ? SyncCopy.s("settings_xfer_title") : SyncCopy.s("settings_xfer_from_service", SyncCopy.service("spotify")),
                    summary: SyncCopy.s(from == nil ? "settings_xfer_summary" : "settings_xfer_from_service_summary")) {
                        YoinIcon("chevron_right", size: 20).foregroundStyle(app.onSurfaceVariant)
                    }
                    .contentShape(.rect)
            }.buttonStyle(PressScale()))]
        }
    }

    /// The one Spotify account an Apple Music account's page offers to copy from; nil: the page's own account is the source.
    static func transferSource(into p: Profile, among all: [Profile]) -> Profile? {
        guard p.service == .appleMusic else { return nil }
        let spotify = all.filter { $0.service == .spotify }
        return spotify.count == 1 ? spotify[0] : nil
    }

    // MARK: Remove

    private var removeGroup: some View {
        group(String(localized: "This device")) {
            [AnyView(actionRow(String(localized: "Remove account"), ink: app.error) { confirmRemove = true })]
        }
    }

    // MARK: Pieces (ServerSettingsView's)

    private func fill() {
        guard let p = editing, let a = profiles.signIn(p.id) ?? (p.baseUrl.map {
            ServerSession.Account(baseUrl: $0, username: p.username ?? "", password: "")
        }) else { return }
        address = a.baseUrl
        username = a.username
        password = a.password
    }

    private var topBar: some View {
        HStack {
            Button { dismiss() } label: {
                YoinIcon("back", size: 22)
                    .foregroundStyle(app.onSurface)
                    .frame(width: 40, height: 40)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).pointerHighlight()
            .yGlassEffect(.regular.interactive(), in: .circle)
            .frame(width: 48, height: 48)
            .accessibilityLabel("Back")
            .settingsPaneBack()
            Spacer()
        }
        .padding(.leading, 8)
        .padding(.vertical, 4)
    }

    private func group(_ title: String, rows: () -> [AnyView]) -> some View {
        let items = rows()
        return VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(app.primary)
                .padding(.horizontal, 8)
                .accessibilityAddTraits(.isHeader)
            VStack(spacing: 2) {
                ForEach(items.indices, id: \.self) { i in
                    items[i]
                        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                        .background(row, in: CloudSyncView.segment(i, items.count))
                }
            }
        }
    }

    /// Android SettingsTextField: label above, placeholder while empty.
    private func field(_ label: String, placeholder: String, text: Binding<String>, field: Field,
                       keyboard: UIKeyboardType = .default, secure: Bool = false) -> some View {
        let prompt = Text(placeholder).foregroundStyle(app.onSurfaceVariant.opacity(0.6))
        return VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .yoinRole(Tokens.type.labelMedium)
                .foregroundStyle(focus == field ? app.primary : app.onSurfaceVariant)
                .animation(Yoin.effects, value: focus)
            Group {
                if secure {
                    SecureField("", text: text, prompt: prompt)
                } else {
                    TextField("", text: text, prompt: prompt)
                        .keyboardType(keyboard)
                }
            }
            .font(.gsf(Tokens.type.bodyLarge.size.cg))
            .foregroundStyle(app.onSurface)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .focused($focus, equals: field)
            .submitLabel(field == .password ? .go : .next)
            .onSubmit {
                switch field {
                case .address: focus = .username
                case .username: focus = .password
                case .password: if canSubmit { submit() }
            case .clientId: focus = nil
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .contentShape(.rect)
        .onTapGesture { focus = field }
    }

    /// Android SpotifyDeveloperGroup: Client ID and its state; open, the dashboard's redirect URIs (each
    /// copied with a tap, as on the landing page) and the field.
    private var clientIdRow: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(Yoin.spatial) { clientIdOpen.toggle() } } label: {
                HStack(spacing: 12) {
                    infoRow(String(localized: "Client ID"),
                            clientId.trimmingCharacters(in: .whitespaces).isEmpty ? String(localized: "Not set") : String(localized: "Set"))
                        .padding(.trailing, -16)
                    Spacer(minLength: 0)
                    YoinIcon("chevron_down", size: 22)
                        .foregroundStyle(app.onSurfaceVariant)
                        .rotationEffect(.degrees(clientIdOpen ? 180 : 0))
                        .padding(.trailing, 16)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .accessibilityValue(clientIdOpen ? String(localized: "Expanded") : String(localized: "Collapsed"))
            if clientIdOpen {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Create an app at developer.spotify.com, check Web API and iOS, and register these redirect URIs:")
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                    Button {
                        focus = nil
                        showSpotifyGuide = true
                    } label: {
                        Text("Open Spotify for Developers")
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(app.onSecondaryContainer)
                            .padding(.horizontal, 18)
                            .frame(minHeight: 40)
                            .background(app.secondaryContainer, in: .capsule)
                            .contentShape(.capsule)
                    }
                    .buttonStyle(PressScale())
                    .padding(.vertical, 2)
                    CopyRow(value: SpotifyConfig.redirectURI, scheme: app)
                    CopyRow(value: SpotifyConfig.appRemoteRedirectURI, scheme: app)
                    // App Remote also needs the app's iOS bundle ID on the Spotify app (as the welcome guide lists it).
                    if let bundle = Bundle.main.bundleIdentifier {
                        Text("iOS bundle ID")
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(app.onSurfaceVariant)
                            .padding(.top, 4)
                        CopyRow(value: bundle, scheme: app)
                    }
                    HStack(alignment: .center, spacing: 8) {
                        field(String(localized: "Client ID"), placeholder: String(localized: "From your app on developer.spotify.com"),
                              text: $clientId, field: .clientId)
                            // The field brings a row's own inset; here it lines up with the copy rows.
                            .padding(.leading, -16)
                        PasteButton(payloadType: String.self) { items in
                            if let raw = items.first {
                                let extracted = SpotifyClientIdExtractor.extract(from: raw)
                                if !extracted.isEmpty { clientId = extracted }
                            }
                        }
                        .labelStyle(.titleAndIcon)
                        .tint(app.primary)
                    }
                    .padding(.top, 2)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
                .transition(.opacity.combined(with: .scale(scale: 0.96, anchor: .top)))
            }
        }
        .clipped()
        .sheet(isPresented: $showSpotifyGuide) {
            SpotifyDeveloperGuideSheet()
        }
    }

    private func infoRow(_ label: String, _ value: String?, ink: Color? = nil) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(app.onSurface)
            if let value {
                Text(value)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(ink ?? app.onSurfaceVariant)
                    .lineLimit(2)
                    .contentTransition(.opacity)
                    .animation(Yoin.effects, value: value)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
    }

    private func actionRow(_ title: String, ink: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(ink)
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
                .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
    }
}
