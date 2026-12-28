import Foundation
import YoinShared

// Immutable Kotlin data classes (shared sync rows).
extension TrackRatingRow: @retroactive @unchecked Sendable {}
extension AlbumRatingRow: @retroactive @unchecked Sendable {}
extension SongNoteRow: @retroactive @unchecked Sendable {}
extension AlbumNoteRow: @retroactive @unchecked Sendable {}
extension AlbumTitleRow: @retroactive @unchecked Sendable {}
extension MemoryCopyRow: @retroactive @unchecked Sendable {}
extension SongAboutRow: @retroactive @unchecked Sendable {}
extension AlbumAboutEntryRow: @retroactive @unchecked Sendable {}
extension AlbumLinkRow: @retroactive @unchecked Sendable {}
extension SyncProfile: @retroactive @unchecked Sendable {}
extension LyricsTranslationRow: @retroactive @unchecked Sendable {}
extension LyricsCacheRow: @retroactive @unchecked Sendable {}

/// The iOS stores as cloud sync's `SyncDomain` (shared Kotlin,
/// `com.gpo.yoin.shared.sync.adapters.SyncDomain`): the shared adapters read
/// and write exactly the fields Android's adapters do, through here.
///
/// A local profile id is an account in the account list (Data/Profiles.swift):
/// each Subsonic account its own id (the one migrated from the single-server
/// build keeps `subsonicProfileId`, so what it synced stays matched), and
/// Apple Music `appleMusicProfileId`. The stores keep each Subsonic row under
/// the server + user it was written for (`AccountScope`) and show only the
/// account in use's, so a profile's reads and writes run inside
/// `AccountScope.reading` as that account. A Spotify account is its own profile
/// id too, its rows kept under "spotify|<user id>"; its sync identity is the
/// Spotify user (shared `AccountFingerprints.spotify`, as Android's
/// SpotifyIdentityResolver gives it), so the same user binds to the same cloud
/// scope on every device (Codex N08). An account edited to another server
/// under the same id changes the fingerprint, which pauses its binding
/// (Android's "Account changed": keep as before, or start fresh) while the old
/// server's rows stay on disk, out of sight, under their own scope.
///
/// Writes return true only once the store has them on disk (Codex C15).
///
/// The Kotlin coordinator calls in on the main dispatcher only.
final class SyncDomainBridge: NSObject, SyncDomain, @unchecked Sendable {
    static let subsonicProfileId = "ios-subsonic"
    static let appleMusicProfileId = "ios-applemusic"

    struct Accounts: Sendable {
        struct Subsonic: Sendable {
            var profileId: String
            var url: String
            var username: String
            /// `AccountScope`'s key for its rows (`Profile.subsonicScope`).
            var scope: String
        }

        struct Spotify: Sendable {
            var profileId: String
            /// The Spotify user id (`/v1/me` id): the account's sync identity.
            var userId: String
            var displayName: String
            /// When the account was added (Android Profile.createdAt).
            var createdAt: Int64
            /// False when its sign-in can't be read on this device (sync asks to reconnect).
            var credentialsReadable: Bool = true

            /// `AccountScope`'s key for its rows.
            var scope: String { AccountScope.spotifyScope(userId: userId) }
        }

        struct Plex: Sendable {
            var profileId: String
            var serverId: String
            var userId: String
            var displayName: String
            var createdAt: Int64
            var credentialsReadable: Bool = true

            /// `AccountScope`'s key for its rows.
            var scope: String { PlexSource.scope(serverId: serverId, userId: userId) }
        }

        var subsonic: [Subsonic]
        var appleMusic: Bool
        var storefront: String?
        var spotify: [Spotify] = []
        var plex: [Plex] = []
    }

    private let accounts: @MainActor () -> Accounts
    /// The notes, ratings and album records it reads and writes (tests pass their own).
    private let notesStore: @MainActor () -> NotesStore
    private let ratingsStore: @MainActor () -> LocalRatings
    private let albumStore: @MainActor () -> AlbumMemoryStore
    private let albumNotesStore: @MainActor () -> AlbumNotesStore
    private let albumAboutStore: @MainActor () -> AlbumAboutStore
    private let albumLinkStore: @MainActor () -> AlbumLinkStore

