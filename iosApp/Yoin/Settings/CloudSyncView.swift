import SwiftUI
import UniformTypeIdentifiers
import YoinShared

/// Which Devices rows offer removing their Drive copy.
enum CloudSyncDevices {
    /// Another device only; this one's copy is turned off or deleted from "This device".
    static func canRemove(_ device: SyncDeviceRow) -> Bool { !device.isThisDevice }

    static func removable(_ devices: [SyncDeviceRow]) -> [SyncDeviceRow] { devices.filter(canRemove) }
}

/// Accounts whose "Start fresh" was put off because the old account still has changes that aren't in
/// the Drive (Android CloudSyncManager.startFreshAccount: no purge before they are uploaded). The
/// account's row reads "Changes waiting to upload" under "Paused" for as long as that is so.
enum CloudSyncFreshHold {
    /// After a Start fresh on [profile] came back with [notUploaded] changes of the old account left.
    static func after(_ held: Set<String>, profile: String, notUploaded: Int, state: CloudSyncState) -> Set<String> {
        var next = held
        if notUploaded > 0 { next.insert(profile) } else { next.remove(profile) }
        return pruned(next, state: state)
    }

    /// With every new state: nothing is held once every change is up (the Start fresh's own last cycle
    /// may have got them there), and an account that is no longer paused drops out.
    static func pruned(_ held: Set<String>, state: CloudSyncState) -> Set<String> {
        guard !held.isEmpty else { return held }
        guard state.pendingChanges else { return [] }
        let paused = state.accounts.filter { $0.status is SyncAccountStatusAccountChanged }.map(\.localProfileId)
        return held.intersection(paused)
    }
}

/// Android's CloudSyncTexts: labels only.
enum CloudSyncTexts {
    @MainActor
    static func summary(_ sync: CloudSync) -> String {
        let s = sync.state
        let isICloud = s.location == SyncLocations.shared.ICLOUD
        switch s.phase {
        case is CloudSyncPhaseSyncing: return String(localized: "Syncing…")
        case is CloudSyncPhaseOffline: return s.pendingChanges ? String(localized: "Changes waiting to upload") : String(localized: "Offline")
        case is CloudSyncPhaseNeedsReauth: return isICloud ? String(localized: "Sign in to iCloud") : String(localized: "Reconnect Google")
        case is CloudSyncPhaseStorageFull: return isICloud ? String(localized: "iCloud storage full") : String(localized: "Google storage full")
        case is CloudSyncPhaseCloudCopyRemoved: return isICloud ? String(localized: "iCloud copy removed") : String(localized: "Drive copy removed")
        case is CloudSyncPhaseUpdateRequired: return String(localized: "Update Yoin")
        case is CloudSyncPhaseNeedsReview: return String(localized: "Needs review")
        case is CloudSyncPhaseMigratedElsewhere: return String(localized: "Sync location changed")
        case is CloudSyncPhaseError: return String(localized: "Couldn't sync")
        case let r as CloudSyncPhaseResetElsewhere:
            return r.deviceName.map { String(localized: "Turned off on \($0)") } ?? String(localized: "Turned off on another device")
        case is CloudSyncPhaseUpToDate:
            if s.pendingChanges { return String(localized: "Changes waiting to upload") }
            let location = isICloud ? String(localized: "iCloud") : String(localized: "Google Drive")
            return s.lastSyncAt.map { "\(location)   \(synced($0.int64Value))" } ?? location
        default: return String(localized: "Off")
        }
    }

    /// What the sync core says in its own English (shared CloudSyncCore.kt, the same on every platform), in the
    /// phone's language. Anything else, such as the system's own error, stays as it is.
    static func said(_ raw: String, in bundle: Bundle = .main) -> String {
        let whole = bundle.localizedString(forKey: raw, value: raw, table: nil)
        guard whole == raw else { return whole }
        for template in templates {
            let pattern = "^" + NSRegularExpression.escapedPattern(for: template).replacingOccurrences(of: "%@", with: "(.+)") + "$"
            guard let match = try? NSRegularExpression(pattern: pattern).firstMatch(in: raw, range: NSRange(raw.startIndex..., in: raw)) else { continue }
            let parts = (1..<match.numberOfRanges).compactMap { Range(match.range(at: $0), in: raw).map { String(raw[$0]) } }
            return String(format: bundle.localizedString(forKey: template, value: template, table: nil), arguments: parts)
        }
        return raw
    }

