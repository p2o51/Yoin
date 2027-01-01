#if DEBUG
import Foundation
import YoinShared

/// `-portabilityDemo <step>` (with `-syncOpenPage YES`): the backup and transfer pages at one step each, on
/// made-up accounts, for screenshots. Plans come from the real shared core over demo profiles (nothing is
/// written: no step here imports or copies). Never in release builds.
@MainActor
enum PortabilityDemo {
    static var pendingBackup: BackupFlowModel?

    static func takeBackup() -> BackupFlowModel? {
        defer { pendingBackup = nil }
        return pendingBackup
    }

    /// Two accounts of a demo device: a Subsonic server and a Spotify listener.
    private static let accounts = SyncDomainBridge.Accounts(
        subsonic: [.init(profileId: "demo-home", url: "https://music.example.com", username: "kiri",
                         scope: "https://music.example.com|kiri")],
        appleMusic: false, storefront: nil,
        spotify: [.init(profileId: "demo-spotify", userId: "chen-demo", displayName: "Chen", createdAt: 2)])

    /// The facade over the demo profiles (the stores behind them are only read).
    private static func facade() -> YoinBackup {
        YoinBackup(domain: SyncDomainBridge(accounts: { accounts }), replica: nil, links: TrackAlbumLinkStore(fileURL: nil),
                   deviceId: "demo", deviceName: "iPhone", appVersionName: "0.6.3", appVersionCode: 36)
    }

    private static let now: Int64 = 1_795_486_400_000

    // MARK: Backup

    static func backup(_ name: String) async -> BackupFlowModel? {
        let model = BackupFlowModel()
        switch name {
        case "export-running": model.show(.exporting(fromCloud: true))
        case "exported": model.show(.exported(fileName: "yoin-backup-2026-11-24.zip", export: export(), bytes: 186_745))
        case "export-failed": model.show(.exportFailed)
        case "reading": model.show(.reading(fileName: "yoin-backup-2026-11-20.zip"))
        case "read-failed": model.show(.readFailed(fileName: "yoin-backup-2026-11-20.zip", .checksum))
        case "review", "importing", "imported", "import-failed":
            guard let review = await review() else { return nil }
            switch name {
            case "review": model.show(.review(review))
            case "importing": model.show(.importing(review))
            case "import-failed": model.show(.importFailed(review))
            default: model.show(.imported(review, imported()))
            }
        default: return nil
        }
        return model
    }

    private static func export() -> YoinBackupExport {
        let manifest = BackupManifest(
            format: "yoin-backup", formatVersion: 1, syncSchema: 1, exportedAt: now,
            source: BackupSource(location: "icloud", deviceId: "demo", deviceName: "iPhone", appVersionName: "0.6.3", appVersionCode: 36),
            accounts: [
                BackupAccount(scope: "s-kiri", provider: "subsonic", displayName: "kiri", hint: "kiri @ music.example.com", storefront: nil,
                              onDevice: true, counts: ["song_note": 128, "track_rating": 89, "album_rating": 43, "album_review": 12],
                              readableDir: "readable/kiri/"),
                BackupAccount(scope: "s-chen", provider: "spotify", displayName: "Chen", hint: nil, storefront: nil, onDevice: true,
                              counts: ["song_note": 31, "track_rating": 20], readableDir: "readable/Chen/"),
            ],
            globalCounts: ["playlist_backup": 4, "lyrics_translation": 52, "song_about": 17],
            snapshot: BackupSnapshotInfo(path: "data/snapshot.json", sha256: String(repeating: "0", count: 64), bytes: 900_000,
                                         records: 396, tombstones: 0))
        return YoinBackupExport(fileName: "yoin-backup-2026-11-24.zip", manifest: manifest, manifestJson: "{}", snapshotJson: "{}",
                                readable: [], readFailures: [])
    }

