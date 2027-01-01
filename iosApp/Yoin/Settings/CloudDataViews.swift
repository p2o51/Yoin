import SwiftUI
import YoinShared

/// Navigation destination for the Cloud sync "Cloud data" inspection subpages.
enum CloudDataRoute: Hashable {
    case files
    case account(CloudAccountRef)
    case global
}

/// Shared copy & formatting helpers for Cloud data inspection and Memories transfer counts.
@MainActor
enum CloudDataCopy {
    static func scopeStatGroups(_ counts: CloudScopeCounts) -> [(String, String?)] {
        var out: [(String, String?)] = []
        if counts.notes > 0 { out.append(SyncCopy.stat("settings_sync_count_notes", counts.notes)) }
        if counts.albums > 0 { out.append(SyncCopy.stat("settings_sync_count_albums", counts.albums)) }
        if counts.songRatings > 0 { out.append(SyncCopy.stat("settings_sync_count_song_ratings", counts.songRatings)) }
        if counts.memoryTitles > 0 { out.append(SyncCopy.stat("settings_sync_count_titles", counts.memoryTitles)) }
        return out
    }

    static func globalStatGroups(_ counts: CloudGlobalCounts) -> [(String, String?)] {
        [
            SyncCopy.stat("settings_sync_unit_backups", counts.playlistBackups),
            SyncCopy.stat("settings_sync_unit_translations", counts.translations),
            SyncCopy.stat("settings_sync_unit_about", counts.songAbout),
        ]
    }

    static func formatDurationMs(_ ms: Int64) -> String {
        let total = max(0, Int(ms / 1000))
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    static func languageLabel(_ tag: String) -> String {
        guard !tag.isEmpty else { return tag }
        let name = Locale.current.localizedString(forIdentifier: tag)
        if let name, !name.isEmpty, name.caseInsensitiveCompare(tag) != .orderedSame { return name }
        return tag
    }

    /// A row's [names] together hold every word typed, or its [text] holds them as typed (Android
    /// SearchQuery.finds, :shared's folding: accents, case, full-width letters). Blank finds everything.
    static func matches(_ query: String, _ names: String?..., text: String? = nil) -> Bool {
        let typed = SearchQuery(raw: query)
        guard !typed.isBlank else { return true }
        let filter = YoinRowFilter(query: query)
        let joined = names.count > 3 ? names[2...].compactMap { $0 }.joined(separator: " ") : names.count > 2 ? names[2] : nil
        return filter.holds(title: names.first ?? nil, artist: names.count > 1 ? names[1] : nil, album: joined)
            || typed.match(text: text).strength != .none
    }
}

/// Routes a `CloudDataRoute` to its inspection subpage.
struct CloudDataDestinationView: View {
    var route: CloudDataRoute
    var onNotice: (String?) -> Void = { _ in }

    var body: some View {
        switch route {
        case .files:
            CloudFilesView(onNotice: onNotice)
        case .account(let ref):
            CloudAccountDataView(account: ref, onNotice: onNotice)
        case .global:
            CloudGlobalDataView()
        }
    }
}

// MARK: - All files

struct CloudFilesView: View {
    var onNotice: (String?) -> Void = { _ in }

    @Environment(AppModel.self) private var app
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var sync = CloudSync.shared
    @State private var devices: [CloudDeviceFilesSummary]?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var expanded: Set<String> = []
    @State private var confirmRemove: CloudDeviceFilesSummary?

    private var s: CoverScheme { BackupTexts.scheme(app, colorScheme) }
    private var kit: SyncFlowKit { SyncFlowKit(app: s, dark: colorScheme == .dark) }
    private let staleDays = 30