    init(accounts: @escaping @MainActor () -> Accounts,
         notes: @escaping @MainActor () -> NotesStore = { NotesStore.shared },
         ratings: @escaping @MainActor () -> LocalRatings = { LocalRatings.shared },
         albums: @escaping @MainActor () -> AlbumMemoryStore = { AlbumMemoryStore.shared },
         albumNotes: @escaping @MainActor () -> AlbumNotesStore = { AlbumNotesStore.shared },
         albumAbouts: @escaping @MainActor () -> AlbumAboutStore = { AlbumAboutStore.shared },
         albumLinks: @escaping @MainActor () -> AlbumLinkStore = { AlbumLinkStore.shared }) {
        self.accounts = accounts
        notesStore = notes
        ratingsStore = ratings
        albumStore = albums
        albumNotesStore = albumNotes
        albumAboutStore = albumAbouts
        albumLinkStore = albumLinks
    }

    /// The provider of [profileId]'s account; nil when it isn't on this device.
    @MainActor
    private func provider(of profileId: String) -> String? {
        if profileId == Self.appleMusicProfileId { return AppleMusicMapping.provider }
        if spotifyAccount(profileId) != nil { return AccountScope.spotifyProvider }
        if plexAccount(profileId) != nil { return PlexSource.provider }
        return subsonicAccount(profileId) == nil ? nil : AccountScope.subsonicProvider
    }

    @MainActor
    private func subsonicAccount(_ profileId: String) -> Accounts.Subsonic? {
        accounts().subsonic.first { $0.profileId == profileId }
    }

    @MainActor
    private func spotifyAccount(_ profileId: String) -> Accounts.Spotify? {
        accounts().spotify.first { $0.profileId == profileId }
    }

    @MainActor
    private func plexAccount(_ profileId: String) -> Accounts.Plex? {
        accounts().plex.first { $0.profileId == profileId }
    }

    /// The account a row of [provider] under [scope] belongs to (a note carries both).
    @MainActor
    private func profileId(provider: String, scope: String?) -> String? {
        switch provider {
        case AccountScope.subsonicProvider:
            guard let scope else { return nil }
            return accounts().subsonic.first { $0.scope == scope }?.profileId
        case AppleMusicMapping.provider: return Self.appleMusicProfileId
        case AccountScope.spotifyProvider:
            guard let scope else { return nil }
            return accounts().spotify.first { $0.scope == scope }?.profileId
        case PlexSource.provider:
            guard let scope else { return nil }
            return accounts().plex.first { $0.scope == scope }?.profileId
        default: return nil
        }
    }

    /// [body] as [profileId]'s account: the stores read and write its rows, whichever account is in use.
    @MainActor
    private func reading<T>(_ profileId: String, _ body: () -> T) -> T {
        // A profile that can't be resolved here (gone, or its sign-in unreadable) never borrows the account in
        // use: its rows go to (and are read from) a scope no account has, instead of landing in another's.
        let known = profileId == Self.appleMusicProfileId || subsonicAccount(profileId) != nil
            || spotifyAccount(profileId) != nil || plexAccount(profileId) != nil
        let nowhere = known ? nil : "unresolved|\(profileId)"
        return AccountScope.shared.reading(asSubsonic: subsonicAccount(profileId)?.scope ?? nowhere,
                                           asSpotify: spotifyAccount(profileId)?.scope ?? nowhere,
                                           asPlex: plexAccount(profileId)?.scope ?? nowhere, body)
    }

    /// Kotlin calls in on the main thread (Dispatchers.Main); Kotlin values aren't Sendable, so the
    /// result is carried out of the isolated closure by hand.
    private func main<T>(_ body: @MainActor () -> T) -> T {
        nonisolated(unsafe) var out: T?
        MainActor.assumeIsolated { out = body() }
        return out!
    }

