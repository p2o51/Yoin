import Foundation

/// Spotify's two search scopes and the next page of a catalog search (Android
/// LibraryViewModel searchSpotifySavedLibrary / loadMoreSearchResults).
extension LibraryStore {
    /// A saved-library search whose lists couldn't be read: not "No results" (the reason instead).
    struct LibraryReadFailed: LocalizedError {
        var message: String
        var errorDescription: String? { message }
    }

    /// The saved library: Library's own lists and every liked song (not only the first read's), once they are
    /// read. Nothing found while a list failed to read throws that list's failure.
    func spotifyLibrarySearch(_ term: String) async throws -> SpotifySource.SearchResults {
        await readSpotifyLibraryForSearch()
        return try spotifyLibraryResults(term)
    }

    /// With lists in memory or on disk but not all of them read, what they answer now, the reads going on
    /// behind it and the search running again when they land (audit 11-15 #69: the first library search waited
    /// for every page). Nil: nothing to answer from yet, or nothing left to read.
    func spotifyPartialLibrarySearch(_ term: String, _ spotify: SpotifySource,
                                     request: SearchRequest) async -> SpotifySource.SearchResults? {
        await restoreSpotifyListsFromDisk()
        let hasLocal = !(artists.isEmpty && albums.isEmpty && songs.isEmpty && playlists.isEmpty)
        let readsDone = ["albums", "artists", "playlists", "songs"].allSatisfy { phase($0) == .loaded }
            && spotifySongsNext == nil
        guard hasLocal, !readsDone else { return nil }
        let gen = generation
        Task { [weak self] in
            guard let self else { return }
            await self.readSpotifyLibraryForSearch()
            guard gen == self.generation, self.spotify === spotify else { return }
            self.refreshLibrarySearch(term, request: request)
        }
        return SpotifySource.filterLibrary(term, artists: artists, albums: albums, songs: songs, playlists: playlists)
    }

    /// Library's lists, then the rest of Liked Songs a read at a time; a failed read (the rate limit) stops.
    /// A page someone else is reading (an earlier search, Library's scroll) is waited for, not taken for the end.
    func readSpotifyLibraryForSearch() async {
        await loadLibrary(nil)
        await loadSongs()
        while spotifySongsNext != nil, songsMore != .none, !Task.isCancelled {
            let before = spotifySongsNext
            await loadMoreSongs()
            if songsMore == .failed || spotifySongsNext == before { break }
        }
    }

    /// [term] over the lists as they are; nothing found while a list failed throws its failure.
    func spotifyLibraryResults(_ term: String) throws -> SpotifySource.SearchResults {
        let r = SpotifySource.filterLibrary(term, artists: artists, albums: albums, songs: songs, playlists: playlists)
        let found = !(r.artists.isEmpty && r.albums.isEmpty && r.songs.isEmpty && r.playlists.isEmpty)
        if !found, let failed = ["albums", "artists", "playlists", "songs"].first(where: { phase($0) == .failed }) {
            throw LibraryReadFailed(message: failures[failed] ?? String(localized: "Couldn't load your library"))
        }
        if !found, songsMore == .failed {
            throw LibraryReadFailed(message: String(localized: "Couldn't load all of your liked songs"))
        }
        return r
    }

    /// How many rows of each kind a server is first asked for.
    static let serverSearchCounts: [SearchKind: Int] = [.artists: 20, .albums: 30, .songs: 40]
    /// The most rows of one kind a server is asked for.
    static let serverSearchCeiling = 500

    /// The kinds a server may hold more of: it gave as many as it was [asked] for.
    static func serverSearchMore(_ got: [SearchKind: Int], asked: [SearchKind: Int]) -> Set<SearchKind> {
        Set(got.filter { kind, n in n > 0 && n >= (asked[kind] ?? .max) && n < serverSearchCeiling }.keys)
    }

    /// What follows [kind]'s rows in the current search: a page being read, a failed read,
    /// more where the service has it, else nothing. Spotify's saved library is whole.
    func searchMore(_ kind: SearchKind) -> SongsMore {
        guard let hits = search, let request = searchRequest, request.query == hits.query, request.scope == hits.scope
        else { return .none }
        return searchPaging[kind] ?? (hits.more.contains(kind) ? .available : .none)
    }