    var body: some View {
        SyncFlowPage(app: s, hasFooter: false, onBack: { dismiss() }) {
            kit.headline(
                SyncCopy.s("settings_sync_all_files"),
                lead: SyncCopy.s("settings_sync_files_lead_location", sync.activeLocationName)
            )
            if let devices {
                let totalFiles = devices.reduce(0) { $0 + $1.files.count }
                kit.metaLine([
                    SyncCopy.stat("settings_sync_unit_files", totalFiles),
                    SyncCopy.stat("settings_sync_unit_devices", devices.count),
                ], style: Tokens.type.bodyLarge)
                .padding(.horizontal, 8)
                .padding(.bottom, 20)
                .transition(.opacity)

                if devices.isEmpty {
                    emptyPlaceholder(SyncCopy.s("settings_sync_no_data"))
                        .transition(.opacity)
                } else {
                    VStack(alignment: .leading, spacing: 8) {
                        kit.group(String(localized: "Devices"), rows: devices.map { device in
                            AnyView(deviceRow(device))
                        }, ids: devices.map(\.deviceId))
                        kit.note("info", SyncCopy.s("settings_sync_files_footer"))
                    }
                    .transition(.opacity)
                }
            } else {
                SyncProgressHero(app: s)
                    .transition(.opacity)
            }
        } footer: {
            EmptyView()
        }
        // A device removed closes up; the list comes in over the progress.
        .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: devices?.map(\.deviceId))
        .task { await reload() }
        .alert("Remove \(confirmRemove?.deviceName ?? "") from sync?",
               isPresented: Binding(get: { confirmRemove != nil }, set: { if !$0 { confirmRemove = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                if let target = confirmRemove, !target.isThisDevice {
                    Task {
                        await sync.removeDevice(target.deviceId)
                        await reload()
                        onNotice(SyncCopy.s("settings_sync_device_removed", target.deviceName))
                    }
                }
            }
        } message: {
            Text(sync.isICloud
                 ? String(localized: "Deletes this device's copy from your iCloud. If it's still syncing, it uploads again the next time it syncs.")
                 : String(localized: "Deletes this device's copy from your Google Drive. If it's still syncing, it uploads again the next time it syncs."))
        }
    }

    private func reload() async {
        devices = await sync.cloudDeviceFiles()
    }

    private func deviceRow(_ device: CloudDeviceFilesSummary) -> some View {
        let isOpen = expanded.contains(device.deviceId)
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let stale: Int? = {
            guard !device.isThisDevice, let last = device.lastSyncAt else { return nil }
            let days = Int((nowMs - last) / (24 * 60 * 60 * 1000))
            return days > staleDays ? days : nil
        }()
        let subtitle: String = {
            if device.isThisDevice { return String(localized: "This device") }
            if let last = device.lastSyncAt { return CloudSyncTexts.lastSynced(last) }
            return String(localized: "Hasn't synced yet")
        }()
        let icon = device.deviceName.localizedCaseInsensitiveContains("pad")
            || device.deviceName.localizedCaseInsensitiveContains("mac")
            || device.deviceName.localizedCaseInsensitiveContains("tablet")
            ? "devices" : "smartphone"

        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Button {
                    withAnimation(Yoin.spatial) {
                        if isOpen { expanded.remove(device.deviceId) } else { expanded.insert(device.deviceId) }
                    }
                } label: {
                    HStack(spacing: 12) {
                        kit.rowIcon(icon)
                        VStack(alignment: .leading, spacing: 2) {
                            SyncMetaFlow(spacing: 8, lineSpacing: 2) {
                                Text(CloudSyncTexts.said(device.deviceName)).yoinRole(Tokens.type.titleMedium).foregroundStyle(s.onSurface)
                                if let stale {
                                    kit.pill(SyncCopy.plural("settings_sync_stale_days", stale),
                                             container: s.surfaceContainerHighest, content: s.onSurfaceVariant)
                                }
                            }
                            Text(subtitle).yoinRole(Tokens.type.bodyMedium).foregroundStyle(s.onSurfaceVariant)
                            kit.metaLine([SyncCopy.stat("settings_sync_unit_files", device.files.count)])
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        YoinIcon(isOpen ? "chevron_up" : "chevron_down", size: 20)
                            .foregroundStyle(s.onSurfaceVariant)
                    }
                    .padding(.leading, 16)
                    .padding(.trailing, device.isThisDevice ? 16 : 4)
                    .padding(.vertical, 14)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)

                if !device.isThisDevice {
                    Menu {
                        Button(role: .destructive) { confirmRemove = device } label: {
                            Label { Text("Remove from sync") } icon: { YoinIcon("delete", size: 18) }
                        }
                    } label: {
                        YoinIcon("more_vertical", size: 22)
                            .foregroundStyle(s.onSurfaceVariant)
                            .frame(width: 44, height: 48)
                            .contentShape(.rect)
                    }
                    .padding(.trailing, 4)
                }
            }

            if isOpen {
                VStack(alignment: .leading, spacing: 10) {
                    if device.files.isEmpty {
                        Text(SyncCopy.s("settings_sync_no_data"))
                            .yoinRole(Tokens.type.bodySmall)
                            .foregroundStyle(s.onSurfaceVariant)
                    } else {
                        ForEach(device.files) { file in
                            fileRow(file)
                        }
                    }
                }
                .padding(.leading, 28)
                .padding(.trailing, 16)
                .padding(.bottom, 14)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
    }

    private func fileRow(_ file: CloudFileItem) -> some View {
        let kindText: String = switch file.kind {
        case "state": SyncCopy.s("settings_sync_files_state")
        case "artifacts": SyncCopy.s("settings_sync_files_artifacts")
        default: SyncCopy.s("settings_sync_files_marker")
        }
        return HStack(spacing: 12) {
            YoinIcon("article", size: 18).foregroundStyle(s.onSurfaceVariant)
            VStack(alignment: .leading, spacing: 2) {
                Text(file.name)
                    .font(.system(size: 13, design: .monospaced))
                    .foregroundStyle(s.onSurface)
                Text(kindText)
                    .yoinRole(Tokens.type.bodySmall)
                    .foregroundStyle(s.onSurfaceVariant)
            }
            Spacer(minLength: 8)
            if let modified = file.modifiedTime {
                Text(CloudSyncTexts.relative(modified))
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(s.onSurfaceVariant)
            }
        }
        .padding(.vertical, 2)
    }

    private func emptyPlaceholder(_ text: String) -> some View {
        Text(text)
            .yoinRole(Tokens.type.bodyLarge)
            .foregroundStyle(s.onSurfaceVariant)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 40)
    }
}

// MARK: - Per-account cloud data

struct CloudAccountDataView: View {
    var account: CloudAccountRef
    var onNotice: (String?) -> Void = { _ in }