    /// When this device first saw the profile (Android's Profile.createdAt), kept in UserDefaults.
    private static func createdAt(_ id: String) -> Int64 {
        let key = "syncProfileCreatedAt.\(id)"
        if let v = UserDefaults.standard.object(forKey: key) as? NSNumber { return v.int64Value }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        UserDefaults.standard.set(NSNumber(value: now), forKey: key)
        return now
    }

    // MARK: Profiles

    func profiles() -> [SyncProfile] {
        main {
            let a = accounts()
            var out: [SyncProfile] = []
            for s in a.subsonic {
                out.append(SyncProfile(id: s.profileId, provider: "subsonic", displayName: s.username,
                                       createdAt: Self.createdAt(s.profileId), credentialsReadable: true,
                                       subsonicServerUrl: s.url, subsonicUsername: s.username, spotifyUserId: nil,
                                       storefront: nil, plexServerId: nil, plexUserId: nil))
            }
            if a.appleMusic {
                out.append(SyncProfile(id: Self.appleMusicProfileId, provider: AppleMusicMapping.provider,
                                       displayName: "Apple Music", createdAt: Self.createdAt(Self.appleMusicProfileId),
                                       credentialsReadable: true, subsonicServerUrl: nil, subsonicUsername: nil,
                                       spotifyUserId: nil, storefront: a.storefront, plexServerId: nil,
                                       plexUserId: nil))
            }
            // Android's descriptor for a Spotify profile: its name, no hint, no storefront.
            for s in a.spotify {
                out.append(SyncProfile(id: s.profileId, provider: AccountScope.spotifyProvider,
                                       displayName: s.displayName, createdAt: s.createdAt,
                                       credentialsReadable: s.credentialsReadable, subsonicServerUrl: nil,
                                       subsonicUsername: nil, spotifyUserId: s.userId, storefront: nil,
                                       plexServerId: nil, plexUserId: nil))
            }
            for p in a.plex {
                out.append(SyncProfile(id: p.profileId, provider: PlexSource.provider, displayName: p.displayName,
                                       createdAt: p.createdAt, credentialsReadable: p.credentialsReadable,
                                       subsonicServerUrl: nil, subsonicUsername: nil, spotifyUserId: nil,
                                       storefront: nil, plexServerId: p.serverId, plexUserId: p.userId))
            }
            return out
        }
    }

    // MARK: Track ratings

    func trackRatings(profileId: String) -> [TrackRatingRow] {
        main {
            guard let provider = self.provider(of: profileId) else { return [] }
            let store = ratingsStore()
            // Cleared rows go too (rating nil → the wire's bare `rating: 0`).
            return reading(profileId) { store.ratings.keys.compactMap { key in
                guard let p = LocalRatings.parts(of: key), p.provider == provider else { return nil }
                return TrackRatingRow(provider: p.provider, songId: p.songId,
                                      rating: store.rating(key: key).map { KotlinDouble(value: $0) },
                                      updatedAt: store.updatedAt[key] ?? 0)
            } }
        }
    }

    func trackRating(profileId: String, provider: String, songId: String) -> TrackRatingRow? {
        main {
            let store = ratingsStore()
            let key = LocalRatings.key(provider: provider, songId: songId)
            guard self.provider(of: profileId) == provider else { return nil }
            return reading(profileId) {
                guard store.hasRow(key: key) else { return nil }
                return TrackRatingRow(provider: provider, songId: songId,
                                      rating: store.rating(key: key).map { KotlinDouble(value: $0) },
                                      updatedAt: store.updatedAt[key] ?? 0)
            }
        }
    }

    // Writes: true only once on disk (the stores change nothing otherwise), so sync retries a failure.

    func putTrackRating(profileId: String, row: TrackRatingRow) -> Bool {
        main {
            reading(profileId) {
                ratingsStore().syncPut(row.rating?.doubleValue, provider: row.provider, songId: row.songId,
                                            updatedAt: row.updatedAt)
            }
        }
    }