    /// A backup from an Android phone: the same Subsonic account, a Spotify account and one only in Drive.
    private static func review() async -> BackupFlowModel.Review? {
        func note(_ scope: String, _ id: String, _ provider: String, _ track: String) -> String {
            #"{"k":"song_note","kv":1,"s":"\#(scope)","id":"\#(id)","ts":1795000000000,"d":"pixel","v":{"trackId":"\#(track)","provider":"\#(provider)","content":"rain","createdAt":1795000000000,"updatedAt":1795000000000,"title":"Song","artist":"Band"}}"#
        }
        func rating(_ scope: String, _ provider: String, _ track: String) -> String {
            #"{"k":"track_rating","kv":1,"s":"\#(scope)","id":"\#(provider)\u001f\#(track)","ts":1795000000000,"d":"pixel","v":{"rating":8.0}}"#
        }
        let home = AccountFingerprints.shared.subsonic(serverUrl: "https://music.example.com", username: "kiri") ?? "s-home"
        var records = (1...6).map { note(home, "n\($0)", "subsonic", "t\($0)") } + (1...4).map { rating(home, "subsonic", "t\($0)") }
        records += (1...3).map { note("s-mei", "m\($0)", "spotify", "x\($0)") }
        records += (1...2).map { note("s-drive", "d\($0)", "subsonic", "y\($0)") }
        let snapshot = #"{"format":"yoin-sync","schema":1,"epoch":0,"deviceId":"pixel","deviceName":"Pixel 9","fileClass":"backup","shard":0,"writtenAt":1795400000000,"appVersionCode":28,"records":[\#(records.joined(separator: ","))]}"#
        let bytes = Data(snapshot.utf8)
        let sha = BackupFormat.shared.sha256Hex(bytes: SyncByteBridge.shared.toByteArray(data: bytes))
        let manifest = #"{"format":"yoin-backup","formatVersion":1,"syncSchema":1,"exportedAt":1795400000000,"source":{"location":"google-drive","deviceId":"pixel","deviceName":"Pixel 9","appVersionName":"0.6.3","appVersionCode":28},"accounts":[{"scope":"\#(home)","provider":"subsonic","displayName":"kiri","hint":"kiri @ music.example.com","onDevice":true},{"scope":"s-mei","provider":"spotify","displayName":"Mei","onDevice":true},{"scope":"s-drive","provider":"subsonic","displayName":"Old server","hint":"kiri @ old.example.com","onDevice":false}],"globalCounts":{"playlist_backup":2,"lyrics_translation":9},"snapshot":{"path":"data/snapshot.json","sha256":"\#(sha)","bytes":\#(bytes.count),"records":\#(records.count),"tombstones":0}}"#
        let facade = facade()
        let bridge = SyncByteBridge.shared
        let read = facade.readBackup(manifestJson: bridge.toByteArray(data: Data(manifest.utf8)),
                                     snapshotJson: bridge.toByteArray(data: bytes), readableFiles: 3)
        guard let backup = read.backup, let plan = try? await facade.planImport(backup: backup, nowMs: now) else { return nil }
        return BackupFlowModel.Review(fileName: "yoin-backup-2026-11-20.zip", plan: plan,
                                      choices: Dictionary(plan.accounts.map { a in
                                          (a.account.scope, a.target.kind == .skip ? Portability.targetOptions(a).first ?? a.target : a.target)
                                      }, uniquingKeysWith: { a, _ in a }),
                                      intoCloud: true)
    }

    private static func imported() -> YoinImportResult {
        func counts(_ written: Int32, _ unchanged: Int32) -> ImportCounts {
            ImportCounts(written: written, unchanged: unchanged, keptLocal: 2, keptBoth: 1, tombstones: 0, skipped: 0, failedKinds: [])
        }
        return YoinImportResult(byScope: [YoinImportScopeCounts(scope: "a", counts: counts(10, 3))], global: counts(11, 0),
                                cloudOnlyMerged: 2, cloudOnlyRefused: [], changed: true)
    }

    // MARK: Transfer