    private enum Tab: String, CaseIterable { case notes, albums, songs, titles }

    @Environment(AppModel.self) private var app
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var sync = CloudSync.shared
    @State private var content: CloudAccountContent?
    @State private var query = ""
    @State private var tab: Tab = .notes
    @State private var confirmRemove = false
    @State private var removing = false
    @State private var transfer: TransferRoute?

    private var s: CoverScheme { BackupTexts.scheme(app, colorScheme) }
    private var kit: SyncFlowKit { SyncFlowKit(app: s, dark: colorScheme == .dark) }

    var body: some View {
        SyncFlowPage(app: s, hasFooter: false, onBack: { dismiss() }) {
            header
            CloudSearchField(text: $query, placeholder: SyncCopy.s("settings_sync_browser_search"), scheme: s)
                .padding(.bottom, 12)
            if let content {
                let notes = content.notes.filter { CloudDataCopy.matches(query, $0.title, $0.artist, text: $0.content) }
                let albums = content.albums.filter { CloudDataCopy.matches(query, $0.name, $0.artist, text: $0.review) }
                let songs = content.songRatings.filter { CloudDataCopy.matches(query, $0.title, $0.artist) }
                let titles = content.titles.filter { CloudDataCopy.matches(query, $0.title, $0.subject) }

                tabBar(counts: [.notes: notes.count, .albums: albums.count, .songs: songs.count, .titles: titles.count])
                    .padding(.bottom, 12)

                let rows: [AnyView] = {
                    switch tab {
                    case .notes:
                        return notes.map { note in
                            AnyView(CloudBrowserItem(
                                scheme: s,
                                title: note.title.isEmpty
                                    ? SyncCopy.s(note.isAlbumNote ? "settings_sync_unknown_album" : "settings_sync_unknown_song")
                                    : note.title,
                                subtitle: note.artist.isEmpty ? nil : note.artist,
                                bodyText: note.content,
                                stamp: note.positionMs.map(CloudDataCopy.formatDurationMs),
                                footer: CloudSyncTexts.relative(note.updatedAt)
                            ))
                        }
                    case .albums:
                        return albums.map { album in
                            AnyView(CloudBrowserItem(
                                scheme: s,
                                title: album.name ?? SyncCopy.s("settings_sync_unknown_album"),
                                subtitle: [album.artist, CloudSyncTexts.relative(album.updatedAt)].compactMap { $0 }.joined(separator: " · "),
                                bodyText: album.review ?? SyncCopy.s("settings_sync_rating_only"),
                                bodyMuted: album.review == nil,
                                score: album.rating
                            ))
                        }
                    case .songs:
                        return songs.map { song in
                            AnyView(CloudBrowserItem(
                                scheme: s,
                                title: song.title ?? SyncCopy.s("settings_sync_unknown_song"),
                                subtitle: song.artist,
                                score: song.rating
                            ))
                        }
                    case .titles:
                        return titles.map { entry in
                            AnyView(CloudBrowserItem(
                                scheme: s,
                                title: entry.title,
                                subtitle: entry.subject,
                                badge: SyncCopy.s(entry.custom ? "settings_sync_title_custom" : "settings_sync_title_ai"),
                                badgeAccent: entry.custom,
                                icon: "sparkle"
                            ))
                        }
                    }
                }()

                if rows.isEmpty {
                    Text(SyncCopy.s(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "settings_sync_no_data" : "settings_sync_no_matches"))
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(s.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 40)
                } else {
                    kit.group(nil, rows: rows)
                }
            } else {
                SyncProgressHero(app: s)
            }
        } footer: {
            EmptyView()
        }
        .task {
            content = await sync.cloudAccountContent(scope: account.syncProfileId, localProfileId: account.localProfileId)
        }
        .navigationDestination(item: $transfer) { route in
            TransferFlowView(model: route.model) { line in onNotice(line) }
        }
        .alert("Remove \(account.displayName) from cloud?", isPresented: $confirmRemove) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                guard !removing else { return }
                removing = true
                Task {
                    let ok = await sync.removeAccountFromCloud(account.syncProfileId)
                    removing = false
                    if ok {
                        onNotice(SyncCopy.s("settings_xfer_cleaned", account.displayName))
                        dismiss()
                    } else {
                        onNotice(SyncCopy.s("settings_sync_remove_failed", account.displayName))
                    }
                }
            }
        } message: {
            Text(String(localized: "Stops syncing this account and removes its data from \(sync.activeLocationName) on all devices. Data on this device stays."))
        }
    }

