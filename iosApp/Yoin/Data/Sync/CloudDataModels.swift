import Foundation
import YoinShared

/// Read-only models and pure builders for the Cloud sync "Cloud data" inspection subpages
/// (All files, per-account cloud data, Global data) and Memories transfer item counts.
/// Mirrors Android's `CloudDataViews.kt` over the local sync replica (`CloudSyncKit.store`);
/// nothing here writes to the replica or cloud.

struct CloudFileItem: Identifiable, Hashable, Sendable {
    var id: String
    var name: String
    var kind: String
    var shard: Int
    var version: Int64
    var modifiedTime: Int64?
}

struct CloudDeviceFilesSummary: Identifiable, Hashable, Sendable {
    var id: String { deviceId }
    var deviceId: String
    var deviceName: String
    var isThisDevice: Bool
    var lastSyncAt: Int64?
    var files: [CloudFileItem]
}

struct CloudScopeCounts: Equatable, Hashable, Sendable {
    var notes: Int = 0
    var albums: Int = 0
    var songRatings: Int = 0
    var memoryTitles: Int = 0
    var songsWithData: Int = 0

    var total: Int { notes + albums + songRatings + memoryTitles }
    var isEmpty: Bool { total == 0 }

    static func of(_ items: MemoryItems) -> CloudScopeCounts {
        let ratedOrReviewed = Set(items.albumRatings.map(\.album) + items.albumReviews.map(\.album))
        return CloudScopeCounts(
            notes: items.songNotes.count + items.albumNotes.count,
            albums: ratedOrReviewed.count,
            songRatings: items.trackRatings.count,
            memoryTitles: items.albumTitles.count + items.memoryTitles.count,
            songsWithData: items.tracks.count
        )
    }
}

struct CloudGlobalCounts: Equatable, Hashable, Sendable {
    var playlistBackups: Int = 0
    var translations: Int = 0
    var songAbout: Int = 0

    var total: Int { playlistBackups + translations + songAbout }
}

struct CloudDataSummary: Equatable, Sendable {
    var scopes: [String: CloudScopeCounts] = [:]
    var global: CloudGlobalCounts = CloudGlobalCounts()
}

struct CloudAccountRef: Identifiable, Hashable, Sendable {
    var id: String { syncProfileId }
    var syncProfileId: String
    var provider: String
    var displayName: String
    var hint: String?
    var fromDevice: String?
    var cloudOnly: Bool
    var localProfileId: String?
}

struct CloudNoteEntry: Identifiable, Hashable, Sendable {
    var id: String
    var title: String
    var artist: String
    var content: String
    var positionMs: Int64?
    var updatedAt: Int64
    var isAlbumNote: Bool = false
}

struct CloudAlbumEntry: Identifiable, Hashable, Sendable {
    var id: String { "\(provider):\(albumId)" }
    var provider: String
    var albumId: String
    var name: String?
    var artist: String?
    var rating: Float?
    var review: String?
    var updatedAt: Int64
}

struct CloudSongRatingEntry: Identifiable, Hashable, Sendable {
    var id: String { "\(provider):\(trackId)" }
    var provider: String
    var trackId: String
    var title: String?
    var artist: String?
    var rating: Float
    var updatedAt: Int64
}

struct CloudMemoryTitleEntry: Identifiable, Hashable, Sendable {
    var id: String
    var title: String
    var custom: Bool
    var subject: String?
    var updatedAt: Int64
}

struct CloudAccountContent: Equatable, Sendable {
    var notes: [CloudNoteEntry] = []
    var albums: [CloudAlbumEntry] = []
    var songRatings: [CloudSongRatingEntry] = []
    var titles: [CloudMemoryTitleEntry] = []
}

struct CloudPlaylistBackupEntry: Identifiable, Hashable, Sendable {
    var id: String
    var name: String
    var trackCount: Int
    var provider: String
    var accountLabel: String
    var backedUpAt: Int64?
}