    /// One kind's next rows, whether it goes on after them, and where.
    private struct SearchPage {
        var artists: [LibraryItem] = []
        var albums: [Album] = []
        var songs: [PlaylistEntry] = []
        var playlists: [LibraryItem] = []
        var next: Int?
    }

    private func searchPage(_ kind: SearchKind, of request: SearchRequest, from offset: Int) async throws -> SearchPage? {
        if let apple {
            let r = request.scope == .catalog
                ? try await apple.search(request.query, kinds: [kind], offset: offset)
                : try await apple.searchLibrary(request.query, kinds: [kind], offset: offset)
            return SearchPage(artists: r.artists, albums: r.albums, songs: r.songs, playlists: r.playlists, next: r.next[kind])
        }
        if let spotify {
            // Development Mode's page is ten.
            let r = try await spotify.search(request.query, kinds: [kind], offset: offset)
            return SearchPage(artists: r.artists, albums: r.albums, songs: r.songs, playlists: r.playlists,
                              next: r.more.contains(kind) ? offset + (r.counts[kind] ?? 0) : nil)
        }
        if let plex {
            // Asked again for the ones already shown too, as a Subsonic server is below.
            let asked = offset + PlexSource.searchPage
            let r = try await plex.search(request.query, limit: asked)
            var page = SearchPage(next: r.more.contains(kind) ? asked : nil)
            switch kind {
            case .artists: page.artists = r.artists
            case .albums: page.albums = r.albums
            case .songs: page.songs = r.songs
            case .playlists: break
            }
            return page
        }
        if let client {
            // search3 is asked again for twice the rows: those already shown drop out by id. The kinds not
            // wanted are asked for one row, since 0 isn't "none" on every server.
            let mapping = SubsonicMapping(client: client)
            let asked = min(offset * 2, Self.serverSearchCeiling)
            func count(_ k: SearchKind) -> Int32 { k == kind ? Int32(asked) : 1 }
            let r = try await client.search3(query: request.query, artistCount: count(.artists), albumCount: count(.albums),
                                             songCount: count(.songs))
            var page = SearchPage()
            var got = 0
            switch kind {
            case .artists: page.artists = r.artists.map(mapping.artistItem); got = r.artists.count
            case .albums: page.albums = r.albums.map(mapping.album); got = r.albums.count
            case .songs: page.songs = r.songs.enumerated().map { mapping.entry($1, index: $0) }; got = r.songs.count
            case .playlists: break
            }
            page.next = Self.serverSearchMore([kind: got], asked: [kind: asked]).isEmpty ? nil : asked
            return page
        }
        return nil
    }

    /// [kind]'s next page, appended to the rows shown. One read at a time; a new search drops it.
    func loadMoreSearch(_ kind: SearchKind) async {
        guard let hits = search, let request = searchRequest,
              searchMore(kind) == .available || searchMore(kind) == .failed else { return }
        let gen = generation
        searchPaging[kind] = .loading
        setFailureReport("searchMore:\(kind.rawValue)", error: nil)
        func current() -> Bool {
            gen == generation && searchRequest == request && search?.query == request.query && search?.scope == request.scope
        }
        do {
            let page = try await searchPage(kind, of: request, from: hits.offsets[kind] ?? 0)
            guard current(), let page, var shown = search else { return }
            switch kind {
            case .artists: shown.artists += page.artists.filter { a in !shown.artists.contains { $0.id == a.id } }
            case .albums: shown.albums += page.albums.filter { a in !shown.albums.contains { $0.id == a.id } }
            case .songs: shown.songs += page.songs.filter { s in !shown.songs.contains { $0.track.id == s.track.id } }
            case .playlists: shown.playlists += page.playlists.filter { p in !shown.playlists.contains { $0.id == p.id } }
            }
            if let next = page.next {
                shown.offsets[kind] = next
                shown.more.insert(kind)
            } else {
                shown.more.remove(kind)
            }
            search = shown
            searchPaging[kind] = nil
            setFailureReport("searchMore:\(kind.rawValue)", error: nil)
        } catch {
            guard current() else { return }
            // The rows stay; the foot's retry reads the same page again.
            searchPaging[kind] = .failed
            setFailureReport("searchMore:\(kind.rawValue)", error: error)
        }
    }
}