    private var header: some View {
        VStack(spacing: 8) {
            kit.accountGlyph(account.provider, size: 76)
            Text(account.displayName)
                .yoinRole(Tokens.type.headlineMedium)
                .foregroundStyle(s.onSurface)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            let line = ImportReviewView.accountLine(provider: account.provider, name: account.displayName,
                                                    hint: account.hint, fromDevice: account.fromDevice)
            if !line.isEmpty { kit.metaLine(line) }
            if account.cloudOnly {
                kit.pill(SyncCopy.s("settings_sync_cloud_only"), container: s.secondaryContainer, content: s.onSecondaryContainer)
            }
            HStack(spacing: 10) {
                Button {
                    let args = account.localProfileId != nil
                        ? TransferFlowModel.Args(sourceProfileId: account.localProfileId)
                        : TransferFlowModel.Args(sourceCloudScope: account.syncProfileId)
                    transfer = TransferRoute(model: TransferFlowModel(args: args))
                } label: {
                    HStack(spacing: 6) {
                        YoinIcon("forward", size: 16)
                        Text(SyncCopy.s("settings_xfer_title")).yoinRole(Tokens.type.labelLarge)
                    }
                    .foregroundStyle(s.onSecondaryContainer)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 40)
                    .background(s.secondaryContainer, in: .capsule)
                }
                .buttonStyle(PressScale())

                Button { confirmRemove = true } label: {
                    Text(SyncCopy.s("settings_sync_remove_action"))
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(s.error)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 40)
                        .overlay(Capsule().strokeBorder(s.outlineVariant, lineWidth: 1))
                }
                .buttonStyle(PressScale())
                .disabled(removing)
                .opacity(removing ? 0.5 : 1)
            }
            .padding(.top, 6)