struct CloudTranslationEntry: Identifiable, Hashable, Sendable {
    var id: String { "\(trackId)|\(language)" }
    var title: String?
    var artist: String?
    var trackId: String
    var language: String
}

struct CloudAboutEntry: Identifiable, Hashable, Sendable {
    var id: String
    var title: String
    var artist: String
    var question: String?
    var answer: String
    var updatedAt: Int64?
}

struct CloudGlobalContent: Equatable, Sendable {
    var playlistBackups: [CloudPlaylistBackupEntry] = []
    var translations: [CloudTranslationEntry] = []
    var about: [CloudAboutEntry] = []
}

/// Pure builders from replica entities (`SyncRecordEntity`, `SyncRemoteFileEntity`).
enum CloudDataInspector {
    private static let keySeparator = Character(UnicodeScalar(0x1F))
    private static let globalScope = SyncFormat.shared.GLOBAL_SCOPE

    static func summary(records: [SyncRecordEntity]) -> CloudDataSummary {
        let live = records.filter { !$0.deleted }
        var byScope: [String: [SyncRecordEntity]] = [:]
        var globalRecords: [SyncRecordEntity] = []
        for r in live {
            if r.scope == globalScope {
                globalRecords.append(r)
            } else {
                byScope[r.scope, default: []].append(r)
            }
        }
        var scopeCounts: [String: CloudScopeCounts] = [:]
        for (scope, list) in byScope {
            let counts = countsOf(scopeRecords: list)
            if counts.total > 0 || counts.songsWithData > 0 {
                scopeCounts[scope] = counts
            }
        }
        let backups = globalRecords.filter { $0.kind == SyncKinds.shared.PLAYLIST_BACKUP }.count
        let translations = translationKeys(globalRecords).count
        let songAbout = globalRecords.filter { $0.kind == SyncKinds.shared.SONG_ABOUT }.count
        return CloudDataSummary(
            scopes: scopeCounts,
            global: CloudGlobalCounts(playlistBackups: backups, translations: translations, songAbout: songAbout)
        )
    }

    static func countsOf(scopeRecords: [SyncRecordEntity]) -> CloudScopeCounts {
        var notes = 0
        var albumRefs = Set<String>()
        var songRatings = 0
        var memoryTitles = 0
        var songRefs = Set<String>()
        for r in scopeRecords where !r.deleted {
            guard let p = decodeJSON(r.payload) else { continue }
            switch r.kind {
            case SyncKinds.shared.SONG_NOTE:
                if let provider = string(p, "provider"), let raw = string(p, "trackId"), string(p, "content") != nil {
                    notes += 1
                    songRefs.insert("\(provider):\(TransferRules.shared.storedRawId(provider: provider, stored: raw))")
                }
            case SyncKinds.shared.ALBUM_NOTE:
                if string(p, "provider") != nil, string(p, "albumId") != nil, string(p, "content") != nil {
                    notes += 1
                }
            case SyncKinds.shared.TRACK_RATING:
                if let provider = string(p, "provider"), let songId = string(p, "songId"), let rating = float(p, "rating"), rating > 0 {
                    songRatings += 1
                    songRefs.insert("\(provider):\(songId)")
                }
            case SyncKinds.shared.ALBUM_RATING:
                if let rating = float(p, "rating"), rating > 0, let ref = splitPair(r.key) {
                    albumRefs.insert("\(ref.0):\(ref.1)")
                }
            case SyncKinds.shared.ALBUM_REVIEW:
                if let review = string(p, "review"), !review.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, let ref = splitPair(r.key) {
                    albumRefs.insert("\(ref.0):\(ref.1)")
                }
            case SyncKinds.shared.ALBUM_TITLE:
                if let title = string(p, "title"), !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, splitPair(r.key) != nil {
                    memoryTitles += 1
                }
            case SyncKinds.shared.MEMORY_TITLE:
                if let title = string(p, "title"), !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, splitTriple(r.key) != nil {
                    memoryTitles += 1
                }
            default:
                break
            }
        }
        return CloudScopeCounts(
            notes: notes,
            albums: albumRefs.count,
            songRatings: songRatings,
            memoryTitles: memoryTitles,
            songsWithData: songRefs.count
        )
    }

