// The album header's artist link (Android AlbumArtistLinksTest; owner 2026-11-27: "tapping the artist name
// under the album title doesn't open the artist page"). These pin which pages it opens.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/album_artist_links.dart';
import 'package:yoin/data/model/model.dart';

const _am = MediaId.providerAppleMusic;

MediaId _spotify(String id) => MediaId(MediaId.providerSpotify, id);

Album _album(
  MediaId id, {
  String? artist = 'Kanye West',
  MediaId? artistId,
  List<ArtistCredit> credits = const [],
  List<Track> tracks = const [],
}) => Album(
  id: id,
  name: 'The College Dropout',
  artist: artist,
  artistId: artistId,
  songCount: tracks.length,
  year: 2004,
  tracks: tracks,
  artistCredits: credits,
);

Track _track(MediaId id, String? artist, MediaId? artistId) =>
    Track(id: id, title: 'Song', artist: artist, artistId: artistId);

void main() {
  test('should_openTheAlbumsArtist_when_theServiceNamesIt', () {
    // Apple Music catalogue album: the `artists` relationship's one artist.
    final links = albumArtistLinks(_album(MediaId(_am, '1440873498'), artistId: MediaId(_am, '2715720')));
    expect(links, [ArtistCredit('Kanye West', MediaId(_am, '2715720'))]);
  });

  test('should_offerEveryCreditedArtist_when_theAlbumHasSeveral', () {
    // "Watch the Throne": album artists [JAY-Z, Kanye West]; the header shows the first.
    final jay = _spotify('3nFkdlSjzX9mRTtwJOzDYB');
    final ye = _spotify('5K4W6rqBFWDnAN6FQUkS6x');
    final links = albumArtistLinks(
      _album(
        _spotify('2P2Xwvh2xWXIZ1OWY9S9o5'),
        artist: 'JAY-Z',
        artistId: jay,
        credits: [ArtistCredit('JAY-Z', jay), ArtistCredit('Kanye West', ye)],
      ),
    );
    expect(links.map((l) => l.id), [jay, ye]);
    expect(links.map((l) => l.name), ['JAY-Z', 'Kanye West']);
  });

  test('should_fallBackToTheTracksArtist_when_appleMusicLeavesTheAlbumsArtistOut', () {
    // A library album Apple answered without its `artists` relationship: its songs still carry theirs.
    final artist = MediaId(_am, 'library:r.4GZQ1aq');
    final links = albumArtistLinks(
      _album(
        MediaId(_am, 'library:l.Kz9a'),
        tracks: [
          _track(MediaId(_am, 'library:i.1'), 'Kanye West', artist),
          _track(MediaId(_am, 'library:i.2'), 'Kanye West feat. Syleena Johnson', MediaId(_am, 'library:r.x')),
          _track(MediaId(_am, 'library:i.3'), 'Kanye West', artist),
        ],
      ),
    );
    expect(links, [ArtistCredit('Kanye West', artist)]);
  });

  test('should_useTheOneIdEveryTrackShares_when_noTrackIsCreditedByTheAlbumsName', () {
    final server = MediaId.subsonic('ar-1');
    final links = albumArtistLinks(
      _album(
        MediaId.subsonic('al-1'),
        artist: 'カネ',
        tracks: [_track(MediaId.subsonic('s1'), 'Kanye', server), _track(MediaId.subsonic('s2'), 'Ye', server)],
      ),
    );
    expect(links.map((l) => l.id), [server]);
  });

  test('should_readOpenSubsonicCredits_andNotRepeatTheAlbumArtistUnderAnotherId', () {
    final links = albumArtistLinks(
      _album(
        MediaId.subsonic('al-2'),
        artist: 'Kanye West',
        artistId: MediaId.subsonic('aa-kanye'),
        credits: [
          ArtistCredit('Kanye West', MediaId.subsonic('ar-kanye')),
          ArtistCredit('Kid Cudi', MediaId.subsonic('ar-cudi')),
        ],
      ),
    );
    expect(links.map((l) => l.id!.rawId), ['ar-kanye', 'ar-cudi']);
  });

  test('should_beEmpty_when_noPageIsKnown', () {
    final links = albumArtistLinks(
      _album(
        _spotify('x'),
        tracks: [_track(_spotify('t1'), 'A', _spotify('a')), _track(_spotify('t2'), 'B', _spotify('b'))],
      ),
    );
    expect(links, isEmpty);
  });
}