            kit.note("info", SyncCopy.s("settings_sync_browser_readonly", sync.activeLocationName))
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 12)
        .padding(.bottom, 16)
    }

    private func tabBar(counts: [Tab: Int]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Tab.allCases, id: \.self) { t in
                    let selected = tab == t
                    let title: String = switch t {
                    case .notes: SyncCopy.s("settings_sync_tab_notes")
                    case .albums: SyncCopy.s("settings_sync_tab_albums")
                    case .songs: SyncCopy.s("settings_sync_tab_songs")
                    case .titles: SyncCopy.s("settings_sync_tab_titles")
                    }
                    Button {
                        withAnimation(Yoin.effects) { tab = t }
                    } label: {
                        HStack(spacing: 6) {
                            Text(title).yoinRole(Tokens.type.labelLarge)
                            Text("\(counts[t] ?? 0)").yoinRole(Tokens.type.labelMedium).opacity(0.75)
                        }
                        .foregroundStyle(selected ? s.onSecondaryContainer : s.onSurfaceVariant)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 36)
                        .background(selected ? s.secondaryContainer : s.surfaceBright, in: .capsule)
                    }
                    .buttonStyle(PressScale())
                }
            }
            .padding(.horizontal, 2)
        }
    }
}

// MARK: - Global cloud data

struct CloudGlobalDataView: View {
    private enum Tab: String, CaseIterable { case backups, translations, about }

    @Environment(AppModel.self) private var app
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var sync = CloudSync.shared
    @State private var content: CloudGlobalContent?
    @State private var query = ""
    @State private var tab: Tab = .backups

    private var s: CoverScheme { BackupTexts.scheme(app, colorScheme) }
    private var kit: SyncFlowKit { SyncFlowKit(app: s, dark: colorScheme == .dark) }

    var body: some View {
        SyncFlowPage(app: s, hasFooter: false, onBack: { dismiss() }) {
            kit.headline(SyncCopy.s("settings_sync_global_data"), lead: SyncCopy.s("settings_sync_global_lead"))
            CloudSearchField(text: $query, placeholder: SyncCopy.s("settings_sync_global_search"), scheme: s)
                .padding(.bottom, 12)
            if let content {
                let backups = content.playlistBackups.filter { CloudDataCopy.matches(query, $0.name, $0.accountLabel) }
                let translations = content.translations.filter { CloudDataCopy.matches(query, $0.title, $0.artist, $0.trackId, $0.language) }
                let about = content.about.filter { CloudDataCopy.matches(query, $0.title, $0.artist, $0.question, text: $0.answer) }

                tabBar(counts: [.backups: backups.count, .translations: translations.count, .about: about.count])
                    .padding(.bottom, 12)

                let rows: [AnyView] = {
                    switch tab {
                    case .backups:
                        return backups.map { entry in
                            let service = SyncCopy.service(entry.provider)
                            let metaParts = [
                                SyncCopy.plural("settings_sync_unit_songs", entry.trackCount),
                                service.isEmpty ? nil : service,
                                entry.accountLabel.isEmpty ? nil : entry.accountLabel,
                            ].compactMap { $0 }.joined(separator: " · ")
                            return AnyView(CloudBrowserItem(
                                scheme: s,
                                title: entry.name,
                                subtitle: metaParts.isEmpty ? nil : metaParts,
                                footer: entry.backedUpAt.map { SyncCopy.s("settings_sync_backed_up_on", CloudSyncTexts.relative($0)) },
                                icon: "playlist"
                            ))
                        }
                    case .translations:
                        return translations.map { entry in
                            AnyView(CloudBrowserItem(
                                scheme: s,
                                title: entry.title ?? entry.trackId,
                                subtitle: entry.artist,
                                badge: entry.language.isEmpty ? nil : CloudDataCopy.languageLabel(entry.language),
                                icon: "translate"
                            ))
                        }
                    case .about:
                        return about.map { entry in
                            let text = [entry.question, entry.answer.isEmpty ? nil : entry.answer].compactMap { $0 }.joined(separator: "\n")
                            return AnyView(CloudBrowserItem(
                                scheme: s,
                                title: entry.title,
                                subtitle: entry.artist.isEmpty ? nil : entry.artist,
                                bodyText: text.isEmpty ? nil : text,
                                icon: "info"
                            ))
                        }
                    }
                }()

                if rows.isEmpty {
                    Text(SyncCopy.s(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "settings_sync_no_data" : "settings_sync_no_matches"))
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(s.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 40)
                } else {
                    kit.group(nil, rows: rows)
                }
            } else {
                SyncProgressHero(app: s)
            }
        } footer: {
            EmptyView()
        }
        .task { content = await sync.cloudGlobalContent() }
    }