    static func accountContent(
        records: [SyncRecordEntity],
        scope: String,
        knownTracks: [String: (title: String, artist: String)] = [:],
        knownAlbums: [String: (name: String, artist: String)] = [:]
    ) -> CloudAccountContent {
        let live = records.filter { !$0.deleted && $0.scope == scope }
        var notes: [CloudNoteEntry] = []
        var notedTracks: [String: (title: String, artist: String)] = [:]
        var notedAlbums: [String: (name: String, artist: String)] = [:]
        var ratingsByAlbum: [String: (provider: String, id: String, rating: Float, ts: Int64)] = [:]
        var reviewsByAlbum: [String: (provider: String, id: String, review: String, ts: Int64)] = [:]
        var rawSongRatings: [(provider: String, id: String, rating: Float, ts: Int64)] = []
        var rawCustomTitles: [(key: String, provider: String, albumId: String, title: String, ts: Int64)] = []
        var rawAiTitles: [(key: String, provider: String, entityType: String, entityId: String, title: String, ts: Int64)] = []

        for r in live {
            guard let p = decodeJSON(r.payload) else { continue }
            switch r.kind {
            case SyncKinds.shared.SONG_NOTE:
                guard let provider = string(p, "provider"),
                      let rawTrack = string(p, "trackId"),
                      let content = string(p, "content") else { continue }
                let trackId = TransferRules.shared.storedRawId(provider: provider, stored: rawTrack)
                let title = string(p, "title") ?? ""
                let artist = string(p, "artist") ?? ""
                let updatedAt = int64(p, "updatedAt") ?? r.ts
                let posMs = int64(p, "positionMs")
                if !title.isEmpty { notedTracks["\(provider):\(trackId)"] = (title, artist) }
                notes.append(CloudNoteEntry(
                    id: "song:\(r.key)", title: title, artist: artist, content: content,
                    positionMs: posMs, updatedAt: updatedAt, isAlbumNote: false
                ))
            case SyncKinds.shared.ALBUM_NOTE:
                guard let provider = string(p, "provider"),
                      let albumId = string(p, "albumId"),
                      let content = string(p, "content") else { continue }
                let albumName = string(p, "albumName") ?? ""
                let artist = string(p, "artist") ?? ""
                let updatedAt = int64(p, "updatedAt") ?? r.ts
                if !albumName.isEmpty { notedAlbums["\(provider):\(albumId)"] = (albumName, artist) }
                notes.append(CloudNoteEntry(
                    id: "album:\(r.key)", title: albumName, artist: artist, content: content,
                    positionMs: nil, updatedAt: updatedAt, isAlbumNote: true
                ))
            case SyncKinds.shared.TRACK_RATING:
                guard let provider = string(p, "provider"),
                      let songId = string(p, "songId"),
                      let rawRating = float(p, "rating") else { continue }
                let rating = normalizedRating(rawRating, payload: p)
                guard rating > 0 else { continue }
                rawSongRatings.append((provider, songId, rating, r.ts))
            case SyncKinds.shared.ALBUM_RATING:
                guard let rating = float(p, "rating"), rating > 0, let pair = splitPair(r.key) else { continue }
                ratingsByAlbum["\(pair.0):\(pair.1)"] = (pair.0, pair.1, rating, r.ts)
            case SyncKinds.shared.ALBUM_REVIEW:
                guard let review = string(p, "review"),
                      !review.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                      let pair = splitPair(r.key) else { continue }
                reviewsByAlbum["\(pair.0):\(pair.1)"] = (pair.0, pair.1, review, r.ts)
            case SyncKinds.shared.ALBUM_TITLE:
                guard let title = string(p, "title")?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !title.isEmpty,
                      let pair = splitPair(r.key) else { continue }
                rawCustomTitles.append((r.key, pair.0, pair.1, title, r.ts))
            case SyncKinds.shared.MEMORY_TITLE:
                guard let title = string(p, "title")?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !title.isEmpty,
                      let triple = splitTriple(r.key) else { continue }
                rawAiTitles.append((r.key, triple.0, triple.1, triple.2, title, r.ts))
            default:
                break
            }
        }

        func albumInfo(_ provider: String, _ id: String) -> (String?, String?) {
            let key = "\(provider):\(id)"
            if let hit = notedAlbums[key] { return (hit.name, hit.artist.isEmpty ? nil : hit.artist) }
            if let hit = knownAlbums[key] { return (hit.name, hit.artist.isEmpty ? nil : hit.artist) }
            return (nil, nil)
        }

        func trackInfo(_ provider: String, _ id: String) -> (String?, String?) {
            let key = "\(provider):\(id)"
            if let hit = notedTracks[key] { return (hit.title, hit.artist.isEmpty ? nil : hit.artist) }
            if let hit = knownTracks[key] { return (hit.title, hit.artist.isEmpty ? nil : hit.artist) }
            return (nil, nil)
        }

        let albumKeys = Set(ratingsByAlbum.keys).union(reviewsByAlbum.keys)
        let albums: [CloudAlbumEntry] = albumKeys.compactMap { key in
            let rating = ratingsByAlbum[key]
            let review = reviewsByAlbum[key]
            guard let provider = rating?.provider ?? review?.provider,
                  let id = rating?.id ?? review?.id else { return nil }
            let info = albumInfo(provider, id)
            return CloudAlbumEntry(
                provider: provider, albumId: id, name: info.0, artist: info.1,
                rating: rating?.rating, review: review?.review,
                updatedAt: max(rating?.ts ?? 0, review?.ts ?? 0)
            )
        }.sorted { $0.updatedAt > $1.updatedAt }

        let songRatings: [CloudSongRatingEntry] = rawSongRatings.map { item in
            let info = trackInfo(item.provider, item.id)
            return CloudSongRatingEntry(
                provider: item.provider, trackId: item.id, title: info.0, artist: info.1,
                rating: item.rating, updatedAt: item.ts
            )
        }.sorted { $0.updatedAt > $1.updatedAt }

        let titles: [CloudMemoryTitleEntry] = (
            rawCustomTitles.map { item in
                CloudMemoryTitleEntry(
                    id: "custom:\(item.key)", title: item.title, custom: true,
                    subject: albumInfo(item.provider, item.albumId).0, updatedAt: item.ts
                )
            } + rawAiTitles.map { item in
                let subject = item.entityType == "album" ? albumInfo(item.provider, item.entityId).0 : nil
                return CloudMemoryTitleEntry(
                    id: "ai:\(item.key)", title: item.title, custom: false,
                    subject: subject, updatedAt: item.ts
                )
            }
        ).sorted { $0.updatedAt > $1.updatedAt }

        return CloudAccountContent(
            notes: notes.sorted { $0.updatedAt > $1.updatedAt },
            albums: albums,
            songRatings: songRatings,
            titles: titles
        )
    }