    func deleteTrackRating(profileId: String, provider: String, songId: String) -> Bool {
        main { reading(profileId) { ratingsStore().syncRemove(provider: provider, songId: songId) } }
    }

    // MARK: Album rating + review

    private static func row(_ r: AlbumMemoryStore.AlbumRecord) -> AlbumRatingRow {
        AlbumRatingRow(provider: r.provider, albumId: r.albumId, rating: r.rating, review: r.review,
                       reviewUpdatedAt: r.reviewUpdatedAt.map { KotlinLong(value: $0) }, updatedAt: r.updatedAt)
    }

    func albumRatings(profileId: String) -> [AlbumRatingRow] {
        main {
            guard let provider = self.provider(of: profileId) else { return [] }
            return reading(profileId) { albumStore().albums.values.filter { $0.provider == provider }.map(Self.row) }
        }
    }

    func albumRating(profileId: String, provider: String, albumId: String) -> AlbumRatingRow? {
        main {
            guard self.provider(of: profileId) == provider else { return nil }
            return reading(profileId) { albumStore().album(provider: provider, albumId: albumId).map(Self.row) }
        }
    }

    func putAlbumRating(profileId: String, row: AlbumRatingRow) -> Bool {
        main {
            reading(profileId) {
                albumStore().putAlbum(.init(provider: row.provider, albumId: row.albumId, rating: row.rating,
                                                       review: row.review, reviewUpdatedAt: row.reviewUpdatedAt?.int64Value,
                                                       updatedAt: row.updatedAt))
            }
        }
    }

    func deleteAlbumRating(profileId: String, provider: String, albumId: String) -> Bool {
        main { reading(profileId) { albumStore().removeAlbum(provider: provider, albumId: albumId) } }
    }

    // MARK: Notes

    @MainActor
    private func row(_ n: SongNote) -> SongNoteRow? {
        guard let profile = profileId(provider: n.provider, scope: n.scope) else { return nil }
        return SongNoteRow(id: n.id, profileId: profile, trackId: n.trackId, provider: n.provider, content: n.content,
                           createdAt: n.createdAt, updatedAt: n.updatedAt, title: n.title, artist: n.artist,
                           positionMs: n.positionMs.map { KotlinLong(value: $0) })
    }

    func notes(profileId: String) -> [SongNoteRow] {
        main { reading(profileId) { notesStore().notes.compactMap { self.row($0) }.filter { $0.profileId == profileId } } }
    }

    /// Whichever account holds it (the adapter checks the owner), not just the one in use (Codex #4).
    func note(id: String) -> SongNoteRow? {
        main { notesStore().syncNote(id: id).flatMap { self.row($0) } }
    }

    func putNote(row: SongNoteRow) -> Bool {
        main {
            // Written under the row's account (syncPut stamps the scope in use).
            reading(row.profileId) {
                notesStore().syncPut(SongNote(id: row.id, provider: row.provider, trackId: row.trackId,
                                                   content: row.content, createdAt: row.createdAt,
                                                   updatedAt: row.updatedAt, title: row.title, artist: row.artist,
                                                   positionMs: row.positionMs?.int64Value))
            }
        }
    }

    func deleteNote(id: String, profileId: String) -> Bool {
        main {
            guard let n = notesStore().syncNote(id: id),
                  self.profileId(provider: n.provider, scope: n.scope) == profileId else { return true }
            // Removed from its own account's notes, whichever account is in use.
            return reading(profileId) { notesStore().syncRemove(id: id) }
        }
    }

    // MARK: Album notes (Android album_notes, `album_note`)

    @MainActor
    private func row(_ n: AlbumNote) -> AlbumNoteRow? {
        guard let profile = profileId(provider: n.provider, scope: n.scope) else { return nil }
        return AlbumNoteRow(id: n.id, profileId: profile, albumId: n.albumId, provider: n.provider, content: n.content,
                            createdAt: n.createdAt, updatedAt: n.updatedAt, albumName: n.albumName, artist: n.artist)
    }