    private func tabBar(counts: [Tab: Int]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Tab.allCases, id: \.self) { t in
                    let selected = tab == t
                    let title: String = switch t {
                    case .backups: SyncCopy.s("settings_sync_tab_backups")
                    case .translations: SyncCopy.s("settings_sync_tab_translations")
                    case .about: SyncCopy.s("settings_sync_tab_about")
                    }
                    Button {
                        withAnimation(Yoin.effects) { tab = t }
                    } label: {
                        HStack(spacing: 6) {
                            Text(title).yoinRole(Tokens.type.labelLarge)
                            Text("\(counts[t] ?? 0)").yoinRole(Tokens.type.labelMedium).opacity(0.75)
                        }
                        .foregroundStyle(selected ? s.onSecondaryContainer : s.onSurfaceVariant)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 36)
                        .background(selected ? s.secondaryContainer : s.surfaceBright, in: .capsule)
                    }
                    .buttonStyle(PressScale())
                }
            }
            .padding(.horizontal, 2)
        }
    }
}

// MARK: - Shared browser rows

private struct CloudSearchField: View {
    @Binding var text: String
    var placeholder: String
    var scheme: CoverScheme

    var body: some View {
        HStack(spacing: 10) {
            YoinIcon("search", size: 18).foregroundStyle(scheme.onSurfaceVariant)
            TextField(placeholder, text: $text)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(scheme.onSurface)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            ClearSearchButton(text: $text, color: scheme.onSurfaceVariant)
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 48)
        .background(scheme.surfaceBright, in: .capsule)
    }
}

private struct CloudBrowserItem: View {
    var scheme: CoverScheme
    var title: String
    var subtitle: String?
    var bodyText: String?
    var bodyMuted: Bool = false
    var stamp: String?
    var footer: String?
    var score: Float?
    var badge: String?
    var badgeAccent: Bool = false
    var icon: String?

    var body: some View {
        HStack(alignment: bodyText == nil ? .center : .top, spacing: 12) {
            if let icon {
                YoinIcon(icon, size: 20)
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(scheme.secondaryContainer, in: .circle)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(scheme.onSurface)
                if subtitle != nil || badge != nil {
                    SyncMetaFlow(spacing: 8, lineSpacing: 4) {
                        if let subtitle, !subtitle.isEmpty {
                            Text(subtitle)
                                .yoinRole(Tokens.type.bodySmall)
                                .foregroundStyle(scheme.onSurfaceVariant)
                        }
                        if let badge, !badge.isEmpty {
                            Text(badge)
                                .yoinRole(Tokens.type.labelMedium)
                                .foregroundStyle(badgeAccent ? scheme.onPrimaryContainer : scheme.onSecondaryContainer)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 2)
                                .background(badgeAccent ? scheme.primaryContainer : scheme.secondaryContainer, in: .capsule)
                        }
                    }
                }
                if let bodyText {
                    HStack(alignment: .top, spacing: 8) {
                        if let stamp {
                            Text(stamp)
                                .yoinRole(Tokens.type.labelMedium)
                                .foregroundStyle(scheme.onSurfaceVariant)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 2)
                                .background(scheme.surfaceContainerHighest, in: .capsule)
                        }
                        Text(bodyText)
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(bodyMuted ? scheme.onSurfaceVariant : scheme.onSurface)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                if let footer {
                    Text(footer)
                        .yoinRole(Tokens.type.bodySmall)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.75))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let score {
                Text(String(format: "%.1f", locale: Locale.current, score))
                    .yoinRole(Tokens.type.titleLarge, weight: .medium)
                    .foregroundStyle(scheme.primary)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
    }
}
