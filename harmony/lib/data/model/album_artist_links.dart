/// The album header's artist link (Android data/model/AlbumArtistLinks.kt).
library;

import 'model.dart';

/// The artist pages the album header's artist name opens, in the service's order: one for a lone artist, one per
/// credited artist with a page ("JAY-Z & Kanye West", OpenSubsonic's `artists`). Empty when no page is known.
///
/// - [Album.artistCredits] with ids, and [Album.artistId] (first) when the credits leave it out;
/// - else the page the album's own tracks give its artist: the id the tracks credited by the album artist's name
///   agree on, or the one id every track shares. Apple Music can answer an album without its `artists`
///   relationship (a library album the catalogue doesn't match, a storefront that left it out), and a Subsonic
///   server can leave `artistId` off an album whose songs carry it.
///
/// A single link takes the header's own name ([Album.artist]); several keep their own names for the chooser.
/// Every returned credit has an id.
List<ArtistCredit> albumArtistLinks(Album album) {
  final seen = <MediaId>{};
  final credited = [
    for (final c in album.artistCredits)
      if (c.id != null && c.name.trim().isNotEmpty && seen.add(c.id!)) c,
  ];
  final ownArtist = _notBlank(album.artist);
  final links = <ArtistCredit>[];
  final own = album.artistId;
  final ownName = album.artist == null ? null : _sameArtistKey(album.artist!);
  // Left out by the credits, and not under another id by the same name (a server's album artist).
  if (own != null && !credited.any((c) => c.id == own || _sameArtistKey(c.name) == ownName)) {
    links.add(ArtistCredit(ownArtist ?? credited.firstOrNull?.name ?? '', own));
  }
  links.addAll(credited);
  if (links.length > 1) return links;
  final single = links.firstOrNull?.id ?? _tracksArtistId(album);
  if (single == null) return const [];
  return [ArtistCredit(ownArtist ?? links.firstOrNull?.name ?? '', single)];
}

MediaId? _tracksArtistId(Album album) {
  final tracks = album.tracks;
  if (tracks.isEmpty) return null;
  final name = album.artist == null ? null : _sameArtistKey(album.artist!);
  if (name != null && name.isNotEmpty) {
    // In the order the tracks name them: on a tie the first wins (Kotlin maxByOrNull over eachCount).
    final byName = <MediaId, int>{};
    for (final track in tracks) {
      for (final credit in track.artistCredits) {
        final id = credit.id;
        if (id != null && _sameArtistKey(credit.name) == name) byName[id] = (byName[id] ?? 0) + 1;
      }
    }
    MapEntry<MediaId, int>? best;
    for (final e in byName.entries) {
      if (best == null || e.value > best.value) best = e;
    }
    if (best != null) return best.key;
  }
  final first = tracks.first.artistId;
  return first != null && tracks.every((t) => t.artistId == first) ? first : null;
}

String? _notBlank(String? s) => s == null || s.trim().isEmpty ? null : s;

String _sameArtistKey(String name) => name.trim().toLowerCase();
