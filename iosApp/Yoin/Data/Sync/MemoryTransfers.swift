import Foundation
import MusicKit
import Observation
import UIKit
import YoinShared

extension SourceTrackFacts: @retroactive @unchecked Sendable {}
extension YoinTransferAnswer: @retroactive @unchecked Sendable {}
extension TransferRunState: @retroactive @unchecked Sendable {}

/// 转移 Memories (YOI-248): :shared's one runner (`YoinMemoryTransfer`) for as long as the app lives, its page open
/// or not, and the run's place outside the app (`MemoryTransferTask`).
@MainActor
@Observable
final class MemoryTransfers {
    static let shared = MemoryTransfers()

    /// The run, or what came of the last one until its page was closed; nil: nothing to show.
    private(set) var state: TransferRunState?

    @ObservationIgnored private var runner: YoinMemoryTransfer?
    @ObservationIgnored private let task = MemoryTransferTask()
    /// What starts now is what a tap asked for, not a run found cut off.
    @ObservationIgnored private var asked = false

    var isRunning: Bool { state.map { $0.running || $0.settling } ?? false }

    /// Once the accounts and Cloud sync's stores are up, with Yoin in front: shows the last transfer again and goes
    /// on with one that was cut off.
    func restore() { connected()?.restore() }

    /// [restore] now, or as soon as Yoin is in front (it may have been started in the background).
    func restoreInFront() {
        guard UIApplication.shared.applicationState == .background else { return restore() }
        Task {
            for await _ in NotificationCenter.default.notifications(named: UIApplication.didBecomeActiveNotification) { break }
            restore()
        }
    }

    func start(source: TransferAccount, target: TransferAccount) { ask { $0.start(source: source, target: target) } }

    /// From an account of the backup file [data]: a copy of it stays on this device until the transfer is closed.
    /// False: the copy couldn't be written.
    func start(backup data: Data, source: TransferAccount, target: TransferAccount) -> Bool {
        guard !isRunning, MemoryTransferApp.keepBackup(data) else { return false }
        ask { $0.startFromBackup(source: source, target: target) }
        return true
    }

    /// Goes on where it stopped; after a finished run, looks again for what stayed.
    func resume() { ask { $0.resume() } }

    func stop() { runner?.stop() }

    /// Copies what was picked among the unsure ones, by `LeftRecord.key`.
    func settle(_ picks: [String: ChoiceRecord]) { runner?.settle(picks: picks) }

    /// The result was seen: nothing left to show.
    func dismiss() { runner?.dismiss() }

    private func ask(_ body: (YoinMemoryTransfer) -> Void) {
        guard let runner = connected() else { return }
        asked = true
        body(runner)
        asked = false
    }

    private func connected() -> YoinMemoryTransfer? {
        if let runner { return runner }
        let app = MemoryTransferApp { [weak self] in
            guard let self, let state = self.runner?.state else { return }
            self.task.begin(state, asked: self.asked)
        }
        guard let made = CloudSync.shared.memoryTransfer(app: app) else { return nil }
        runner = made
        made.onStateChange = { [weak self] new in
            MainActor.assumeIsolated {
                self?.state = new
                self?.task.follow(new)
            }
        }
        return made
    }

    #if DEBUG
    /// Screenshots: a run set by hand; nothing is read or copied.
    func show(_ demo: TransferRunState?) { state = demo }
    #endif

    /// What this device's plays know about [profile]'s songs, as Android's play facts: the matcher's input.
    static func trackFacts(of profile: Profile, history: HistoryStore = .shared) -> [SourceRef: SourceTrackFacts] {
        guard let account = MemoryLedgerSource.account(of: profile) else { return [:] }
        var facts: [SourceRef: SourceTrackFacts] = [:]
        for play in history.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider)
            .sorted(by: { $0.startedAt > $1.startedAt }) where !play.title.isEmpty {
            let ref = SourceRef(provider: play.provider, id: play.songId)
            guard facts[ref] == nil else { continue }
            facts[ref] = SourceTrackFacts(title: play.title, artist: play.artist, album: play.album.isEmpty ? nil : play.album,
                                          albumId: play.albumId?.isEmpty == false ? play.albumId : nil,
                                          durationSec: play.durationSec > 0 ? KotlinInt(int: Int32(play.durationSec)) : nil)
        }
        return facts
    }
}

/// `YoinTransferApp`: the record's file, the accounts and their services. The runner calls on the main thread.
final class MemoryTransferApp: NSObject, YoinTransferApp, @unchecked Sendable {
    private let onRun: @MainActor () -> Void
    private let file: URL

    /// [file]: on this device only, beside the sync store (its folder is kept out of backups).
    init(file: URL = URL.applicationSupportDirectory.appending(path: "Yoin/sync/transfer.json"),
         onRunning: @escaping @MainActor () -> Void) {
        self.file = file
        onRun = onRunning
    }

    func readRecord() -> String? { try? String(contentsOf: file, encoding: .utf8) }

    func writeRecord(json: String?) {
        guard let json else {
            try? FileManager.default.removeItem(at: file)
            try? FileManager.default.removeItem(at: Self.backupFile)
            return
        }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? json.write(to: file, atomically: true, encoding: .utf8)
    }

    /// The file a run from a backup reads, each time it goes on.
    private static let backupFile = URL.applicationSupportDirectory.appending(path: "Yoin/sync/transfer-backup.zip")

    static func keepBackup(_ data: Data) -> Bool {
        do {
            try FileManager.default.createDirectory(at: backupFile.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: backupFile, options: .atomic)
            return true
        } catch {
            return false
        }
    }

