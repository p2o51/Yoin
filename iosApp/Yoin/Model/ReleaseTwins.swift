import YoinShared

/// Explicit / clean twins on the artist page (owner 2026-11-27, SZA's "SOS Deluxe: LANA" twice on Apple Music):
/// one row for a release the service lists as an explicit and a clean album. The rule — which copies are twins
/// and which one is kept — is :shared's (`ExplicitTwins`, golden release-twins.json, Android
/// `explicitTwinsKept`): the edition the user rated a song of, else played more, else the explicit one.
enum ReleaseTwins {
    /// What the user did with one release in Yoin: plays of its songs, and whether one of them is rated.
    struct Engagement: Hashable, Sendable {
        var plays: Int
        var rated: Bool
    }

    /// Yoin has no explicit-content setting: the explicit edition is kept when the user played or rated neither
    /// (Apple Music's own choice for an unrestricted account; Android `ARTIST_PREFERS_CLEAN`).
    static let prefersClean = false

    /// Only a list holding an explicit and a clean release can have a pair: the rest skip the shared call.
    static func mayHaveTwins(_ albums: [Album]) -> Bool {
        albums.contains { $0.contentRating == .explicit } && albums.contains { $0.contentRating == .clean }
    }

    /// The indices of [albums] to list, in order, one per explicit / clean pair; [engagement] by album raw id.
    static func kept(_ albums: [Album], engagement: [String: Engagement] = [:],
                     preferClean: Bool = prefersClean) -> [Int] {
        guard mayHaveTwins(albums) else { return Array(albums.indices) }
        let releases = albums.map { a -> TwinCandidate in
            let e = engagement[a.id.rawId]
            return TwinCandidate(copy: AlbumLinkRules.copy(a), plays: Int32(e?.plays ?? 0), rated: e?.rated ?? false)
        }
        return YoinReleaseMarks.shared.collapseExplicitTwins(releases: releases, preferClean: preferClean)
            .map { Int($0.int32Value) }
    }

    static func collapse(_ albums: [Album], engagement: [String: Engagement] = [:],
                         preferClean: Bool = prefersClean) -> [Album] {
        kept(albums, engagement: engagement, preferClean: preferClean).map { albums[$0] }
    }

    /// Plays and rated songs per album raw id, from this account's [plays] in Yoin (Android
    /// `getAlbumEngagement`: a rating belongs to the album the play recorded).
    static func engagement(_ plays: [PlayEvent], rated: (PlayEvent) -> Bool) -> [String: Engagement] {
        var out: [String: Engagement] = [:]
        for p in plays {
            guard let album = p.albumId else { continue }
            var e = out[album] ?? Engagement(plays: 0, rated: false)
            e.plays += 1
            if !e.rated, rated(p) { e.rated = true }
            out[album] = e
        }
        return out
    }
}

extension AppModel {
    /// The releases an artist page lists and its Play queues: one per explicit / clean pair (:shared's
    /// ExplicitTwins, Android `explicitTwinsKept`), the edition the user rated a song of or played more in Yoin,
    /// else the explicit one. The mock artists have no pairs.
    func discography(_ page: ArtistPage) -> [Album] {
        let all = page.releases
        guard page.id.provider != "mock", ReleaseTwins.mayHaveTwins(all) else { return all }
        return ReleaseTwins.collapse(all, engagement: twinEngagement(all, provider: page.id.provider))
    }

    /// This account's plays and rated songs per release (Android getAlbumEngagement).
    private func twinEngagement(_ all: [Album], provider: String) -> [String: ReleaseTwins.Engagement] {
        guard store.isReal, store.provider == provider else { return [:] }
        let ids = Set(all.map(\.id.rawId))
        let plays = store.history.plays(scope: store.historyScope, provider: store.provider)
            .filter { $0.albumId.map(ids.contains) == true }
        let ratings = store.ratings
        return ReleaseTwins.engagement(plays) { ratings.rating(provider: $0.provider, songId: $0.songId) != nil }
    }
}
