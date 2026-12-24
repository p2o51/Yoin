// Music links in Library search (Android LibrarySearchCoordinator.handleMusicLinkSearch,
// LibraryOpenInSearchUiTest): a link on the service searched opens its page, any other turns into keywords.
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart';
import 'package:yoin/data/search/search_page.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/library/library_search.dart';

import '../support/library_fake_source.dart';

class _Lookup implements MusicLinkLookup {
  final meta = <String, MusicLinkMetadata?>{};

  @override
  Future<MusicLink?> resolve(MusicLink link) async => link.needsRedirectResolution ? null : link;

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async => meta[link.key];
}

/// Apple Music's capabilities, with one-song lookups.
class _AppleSource extends LibraryFakeSource implements MusicLibraryCollection, MusicTrackLookup {
  _AppleSource({super.searchResults});

  final catalogQueries = <String>[];
  final tracks = <MediaId, Track>{};

  @override
  String get provider => MediaId.providerAppleMusic;

  @override
  Set<Capability> get capabilities => const {Capability.search, Capability.catalogSearch, Capability.playlistsRead};

  @override
  Future<SearchResults> searchLibrary(String query) async => const SearchResults();

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) {
    catalogQueries.add(query);
    return super.search(query);
  }

  @override
  Future<List<Track>> librarySongs({int size = 100, int offset = 0}) async => const [];

  @override
  Future<Track?> getTrack(MediaId id) async => tracks[id];
}

Track _song(String id, String title, String artist) =>
    Track(id: MediaId(MediaId.providerAppleMusic, id), title: title, artist: artist, durationSec: 200);

