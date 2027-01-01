import Foundation
import YoinShared

extension YoinBackup: @retroactive @unchecked Sendable {}
extension YoinBackupExport: @retroactive @unchecked Sendable {}
extension ParsedBackup: @retroactive @unchecked Sendable {}
extension YoinImportPlan: @retroactive @unchecked Sendable {}
extension YoinImportResult: @retroactive @unchecked Sendable {}
extension YoinImportChoice: @retroactive @unchecked Sendable {}
extension YoinTransferPlan: @retroactive @unchecked Sendable {}
extension YoinTransferSource: @retroactive @unchecked Sendable {}
extension TransferAccount: @retroactive @unchecked Sendable {}
extension TransferResult: @retroactive @unchecked Sendable {}
extension SourceRef: @retroactive @unchecked Sendable {}
extension MatchStatus: @retroactive @unchecked Sendable {}
extension TrackPick: @retroactive @unchecked Sendable {}
extension AlbumPick: @retroactive @unchecked Sendable {}

/// "Download all data", "Import from backup" and the zip around them (docs/cloud-sync.md「导出与导入」), the iOS
/// side of Android's `MemoriesPortability` + `BackupWriter` / `BackupReader`. Every rule lives in :shared
/// (`YoinBackup`); this writes and reads the zip and asks the stores for what only they know.
@MainActor
enum Portability {
    // MARK: Export

    struct Exported: Sendable {
        var fileName: String
        var zip: Data
        var export: YoinBackupExport
    }

    /// Everything this device would sync now, as Android's backup zip.
    static func export(now: Date = Date(), sync: CloudSync = .shared) async throws -> Exported {
        let (albums, tracks) = knownNames()
        let language = Bundle.main.preferredLocalizations.first ?? "en"
        let location = sync.backupSyncLocation
        let export = try await sync.withBackup { facade in
            try await facade.exportBackup(nowMs: Int64(now.timeIntervalSince1970 * 1000), syncLocation: location,
                                          language: language, zoneId: TimeZone.current.identifier,
                                          knownAlbums: albums, knownTracks: tracks)
        }
        return Exported(fileName: export.fileName, zip: try BackupZip.write(entries(of: export), modified: now), export: export)
    }

    /// [export]'s zip entries in Android BackupWriter's order: manifest, snapshot, then the readable files.
    nonisolated static func entries(of export: YoinBackupExport) -> [BackupZip.Entry] {
        [BackupZip.Entry(path: BackupFormat.shared.MANIFEST_PATH, data: Data(export.manifestJson.utf8)),
         BackupZip.Entry(path: BackupFormat.shared.SNAPSHOT_PATH, data: Data(export.snapshotJson.utf8))]
            + export.readable.map { BackupZip.Entry(path: $0.path, data: Data($0.text.utf8)) }
    }

