import SwiftUI
import YoinShared

/// What a pull to the start does with a playlist, in the account in use (Android InboxPlaylistAdd).
enum InboxPlaylistAdd: Hashable, Sendable {
    /// The account is on its link's own service: the playlist itself is saved there, its songs known or not.
    case original
    /// Every song was found: it goes into the Library as it is.
    case whole
    /// Some weren't, or not yet: its songs open.
    case review

    static func of(_ entry: InboxEntry, provider: String?, match: InboxPlaylistMatch?, savable: Bool) -> InboxPlaylistAdd? {
        guard let provider, entry.kind == .playlist else { return nil }
        if savable, entry.originalPlaylist(on: provider) != nil { return .original }
        // Plex playlists are only read.
        guard entry.keepsSongs, provider != PlexSource.provider else { return nil }
        return match?.addsWhole == true ? .whole : .review
    }
}

/// The page a piece opens at a tap; none: it opens as a card on the wall (Android InboxPage).
enum InboxPage: Hashable, Sendable {
    /// The picture itself: the songs found in it, its words.
    case picture
    /// The songs Yoin keeps beside the entry: a list from text, a playlist read from its link, a share of several.
    case songs
    /// Yoin's own page of an album, a playlist or an artist, in the account in use.
    case detail(InboxKind, provider: String, rawId: String)

    /// The page [item] opens, when that can be told now and nothing else happens on the way: no search, no other
    /// account taken into use, nothing outside Yoin. A song has none.
    static func of(_ item: InboxItem, activeId: String?, activeProvider: String?, original: InboxOriginal?, picture: Bool) -> InboxPage? {
        let entry = item.entry
        if picture { return .picture }
        if let original { return original.tracks.count > 1 ? .songs : nil }
        if entry.pending || entry.kind == .song || entry.kind == .image { return nil }
        // A share that hasn't answered yet has no songs to list.
        if entry.fromNavidromeShare { return nil }
        if entry.keepsSongs { return .songs }
        if let activeId, let match = item.matches[activeId], let found = match.found {
            return .detail(entry.kind, provider: match.provider, rawId: found.mediaId)
        }
        if let activeProvider, let id = entry.linkedId(on: activeProvider) {
            return .detail(entry.kind, provider: activeProvider, rawId: id)
        }
        // An artist from Yoin's own menus; found in another account only, that id opens nothing here.
        if entry.opensArtistPage, let provider = entry.originProvider, let id = entry.originId, !id.isEmpty,
           !item.matches.values.contains(where: { $0.found != nil }) {
            return .detail(.artist, provider: provider, rawId: id)
        }
        return nil
    }
}

extension InboxEntry {
    private var parsedLink: OpenInLink? { linkUrl.flatMap { OpenInLink.parse($0) ?? OpenInLink.findFirst($0) } }

    /// What this entry's link names, where it is a link of [provider]'s own service.
    func linkedId(on provider: String) -> String? {
        guard let link = parsedLink, let own = link.service.profileService, InboxCoordinator.provider(of: own) == provider,
              link.kind == .album || link.kind == .artist || link.kind == .playlist else { return nil }
        return link.id
    }

    /// The playlist this entry's link names, where [provider] is its service and can save it to the library as it is
    /// (Spotify): the original, its songs read or not.
    func originalPlaylist(on provider: String) -> String? {
        guard kind == .playlist, provider == SpotifyMapping.provider, parsedLink?.kind == .playlist else { return nil }
        return linkedId(on: provider)
    }
}

extension InboxPlaylistMatch {
    /// Every song that is left in the list was looked for and found: it goes into the Library as it is.
    var addsWhole: Bool { remainingUnchecked == 0 && !tracks.contains(where: \.isUnmatched) && tracks.contains(where: \.isPlayable) }
}

/// One entry as the wall draws it: its row, its picture, its cover, and what can be done with it.
struct InboxPiece: Equatable, Identifiable {
    var row: InboxRowUI
    /// An entry kept as pictures; nil: any other.
    var pictures: InboxPictures?
    var palette: CoverPalette
    var page: InboxPage?
    var playlistAdd: InboxPlaylistAdd?

    var id: String { row.id }
    var kind: InboxKind { row.entry.kind }
    /// The first of its pictures, on top.
    var image: InboxImage? { pictures?.shown.first }
    var isPrint: Bool { pictures != nil }
    var title: String { pictures.map(InboxImageName.of) ?? InboxCopy.title(row.entry) }
    var byline: String {
        if let pictures { return InboxImageName.state(pictures) }
        return row.entry.pending ? InboxCopy.matchLater : row.entry.artist
    }
    /// "Title, artist", as VoiceOver reads it.
    var spoken: String { [title, byline].filter { !$0.isEmpty }.joined(separator: ", ") }

    /// The account in use has it: 加入资料库 is on.
    var canAddHere: Bool { playlistAdd == .original || playlistAdd == .whole || row.canAddHere }
    /// Its songs are looked at before any is kept: a playlist with some still open, and every picture (YOI-243).
    var checksSongs: Bool { pictures != nil || playlistAdd == .review }
    /// A pull to the start does something: 加入资料库, or 核对歌曲 on the entry's own page.
    var addable: Bool { checksSongs || canAddHere }
    /// Being read or on its way: the name is known, or not even that, and no cover to show.
    var seeking: Bool { row.entry.pending && palette.cover == nil }

    @MainActor
    static func all(_ rows: [InboxRowUI], store: InboxStore, library: LibraryStore, activeId: String?, activeProvider: String?,
                    unsavable: Set<InboxSearchKey>) -> [InboxPiece] {
        rows.map { row in
            let entry = row.entry
            let own = entry.kind == .image ? store.pictures(entry.id) : nil
            let pictures = own?.shown.isEmpty == false ? own : nil
            let match = activeId.flatMap { store.playlistMatch(entry.id, profileId: $0) }
            let savable = activeId.map { !unsavable.contains(InboxSearchKey(entryId: entry.id, profileId: $0)) } ?? false
            return InboxPiece(
                row: row, pictures: pictures,
                palette: InboxCovers.palette(entry, store: library, activeId: activeId),
                page: InboxPage.of(InboxItem(entry: entry, matches: store.matches(entry.id)), activeId: activeId,
                                   activeProvider: activeProvider, original: store.original(entry.id), picture: pictures != nil),
                playlistAdd: InboxPlaylistAdd.of(entry, provider: activeProvider, match: match, savable: savable))
        }
    }
}