    /// "xfer-pair", "xfer-lists", "xfer-running", "xfer-waiting", "xfer-stopped", "xfer-done", "xfer-all-done", "xfer-review".
    static func transfer(_ name: String) -> TransferFlowModel? {
        guard name.hasPrefix("xfer-") else { return nil }
        func counts(_ notes: Int, _ ratings: Int, _ albums: Int) -> CloudScopeCounts {
            CloudScopeCounts(notes: notes, albums: albums, songRatings: ratings, songsWithData: notes + ratings)
        }
        func local(_ id: String, _ provider: String, _ name: String, _ counts: CloudScopeCounts) -> TransferFlowModel.Account {
            let account = TransferAccount(scope: "s-\(id)", provider: provider, displayName: name, serverKey: nil, localProfileId: id)
            return .init(id: "local:\(id)", source: YoinTransferSource(kind: .localProfile, account: account), account: account,
                         counts: counts, cloudOnly: false)
        }
        let old = TransferAccount(scope: "s-old", provider: "subsonic", displayName: "Old server", serverKey: "old.example.com", localProfileId: nil)
        let accounts = [
            local("demo-spotify", "spotify", "Chen", counts(212, 846, 97)),
            local("demo-apple", AppleMusicMapping.provider, "Apple Music", counts(3, 12, 0)),
            .init(id: "cloud:s-old", source: YoinTransferSource(kind: .cloudAccount, account: old), account: old,
                  counts: counts(18, 40, 6), cloudOnly: true, fromDevice: "Pixel 9", hint: "kiri @ old.example.com"),
        ]
        let model = TransferFlowModel()
        func show(_ run: TransferRunState? = nil, paired: Bool = true, review: Bool = false, sync: Bool = false) {
            model.show(accounts: accounts, source: "local:demo-spotify", target: "local:demo-apple", paired: paired, run: run,
                       review: review, cloudSyncOn: sync)
        }
        switch name {
        case "xfer-pair": show()
        case "xfer-lists": show(paired: false)
        case "xfer-running": show(run(.running, moved: 412, left: Array(left.prefix(2))))
        case "xfer-waiting": show(run(.running, moved: 412, left: Array(left.prefix(2)), waiting: .limited))
        case "xfer-stopped": show(run(.stopped, moved: 412, left: Array(left.prefix(2)), stoppedBy: .limited))
        case "xfer-done": show(run(.done, moved: 1150, left: left))
        case "xfer-all-done": show(run(.done, moved: 1155, left: []), sync: true)
        case "xfer-review": show(run(.done, moved: 1150, left: left), review: true)
        default: return nil
        }
        return model
    }

    static func run(_ phase: TransferPhase, moved: Int32, left: [LeftRecord], total: Int32 = 1155, waiting: PauseReason? = nil,
                    stoppedBy: PauseReason? = nil) -> TransferRunState {
        let unsure = Int32(left.count { !$0.choices.isEmpty })
        return TransferRunState(
            record: TransferRecord(source: TransferParty(scope: "s-demo-spotify", provider: "spotify", name: "Chen", profileId: "demo-spotify",
                                                         backup: false),
                                   target: TransferParty(scope: "s-demo-apple", provider: AppleMusicMapping.provider, name: "Apple Music",
                                                         profileId: "demo-apple", backup: false),
                                   phase: phase, stoppedBy: stoppedBy, total: total, moved: moved, unsure: unsure,
                                   notFound: Int32(left.count) - unsure, left: left),
            waiting: waiting, settling: false)
    }

    private static var left: [LeftRecord] {
        func choice(_ id: String, _ title: String, _ artist: String, _ album: String, _ seconds: Int32) -> ChoiceRecord {
            ChoiceRecord(provider: AppleMusicMapping.provider, id: id, title: title, artist: artist, album: album, albumId: "a-\(id)",
                         durationSec: KotlinInt(int: seconds))
        }
        func item(_ id: String, _ title: String, _ artist: String, _ seconds: Int32, album: Bool = false, _ choices: [ChoiceRecord] = []) -> LeftRecord {
            LeftRecord(album: album, provider: "spotify", id: id, title: title, artist: artist, durationSec: album ? nil : KotlinInt(int: seconds),
                       choices: choices)
        }
        return [
            item("t1", "Undertow", "Kiri Ono", 301, [choice("1", "Undertow (Live)", "Kiri Ono", "Harbor Lights Live", 342),
                                                     choice("2", "Undertow (Acoustic)", "Kiri Ono", "Paper Lanterns", 288)]),
            item("t2", "Glass Orchard", "The Meridians", 240, [choice("3", "Glass Orchard (Remix)", "The Meridians", "Low Tide Static", 251)]),
            item("al1", "Winter Rooms", "Aoi Mori", 0, album: true, [choice("4", "Winter Rooms (Deluxe)", "Aoi Mori", "", 0)]),
            item("t3", "Station Nine", "Aoi Mori", 198),
            item("t4", "Slow Ferry", "The Meridians", 222),
        ]
    }
}
#endif
