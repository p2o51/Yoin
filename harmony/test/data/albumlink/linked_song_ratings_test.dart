import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/albumlink/album_links.dart';
import 'package:yoin/data/albumlink/linked_song_ratings.dart';
import 'package:yoin/data/model/model.dart';

/// A song's score from the copies its album is linked to ([LinkedSongRatings]), as Now Playing reads it
/// (Android LinkedSongRatingsTest).
void main() {
  MediaId id(String raw) => MediaId('spotify', raw);
  Track track(String raw, String title, String album, int number) =>
      Track(id: id(raw), title: title, artist: 'Taylor Swift', album: 'Lover', albumId: id(album), trackNumber: number);

  final playing = track('t2', 'Lover', 'al-1', 2);
  final albums = {
    id('al-1'): [track('t1', 'Cruel Summer', 'al-1', 1), playing],
    id('al-2'): [track('o1', 'Cruel Summer', 'al-2', 1), track('o2', 'Lover', 'al-2', 2)],
  };
  final linkedEdges = [AlbumLinks.link('spotify', 'al-1', 'al-2', 1)];

  LinkedSongRatings ratings(List<AlbumLinkEdge> edges, {Future<List<Track>?> Function(MediaId)? read}) =>
      LinkedSongRatings(edges: (_) async => edges, albumTracks: read ?? (albumId) async => albums[albumId]);

  double? shown(List<MediaId> counterparts, Map<MediaId, double> scores) =>
      LinkedSongRatings.scoreOf(playing.id, counterparts, (songId) => scores[songId]);

  test('should_showTheLinkedCopysScore_when_theAlbumsAreLinked', () async {
    final counterparts = await ratings(linkedEdges).counterparts(playing.id, playing.albumId);
    expect(counterparts, [id('o2')]);
    expect(shown(counterparts, {id('o2'): 8, id('o1'): 3}), 8);
  });

  test('should_keepItsOwnScore_when_bothCopiesHaveOne', () async {
    final counterparts = await ratings(linkedEdges).counterparts(playing.id, playing.albumId);
    expect(shown(counterparts, {id('t2'): 6.5, id('o2'): 8}), 6.5);
  });

  test('should_showNothing_when_unlinkedOrTheCopyHasNoScore', () async {
    expect(await ratings(const []).counterparts(playing.id, playing.albumId), isEmpty);
    final counterparts = await ratings(linkedEdges).counterparts(playing.id, playing.albumId);
    expect(shown(counterparts, {id('o1'): 3}), isNull);
  });

  test('should_showNothing_when_aCopyCantBeRead', () async {
    final counterparts = await ratings(
      linkedEdges,
      read: (albumId) async => albumId == id('al-2') ? throw StateError('offline') : albums[albumId],
    ).counterparts(playing.id, playing.albumId);
    expect(counterparts, isEmpty);
  });

  test('should_dropTheScore_when_unlinked', () async {
    final unlinked = AlbumLinks.unlink(linkedEdges, const AlbumRef('spotify', 'al-1'), 2);
    expect(await ratings(unlinked).counterparts(playing.id, playing.albumId), isEmpty);
  });

  test('should_showNothing_when_theSongHasNoAlbum', () async {
    expect(await ratings(linkedEdges).counterparts(playing.id, null), isEmpty);
  });
}