    /// The core's sentences with a name or a number in them.
    private static let templates = [
        "Couldn't reach %@. Check your connection.",
        "Your %@ storage is full.",
        "%@ asked Yoin to slow down. Trying again later.",
        "%@ error (%@).",
        "%@ conflict.",
        "%@ isn't set up for this build of Yoin.",
        "Couldn't back up your %@ data on this device.",
        "Couldn't read %@ sync file(s) in %@ yet; this device stays read-only.",
        "Couldn't finish syncing %@ before switching. Check your connection and try again.",
        "Couldn't finish syncing %@ before switching.",
        "Your %@ copy was removed. Resolve that before switching.",
        "Couldn't read %@ in the new location.",
        "Failed to upload %@ to %@",
        "Couldn't delete %@",
        "Verification failed: couldn't read back %@ from the new location.",
        "Verification failed: checksum mismatch for %@.",
        "Verification failed: uploaded record count (%@) did not match expected (%@).",
    ]

    static func synced(_ ms: Int64) -> String { String(localized: "Synced \(relative(ms))") }
    static func lastSynced(_ ms: Int64) -> String { String(localized: "Last synced \(relative(ms))") }
    /// Notes that disappeared on this device (Android settings_sync_review_row_title).
    static func notesRemoved(_ n: Int) -> String {
        n == 1 ? String(localized: "1 note removed on this device") : String(localized: "\(n) notes removed on this device")
    }

    static func relative(_ ms: Int64) -> String {
        let delta = max(0, Date().timeIntervalSince1970 - Double(ms) / 1000)
        if delta < 60 { return String(localized: "just now") }
        let f = RelativeDateTimeFormatter()
        f.unitsStyle = .full
        return f.localizedString(for: Date(timeIntervalSince1970: Double(ms) / 1000), relativeTo: Date())
    }
}