    static func globalContent(
        records: [SyncRecordEntity],
        knownTracks: [String: (title: String, artist: String)] = [:]
    ) -> CloudGlobalContent {
        let live = records.filter { !$0.deleted }
        var noted = knownTracks
        for r in live where r.scope != globalScope && r.kind == SyncKinds.shared.SONG_NOTE {
            guard let p = decodeJSON(r.payload),
                  let provider = string(p, "provider"),
                  let rawTrack = string(p, "trackId"),
                  let title = string(p, "title"), !title.isEmpty else { continue }
            let trackId = TransferRules.shared.storedRawId(provider: provider, stored: rawTrack)
            noted["\(provider):\(trackId)"] = (title, string(p, "artist") ?? "")
        }

        let global = live.filter { $0.scope == globalScope }
        var backups: [CloudPlaylistBackupEntry] = []
        var translations: [CloudTranslationEntry] = []
        var seenTranslations = Set<String>()
        var about: [CloudAboutEntry] = []

        for r in global {
            guard let p = decodeJSON(r.payload) else { continue }
            switch r.kind {
            case SyncKinds.shared.PLAYLIST_BACKUP:
                guard let name = string(p, "name") else { continue }
                let trackCount = countPlaylistBackupTracks(string(p, "content"))
                backups.append(CloudPlaylistBackupEntry(
                    id: r.key,
                    name: name,
                    trackCount: trackCount,
                    provider: string(p, "sourceProvider") ?? "",
                    accountLabel: string(p, "sourceProfileLabel") ?? "",
                    backedUpAt: int64(p, "lastBackedUpAt") ?? r.ts
                ))
            case SyncKinds.shared.LYRICS_TRANSLATION:
                guard let provider = string(p, "trackProvider"),
                      let rawId = string(p, "trackRawId") else { continue }
                let trackKey = "\(provider):\(rawId)"
                let lang = string(p, "targetLanguage") ?? ""
                let dedupe = "\(trackKey)|\(lang)"
                guard seenTranslations.insert(dedupe).inserted else { continue }
                let info = noted[trackKey]
                translations.append(CloudTranslationEntry(
                    title: info?.title,
                    artist: info?.artist.isEmpty == true ? nil : info?.artist,
                    trackId: trackKey,
                    language: lang
                ))
            case SyncKinds.shared.SONG_ABOUT:
                guard let title = string(p, "titleDisplay") else { continue }
                let question = nonBlank(string(p, "titleText")) ?? nonBlank(string(p, "promptText"))
                about.append(CloudAboutEntry(
                    id: r.key,
                    title: title,
                    artist: string(p, "artistDisplay") ?? "",
                    question: question,
                    answer: string(p, "answerText") ?? "",
                    updatedAt: int64(p, "updatedAt") ?? r.ts
                ))
            default:
                break
            }
        }

        return CloudGlobalContent(
            playlistBackups: backups.sorted { ($0.backedUpAt ?? 0) > ($1.backedUpAt ?? 0) },
            translations: translations,
            about: about.sorted { ($0.updatedAt ?? 0) > ($1.updatedAt ?? 0) }
        )
    }

