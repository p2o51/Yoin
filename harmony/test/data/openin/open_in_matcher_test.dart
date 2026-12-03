// Android OpenInMatcherTest.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/open_in_matcher.dart';
import 'package:yoin/data/search/search_page.dart';

Track _track(String id, String title, String artist, int duration) =>
    Track(id: MediaId(MediaId.providerAppleMusic, id), title: title, artist: artist, durationSec: duration);

void main() {
  test('should_omitCurator_when_buildingPlaylistSearchKeyword', () {
    const m = MusicLinkMetadata(kind: MusicLinkKind.playlist, title: 'Late Night Drives', artist: 'Apple Music Pop');
    expect(OpenInMatcher.searchKeyword(m), 'Late Night Drives');
  });

  test('should_stripTrackDecorations_when_buildingTrackSearchKeyword', () {
    const m = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights (Deluxe)', artist: 'The Weeknd feat. Chromeo');
    expect(OpenInMatcher.searchKeyword(m), 'Blinding Lights The Weeknd');
  });

  test('should_includeTitleAndArtist_when_buildingAlbumSearchKeyword', () {
    const m = MusicLinkMetadata(kind: MusicLinkKind.album, title: 'After Hours', artist: 'The Weeknd');
    expect(OpenInMatcher.searchKeyword(m), 'After Hours The Weeknd');
    expect(OpenInMatcher.searchKeyword(null), isNull);
  });

  test('should_extractUrlSlugOnlyAfterKindSegment_when_metadataIsMissing', () {
    String? slug(String url) => OpenInMatcher.offlineKeywordFromLink(MusicLinkParser.parse(url)!);
    expect(slug('https://music.apple.com/us/album/after-hours/1499378108'), 'after hours');
    expect(slug('https://music.apple.com/jp/song/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1489999999'), '夜に駆ける');
    expect(slug('https://geo.music.apple.com/us/album/_/1499378108'), isNull);
    expect(slug('https://music.apple.com/us/album/1499378108'), isNull);
    expect(slug('https://open.qobuz.com/album/after-hours/0060250883329'), 'after hours');
    expect(slug('https://www.qobuz.com/us-en/album/songs-in-the-key-of-life/0060253780968'), 'songs in the key of life');
    expect(slug('https://play.qobuz.com/album/0060250883329'), isNull);
    expect(slug('https://tidal.com/album/the-ascension/147569387/u'), 'the ascension');
    expect(slug('https://listen.tidal.com/track/251380837'), isNull);
    expect(slug('https://music.amazon.com/artists/B00197K30Y/yoasobi'), 'yoasobi');
    expect(slug('https://music.amazon.co.jp/albums/B076YSK8CS'), isNull);
    expect(slug('https://music.amazon.com/tracks/B0C1477R5V'), isNull);
    expect(slug('https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj'), isNull);
    expect(slug('https://www.deezer.com/track/4034974241'), isNull);
  });

  test('should_rankOriginalAboveCoverAndPinBestMatch_when_metadataIsKnown', () {
    final cover = _track('cover-1', 'Blinding Lights The Weeknd', 'Pancadão GD Som', 198);
    final original = _track('real-1', 'Blinding Lights', 'The Weeknd', 200);
    const m = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd', durationSec: 200);

    final ranking = OpenInMatcher.rankResults(m, SearchResults(tracks: [cover, original]));

    expect(ranking.results.tracks.map((t) => t.id.rawId), ['real-1', 'cover-1']);
    expect((ranking.pinnedBest!.kind, ranking.pinnedBest!.index), (SearchTileKind.song, 0));
    expect(ranking.relevantKeys, contains('song:applemusic:real-1'));
    expect(ranking.relevantKeys, isNot(contains('song:applemusic:cover-1')));
  });

  test('should_rankLocalizedCrossScriptOriginalAboveCover_when_storefrontTranslatesArtistName', () {
    final cover = _track('cover-1', 'Blinding Lights The Weeknd', 'Pancadão GD Som', 185);
    final localized = _track('real-jp-1', 'Blinding Lights', 'ザ・ウィークエンド', 200);
    final latinCover = _track('cover-2', 'Blinding Lights', 'Another Latin Artist', 200);
    const m = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd', durationSec: 200);

    final ranking = OpenInMatcher.rankResults(m, SearchResults(tracks: [cover, latinCover, localized]));

    expect(ranking.results.tracks.map((t) => t.id.rawId), ['real-jp-1', 'cover-1', 'cover-2']);
    expect(ranking.pinnedBest?.kind, SearchTileKind.song);
    expect(ranking.relevantKeys, {'song:applemusic:real-jp-1'});
    expect(OpenInMatcher.titleKeyword(m), 'Blinding Lights');
  });

  test('should_pinIsrcMatch_when_theServiceKnowsResultCodes', () {
    final other = _track('a', 'Something Else', 'Nobody', 100);
    final same = _track('b', 'Different Title', 'Nobody', 100);
    const m = MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd', isrc: 'USUG11904206');

    final ranking = OpenInMatcher.rankResults(
      m,
      SearchResults(tracks: [other, same]),
      isrcOf: (t) => t.id.rawId == 'b' ? 'usug11904206' : null,
    );

    expect(ranking.results.tracks.first.id.rawId, 'b');
    expect(ranking.pinnedBest?.kind, SearchTileKind.song);
  });

  test('should_pinMatchingAlbum_when_albumLinkIsSearched', () {
    final albums = [
      Album(id: MediaId(MediaId.providerSubsonic, 'x'), name: 'After Hours (Live)', artist: 'Someone'),
      Album(id: MediaId(MediaId.providerSubsonic, 'y'), name: 'After Hours', artist: 'The Weeknd'),
    ];
    const m = MusicLinkMetadata(kind: MusicLinkKind.album, title: 'After Hours', artist: 'The Weeknd');

    final ranking = OpenInMatcher.rankResults(m, SearchResults(albums: albums));

    expect(ranking.results.albums.first.id.rawId, 'y');
    expect(ranking.pinnedBest?.kind, SearchTileKind.album);
    expect(ranking.relevantKeys, contains('album:subsonic:y'));
  });
}