    /// The song and album names this device's plays know, per account (Android DomainReadableNames), so the
    /// readable Markdown says "Rain Album" instead of an id.
    static func knownNames(profiles: [Profile] = AppModel.shared.profiles.profiles,
                           history: HistoryStore = .shared) -> ([YoinKnownAlbum], [YoinKnownTrack]) {
        var albums: [YoinKnownAlbum] = [], tracks: [YoinKnownTrack] = []
        for p in profiles {
            guard let account = MemoryLedgerSource.account(of: p) else { continue }
            let plays = history.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider)
                .sorted { $0.startedAt > $1.startedAt }
            var seenAlbums = Set<String>(), seenTracks = Set<String>()
            for play in plays {
                if seenTracks.insert(play.songId).inserted, !play.title.isEmpty {
                    tracks.append(YoinKnownTrack(profileId: p.id, provider: play.provider, trackId: play.songId, title: play.title,
                                                 artist: play.artist.isEmpty ? nil : play.artist,
                                                 albumId: play.albumId?.isEmpty == false ? play.albumId : nil))
                }
                if let albumId = play.albumId, !albumId.isEmpty, !play.album.isEmpty, seenAlbums.insert(albumId).inserted {
                    albums.append(YoinKnownAlbum(profileId: p.id, provider: play.provider, albumId: albumId, name: play.album,
                                                 artist: play.artist.isEmpty ? nil : play.artist))
                }
            }
        }
        return (albums, tracks)
    }

    // MARK: Import

    /// Why a file couldn't be read (Android BackupReadFailure).
    enum ReadFailure: Error, Equatable, Sendable { case notABackup, tooNew, checksum, unreadable }

    /// The two entries `YoinBackup.readBackup` checks, and how many readable files came along.
    struct Unzipped: Equatable, Sendable {
        var manifest: Data?
        var snapshot: Data?
        var readableFiles: Int
    }

    /// [zip]'s backup entries (Android BackupReader): no zip → not a backup; an entry over its limit or one
    /// that can't be read → unreadable.
    nonisolated static func unzip(_ zip: Data) -> Result<Unzipped, ReadFailure> {
        do {
            var out = Unzipped(manifest: nil, snapshot: nil, readableFiles: 0)
            let format = BackupFormat.shared
            for entry in try BackupZip.list(zip) where !entry.isDirectory {
                switch entry.path {
                case format.MANIFEST_PATH: out.manifest = try BackupZip.extract(entry, from: zip, limit: Int(format.MAX_MANIFEST_BYTES))
                case format.SNAPSHOT_PATH: out.snapshot = try BackupZip.extract(entry, from: zip, limit: Int(format.MAX_SNAPSHOT_BYTES))
                default: if entry.path.hasPrefix(format.READABLE_DIR) { out.readableFiles += 1 }
                }
            }
            return .success(out)
        } catch BackupZip.Failure.notAZip {
            return .failure(.notABackup)
        } catch {
            return .failure(.unreadable)
        }
    }

    /// [zip] read and checked by :shared: the backup, or why it can't be imported.
    nonisolated static func read(_ zip: Data, with facade: YoinBackup) -> Result<ParsedBackup, ReadFailure> {
        switch unzip(zip) {
        case .failure(let failure): return .failure(failure)
        case .success(let entries):
            let bridge = SyncByteBridge.shared
            let result = facade.readBackup(manifestJson: entries.manifest.map { bridge.toByteArray(data: $0) },
                                           snapshotJson: entries.snapshot.map { bridge.toByteArray(data: $0) },
                                           readableFiles: Int32(entries.readableFiles))
            if let backup = result.backup { return .success(backup) }
            return .failure(failure(of: result.error?.kind))
        }
    }

    nonisolated static func failure(of kind: YoinBackupErrorKind?) -> ReadFailure {
        switch kind {
        case .notABackup: .notABackup
        case .tooNew: .tooNew
        case .checksumMismatch: .checksum
        default: .unreadable
        }
    }

    /// The file at [url] (from the file importer: a security-scoped URL) read and planned.
    static func plan(fileAt url: URL, now: Date = Date(), sync: CloudSync = .shared) async -> Result<YoinImportPlan, ReadFailure> {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe) else { return .failure(.unreadable) }
        do {
            return try await sync.withBackup { facade -> Result<YoinImportPlan, ReadFailure> in
                switch read(data, with: facade) {
                case .failure(let failure): return .failure(failure)
                case .success(let backup):
                    return .success(try await facade.planImport(backup: backup, nowMs: Int64(now.timeIntervalSince1970 * 1000)))
                }
            }
        } catch {
            return .failure(.unreadable)
        }
    }

    /// Reads and validates a `.zip` backup file at [url] without planning an import (for Memories transfer source).
    static func readBackup(fileAt url: URL, sync: CloudSync = .shared) async -> Result<ParsedBackup, ReadFailure> {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe) else { return .failure(.unreadable) }
        do {
            return try await sync.withBackup { facade -> Result<ParsedBackup, ReadFailure> in
                read(data, with: facade)
            }
        } catch {
            return .failure(.unreadable)
        }
    }

    /// Applies [plan] with [choices] (scope → where it goes); publishes what it wrote when sync is on.
    static func apply(_ plan: YoinImportPlan, choices: [String: YoinImportChoice], now: Date = Date(),
                      sync: CloudSync = .shared) async throws -> YoinImportResult {
        let list = plan.accounts.map { choices[$0.account.scope] ?? $0.target }
        // Android imports the global data (settings, translations, About, playlist backups) whenever there is any.
        let result = try await sync.withBackup { facade in
            try await facade.applyImport(plan: plan, choices: list, importGlobal: true,
                                         nowMs: Int64(now.timeIntervalSince1970 * 1000))
        }
        if result.changed { sync.localDataImported() }
        return result
    }

    /// The targets an account offers (Android `ImportAccountPlan.targetOptions`): the same account here → it or
    /// skip; else each profile of its service, cloud only (when possible and not removed from the cloud), skip.
    nonisolated static func targetOptions(_ account: YoinImportAccount) -> [YoinImportChoice] {
        let scope = account.account.scope
        let skip = YoinImportChoice(scope: scope, kind: .skip, profileId: nil)
        if account.sameAccount { return [account.target, skip] }
        var out = account.options.map { YoinImportChoice(scope: scope, kind: .intoProfile, profileId: $0.localProfileId) }
        if account.cloudOnlyPossible, !account.wasPurged { out.append(YoinImportChoice(scope: scope, kind: .cloudOnly, profileId: nil)) }
        out.append(skip)
        return out
    }

    /// Something would be imported: an account not skipped, or global data (Android Review.canImport).
    nonisolated static func canImport(_ plan: YoinImportPlan, choices: [String: YoinImportChoice]) -> Bool {
        plan.accounts.contains { (choices[$0.account.scope] ?? $0.target).kind != .skip }
            || plan.globalCounts.values.reduce(0) { $0 + $1.intValue } > 0
    }
}

