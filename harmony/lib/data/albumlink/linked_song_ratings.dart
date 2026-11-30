/// A song's score from the copies its album is linked to (album links, owner
/// 2026-11-29), for the places that show one song's score outside the album
/// page: Now Playing (owner 2026-11-30, 「音乐链接好像歌曲评分没有链接」 — a song
/// scored on one copy showed no score while playing the linked one). The
/// album page already lays the linked copies' scores onto its tracks
/// (mergeLinkedScrapbookData); this is the same pairing ([AlbumLinks.mapTracks]
/// over the two copies' track lists) for a single track. Read-only: a score
/// given in Now Playing lands on the playing song, and its own score always
/// wins over a linked one. Android data/album/LinkedSongRatings.kt.
library;

import '../model/model.dart';
import 'album_links.dart';

class LinkedSongRatings {
  const LinkedSongRatings({required this.edges, required this.albumTracks});

  /// The active account's album link pairs in a provider (AlbumLinkStore.edges).
  final Future<List<AlbumLinkEdge>> Function(String provider) edges;

  /// An album's tracks (the detail cache's path); null when it can't be read.
  final Future<List<Track>?> Function(MediaId albumId) albumTracks;

  /// The tracks on the copies [albumId] is linked to that are [songId] there, in link-group order;
  /// empty when the album is unlinked or no copy pairs the song.
  Future<List<MediaId>> counterparts(MediaId songId, MediaId? albumId) async {
    if (albumId == null) return const [];
    final linked = AlbumLinks.linkedTo(await edges(albumId.provider), AlbumRef(albumId.provider, albumId.rawId));
    if (linked.isEmpty) return const [];
    final current = await _read(albumId);
    if (current == null || current.isEmpty) return const [];
    final currentLinks = [for (final t in current) _linkTrack(t)];
    final self = songId.toString();
    final out = <MediaId>[];
    for (final ref in linked) {
      final other = await _read(MediaId(ref.provider, ref.albumId));
      if (other == null || other.isEmpty) continue;
      // other id → current id.
      final map = AlbumLinks.mapTracks(currentLinks, [for (final t in other) _linkTrack(t)]);
      final otherId = map.entries.where((e) => e.value == self).firstOrNull?.key;
      if (otherId == null) continue;
      final match = other.where((t) => t.id.toString() == otherId).firstOrNull;
      if (match != null) out.add(match.id);
    }
    return out;
  }

  Future<List<Track>?> _read(MediaId id) async {
    try {
      return await albumTracks(id);
    } catch (_) {
      return null;
    }
  }

  /// The score Now Playing shows for [own]: its own, else the first linked copy's that has one.
  static double? scoreOf(MediaId own, List<MediaId> counterparts, double? Function(MediaId) rating) =>
      rating(own) ?? linkedScoreOf(counterparts, rating);

  /// The first of [counterparts] that has a score; null when none has.
  static double? linkedScoreOf(List<MediaId> counterparts, double? Function(MediaId) rating) {
    for (final id in counterparts) {
      final score = rating(id);
      if (score != null) return score;
    }
    return null;
  }

  static AlbumLinkTrack _linkTrack(Track t) =>
      AlbumLinkTrack(id: t.id.toString(), title: t.title ?? '', number: t.trackNumber, disc: t.discNumber);
}