    func albumNotes(profileId: String) -> [AlbumNoteRow] {
        main {
            albumNotesStore().everyAccount.compactMap { self.row($0) }.filter { $0.profileId == profileId }
        }
    }

    /// Whichever account holds it (the adapter checks the owner), as for song notes.
    func albumNote(id: String) -> AlbumNoteRow? {
        main { albumNotesStore().syncNote(id: id).flatMap { self.row($0) } }
    }

    func putAlbumNote(row: AlbumNoteRow) -> Bool {
        main {
            // Written under the row's account (syncPut stamps the scope in use).
            reading(row.profileId) {
                albumNotesStore().syncPut(AlbumNote(id: row.id, provider: row.provider, albumId: row.albumId,
                                                    content: row.content, createdAt: row.createdAt,
                                                    updatedAt: row.updatedAt, albumName: row.albumName,
                                                    artist: row.artist))
            }
        }
    }

    func deleteAlbumNote(id: String, profileId: String) -> Bool {
        main {
            guard let n = albumNotesStore().syncNote(id: id),
                  self.profileId(provider: n.provider, scope: n.scope) == profileId else { return true }
            return reading(profileId) { albumNotesStore().syncRemove(id: id) }
        }
    }

    // MARK: Album titles

    func albumTitles(profileId: String) -> [AlbumTitleRow] {
        main {
            guard let provider = self.provider(of: profileId) else { return [] }
            return reading(profileId) {
                albumStore().titles.values.filter { $0.provider == provider }
                    .map { AlbumTitleRow(provider: $0.provider, albumId: $0.albumId, title: $0.title, updatedAt: $0.updatedAt) }
            }
        }
    }

    func albumTitle(profileId: String, provider: String, albumId: String) -> AlbumTitleRow? {
        main {
            guard self.provider(of: profileId) == provider,
                  let t = reading(profileId, { albumStore().title(provider: provider, albumId: albumId) })
            else { return nil }
            return AlbumTitleRow(provider: t.provider, albumId: t.albumId, title: t.title, updatedAt: t.updatedAt)
        }
    }

    func putAlbumTitle(profileId: String, row: AlbumTitleRow) -> Bool {
        main {
            reading(profileId) {
                albumStore().putTitle(.init(provider: row.provider, albumId: row.albumId, title: row.title,
                                                       updatedAt: row.updatedAt))
            }
        }
    }

    func deleteAlbumTitle(profileId: String, provider: String, albumId: String) -> Bool {
        main { reading(profileId) { albumStore().removeTitle(provider: provider, albumId: albumId) } }
    }

    // MARK: Album links (Android album_links, `album_link`)

    private static func row(_ r: AlbumLinkRecord) -> AlbumLinkRow {
        AlbumLinkRow(provider: r.provider, albumIdA: r.albumIdA, albumIdB: r.albumIdB, state: r.state, updatedAt: r.updatedAt)
    }

    func albumLinks(profileId: String) -> [AlbumLinkRow] {
        main {
            guard let provider = self.provider(of: profileId) else { return [] }
            return reading(profileId) { albumLinkStore().syncRows(provider: provider).map(Self.row) }
        }
    }

    func albumLink(profileId: String, provider: String, albumIdA: String, albumIdB: String) -> AlbumLinkRow? {
        main {
            guard self.provider(of: profileId) == provider else { return nil }
            return reading(profileId) {
                albumLinkStore().syncRow(provider: provider, albumIdA: albumIdA, albumIdB: albumIdB).map(Self.row)
            }
        }
    }

    func putAlbumLink(profileId: String, row: AlbumLinkRow) -> Bool {
        main {
            reading(profileId) {
                albumLinkStore().syncPut(AlbumLinkRecord(provider: row.provider, albumIdA: row.albumIdA,
                                                         albumIdB: row.albumIdB, state: row.state,
                                                         updatedAt: row.updatedAt))
            }
        }
    }

    // MARK: Memory copy / AI title

