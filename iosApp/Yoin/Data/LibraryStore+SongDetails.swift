import Foundation
import YoinShared

extension LibraryStore {
    /// What the account in use knows of [ids], as the queue takes its songs. `asked`: the ids it gave an answer for, a song
    /// it doesn't have included; the others couldn't be asked about now.
    func songDetails(_ ids: [String]) async -> (known: [String: PlayableTrack], asked: Set<String>) {
        let account = generation
        var entries: [String: PlaylistEntry] = [:]
        var asked = Set<String>()
        func each(_ read: (String) async throws -> PlaylistEntry?) async {
            for id in ids {
                do {
                    entries[id] = try await read(id)
                    asked.insert(id)
                } catch {
                    // Told to wait, or no network: the rest would fail too.
                    return
                }
                guard account == generation else { return }
            }
        }
        if let apple {
            for part in [ids.filter { !AppleMusicMapping.isLibraryId($0) }, ids.filter(AppleMusicMapping.isLibraryId)] where !part.isEmpty {
                guard let found = try? await apple.songEntries(part) else { continue }
                entries.merge(found) { a, _ in a }
                asked.formUnion(part)
            }
        } else if let spotify {
            await each { try await spotify.track($0) }
        } else if let plex {
            await each { id in try await plex.track(id).map { plex.mapping.entry($0) } }
        } else if let client, let mapping {
            await each { id in try await client.getSong(id: id).map { mapping.entry($0) } }
        }
        guard account == generation else { return ([:], []) }
        return (entries.compactMapValues(playable), asked)
    }

    /// The rows kept of these songs (plays, recent activity, notes) get what they lack; what a row has is never changed.
    func fillRecords(_ known: [String: PlayableTrack], scope: String, provider: String) {
        history.fill(scope: scope, provider: provider, with: known)
        notes.fillNames(provider: provider, with: known)
    }

    /// How many songs without an artist a launch asks about: those of Apple Music go in one request.
    nonisolated static func namelessLimit(_ provider: String) -> Int { provider == AppleMusicMapping.provider ? 100 : 10 }

    /// Songs played from the Inbox before 0.6.5 (59) were kept without their artist, album and cover: each launch looks up
    /// the latest of them, until none is left that the account knows.
    func fillNamelessRecords() async {
        guard isReal else { return }
        let account = generation, scope = historyScope, provider = provider
        await history.loaded()
        guard account == generation else { return }
        var seen = Set<String>()
        let ids = (history.namelessSongs(scope: scope, provider: provider) + notes.namelessSongs(provider: provider))
            .filter { seen.insert($0).inserted && !namelessAsked.contains("\(scope)|\($0)") }
            .prefix(Self.namelessLimit(provider))
        guard !ids.isEmpty else { return }
        namelessAsked.formUnion(ids.map { "\(scope)|\($0)" })
        let answer = await songDetails(Array(ids))
        namelessAsked.subtract(ids.filter { !answer.asked.contains($0) }.map { "\(scope)|\($0)" })
        guard account == generation, !answer.known.isEmpty else { return }
        fillRecords(answer.known, scope: scope, provider: provider)
    }
}