void main() {
  late _Lookup lookup;

  Future<void> settle() async {
    for (var i = 0; i < 30; i++) {
      await pumpEventQueue();
    }
  }

  ProviderContainer container(MusicSource source) {
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        musicLinkLookupProvider.overrideWithValue(lookup),
      ],
    );
    addTearDown(c.dispose);
    c.listen(librarySearchProvider, (_, _) {});
    return c;
  }

  setUp(() => lookup = _Lookup());

  test('should_searchReadableKeywordsInTheCatalogue_when_aSpotifyLinkIsPasted', () async {
    final source = _AppleSource(
      searchResults: SearchResults(
        tracks: [_song('cover', 'Blinding Lights The Weeknd', 'Pancadão GD Som'), _song('real', 'Blinding Lights', 'The Weeknd')],
      ),
    );
    final c = container(source);
    await c.read(activeSourceProvider.future);
    lookup.meta['Spotify:Track:0VjIjW4GlUZAMYd2vXMi3b'] = const MusicLinkMetadata(
      kind: MusicLinkKind.track,
      title: 'Blinding Lights',
      artist: 'The Weeknd',
      durationSec: 200,
    );

    c.read(librarySearchProvider.notifier).submit('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=1');
    await settle();

    final state = c.read(librarySearchProvider);
    expect(state.query, 'Blinding Lights The Weeknd');
    expect(state.linkRewrite?.text, 'Blinding Lights The Weeknd');
    expect(state.keyboardAway, isTrue);
    expect(state.scope, LibrarySearchScope.catalog);
    expect(source.catalogQueries, contains('Blinding Lights The Weeknd'));
    expect(state.results!.tracks.first.id.rawId, 'real');
    expect(state.pinnedBest?.kind, SearchTileKind.song);
    expect(state.pinnedRelevantKeys, {'song:applemusic:real'});
  });

  test('should_openTheSongsAlbum_when_anAppleMusicSongLinkIsSearchedOnAppleMusic', () async {
    final source = _AppleSource();
    source.tracks[MediaId(MediaId.providerAppleMusic, '1499378615')] = Track(
      id: MediaId(MediaId.providerAppleMusic, '1499378615'),
      title: 'After Hours',
      albumId: MediaId(MediaId.providerAppleMusic, '1499378108'),
    );
    final c = container(source);
    await c.read(activeSourceProvider.future);

    c.read(librarySearchProvider.notifier).search('https://music.apple.com/us/album/after-hours/1499378108?i=1499378615');
    await Future<void>.delayed(LibrarySearchNotifier.debounce + const Duration(milliseconds: 50));
    await settle();

    final state = c.read(librarySearchProvider);
    expect(state.linkNavigation?.target, SearchLinkTarget.album);
    expect(state.linkNavigation?.id, MediaId(MediaId.providerAppleMusic, '1499378108'));
    expect(state.query, '');
    expect(source.catalogQueries, isEmpty);
  });

  test('should_useTheUrlSlug_when_nothingCanBeReadAboutTheLink', () async {
    final source = LibraryFakeSource();
    final c = container(source);
    await c.read(activeSourceProvider.future);

    c.read(librarySearchProvider.notifier).submit('listen: https://tidal.com/album/the-ascension/147569387/u');
    await settle();

    expect(c.read(librarySearchProvider).query, 'the ascension');
    expect(c.read(librarySearchProvider).scope, LibrarySearchScope.library);
    expect(source.searches, ['the ascension']);
  });

  test('should_searchTheTextAsItIs_when_aLinkNamesNothingReadable', () async {
    final source = LibraryFakeSource();
    final c = container(source);
    await c.read(activeSourceProvider.future);

    c.read(librarySearchProvider.notifier).submit('https://www.deezer.com/track/4034974241');
    await settle();

    expect(source.searches, ['https://www.deezer.com/track/4034974241']);
    expect(c.read(librarySearchProvider).linkRewrite, isNull);
  });

  test('should_openSearchHoldingTheQuery_when_openInYoinAsksForIt', () async {
    final source = _AppleSource(searchResults: SearchResults(tracks: [_song('real', 'Blinding Lights', 'The Weeknd')]));
    final c = container(source);
    await c.read(activeSourceProvider.future);
    await settle();

    c
        .read(librarySearchProvider.notifier)
        .openWith(
          'Blinding Lights The Weeknd',
          hint: const MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd'),
        );
    await settle();

    final state = c.read(librarySearchProvider);
    expect(state.scope, LibrarySearchScope.catalog);
    expect(state.keyboardAway, isTrue);
    expect(state.pinnedBest?.kind, SearchTileKind.song);
    expect(source.catalogQueries, ['Blinding Lights The Weeknd']);
  });

  test('should_dropTheLastLinksPin_when_theNextLinkMeetsOnlyWeakly', () async {
    final source = _AppleSource(searchResults: SearchResults(tracks: [_song('real', 'Blinding Lights', 'The Weeknd')]));
    final c = container(source);
    await c.read(activeSourceProvider.future);
    MusicLinkMetadata song(String title, String artist) =>
        MusicLinkMetadata(kind: MusicLinkKind.track, title: title, artist: artist, durationSec: 200);
    lookup.meta['Spotify:Track:0VjIjW4GlUZAMYd2vXMi3b'] = song('Blinding Lights', 'The Weeknd');
    lookup.meta['Spotify:Track:4JehYebiI9JE8sR8MisGVb'] = song('Long Way Home Tonight', 'Someone');
    final search = c.read(librarySearchProvider.notifier);
    search.submit('https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b');
    await settle();
    expect(c.read(librarySearchProvider).pinnedBest, isNotNull);

    source.searchResults = SearchResults(
      // A little like it, with no artist and another length: listed first, not taken for it.
      tracks: [
        Track(id: MediaId(MediaId.providerAppleMusic, 'weak'), title: 'Long Way Home Forever', durationSec: 207),
      ],
    );
    search.submit('https://open.spotify.com/track/4JehYebiI9JE8sR8MisGVb');
    await settle();
    final state = c.read(librarySearchProvider);
    expect(state.results!.tracks.single.id.rawId, 'weak');
    expect(state.pinnedRelevantKeys, {'song:applemusic:weak'});
    expect(state.pinnedBest, isNull);
  });

  test('should_offerTheLinkInTheBrowser_when_openInYoinCouldReadNothing', () async {
    final c = container(LibraryFakeSource());
    await c.read(activeSourceProvider.future);
    await settle();

    c.read(librarySearchProvider.notifier).openWith('', unresolvedUrl: 'https://www.deezer.com/track/1');

    expect(c.read(librarySearchProvider).unresolvedUrl, 'https://www.deezer.com/track/1');
    c.read(librarySearchProvider.notifier).search('x');
    expect(c.read(librarySearchProvider).unresolvedUrl, isNull);
  });
}
