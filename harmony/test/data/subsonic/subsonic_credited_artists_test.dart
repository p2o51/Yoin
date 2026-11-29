import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/subsonic/subsonic_mappers.dart';

void main() {
  test('should_keepEachNamedArtist_when_openSubsonicNamesMoreThanOne', () {
    final track = trackFromJson({
      'id': 's1',
      'title': 'Duet',
      'artist': 'A',
      'displayArtist': 'A & B',
      'artists': [
        {'id': 'ar1', 'name': ' A '},
        {'id': 'ar2', 'name': 'B'},
        {'id': 'ar3', 'name': '  '},
      ],
    })!;
    expect(track.artist, 'A & B');
    expect(track.creditedArtists, ['A', 'B']);
  });

  test('should_keepNoList_when_theServerNamesOneArtist', () {
    final track = trackFromJson({
      'id': 's1',
      'title': 'Solo',
      'artist': 'A',
      'artists': [
        {'id': 'ar1', 'name': 'A'},
      ],
    })!;
    expect(track.creditedArtists, isEmpty);
  });

  test('should_keepEveryCreditedAlbumArtist_when_openSubsonicNamesThem', () {
    // OpenSubsonic AlbumID3.artists (Android SubsonicMappers): each with its page, blank names dropped.
    final album = albumFromJson({
      'id': 'al1',
      'name': 'Kids See Ghosts',
      'artist': 'Kanye West',
      'artistId': 'aa-kanye',
      'artists': [
        {'id': 'ar-kanye', 'name': 'Kanye West'},
        {'id': 'ar-cudi', 'name': ' Kid Cudi '},
        {'name': 'Uncredited'},
        {'id': 'ar-blank', 'name': ' '},
      ],
    })!;
    expect(album.artistCredits, [
      ArtistCredit('Kanye West', MediaId.subsonic('ar-kanye')),
      ArtistCredit('Kid Cudi', MediaId.subsonic('ar-cudi')),
      const ArtistCredit('Uncredited', null),
    ]);
  });

  test('should_haveNoCredits_when_anOlderServerNamesOnlyTheArtist', () {
    expect(albumFromJson({'id': 'al1', 'name': 'X', 'artist': 'A', 'artistId': 'ar1'})!.artistCredits, isEmpty);
  });
}