    /// Groups tracked remote sync files by device, this device first, then newest sync first.
    static func deviceFiles(
        remoteFiles: [SyncRemoteFileEntity],
        devices: [SyncDeviceRow],
        thisDeviceId: String?,
        thisDeviceName: String,
        fallbackName: String = String(localized: "Another device")
    ) -> [CloudDeviceFilesSummary] {
        let rowById = Dictionary(devices.map { ($0.deviceId, $0) }, uniquingKeysWith: { a, _ in a })
        let grouped = Dictionary(grouping: remoteFiles.filter { !$0.deviceId.isEmpty }, by: \.deviceId)
        var summaries: [CloudDeviceFilesSummary] = grouped.map { deviceId, list in
            let row = rowById[deviceId]
            let isMine = (thisDeviceId != nil && deviceId == thisDeviceId) || (row?.isThisDevice ?? false) || list.contains(where: \.own)
            let knownName = nonBlank(row?.name) ?? list.compactMap { nonBlank($0.deviceName) }.first
            let name = isMine ? thisDeviceName : (knownName ?? fallbackName)
            let stateFile = list.first { $0.fileKind == "state" }
            let lastSync = row?.lastSyncAt?.int64Value
                ?? stateFile?.modifiedTime?.int64Value
                ?? stateFile?.writtenAt?.int64Value
                ?? list.compactMap { $0.modifiedTime?.int64Value ?? $0.writtenAt?.int64Value }.max()
            let files = list
                .sorted { a, b in
                    let ka = kindOrder(a.fileKind), kb = kindOrder(b.fileKind)
                    if ka != kb { return ka < kb }
                    if a.shard != b.shard { return a.shard < b.shard }
                    return a.fileId < b.fileId
                }
                .map { f in
                    CloudFileItem(
                        id: f.fileId,
                        name: displayFileName(kind: f.fileKind, deviceId: f.deviceId, shard: Int(f.shard)),
                        kind: f.fileKind,
                        shard: Int(f.shard),
                        version: f.version,
                        modifiedTime: f.modifiedTime?.int64Value ?? f.writtenAt?.int64Value
                    )
                }
            return CloudDeviceFilesSummary(
                deviceId: deviceId,
                deviceName: name,
                isThisDevice: isMine,
                lastSyncAt: lastSync,
                files: files
            )
        }
        // Include known devices that have no cached remote file rows yet (e.g. just enabled).
        for row in devices where grouped[row.deviceId] == nil {
            summaries.append(CloudDeviceFilesSummary(
                deviceId: row.deviceId,
                deviceName: row.isThisDevice ? thisDeviceName : (nonBlank(row.name) ?? fallbackName),
                isThisDevice: row.isThisDevice,
                lastSyncAt: row.lastSyncAt?.int64Value,
                files: []
            ))
        }
        return summaries.sorted { a, b in
            if a.isThisDevice != b.isThisDevice { return a.isThisDevice }
            return (a.lastSyncAt ?? 0) > (b.lastSyncAt ?? 0)
        }
    }

