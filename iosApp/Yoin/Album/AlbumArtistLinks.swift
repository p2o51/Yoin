import SwiftUI

/// The artist pages the album header's artist name opens (Android data/model/AlbumArtistLinks.kt, owner
/// 2026-11-27), in the service's order: one for a lone artist, one per credited artist with a page ("JAY-Z &
/// Kanye West", OpenSubsonic's `artists`). Empty when no page is known (the name is then plain text).
///
/// - [Album.artistCredits] with ids, and [Album.artistId] (first) when the credits leave it out;
/// - else the page the album's own songs give its artist: the id the songs credited by the album artist's name
///   agree on, or the one id every song shares. Apple Music can answer an album without its `artists`
///   relationship (a library album the catalogue doesn't match), and a Subsonic server can leave `artistId` off
///   an album whose songs carry it.
///
/// A single link takes the header's own name ([Album.artist]); several keep their own names for the chooser.
enum AlbumArtistLinks {
    struct Link: Hashable, Sendable {
        var name: String
        /// The artist's raw id (the album's provider).
        var id: String
    }

    static func links(_ album: Album) -> [Link] {
        var seen = Set<String>()
        let credited = album.artistCredits.compactMap { c -> Link? in
            guard let id = c.id, !id.isEmpty, !c.name.trimmingCharacters(in: .whitespaces).isEmpty,
                  seen.insert(id).inserted else { return nil }
            return Link(name: c.name, id: id)
        }
        var links: [Link] = []
        let ownName = key(album.artist)
        // Left out by the credits, and not under another id by the same name (a server's album artist).
        if let own = album.artistId, !own.isEmpty,
           !credited.contains(where: { $0.id == own || key($0.name) == ownName }) {
            links.append(Link(name: album.artist.isBlank ? credited.first?.name ?? "" : album.artist, id: own))
        }
        links += credited
        if links.count > 1 { return links }
        guard let single = links.first?.id ?? tracksArtistId(album) else { return [] }
        return [Link(name: album.artist.isBlank ? links.first?.name ?? "" : album.artist, id: single)]
    }

    /// The id the album's songs give its artist: among the songs' credits under the album artist's name, the id
    /// most of them carry (first seen on a tie); else the id every song shares. iOS keeps a song's credits only
    /// when it has several artists, so a song with none counts as credited to its own artist (the album's when
    /// it names none) under its own id.
    static func tracksArtistId(_ album: Album) -> String? {
        let tracks = album.tracks
        guard !tracks.isEmpty else { return nil }
        let name = key(album.artist)
        if !name.isEmpty {
            var counts: [String: Int] = [:]
            var order: [String] = []
            for t in tracks {
                let credits = t.credits.isEmpty ? [ArtistCredit(name: t.artist ?? album.artist, id: t.artistId)] : t.credits
                for c in credits {
                    guard let id = c.id, !id.isEmpty, key(c.name) == name else { continue }
                    if counts[id] == nil { order.append(id) }
                    counts[id, default: 0] += 1
                }
            }
            // max(by:) keeps the first of equals: the first seen wins a tie (Kotlin maxByOrNull).
            if let best = order.max(by: { counts[$0]! < counts[$1]! }) { return best }
        }
        let ids = tracks.map(\.artistId)
        guard let first = ids.first ?? nil, !first.isEmpty, ids.allSatisfy({ $0 == first }) else { return nil }
        return first
    }

    private static func key(_ name: String) -> String { name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
}

// MARK: - The header's link

/// The album header's artist name (Android AlbumTopHeader's `MetaGroup.Plain(onClick:)`, owner 2026-11-27): a
/// link with no chrome, underlined while pressed (like the flowing track titles); one page opens at a tap,
/// several drop a chooser under the line, one row per artist. With no page known it is plain text (a demo
/// library still opens its made-up artist by name). VoiceOver: a button with the hint "Go to artist".
struct AlbumHeaderArtistLink: View {
    @Environment(AppModel.self) private var model
    var album: Album
    var color: Color
    /// False on a demo page: the name reads as a link but goes nowhere.
    var enabled = true
    /// The tip page's demo phone: the name opens the phone's own artist page instead.
    var onOpen: (() -> Void)? = nil

    var body: some View {
        let links = AlbumArtistLinks.links(album)
        let name = Text(album.artist).yoinRole(Tokens.type.bodyMedium, limit: AlbumDetailView.headerTextLimit).foregroundStyle(color)
        if let onOpen {
            Button(action: onOpen) { name }
                .buttonStyle(AlbumArtistLinkStyle())
                .demoTarget("artistName")
        } else if links.count > 1 {
            Menu {
                ForEach(links, id: \.id) { link in
                    Button { if enabled { model.openArtist(link.name, id: link.id) } } label: {
                        Label { Text(verbatim: link.name) } icon: { Image("yoin.artist") }
                    }
                }
            } label: { name }
            .menuStyle(.button)
            .menuIndicator(.hidden)
            .buttonStyle(AlbumArtistLinkStyle())
            .pointerHighlight()
            .accessibilityHint(Text("Go to artist"))
        } else if let link = links.first {
            Button { if enabled { model.openArtist(album.artist, id: link.id) } } label: { name }
                .buttonStyle(AlbumArtistLinkStyle())
                .pointerHighlight()
                .accessibilityHint(Text("Go to artist"))
        } else if !model.store.isReal {
            Button { if enabled { model.openArtist(album.artist, id: album.artistId) } } label: { name }
                .buttonStyle(AlbumArtistLinkStyle())
                .pointerHighlight()
                .accessibilityHint(Text("Go to artist"))
        } else {
            name
        }
    }
}

/// No ripple, no dimming: the name underlines while it is pressed.
struct AlbumArtistLinkStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .underline(configuration.isPressed)
            .contentShape(.rect)
    }
}