/// The Cloud sync page (PushPage from Settings; Android CloudSyncActivity).
/// Pixel settings style as ServerSettingsView: large title, primary group
/// labels, rows as surfaceBright segments (20 outer / 4 inner corners).
struct CloudSyncView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    @State private var sync = CloudSync.shared
    @State private var confirmDelete = false
    @State private var confirmFresh: SyncAccountRow?
    @State private var confirmRemoveDevice: SyncDeviceRow?
    @State private var confirmRemoveAccount: (scope: String, name: String)?
    @State private var openLocation = false
    /// "Download all data" / "Import from backup" (the file picked) open the backup page.
    @State private var backupFlow: BackupFlowView.Mode?
    @State private var pickBackupFile = false
    @State private var transfer: TransferRoute?
    @State private var cloudDataRoute: CloudDataRoute?
    @State private var dataSummary: CloudDataSummary?
    @State private var deviceFileCount: Int?
    /// A passing line after a flow closed (Android's snackbar): "Copy complete…".
    @State private var notice: String?
    /// The group last touched: what comes of it is said right under it.
    @State private var touched = Spot.location
    /// The service setup an Add on a cloud-only account opened.
    @State private var setup: ServiceSetupRequest?

    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark)
                     : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }
    private var row: Color { app.surfaceBright }
    private var state: CloudSyncState { sync.state }
    private var enabled: Bool { state.phase.enabled }

    private enum Spot { case location, accounts, cloudOnly, cloudData, devices, backup, thisDevice }

    /// Runs [work] for a control in [spot].
    private func run(_ spot: Spot, _ work: @escaping () async -> Void) {
        touched = spot
        Task { await work() }
    }

    /// What the last action came to, under the group it was asked in.
    @ViewBuilder private func outcome(_ spot: Spot) -> some View {
        if touched == spot {
            if let notice { ActionMessage(text: notice, ink: app.onSurfaceVariant) }
            if let message = sync.message { ActionMessage(text: CloudSyncTexts.said(message), ink: app.error) }
        }
    }

    var body: some View {
        ScrollViewReader { proxy in
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Cloud sync")
                        .yoinRole(Tokens.type.displaySmall)
                        .foregroundStyle(app.onSurface)
                        .padding(.horizontal, 8)
                        .padding(.top, 8)
                    // Android CloudSyncHeadline: the one-line pitch under the title while sync is off.
                    if sync.isConfigured && !enabled {
                        Text("Sync notes, ratings and translations")
                            .yoinRole(Tokens.type.bodyLarge)
                            .foregroundStyle(app.onSurfaceVariant)
                            .padding(.horizontal, 8)
                            .transition(.opacity)
                    }
                }
                if !sync.isConfigured {
                    group(String(localized: "Google account")) { [AnyView(info("Not configured", nil))] }
                } else if enabled {
                    onGroups
                } else {
                    offGroups
                }
                // Android keeps this in Settings › Storage after Cloud sync; here until the Settings rework lands.
                group(String(localized: "Playlist cloud backup")) {
                    [AnyView(PlaylistBackupsEntryRow(app: app, row: row, shape: Self.segment(0, 1)))]
                }
                // Android lists what syncs with the controls of a sync that's on; off, "What you get" says it.
                if enabled { whatSyncs }
                goodToKnow
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 40 + ShellBarMetrics.clearance)
            .animation(Yoin.spatial, value: enabled)
            .animation(Yoin.effects, value: CloudSyncTexts.summary(sync))
            .animation(Yoin.effects, value: sync.message)
            .animation(Yoin.effects, value: notice)
            .animation(Yoin.spatial, value: sync.freshHeld)
        }
        .onChange(of: sync.message) { _, said in if said != nil { ActionMessage.reveal(proxy) } }
        .onChange(of: notice) { _, said in if said != nil { ActionMessage.reveal(proxy) } }
        #if DEBUG
        .task {
            // `-portabilityDemo page`: the page scrolled to the backup group.
            guard UserDefaults.standard.string(forKey: "portabilityDemo") == "page" else { return }
            try? await Task.sleep(for: .milliseconds(500))
            proxy.scrollTo("backupGroup", anchor: .center)
        }
        #endif
        }
        .pageTopBar(app.surfaceContainer) { topBar }
        .background(app.surfaceContainer.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .navigationDestination(item: $setup) { ServiceSetupView(request: $0) }
        .navigationDestination(isPresented: $openLocation) { SyncLocationView() }
        .navigationDestination(item: $backupFlow) { BackupFlowView(mode: $0) }
        .navigationDestination(item: $transfer) { route in
            TransferFlowView(model: route.model) { line in show(line) }
        }
        .navigationDestination(item: $cloudDataRoute) { route in
            CloudDataDestinationView(route: route) { line in show(line) }
        }
        .task(id: "\(enabled)|\(state.lastSyncAt?.int64Value ?? 0)|\(state.devices.count)|\(state.accounts.count)") {
            guard enabled else {
                dataSummary = nil
                deviceFileCount = nil
                return
            }
            dataSummary = await sync.cloudDataSummary()
            let files = await sync.cloudDeviceFiles()
            deviceFileCount = files.reduce(0) { $0 + $1.files.count }
        }
        // Android OpenDocument(zip, x-zip-compressed, octet-stream): zips, and files some providers label generically.
        .fileImporter(isPresented: $pickBackupFile, allowedContentTypes: [.zip, .data]) { result in
            if case .success(let url) = result { backupFlow = .importFile(url) }
        }
        #if DEBUG
        .task { openPortabilityDemo() }
        #endif
        // A saved account joins the sync: refresh so it picks up what the cloud holds (Android onAdd).
        .onChange(of: model.profiles.profiles.map(\.id)) { old, new in
            if new.count > old.count, enabled { Task { await sync.syncNow() } }
        }
        .alert("Delete cloud data?", isPresented: $confirmDelete) {
            Button("Cancel", role: .cancel) {}
            Button("Delete", role: .destructive) { run(.thisDevice) { await sync.deleteCloudData() } }
        } message: {
            Text(sync.isICloud
                 ? String(localized: "Deletes Yoin's data from your iCloud for all devices, and turns sync off on them. Data on this device stays.")
                 : String(localized: "Deletes Yoin's data from your Google Drive for all devices, and turns sync off on them. Data on this device stays."))
        }
        .alert("Remove \(confirmRemoveAccount?.name ?? "") from cloud?",
               isPresented: Binding(get: { confirmRemoveAccount != nil }, set: { if !$0 { confirmRemoveAccount = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                if let target = confirmRemoveAccount {
                    let shown = state.accounts.contains { $0.syncProfileId == target.scope }
                    run(shown ? .accounts : .cloudOnly) { await sync.removeAccountFromCloud(target.scope) }
                }
            }
        } message: {
            Text(String(localized: "Stops syncing this account and removes its data from \(sync.activeLocationName) on all devices. Data on this device stays."))
        }
        .alert("Start fresh as this account?", isPresented: Binding(get: { confirmFresh != nil },
                                                                     set: { if !$0 { confirmFresh = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Start fresh", role: .destructive) {
                if let r = confirmFresh { run(.accounts) { await sync.startFresh(r.localProfileId) } }
            }
        } message: {
            Text("“\(confirmFresh?.displayName ?? "")” is now signed in as a different account. Notes and ratings it synced before are removed from this device, and it syncs as the new account from now on. Your cloud copy and your other devices keep the old ones.")
        }
        .alert("Remove \(confirmRemoveDevice?.name ?? "") from sync?",
               isPresented: Binding(get: { confirmRemoveDevice != nil }, set: { if !$0 { confirmRemoveDevice = nil } })) {
            Button("Cancel", role: .cancel) {}
            Button("Remove", role: .destructive) {
                if let d = confirmRemoveDevice, CloudSyncDevices.canRemove(d) { run(.devices) { await sync.removeDevice(d.deviceId) } }
            }
        } message: {
            Text(sync.isICloud
                 ? String(localized: "Deletes this device's copy from your iCloud. If it's still syncing, it uploads again the next time it syncs.")
                 : String(localized: "Deletes this device's copy from your Google Drive. If it's still syncing, it uploads again the next time it syncs."))
        }
    }

    private func show(_ line: String?) {
        guard let line else { return }
        notice = line
        Task {
            try? await Task.sleep(for: .seconds(4))
            if notice == line { notice = nil }
        }
    }

    #if DEBUG
    /// `-portabilityDemo <step>` (with `-syncOpenPage YES`): a backup or transfer page set by hand, for screenshots.
    private func openPortabilityDemo() {
        guard let demo = UserDefaults.standard.string(forKey: "portabilityDemo"), backupFlow == nil, transfer == nil else { return }
        Task {
            try? await Task.sleep(for: .milliseconds(600))
            if let model = await PortabilityDemo.backup(demo) {
                PortabilityDemo.pendingBackup = model
                backupFlow = .export
            } else if let model = await PortabilityDemo.transfer(demo) {
                transfer = TransferRoute(model: model)
            }
        }
    }
    #endif

    /// 备份与迁移 / 备份文件 (Android BackupGroup): download everything, import a backup, transfer Memories
    /// (works with Cloud sync on or off, including `.zip` backups and local accounts).
    private func backupGroup(on: Bool) -> some View {
        let rows: [AnyView] = [
            AnyView(entryRow("download", SyncCopy.s(on ? "settings_sync_export_title" : "settings_sync_export_title_local"),
                             SyncCopy.s("settings_sync_export_summary")) { backupFlow = .export }),
            AnyView(entryRow("folder", SyncCopy.s("settings_sync_import_title"), SyncCopy.s("settings_sync_import_summary")) {
                pickBackupFile = true
            }),
            AnyView(entryRow("forward", SyncCopy.s("settings_xfer_title"), SyncCopy.s("settings_xfer_summary")) {
                touched = .backup
                transfer = TransferRoute(model: TransferFlowModel())
            }),
        ]
        return group(SyncCopy.s(on ? "settings_sync_section_backup" : "settings_sync_section_backup_file")) { rows } below: { outcome(.backup) }
            .id("backupGroup")
    }

    private func entryRow(_ icon: String, _ title: String, _ summary: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 16) {
                YoinIcon(icon, size: 20)
                    .foregroundStyle(app.onSecondaryContainer)
                    .frame(width: 40, height: 40)
                    .background(app.secondaryContainer, in: .circle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(app.onSurface)
                    Text(summary).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                YoinIcon("chevron_right", size: 20).foregroundStyle(app.onSurfaceVariant)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(PressScale())
    }

    // MARK: Off

    @ViewBuilder private var offGroups: some View {
        if let reset = state.phase as? CloudSyncPhaseResetElsewhere {
            Text(reset.deviceName.map { String(localized: "Cloud sync was turned off and its Drive data deleted on \($0). Turn it on again to start fresh from this device.") }
                 ?? String(localized: "Cloud sync was turned off and its Drive data deleted on another device. Turn it on again to start fresh from this device."))
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(app.onSurfaceVariant)
                .padding(.horizontal, 8)
        }
        whatYouGet
        group(String(localized: "Sync location")) {
            var rows: [AnyView] = [
                AnyView(action(sync.working ? String(localized: "Connecting to iCloud…") : String(localized: "Turn on with iCloud"),
                               ink: app.primary, disabled: sync.working) { run(.location) { await sync.turnOnWithICloud() } }),
            ]
            if sync.isGoogleConfigured {
                rows.append(AnyView(action(sync.working ? String(localized: "Waiting for Google…") : String(localized: "Turn on with Google"),
                                           ink: app.primary, disabled: sync.working) { run(.location) { await sync.turnOn() } }))
            }
            return rows
        } below: { outcome(.location) }
        // A backup imports without Cloud sync too (moving from another service, or no Google services).
        backupGroup(on: false)
    }

    /// Android's "What you get" (CloudSyncScreen OffContent): what turning sync on brings, before the button.
    private var whatYouGet: some View {
        group(String(localized: "What you get")) {
            Self.benefits.map { b in
                AnyView(HStack(spacing: 16) {
                    YoinIcon(b.icon, size: 20)
                        .foregroundStyle(app.onSecondaryContainer)
                        .frame(width: 40, height: 40)
                        .background(app.secondaryContainer, in: .circle)
                    Text(b.title)
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(app.onSurface)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12))
            }
        }
    }

    /// Android's benefits, in its order (its offline icon is a cloud too).
    static var benefits: [(icon: String, title: String)] {
        [("edit_note", String(localized: "Notes, ratings and reviews")),
         ("translate", String(localized: "Lyric translations")),
         ("settings", String(localized: "Home layout and settings")),
         ("cloud", String(localized: "Works offline"))]
    }

    // MARK: On

    @ViewBuilder private var onGroups: some View {
        group(String(localized: "Sync location")) {
            var rows: [AnyView] = [
                AnyView(locationHeroRow),
                AnyView(info(sync.isICloud
                             ? String(localized: "iCloud Private Database")
                             : (state.account?.email ?? state.account?.displayName ?? String(localized: "Google account")),
                             status)),
            ]
            if let migrated = state.phase as? CloudSyncPhaseMigratedElsewhere {
                let targetName = migrated.targetLocation == SyncLocations.shared.ICLOUD
                    ? String(localized: "iCloud")
                    : String(localized: "Google Drive")
                let detail = migrated.deviceName.map {
                    String(localized: "Cloud sync was moved to \(targetName) on \($0).")
                } ?? String(localized: "Cloud sync was moved to \(targetName) on another device.")
                rows.append(AnyView(info(String(localized: "Sync location changed"), detail)))
                rows.append(AnyView(action(String(localized: "Switch to \(targetName)"), ink: app.primary, disabled: sync.working) {
                    openLocation = true
                }))
                rows.append(AnyView(action(String(localized: "Keep using \(sync.activeLocationName)"), ink: app.onSurfaceVariant, disabled: sync.working) {
                    run(.location) { await sync.dismissMigrationNotice() }
                }))
            }
            if let review = state.phase as? CloudSyncPhaseNeedsReview {
                rows.append(AnyView(info(CloudSyncTexts.notesRemoved(Int(review.count)), review.accountName)))
                rows.append(AnyView(action(String(localized: "Restore here"), ink: app.primary) { run(.location) { await sync.resolveReview(restore: true) } }))
                rows.append(AnyView(action(String(localized: "Delete on all devices"), ink: app.error) { run(.location) { await sync.resolveReview(restore: false) } }))
            }
            if state.phase is CloudSyncPhaseNeedsReauth {
                rows.append(AnyView(action(sync.isICloud ? String(localized: "Retry iCloud") : String(localized: "Sign in"), ink: app.primary) {
                    run(.location) { if sync.isICloud { await sync.turnOnWithICloud() } else { await sync.turnOn() } }
                }))
            }
            if state.phase is CloudSyncPhaseCloudCopyRemoved {
                rows.append(AnyView(action(String(localized: "Upload again"), ink: app.primary) { run(.location) { await sync.uploadAgain() } }))
            }
            if state.pendingMigrationNotice {
                rows.append(AnyView(info(
                    String(localized: "Migration notice pending"),
                    String(localized: "Other devices on your previous sync location haven't been notified yet. Yoin will retry automatically.")
                )))
                rows.append(AnyView(action(String(localized: "Dismiss"), ink: app.onSurfaceVariant, disabled: sync.working) {
                    run(.location) { await sync.dismissPendingMigrationNotice() }
                }))
            }
            rows.append(AnyView(action(state.phase is CloudSyncPhaseSyncing ? String(localized: "Syncing…") : String(localized: "Sync now"), ink: app.primary,
                                       disabled: state.phase is CloudSyncPhaseSyncing) { run(.location) { await sync.syncNow() } }))
            return rows
        } below: { outcome(.location) }
        if !state.accounts.isEmpty {
            group(String(localized: "Accounts")) { state.accounts.map { AnyView(accountRow($0)) } } below: { outcome(.accounts) }
        }
        if !state.cloudOnlyAccounts.isEmpty {
            group(sync.isICloud ? String(localized: "In your iCloud, not on this device") : String(localized: "In your Drive, not on this device")) {
                state.cloudOnlyAccounts.map { a in AnyView(cloudOnlyRow(a)) }
            } below: { outcome(.cloudOnly) }
        }
        cloudDataGroup
        if !state.devices.isEmpty {
            group(String(localized: "Devices")) {
                state.devices.map { d in AnyView(deviceRow(d)) }
            } below: { outcome(.devices) }
        }
        backupGroup(on: true)
        group(String(localized: "This device")) {
            [AnyView(action(String(localized: "Turn off on this device"), ink: app.primary) { run(.thisDevice) { await sync.turnOff() } }),
             AnyView(action(sync.working ? String(localized: "Deleting…") : String(localized: "Delete cloud data…"), ink: app.error, disabled: sync.working) {
                 confirmDelete = true
             })]
        } below: { outcome(.thisDevice) }
    }

    private var locationHeroRow: some View {
        HStack(spacing: 14) {
            YoinIcon("cloud", size: 24)
                .foregroundStyle(app.onPrimaryContainer)
                .frame(width: 48, height: 48)
                .background(app.primaryContainer, in: .circle)
            VStack(alignment: .leading, spacing: 2) {
                Text(String(localized: "Sync location"))
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(app.onSurfaceVariant)
                Text(sync.activeLocationName)
                    .yoinRole(Tokens.type.titleLarge)
                    .foregroundStyle(app.onSurface)
            }
            Spacer(minLength: 8)
            Button { openLocation = true } label: {
                HStack(spacing: 4) {
                    Text(String(localized: "Change"))
                        .yoinRole(Tokens.type.labelLarge)
                    YoinIcon("chevron_right", size: 16)
                }
                .foregroundStyle(app.onSecondaryContainer)
                .padding(.horizontal, 14)
                .frame(minHeight: 36)
                .background(app.secondaryContainer, in: .capsule)
            }
            .buttonStyle(PressScale())
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
    }

    private var status: String {
        if state.readOnly {
            return sync.isICloud ? String(localized: "Reading your iCloud") : String(localized: "Reading your Drive")
        }
        switch state.phase {
        case is CloudSyncPhaseSyncing: return String(localized: "Syncing…")
        case is CloudSyncPhaseOffline:
            return sync.isICloud ? String(localized: "Can't reach iCloud") : String(localized: "Can't reach Google")
        case let e as CloudSyncPhaseError: return CloudSyncTexts.said(e.message)
        default:
            if state.pendingChanges { return String(localized: "Changes waiting to upload") }
            return state.lastSyncAt.map { CloudSyncTexts.lastSynced($0.int64Value) } ?? String(localized: "Not synced yet")
        }
    }

    /// Android DeviceItem: this device is info only; another one has a menu that removes its Drive copy.
    private func deviceRow(_ d: SyncDeviceRow) -> some View {
        HStack(spacing: 8) {
            info(d.isThisDevice ? String(localized: "This device") : CloudSyncTexts.said(d.name),
                 d.lastSyncAt.map { CloudSyncTexts.lastSynced($0.int64Value) } ?? String(localized: "Hasn't synced yet"))
            Spacer(minLength: 0)
            if CloudSyncDevices.canRemove(d) {
                Menu {
                    Button(role: .destructive) { confirmRemoveDevice = d } label: {
                        Label { Text("Remove from sync") } icon: { YoinIcon("delete", size: 18) }
                    }
                } label: {
                    YoinIcon("more_vertical", size: 22)
                        .foregroundStyle(app.onSurfaceVariant)
                        .frame(width: 48, height: 48)
                        .contentShape(.rect)
                }
                .accessibilityLabel("More options for \(CloudSyncTexts.said(d.name))")
                .padding(.trailing, 4)
            }
        }
    }

    private var cloudDataGroup: some View {
        let filesSummary: String = {
            var parts: [String] = []
            if let count = deviceFileCount { parts.append(SyncCopy.plural("settings_sync_unit_files", count)) }
            parts.append(SyncCopy.plural("settings_sync_unit_devices", state.devices.count))
            return parts.joined(separator: " · ")
        }()
        let globalSummary: String = {
            guard let g = dataSummary?.global else { return SyncCopy.s("settings_sync_global_summary") }
            return [
                SyncCopy.plural("settings_sync_unit_backups", g.playlistBackups),
                SyncCopy.plural("settings_sync_unit_translations", g.translations),
                SyncCopy.plural("settings_sync_unit_about", g.songAbout),
            ].joined(separator: " · ")
        }()
        return group(SyncCopy.s("settings_sync_section_cloud_data")) {
            [
                AnyView(entryRow("storage", SyncCopy.s("settings_sync_all_files"), filesSummary) {
                    touched = .cloudData
                    cloudDataRoute = .files
                }),
                AnyView(entryRow("library", SyncCopy.s("settings_sync_global_data"), globalSummary) {
                    touched = .cloudData
                    cloudDataRoute = .global
                }),
            ]
        } below: { outcome(.cloudData) }
    }

    private func cloudOnlyRow(_ a: CloudAccountRow) -> some View {
        let name = a.displayName.isEmpty ? a.provider : a.displayName
        let ref = CloudAccountRef(
            syncProfileId: a.syncProfileId,
            provider: a.provider,
            displayName: name,
            hint: a.hint,
            fromDevice: a.fromDeviceName,
            cloudOnly: true,
            localProfileId: nil
        )
        let countsLine = formattedCountsLine(for: a.syncProfileId)
        let subtitle = [a.hint, a.fromDeviceName.map { SyncCopy.s("settings_sync_from_device", $0) }, countsLine].compactMap { $0 }.joined(separator: "\n")
        return HStack(spacing: 8) {
            Button { touched = .cloudOnly; cloudDataRoute = .account(ref) } label: {
                info(name, subtitle)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            if let service = ServiceSetupRouting.service(forProvider: a.provider) {
                Button { setup = ServiceSetupRequest(service: service) } label: {
                    Text("Add").yoinRole(Tokens.type.labelLarge).foregroundStyle(app.primary)
                        .frame(minWidth: 44, minHeight: 40)
                }
                .buttonStyle(PressScale())
            }
            Menu {
                Button { touched = .cloudOnly; cloudDataRoute = .account(ref) } label: {
                    Label { Text(SyncCopy.s("settings_sync_view_cloud_data")) } icon: { YoinIcon("library", size: 18) }
                }
                Button {
                    touched = .cloudOnly
                    transfer = TransferRoute(model: TransferFlowModel(args: .init(sourceCloudScope: a.syncProfileId)))
                } label: {
                    Label { Text(SyncCopy.s("settings_xfer_title")) } icon: { YoinIcon("forward", size: 18) }
                }
                Button(role: .destructive) {
                    confirmRemoveAccount = (a.syncProfileId, name)
                } label: {
                    Label { Text("Remove from cloud") } icon: { YoinIcon("delete", size: 18) }
                }
            } label: {
                YoinIcon("more_vertical", size: 22)
                    .foregroundStyle(app.onSurfaceVariant)
                    .frame(width: 44, height: 48)
                    .contentShape(.rect)
            }
            .padding(.trailing, 4)
        }
    }

    private func accountRow(_ a: SyncAccountRow) -> some View {
        let label: String
        // A Start fresh that was put off: what this account waits for.
        var waiting: String?
        var buttons: [(String, () -> Void)] = []
        switch a.status {
        case is SyncAccountStatusSyncing: label = String(localized: "Syncing")
        case is SyncAccountStatusNeedsIdentity: label = String(localized: "Not synced")
        case is SyncAccountStatusNeedsReconnect: label = String(localized: "Reconnect to sync")
        case let d as SyncAccountStatusDuplicateOf: label = String(localized: "Same as \(d.otherDisplayName)")
        case let n as SyncAccountStatusNotSynced:
            label = String(localized: "Not synced")
            buttons.append((String(localized: "Start syncing"), { run(.accounts) { await sync.startSyncing(a.localProfileId) } }))
            for c in n.linkCandidates {
                buttons.append((String(localized: "Link to \(c.displayName)"), { run(.accounts) { await sync.link(a.localProfileId, to: c.syncProfileId) } }))
            }
        case is SyncAccountStatusAccountChanged:
            label = String(localized: "Paused")
            if sync.freshHeld.contains(a.localProfileId) { waiting = String(localized: "Changes waiting to upload") }
            buttons.append((String(localized: "Keep syncing as before"), { run(.accounts) { await sync.keepAsBefore(a.localProfileId) } }))
            buttons.append((String(localized: "Start fresh"), { confirmFresh = a }))
        case is SyncAccountStatusRemovedFromCloud:
            label = String(localized: "Removed from cloud")
            buttons.append((String(localized: "Resume syncing"), { run(.accounts) { await sync.resumeAccountSync(a.localProfileId) } }))
        default: label = ""
        }
        let accountRef: CloudAccountRef? = a.syncProfileId.map { scope in
            CloudAccountRef(
                syncProfileId: scope,
                provider: a.provider,
                displayName: a.displayName,
                hint: nil,
                fromDevice: nil,
                cloudOnly: false,
                localProfileId: a.localProfileId
            )
        }
        let countsLine = a.syncProfileId.flatMap { formattedCountsLine(for: $0) }
        let noteLine = [waiting, countsLine].compactMap { $0 }.joined(separator: "\n")
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                if let accountRef {
                    Button { touched = .accounts; cloudDataRoute = .account(accountRef) } label: {
                        info(a.displayName, label, note: noteLine.isEmpty ? nil : noteLine)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                } else {
                    info(a.displayName, label, note: noteLine.isEmpty ? nil : noteLine)
                    Spacer(minLength: 0)
                }
                Menu {
                    if let accountRef {
                        Button { touched = .accounts; cloudDataRoute = .account(accountRef) } label: {
                            Label { Text(SyncCopy.s("settings_sync_view_cloud_data")) } icon: { YoinIcon("library", size: 18) }
                        }
                    }
                    Button {
                        touched = .accounts
                        transfer = TransferRoute(model: TransferFlowModel(args: .init(sourceProfileId: a.localProfileId)))
                    } label: {
                        Label { Text(SyncCopy.s("settings_xfer_title")) } icon: { YoinIcon("forward", size: 18) }
                    }
                    if a.status is SyncAccountStatusSyncing, let scope = a.syncProfileId {
                        Button(role: .destructive) {
                            confirmRemoveAccount = (scope, a.displayName)
                        } label: {
                            Label { Text("Remove from cloud") } icon: { YoinIcon("delete", size: 18) }
                        }
                    }
                } label: {
                    YoinIcon("more_vertical", size: 22)
                        .foregroundStyle(app.onSurfaceVariant)
                        .frame(width: 48, height: 48)
                        .contentShape(.rect)
                }
                .padding(.trailing, 4)
            }
            if !buttons.isEmpty {
                HStack(spacing: 16) {
                    ForEach(buttons.indices, id: \.self) { i in
                        Button(action: buttons[i].1) {
                            Text(buttons[i].0).yoinRole(Tokens.type.labelLarge).foregroundStyle(app.primary)
                                .frame(minHeight: 40)
                        }
                        .buttonStyle(PressScale())
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 8)
            }
        }
    }

    private func formattedCountsLine(for scope: String) -> String? {
        guard let counts = dataSummary?.scopes[scope] else { return nil }
        let parts = CloudDataCopy.scopeStatGroups(counts).map { g in
            if let unit = g.1 { return "\(g.0) \(unit)" }
            return g.0
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    private var whatSyncs: some View {
        group(String(localized: "What syncs")) {
            [AnyView(info(String(localized: "Syncs"), Self.syncedLines.joined(separator: "\n"))),
             AnyView(info(String(localized: "Stays on this device"), String(localized: "Listening history\nPasswords, sign-ins and API keys\nCaches and downloads")))]
        }
    }

    /// Everything the sync carries (SyncDomainBridge), Android's list with what iOS adds (Memory titles, About and
    /// Ask); iOS has no scroll edge style to carry.
    static var syncedLines: [String] {
        [String(localized: "Notes on songs"),
         String(localized: "Song and album ratings, album reviews"),
         AiProviderName.syncedAboutAndAsk(AiProviderName.current),
         String(localized: "Home layout"),
         String(localized: "AI lyric translations"),
         String(localized: "Playlist cloud backups"),
         String(localized: "Translation language and Spotify Client ID"),
         String(localized: "Account names, server addresses")]
    }

    /// Android's "Good to know" (CloudSyncScreen, parity D-U3): where the data lives and what that means.
    private var goodToKnow: some View {
        group(String(localized: "Good to know")) {
            Self.goodToKnowLines(isICloud: enabled && sync.isICloud).map { line in
                AnyView(Text(line)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(app.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14))
            }
        }
    }

    static var goodToKnowLines: [String] { goodToKnowLines(isICloud: false) }

    static func goodToKnowLines(isICloud: Bool) -> [String] {
        let storageLine = isICloud
            ? String(localized: "Saved in your private iCloud database (CloudKit) across your Apple devices. Protected by your Apple Account and counts toward your iCloud storage.")
            : String(localized: "Saved in a hidden Yoin folder in your own Google Drive. It's protected by your Google account, not end-to-end encrypted, and counts toward your storage.")
        return [
            storageLine,
            String(localized: "Only server addresses and usernames sync; passwords, sign-ins and API keys stay on this device."),
            String(localized: "Listening history stays on each device."),
        ]
    }

    // MARK: Pieces (ServerSettingsView's)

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

    private func group(_ title: String, rows: () -> [AnyView],
                       @ViewBuilder below: () -> some View = { EmptyView() }) -> some View {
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
                        .background(row, in: Self.segment(i, items.count))
                }
            }
            below()
        }
    }

    static func segment(_ i: Int, _ count: Int) -> UnevenRoundedRectangle {
        let top: CGFloat = i == 0 ? 20 : 4
        let bottom: CGFloat = i == count - 1 ? 20 : 4
        return UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom,
                                      bottomTrailingRadius: bottom, topTrailingRadius: top, style: .circular)
    }

    /// [note]: a second line that comes and goes while the row is on screen.
    private func info(_ title: String, _ value: String?, note: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).yoinRole(Tokens.type.bodyLarge).foregroundStyle(app.onSurface)
            if let value, !value.isEmpty {
                Text(value).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
            }
            if let note {
                Text(note).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant)
                    .transition(.opacity.animation(Yoin.effects))
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func action(_ title: String, ink: Color, disabled: Bool = false, _ run: @escaping () -> Void) -> some View {
        Button(action: run) {
            Text(title)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(ink)
                .padding(.horizontal, 16)
                .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                .contentShape(.rect)
        }
        .buttonStyle(PressScale())
        .disabled(disabled)
        .opacity(disabled ? 0.38 : 1)
    }
}

/// What an action came to, said right under the control that asked for it. The page scrolls just as far as the whole
/// line needs to stand clear of the shell's bar.
struct ActionMessage: View {
    var text: String
    var ink: Color

    private static let id = "actionMessage"
    private static let clear = ShellBarMetrics.clearance + 12

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(text)
                .yoinRole(Tokens.type.bodyMedium)
                .foregroundStyle(ink)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 8)
            // What the bar covers, under the line: this is what has to come into view.
            Color.clear.frame(height: Self.clear).id(Self.id)
        }
        .padding(.bottom, -Self.clear)
        .allowsHitTesting(false)
        .transition(.opacity)
    }

    @MainActor static func reveal(_ proxy: ScrollViewProxy) {
        Task {
            // Once it has its place in the page.
            try? await Task.sleep(for: .milliseconds(50))
            withAnimation(Yoin.spatial) { proxy.scrollTo(id) }
        }
    }
}

/// One "Transfer Memories" flow pushed from the page: its model lives as long as the page is up.
struct TransferRoute: Hashable {
    let id = UUID()
    let model: TransferFlowModel

    static func == (a: TransferRoute, b: TransferRoute) -> Bool { a.id == b.id }
    func hash(into hasher: inout Hasher) { hasher.combine(id) }
}