    func backup() async -> ParsedBackup? {
        guard let data = try? Data(contentsOf: Self.backupFile) else { return nil }
        return try? await CloudSync.shared.withBackup { try? Portability.read(data, with: $0).get() }
    }

    func accountKey(profileId: String) -> String? {
        MainActor.assumeIsolated { AppModel.shared.profiles.profile(profileId).flatMap { MentionAccountKeys.key(of: $0) } }
    }

    func trackFacts(profileId: String) -> [SourceRef: SourceTrackFacts] {
        MainActor.assumeIsolated { AppModel.shared.profiles.profile(profileId).map { MemoryTransfers.trackFacts(of: $0) } ?? [:] }
    }

    func services(targetProfileId: String, sourceProfileId: String?) -> (any YoinTransferServices)? {
        let services: MemoryTransferServices? = MainActor.assumeIsolated {
            MemoryCatalogs.make(target: targetProfileId, source: sourceProfileId).map(MemoryTransferServices.init(catalog:))
        }
        return services
    }

    func onRunning() { MainActor.assumeIsolated { onRun() } }

    func onWritten() { MainActor.assumeIsolated { CloudSync.shared.localDataImported() } }
}

/// `YoinTransferServices` over the target's `MemoryCatalog`: every failure is said as what it is (`answer(to:)`).
final class MemoryTransferServices: NSObject, YoinTransferServices, @unchecked Sendable {
    private let catalog: any MemoryCatalog

    @MainActor
    init(catalog: any MemoryCatalog) { self.catalog = catalog }

    func describeTrack(ref: SourceRef) async -> YoinTransferAnswer {
        await asked { catalog in
            let track = try await catalog.describeSourceTrackOrThrow(provider: ref.provider, trackId: ref.id)
            return .companion.tracks(found: track.map { [CatalogTrack(track: $0).found(isrc: $0.isrc)] } ?? [])
        }
    }

    /// Album names come from the plays and the notes here.
    func describeAlbum(ref: SourceRef) async -> YoinTransferAnswer { .companion.albums(found: []) }

    func tracksByIsrc(isrcs: [String]) async -> YoinTransferAnswer {
        await asked { catalog in
            let found = try await catalog.tracksByIsrcOrThrow(isrcs)
            return .companion.tracks(found: found.flatMap { code, songs in songs.map { $0.found(isrc: code) } })
        }
    }

    func searchTracks(query: String) async -> YoinTransferAnswer {
        await asked { .companion.tracks(found: try await $0.searchTracksOrThrow(query).map { $0.found(isrc: $0.track.isrc) }) }
    }

    func searchAlbums(query: String) async -> YoinTransferAnswer {
        await asked { catalog in
            .companion.albums(found: try await catalog.searchAlbumsOrThrow(query).map {
                FoundAlbum(ref: TargetRef(provider: $0.provider, id: $0.id), name: $0.name, artist: $0.artist)
            })
        }
    }

    func searchArtists(query: String) async -> YoinTransferAnswer {
        await asked { .companion.artists(found: try await $0.searchArtistsOrThrow(query)) }
    }

    func close() {
        Task { @MainActor [catalog] in catalog.close() }
    }

    @MainActor
    private func asked(_ question: @MainActor (any MemoryCatalog) async throws -> YoinTransferAnswer) async -> YoinTransferAnswer {
        do {
            return try await question(catalog)
        } catch {
            return Self.answer(to: error)
        }
    }

    /// A limit, a missing network and a signed-out account are a rest; any other refusal is "nothing found".
    nonisolated static func answer(to error: Error) -> YoinTransferAnswer {
        func rest(_ reason: PauseReason, _ seconds: Int = 0) -> YoinTransferAnswer {
            .companion.pause(reason: reason, retryAfterMs: Int64(seconds) * 1000)
        }
        switch error {
        case SpotifyAPIError.rateLimited(let seconds): return rest(.limited, max(1, seconds))
        case SpotifyAPIError.decoding, SpotifyAPIError.badRequest: return .companion.tracks(found: [])
        case SpotifyAuthError.revoked, SpotifyAuthError.noClientId, SpotifyAuthError.cancelled: return rest(.signedout)
        case let error as MusicTokenRequestError:
            switch error {
            case .userNotSignedIn, .userTokenRevoked, .permissionDenied, .privacyAcknowledgementRequired: return rest(.signedout)
            default: return rest(.offline)
            }
        default: break
        }
        let kotlin = (error as NSError).kotlinException
        if let error = kotlin as? SubsonicException, error.isAuthFailure { return rest(.signedout) }
        if let error = kotlin as? PlexException {
            if error.isAuthFailure { return rest(.signedout) }
            if error.kind == .rateLimited { return rest(.limited) }
            if error.isAboutTheItem { return .companion.tracks(found: []) }
        }
        let status = AppleMusicSource.status(of: error) ?? (kotlin as? SubsonicException)?.httpStatus?.intValue
            ?? (kotlin as? PlexException)?.httpStatus?.intValue
        switch status {
        case 429: return rest(.limited)
        case 401, 403: return rest(.signedout)
        case .some(400..<500): return .companion.tracks(found: [])
        // A 5xx, or no answer at all.
        default: return rest(.offline)
        }
    }
}

extension CatalogTrack {
    /// As :shared's transfer takes it.
    func found(isrc: String?) -> FoundTrack {
        FoundTrack(ref: TargetRef(provider: provider, id: rawId), title: track.title, artist: track.artist,
                                artistId: nil, album: track.album, albumId: albumId, durationSec: track.durationSec, isrc: isrc)
    }
}

extension FoundArtist {
    /// An artist row of a search.
    convenience init(item: LibraryItem) {
        self.init(ref: TargetRef(provider: item.id.provider, id: item.id.rawId), name: item.title)
    }
}
