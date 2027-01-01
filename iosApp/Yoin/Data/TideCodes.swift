import Foundation
import os
@preconcurrency import YoinShared

/*
 * Tide codes (YOI-246, docs/tidecode-prototype.md) on iOS: the code a share image prints for its song, and what a code
 * read off a picture opens. The rules are :shared's, as on Android (`SongTideCodes`, `TideCodePages`); here are Apple
 * Music's public catalogue through MusicKit's developer token, this device's region and settings, and the listener's
 * accounts, which know a song's ISRC.
 */

/// Where a share image's code comes from (Android ShareCodeSource).
@MainActor
protocol ShareCodeFinding: AnyObject {
    /// [song]'s code when no look-up is needed.
    func known(_ song: ShareSong) -> Int64?
    /// [song]'s code, looked up at most once; nil for none, in doubt or offline.
    func code(for song: ShareSong) async -> Int64?
}

@MainActor
final class TideCodes: ShareCodeFinding {
    static let shared = TideCodes()

    /// GET `/v1/catalog/<path>?<query>`: the HTTP status (0: not reached) and the body.
    typealias Catalog = @Sendable (_ path: [String], _ query: [String: String]) async -> (status: Int, body: String?)
    /// What a song's service says of it beyond the card.
    struct Known: Sendable {
        var isrc: String?
        /// nil: the service doesn't say.
        var explicit: Bool?
    }

    /// What a code names: its Apple Music page, kept as if it had been pasted, and what that says of it (Android
    /// TideCodeItem).
    struct Item: Sendable, Equatable {
        var url: String
        var metadata: MusicLinkMetadata
    }

    /// A code couldn't be looked up: that says nothing about the code.
    struct Unreached: Error {}

    private struct Ground: Sendable {
        var storefront = "us"
        var enabled = false
    }

    private let lookups: IosTideCodes
    /// The region and the setting as they were when a look-up began: the shared code asks from any thread.
    private let ground: OSAllocatedUnfairLock<Ground>
    private let storefront: @MainActor () -> String
    private let enabled: @MainActor () -> Bool

    init(catalog: @escaping Catalog = TideCodes.liveCatalog,
         storefront: @escaping @MainActor () -> String = { ShareElsewhereServices.storefront },
         enabled: @escaping @MainActor () -> Bool = { OpenInSettings.shared.isServiceEnabled(.appleMusic) },
         track: @escaping @Sendable (_ songId: String) async -> Known? = { await TideCodes.appTrack($0) },
         timeout: Duration = .seconds(8)) {
        let ground = OSAllocatedUnfairLock(initialState: Ground())
        self.ground = ground
        self.storefront = storefront
        self.enabled = enabled
        // `@Sendable`: the shared code calls these from any thread, so none of them may belong to the main actor.
        lookups = IosTideCodes(
            get: { @Sendable path, query, done in
                nonisolated(unsafe) let done = done
                Task.detached {
                    let answer = await catalog(path, query)
                    _ = done(TideCatalogReply(status: Int32(answer.status), body: answer.body))
                }
            },
            storefront: { @Sendable in ground.withLock(\.storefront) },
            enabled: { @Sendable in KotlinBoolean(bool: ground.withLock(\.enabled)) },
            track: { @Sendable songId, done in
                nonisolated(unsafe) let done = done
                Task.detached {
                    let known = await track(songId)
                    _ = done(known.map {
                        TideTrack(number: nil, title: nil, artist: nil, album: nil, durationSec: nil, isrc: $0.isrc,
                                  explicit: $0.explicit.map(KotlinBoolean.init(bool:)))
                    })
                }
            },
            timeoutMs: timeout.components.seconds * 1000 + timeout.components.attoseconds / 1_000_000_000_000_000)
    }

    private func refresh() {
        let now = Ground(storefront: storefront(), enabled: enabled())
        ground.withLock { $0 = now }
    }

    /// A song's ID as the look-ups take it (Android MediaId).
    nonisolated static func songId(provider: String, id: String) -> String { "\(provider):\(id)" }

    func known(_ song: ShareSong) -> Int64? { lookups.known(song: song)?.int64Value }

    func code(for song: ShareSong) async -> Int64? {
        refresh()
        return try? await lookups.codeFor(song: song)?.int64Value
    }

    /// The Apple Music link of the song or album the code [id] names, kept as if it had been pasted; nil when it names
    /// none, no store has it, it couldn't be looked up, or Apple Music's links are off.
    func link(_ id: Int64) async -> String? {
        refresh()
        return try? await lookups.link(id: id)
    }

    /// The song or album the code [id] names; nil when no store has it, or Apple Music's links are off. Throws when it
    /// couldn't be looked up.
    func find(_ id: Int64) async throws -> Item? {
        refresh()
        let answer = try await lookups.find(id: id)
        if answer.unreached { throw Unreached() }
        guard let url = answer.link, let kind = OpenInLink.findFirst(url)?.kind, let data = answer.resource?.data(using: .utf8),
              let resource = try? JSONSerialization.jsonObject(with: data) as? AppleMusicJSON.Object,
              let metadata = MusicLinkMetadata.fromAppleMusicResource(kind, resource) else { return nil }
        return Item(url: url, metadata: metadata)
    }

    // MARK: The app's own

    /// The public catalogue with the developer token MusicKit signs with; nothing of the listener's is asked for.
    nonisolated static let liveCatalog: Catalog = { path, query in
        do {
            let data = try await NetworkShareElsewhereSearcher.appleData("/v1/catalog/" + path.joined(separator: "/"), query)
            return (200, String(decoding: data, as: UTF8.self))
        } catch {
            return (AppleMusicSource.httpStatus(of: error) ?? 0, nil)
        }
    }

    /// The song as the app has it: whether it is explicit when it is the one playing, its ISRC from the account in use.
    static func appTrack(_ songId: String) async -> Known? {
        guard let colon = songId.firstIndex(of: ":") else { return nil }
        let provider = String(songId[..<colon]), id = String(songId[songId.index(after: colon)...])
        let model = AppModel.shared
        let playing = model.player.currentTrack.flatMap { $0.provider == provider && $0.id == id ? $0 : nil }
        let isrc: String? = switch provider {
        case AppleMusicMapping.provider: await model.store.apple?.isrc(trackId: id)
        case SpotifyMapping.provider: await model.store.spotify?.isrc(trackId: id)
        default: nil
        }
        return Known(isrc: isrc, explicit: playing?.contentRating.map { $0 == .explicit })
    }
}