    private static func row(_ m: AlbumMemoryStore.MemoryCopy) -> MemoryCopyRow {
        MemoryCopyRow(provider: m.provider, entityType: m.entityType, entityId: m.entityId, copyText: m.copy,
                      promptHash: m.promptHash, generatedAt: m.generatedAt, title: m.title,
                      titlePromptHash: m.titlePromptHash)
    }

    func memoryCopies(profileId: String) -> [MemoryCopyRow] {
        main {
            guard let provider = self.provider(of: profileId) else { return [] }
            return reading(profileId) { albumStore().memories.values.filter { $0.provider == provider }.map(Self.row) }
        }
    }

    func memoryCopy(profileId: String, provider: String, entityType: String, entityId: String) -> MemoryCopyRow? {
        main {
            guard self.provider(of: profileId) == provider else { return nil }
            return reading(profileId) {
                albumStore().memory(provider: provider, entityType: entityType, entityId: entityId).map(Self.row)
            }
        }
    }

    func putMemoryCopy(profileId: String, row: MemoryCopyRow) -> Bool {
        main {
            reading(profileId) {
                albumStore().putMemory(.init(provider: row.provider, entityType: row.entityType,
                                                        entityId: row.entityId, copy: row.copyText,
                                                        promptHash: row.promptHash, generatedAt: row.generatedAt,
                                                        title: row.title, titlePromptHash: row.titlePromptHash))
            }
        }
    }

    // MARK: About / Ask (Data/About/SongAboutStore, the Gemini page's cache)

    /// Android normalizeTargetLanguage: rows sync per language; this device applies its own.
    func aboutLanguage() -> String {
        main { () -> String in GeminiSettings.normalizeLanguage(GeminiSettings.shared.targetLanguage) }
    }

    private static func row(_ e: SongAboutStore.Entry) -> SongAboutRow {
        SongAboutRow(titleKey: e.titleKey, artistKey: e.artistKey, albumKey: e.albumKey, titleDisplay: e.titleDisplay,
                     artistDisplay: e.artistDisplay, albumDisplay: e.albumDisplay, kind: e.kind, entryKey: e.entryKey,
                     promptText: e.promptText, titleText: e.titleText, answerText: e.answerText,
                     createdAt: e.createdAt, updatedAt: e.updatedAt)
    }

    /// Rows in this language, plus the listener's own entries (filed under "*", any language, as
    /// on Android; the shared adapter stamps them so). Unstamped rows from before stay out of sync
    /// rather than be published under a language they may not be in (Codex C17).
    private static func current(_ e: SongAboutStore.Entry, _ language: String) -> Bool {
        e.kind == SongAboutStore.Kind.own || e.language == language
    }

    func songAbouts() -> [SongAboutRow] {
        main {
            let language = GeminiSettings.normalizeLanguage(GeminiSettings.shared.targetLanguage)
            return SongAboutStore.shared.all.filter { Self.current($0, language) }.map(Self.row)
        }
    }

    func songAbout(titleKey: String, artistKey: String, albumKey: String, kind: String, entryKey: String) -> SongAboutRow? {
        main {
            let language = GeminiSettings.normalizeLanguage(GeminiSettings.shared.targetLanguage)
            return SongAboutStore.shared.all.first {
                $0.titleKey == titleKey && $0.artistKey == artistKey && $0.albumKey == albumKey &&
                    $0.kind == kind && $0.entryKey == entryKey && Self.current($0, language)
            }.map(Self.row)
        }
    }

    /// The shared adapter applies a record only when its language is this device's (`aboutLanguage`), so
    /// the row is stamped with it; an own entry is the listener's, shown in every language.
    func putSongAbout(row: SongAboutRow) -> Bool {
        main {
            let language = row.kind == SongAboutStore.Kind.own ? SongAboutStore.anyLanguage
                : GeminiSettings.normalizeLanguage(GeminiSettings.shared.targetLanguage)
            return SongAboutStore.shared.syncUpsert(.init(titleKey: row.titleKey, artistKey: row.artistKey,
                                                          albumKey: row.albumKey, titleDisplay: row.titleDisplay,
                                                          artistDisplay: row.artistDisplay, albumDisplay: row.albumDisplay,
                                                          kind: row.kind, entryKey: row.entryKey,
                                                          promptText: row.promptText, titleText: row.titleText,
                                                          answerText: row.answerText, createdAt: row.createdAt,
                                                          updatedAt: row.updatedAt, language: language))
        }
    }

