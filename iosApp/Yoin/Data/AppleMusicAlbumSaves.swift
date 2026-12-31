import Foundation

/// What a library has of an album (Android AlbumInLibrary). [membership] speaks of the whole of it: an album only some
/// of whose songs are there is `.notAdded`. [songs]: the raw ids of those that are.
struct AlbumInLibrary: Equatable, Sendable {
    var membership: LibraryMembership
    var songs: Set<String> = []
}

/// Whole albums into the Apple Music library, one request each (Android AppleMusicWriteCoordinator.saveAlbum, YOI-242).
/// Apple's 202 only means accepted: the library is asked until it has every song Apple offers of the album. Nothing is
/// ever taken out: Apple's API only adds.
@MainActor
final class AppleMusicAlbumSaves {
    enum Failure: LocalizedError, Equatable {
        /// Apple can't put this album in a library.
        case notSavable
        /// Apple said yes, and the library still didn't have it at the end of the wait.
        case unconfirmed

        var errorDescription: String? { String(localized: "Couldn't save the album") }
    }

    /// The Apple Music calls it needs; each throws with the answer's HTTP status (`AppleMusicSource.httpStatus`).
    struct Calls {
        /// The library albums a catalog album stands behind.
        var libraryAlbumIds: @MainActor (_ catalogId: String) async throws -> [String]
        /// The raw ids of the songs the library has of one of its own albums.
        var libraryAlbumSongs: @MainActor (_ libraryId: String) async throws -> [String]
        /// The catalog album as Apple describes it, its songs with it; nil when the storefront doesn't have it.
        var catalogAlbum: @MainActor (_ catalogId: String) async throws -> AppleMusicJSON.Object?
        var add: @MainActor (_ catalogId: String) async throws -> Void
        var wait: @MainActor (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    }

    /// Longer than a song's: an unconfirmed song passes as pending, an unconfirmed album comes back.
    nonisolated static let confirmDelays: [Duration] = [.zero, .seconds(1), .seconds(2), .seconds(4), .seconds(8), .seconds(15)]

    private let calls: Calls
    /// The adds under way: a second one of the same album waits for the first.
    private var adds: [String: Task<LibraryMembership, Error>] = [:]
    /// Albums Apple accepted and the library hadn't all of by the end of the wait.
    private var unconfirmed: Set<String> = []
    /// How many songs make a catalog album whole ([songsToHave]).
    private var sizes: [String: Int] = [:]

    init(_ calls: Calls) { self.calls = calls }

    nonisolated static func isCatalogAlbum(_ rawId: String) -> Bool {
        !rawId.isEmpty && rawId.allSatisfy { $0.isASCII && $0.isNumber }
    }

    /// What the library has of [rawId] now.
    func inLibrary(_ rawId: String) async throws -> AlbumInLibrary {
        if AppleMusicMapping.isLibraryId(rawId) { return AlbumInLibrary(membership: .added) }
        guard Self.isCatalogAlbum(rawId) else { return AlbumInLibrary(membership: .unknown) }
        return try await read(rawId)
    }

    /// Puts the whole album in with one request, one that is partly there too. `.added`: the library has it, already or
    /// now. `.pending`: accepted, and the library couldn't be asked. One that hasn't come by the end of the wait is
    /// `Failure.unconfirmed`, and asked for again and still not there, Apple can't save it.
    func save(_ rawId: String) async throws -> LibraryMembership {
        if AppleMusicMapping.isLibraryId(rawId) { return .added }
        guard Self.isCatalogAlbum(rawId) else { throw Failure.notSavable }
        if let running = adds[rawId] { return try await running.value }
        let add = Task { try await saveNow(rawId) }
        adds[rawId] = add
        defer { adds[rawId] = nil }
        return try await add.value
    }

    private func saveNow(_ id: String) async throws -> LibraryMembership {
        if try await read(id).membership == .added { return .added }
        if unconfirmed.remove(id) != nil { throw Failure.notSavable }
        // What the wait below measures by; and an album the storefront doesn't have isn't sent.
        _ = try await songsToHave(id)
        do {
            try await calls.add(id)
        } catch where [400, 404].contains(AppleMusicSource.status(of: error)) {
            throw Failure.notSavable
        }
        return try await confirm(id)
    }

    private func confirm(_ id: String) async throws -> LibraryMembership {
        var answered = false
        for delay in Self.confirmDelays {
            if delay > .zero { try await calls.wait(delay) }
            let now = try? await read(id).membership
            if now == .added { return .added }
            answered = now != nil
        }
        // Apple accepted it, and can't be asked just now: no reason to call it lost.
        guard answered else { return .pending }
        unconfirmed.insert(id)
        throw Failure.unconfirmed
    }

    /// Its library album is there from the first song on, and Apple doesn't say whether it is whole, so its songs are
    /// counted against the catalog's.
    private func read(_ id: String) async throws -> AlbumInLibrary {
        let copies = try await calls.libraryAlbumIds(id)
        var songs: Set<String> = []
        for copy in copies { songs.formUnion(try await calls.libraryAlbumSongs(copy)) }
        guard !songs.isEmpty else { return AlbumInLibrary(membership: .notAdded) }
        let whole = songs.count >= (try await songsToHave(id))
        if whole { unconfirmed.remove(id) }
        return AlbumInLibrary(membership: whole ? .added : .notAdded, songs: songs)
    }

    /// The songs of a catalog album that can be in a library: those Apple lists but doesn't offer yet are left out, or
    /// an album with one of them could never be whole. Apple's own `trackCount` where the songs didn't all come along.
    private func songsToHave(_ id: String) async throws -> Int {
        if let known = sizes[id] { return known }
        guard let album = try await calls.catalogAlbum(id) else { throw Failure.notSavable }
        let listed = AppleMusicJSON.relatedNext(album, "tracks") == nil ? AppleMusicJSON.related(album, "tracks") ?? [] : []
        let songs = listed.filter { $0["type"] as? String == "songs" }
        guard !songs.isEmpty, songs.allSatisfy({ $0["attributes"] is AppleMusicJSON.Object }) else {
            guard let count = AppleMusicJSON.int(AppleMusicJSON.attributes(album), "trackCount") else {
                throw AppleMusicSource.RequestError(message: String(localized: "Unreadable answer"))
            }
            sizes[id] = count
            return count
        }
        let offered = Set(songs.compactMap(AppleMusicMapping.song).filter { !$0.catalogUnavailable }.map(\.rawId)).count
        // Songs still to come out change the count.
        if offered == songs.count { sizes[id] = offered }
        return offered
    }
}