    static func displayFileName(kind: String, deviceId: String, shard: Int) -> String {
        let shortId = String(deviceId.prefix(8))
        switch kind {
        case "state": return "state-\(shortId).json.gz"
        case "artifacts": return "artifacts-\(shortId)-\(shard).json.gz"
        default: return "\(kind)-\(shortId).json"
        }
    }

    // MARK: Private helpers

    private static func kindOrder(_ kind: String) -> Int {
        switch kind {
        case "state": 0
        case "artifacts": 1
        default: 2
        }
    }

    private static func translationKeys(_ global: [SyncRecordEntity]) -> Set<String> {
        var out = Set<String>()
        for r in global where r.kind == SyncKinds.shared.LYRICS_TRANSLATION {
            guard let p = decodeJSON(r.payload),
                  let provider = string(p, "trackProvider"),
                  let rawId = string(p, "trackRawId") else { continue }
            out.insert("\(provider):\(rawId)|\(string(p, "targetLanguage") ?? "")")
        }
        return out
    }

    private static func countPlaylistBackupTracks(_ contentJson: String?) -> Int {
        guard let contentJson, let data = contentJson.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let tracks = obj["tracks"] as? [Any] else { return 0 }
        return tracks.count
    }

    private static func normalizedRating(_ wire: Float, payload: [String: Any]) -> Float {
        if let scale = payload["scale"] as? String, scale == "10" { return wire }
        if let scaleNum = payload["scale"] as? NSNumber, scaleNum.intValue == 10 { return wire }
        return wire
    }

    private static func decodeJSON(_ text: String?) -> [String: Any]? {
        guard let text, let data = text.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func string(_ dict: [String: Any], _ key: String) -> String? {
        dict[key] as? String
    }

    private static func nonBlank(_ text: String?) -> String? {
        guard let text else { return nil }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    private static func int64(_ dict: [String: Any], _ key: String) -> Int64? {
        (dict[key] as? NSNumber)?.int64Value
    }

    private static func float(_ dict: [String: Any], _ key: String) -> Float? {
        (dict[key] as? NSNumber)?.floatValue
    }

    private static func splitPair(_ key: String) -> (String, String)? {
        let parts = key.split(separator: keySeparator, omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 2 else { return nil }
        return (parts[0], parts[1])
    }

    private static func splitTriple(_ key: String) -> (String, String, String)? {
        let parts = key.split(separator: keySeparator, omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 3 else { return nil }
        return (parts[0], parts[1], parts[2])
    }
}