    func songAboutEntryCount() -> Int32 {
        main { Int32(SongAboutStore.shared.all.count) }
    }

    // MARK: Album About (Data/About/AlbumAboutStore, the scrapbook's credits and About card)

    private static func row(_ e: AlbumAboutStore.Entry) -> AlbumAboutEntryRow {
        AlbumAboutEntryRow(provider: e.provider, albumId: e.albumId, albumDisplay: e.albumDisplay,
                           artistDisplay: e.artistDisplay, kind: e.kind, entryKey: e.entryKey,
                           promptText: e.promptText, titleText: e.titleText, answerText: e.answerText,
                           createdAt: e.createdAt, updatedAt: e.updatedAt)
    }

    /// The rows in this device's language (Android's table holds only those: it is cleared on a switch; iOS
    /// keeps each language's rows and shows and syncs the current one's).
    func albumAbouts() -> [AlbumAboutEntryRow] {
        main {
            let store = albumAboutStore()
            let language = store.language()
            return store.all.filter { $0.language == language }.map(Self.row)
        }
    }

    func albumAbout(provider: String, albumId: String, kind: String, entryKey: String) -> AlbumAboutEntryRow? {
        main {
            let store = albumAboutStore()
            let language = store.language()
            return store.all.first {
                $0.provider == provider && $0.albumId == albumId && $0.kind == kind && $0.entryKey == entryKey &&
                    $0.language == language
            }.map(Self.row)
        }
    }

    /// The shared adapter applies a record only in this device's language (`aboutLanguage`): the row is filed so.
    func putAlbumAbout(row: AlbumAboutEntryRow) -> Bool {
        main {
            let store = albumAboutStore()
            let language = store.language()
            return store.syncUpsert(.init(provider: row.provider, albumId: row.albumId,
                                                           albumDisplay: row.albumDisplay,
                                                           artistDisplay: row.artistDisplay, kind: row.kind,
                                                           entryKey: row.entryKey, promptText: row.promptText,
                                                           titleText: row.titleText, answerText: row.answerText,
                                                           createdAt: row.createdAt, updatedAt: row.updatedAt,
                                                           language: language))
        }
    }

    func albumAboutEntryCount() -> Int32 {
        main { Int32(albumAboutStore().all.count) }
    }

    // MARK: Settings (Android `setting`: translation_language and spotify_client_id)

    func putTranslationLanguage(language: String) -> Bool {
        main { GeminiSettings.shared.syncSetLanguage(language) }
    }

    /// The Client ID set in Settings › Spotify (not the dev build's seed: that is no setting).
    func spotifyClientId() -> String? {
        main { UserDefaults.standard.string(forKey: SpotifyConfig.clientIdKey) }
    }

    func spotifyProfileCount() -> Int32 {
        main { Int32(AppModel.shared.profiles.profiles.filter { $0.service == .spotify }.count) }
    }

    func putSpotifyClientId(clientId: String) -> Bool {
        main {
            SpotifyConfig.setClientId(clientId)
            return true
        }
    }

    // MARK: Lyric translations (Data/Lyrics LyricsUserStore, Android lyrics_translation_cache)

    private static func row(_ r: LyricsUserStore.TranslationRow) -> LyricsTranslationRow {
        LyricsTranslationRow(trackProvider: r.trackProvider, trackRawId: r.trackRawId, sourceHash: r.sourceHash,
                             targetLanguage: r.targetLanguage, model: r.model, translationsJson: r.translationsJson,
                             cachedAt: r.cachedAt)
    }