// MARK: - Transfer Memories

/// A song on the target service as matching sees it: the matcher's fields, and the album it is on there.
struct CatalogTrack: Hashable, Sendable {
    var track: MatchTrack
    var albumProvider: String?
    var albumId: String?
    /// A public cover URL (Apple Music, Spotify), when the search said one: the Inbox's pictures show it (YOI-97).
    var artwork: String? = nil
    /// A Subsonic cover id, drawn only through that server's own client.
    var coverId: String? = nil

    /// `provider:rawId` → its parts.
    var provider: String { String(track.id.prefix { $0 != ":" }) }
    var rawId: String { track.id.firstIndex(of: ":").map { String(track.id[track.id.index(after: $0)...]) } ?? track.id }

    var target: TrackTarget {
        TrackTarget(provider: provider, id: rawId, title: track.title, artist: track.artist,
                    albumProvider: albumId == nil ? nil : albumProvider, albumId: albumId)
    }
}

/// An album on the target service.
struct CatalogAlbum: Hashable, Sendable {
    var provider: String
    var id: String
    var name: String
    var artist: String?

    var target: AlbumTarget { AlbumTarget(provider: provider, id: id, name: name, artist: artist) }
}

/// The target account's catalog for a Memories transfer (Android MemoryCatalog / ServiceMemoryCatalog), and the
/// source's own service when it is on this device. Failures read as "nothing found", but for the questions that throw.
@MainActor
protocol MemoryCatalog: AnyObject {
    func searchTracks(_ query: String) async -> [CatalogTrack]
    /// [searchTracks] that throws what the service threw (offline, signed out, rate limited) instead of finding
    /// nothing, for callers that must not record a failed search as "not found" (the Inbox's playlist matching).
    func searchTracksOrThrow(_ query: String) async throws -> [CatalogTrack]
    func tracksByIsrc(_ isrcs: [String]) async -> [String: [CatalogTrack]]
    func searchAlbums(_ query: String) async -> [CatalogAlbum]
    /// The source song as its own service describes it (ISRC included), when the source is on this device.
    func describeSourceTrack(provider: String, trackId: String) async -> MatchTrack?
    /// The same questions for a transfer, which waits for a service that can't answer (`MemoryTransferServices`):
    /// what the service threw, never "nothing found" in its place.
    func tracksByIsrcOrThrow(_ isrcs: [String]) async throws -> [String: [CatalogTrack]]
    func searchAlbumsOrThrow(_ query: String) async throws -> [CatalogAlbum]
    func searchArtistsOrThrow(_ query: String) async throws -> [FoundArtist]
    func describeSourceTrackOrThrow(provider: String, trackId: String) async throws -> MatchTrack?
    func close()
}

extension MemoryCatalog {
    func searchTracksOrThrow(_ query: String) async throws -> [CatalogTrack] { await searchTracks(query) }
    func tracksByIsrc(_ isrcs: [String]) async -> [String: [CatalogTrack]] { [:] }
    func describeSourceTrack(provider: String, trackId: String) async -> MatchTrack? { nil }
    func tracksByIsrcOrThrow(_ isrcs: [String]) async throws -> [String: [CatalogTrack]] { await tracksByIsrc(isrcs) }
    func searchAlbumsOrThrow(_ query: String) async throws -> [CatalogAlbum] { await searchAlbums(query) }
    func searchArtistsOrThrow(_ query: String) async throws -> [FoundArtist] { [] }
    func describeSourceTrackOrThrow(provider: String, trackId: String) async throws -> MatchTrack? {
        await describeSourceTrack(provider: provider, trackId: trackId)
    }
    func close() {}
}

extension CatalogTrack {
    init(track: MatchTrack) { self.init(track: track, albumProvider: nil, albumId: nil) }
}