    func paidLyricsTranslations() -> [LyricsTranslationRow] {
        main { LyricsUserStore.shared.paidTranslations.map(Self.row) }
    }

    func lyricsTranslation(trackProvider: String, trackRawId: String, sourceHash: String, targetLanguage: String,
                           model: String) -> LyricsTranslationRow? {
        main {
            LyricsUserStore.shared.translation(trackProvider: trackProvider, trackRawId: trackRawId,
                                               sourceHash: sourceHash, targetLanguage: targetLanguage,
                                               model: model).map(Self.row)
        }
    }

    func insertLyricsTranslationIfAbsent(row: LyricsTranslationRow) -> Bool {
        main {
            LyricsUserStore.shared.syncInsertIfAbsent(.init(trackProvider: row.trackProvider, trackRawId: row.trackRawId,
                                                            sourceHash: row.sourceHash,
                                                            targetLanguage: row.targetLanguage, model: row.model,
                                                            translationsJson: row.translationsJson,
                                                            cachedAt: row.cachedAt))
        }
    }

    func deleteLyricsTranslation(trackProvider: String, trackRawId: String, sourceHash: String,
                                 targetLanguage: String, model: String) -> Bool {
        main {
            LyricsUserStore.shared.syncRemoveTranslation(
                key: LyricsUserStore.rowKey(trackProvider, trackRawId, sourceHash, targetLanguage, model))
        }
    }

    func lyricsCache(trackProvider: String, trackRawId: String) -> LyricsCacheRow? {
        main {
            LyricsUserStore.shared.cachedLyrics(LocalRatings.key(provider: trackProvider, songId: trackRawId)).map {
                LyricsCacheRow(trackProvider: trackProvider, trackRawId: trackRawId, lyricsProvider: $0.lyricsProvider,
                               lyricsProviderSongId: $0.lyricsProviderSongId, lrc: $0.lrc, cachedAt: $0.cachedAt)
            }
        }
    }

    func writeLyricsCache(row: LyricsCacheRow) -> Bool {
        main {
            LyricsUserStore.shared.syncWriteLyrics(
                .init(lyricsProvider: row.lyricsProvider, lyricsProviderSongId: row.lyricsProviderSongId, lrc: row.lrc,
                      cachedAt: row.cachedAt),
                for: LocalRatings.key(provider: row.trackProvider, songId: row.trackRawId))
        }
    }

    // MARK: Home layout

    /// The Home layout scope of [profileId]'s account (LibraryStore.homeScope: provider|account), or nil when
    /// that account isn't signed in on this device.
    @MainActor
    private func homeScope(of profileId: String) -> String? {
        if profileId == Self.appleMusicProfileId {
            return accounts().appleMusic ? "\(AppleMusicMapping.provider)|\(AppleMusicMapping.provider)" : nil
        }
        if let s = spotifyAccount(profileId) { return "\(AccountScope.spotifyProvider)|\(s.scope)" }
        if let p = plexAccount(profileId) { return "\(PlexSource.provider)|\(p.scope)" }
        return subsonicAccount(profileId).map { "subsonic|\($0.scope)" }
    }

    func homeLayout(profileId: String) -> HomeLayoutRow? {
        main {
            guard let scope = homeScope(of: profileId), let e = HomeLayoutStore.shared.synced(scope) else { return nil }
            return HomeLayoutRow(sectionsJson: e.json, updatedAt: e.updatedAt)
        }
    }

    func putHomeLayout(profileId: String, row: HomeLayoutRow) -> Bool {
        let json = row.sectionsJson, updatedAt = row.updatedAt
        return main {
            guard let scope = homeScope(of: profileId) else { return false }
            return HomeLayoutStore.shared.applySynced(json: json, updatedAt: updatedAt, scope: scope)
        }
    }

    func deleteHomeLayout(profileId: String) -> Bool {
        main {
            guard let scope = homeScope(of: profileId) else { return false }
            return HomeLayoutStore.shared.clearSynced(scope)
        }
    }
}
