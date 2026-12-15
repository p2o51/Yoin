import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/release/release_marks.dart';
import 'package:yoin/library/library_collection.dart';
import 'package:yoin/library/library_morph_cell.dart';
import 'package:yoin/library/library_sort.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/data/inbox/inbox_models.dart' show InboxKind;
import 'package:yoin/inbox/inbox_pane.dart' show inboxKindsOffered;

/// Library's collection: each chip a filter over one set of cells, keyed alike across views (Android
/// LibraryCollectionModelTest), and the morph's labels (LibraryMorphTextTest).
void main() {
  final artist = Artist(id: MediaId.subsonic('a'), name: 'Artist', albumCount: 2);
  Album album(String id, ReleaseType type) =>
      Album(id: MediaId.subsonic(id), name: 'Album $id', artist: 'Artist', releaseType: type);
  final whole = album('b', ReleaseType.album);
  final single = album('c', ReleaseType.single);
  final mine = Playlist(id: MediaId.subsonic('p1'), name: 'Mine', owner: 'me', ownedByMe: true);
  final theirs = Playlist(id: MediaId.subsonic('p2'), name: 'Theirs', owner: 'them', ownedByMe: false);
  final song = Track(id: MediaId.subsonic('s'), title: 'Song', artist: 'Artist', album: 'Album', durationSec: 200);

  LibraryContent state(LibraryTab tab, {SongsMore songsMore = SongsMore.none}) {
    final sorted = sortLibrary(
      LibraryListInputs(
        artists: [artist],
        albums: [whole, single],
        playlists: [mine, theirs],
        sorts: const {LibraryTab.albums: LibrarySort.alphabetical},
        nowMs: 0,
      ),
    );
    return LibraryContent(
      selected: tab,
      artists: [artist],
      albums: [whole, single],
      playlists: [mine, theirs],
      songs: [song],
      favorites: Starred(artists: [artist], tracks: [song]),
      sorted: SortedLibraryLists(
        all: SortedView([LibraryArtistItem(artist), LibraryAlbumItem(whole), LibraryPlaylistItem(mine)], const []),
        artists: sorted.artists,
        albums: sorted.albums,
        playlists: sorted.playlists,
        playlistsByYou: sorted.playlistsByYou,
      ),
      songsMore: songsMore,
      allSettled: true,
      byYouSelected: true,
    );
  }

  List<String> keys(LibraryTab tab, {ReleaseKindFilter kind = ReleaseKindFilter.all}) =>
      libraryCollection(state(tab).copyWith(albumKindFilter: kind)).cells.map((c) => c.key).toList();

  test('should_keyEachThingAlike_when_itShowsInTwoViews', () {
    final all = keys(LibraryTab.all);
    expect(all, contains('artist:${artist.id}'));
    expect(keys(LibraryTab.artists), contains('artist:${artist.id}'));
    expect(all, contains('album:${whole.id}'));
    expect(keys(LibraryTab.albums), contains('album:${whole.id}'));
    expect(all, contains('playlist:${mine.id}'));
    expect(keys(LibraryTab.playlists), contains('playlist:${mine.id}'));
    expect(keys(LibraryTab.songs), contains('song:${song.id}'));
    expect(keys(LibraryTab.favorites), contains('song:${song.id}'));
  });

  test('should_openEveryViewWithTheSameHead_when_switching', () {
    for (final tab in LibraryTab.values) {
      expect(keys(tab).first, const LibraryHeadCell().key, reason: '$tab');
    }
  });

  test('should_listOnlyTheirOwn_when_playlistsAreNarrowedToByYou', () {
    expect(keys(LibraryTab.playlists), [const LibraryHeadCell().key, 'playlist:${mine.id}']);
  });

  test('should_narrowToTheKindPicked_when_albumsMixKinds', () {
    final full = libraryCollection(state(LibraryTab.albums));
    // The kinds are the chip row's split pill (YOI-92): the grid opens on its head alone.
    expect(full.cells.first, const LibraryHeadCell());
    expect(full.leadingItems, 1);
    expect(full.sections, isNotEmpty);

    final narrowed = libraryCollection(state(LibraryTab.albums).copyWith(albumKindFilter: ReleaseKindFilter.singlesAndEps));
    expect(narrowed.cells.skip(1).map((c) => c.key), ['album:${single.id}']);
    // A narrowed shelf has no letter sections of its own.
    expect(narrowed.sections, isEmpty);
  });

  test('should_showLoadingThenEmpty_when_theViewsListIsMissingOrEmpty', () {
    final base = state(LibraryTab.artists);
    final loading = libraryCollection(
      base.copyWith(sorted: SortedLibraryLists(all: base.sorted.all, albums: base.sorted.albums)),
    );
    expect(loading.cells.last, const LibraryStatusCell(LibraryTab.artists, loading: true));
    final empty = libraryCollection(
      base.copyWith(sorted: SortedLibraryLists(all: base.sorted.all, artists: const SortedView([], []))),
    );
    expect(empty.cells.last, const LibraryStatusCell(LibraryTab.artists, loading: false));
    // Every view's status shares one key: a switch changes the message in place.
    expect(loading.cells.last.key, const LibraryStatusCell(LibraryTab.albums, loading: true).key);
  });

  test('should_waitForEveryList_when_allIsEmptySoFar', () {
    final base = state(LibraryTab.all);
    final unsettled = base.copyWith(sorted: const SortedLibraryLists(all: SortedView([], [])), allSettled: false);
    expect(libraryCollection(unsettled).cells.last, const LibraryStatusCell(LibraryTab.all, loading: true));
    final settled = LibraryContent(sorted: const SortedLibraryLists(all: SortedView([], [])), allSettled: true);
    expect(libraryCollection(settled).cells.last, const LibraryStatusCell(LibraryTab.all, loading: false));
  });

  test('should_groupFavoritesUnderTitles_when_favoritesIsOn', () {
    expect(libraryCollection(state(LibraryTab.favorites)).cells, [
      const LibraryHeadCell(),
      const LibrarySectionCell(LibraryFavoritesSection.artists),
      LibraryArtistCell(artist),
      const LibrarySectionCell(LibraryFavoritesSection.songs),
      LibrarySongCell(song, 0, favorite: true),
    ]);
  });

  test('should_listOnlyTheGroupPicked_when_favoritesIsNarrowed', () {
    final favorites = state(LibraryTab.favorites);
    expect(favorites.favoritesSectionsOffered, [LibraryFavoritesSection.artists, LibraryFavoritesSection.songs]);
    expect(libraryCollection(favorites.copyWith(favoritesSection: LibraryFavoritesSection.songs)).cells, [
      const LibraryHeadCell(),
      LibrarySongCell(song, 0, favorite: true),
    ]);
    // A group the favorites don't hold reads as all of them.
    expect(
      libraryCollection(favorites.copyWith(favoritesSection: LibraryFavoritesSection.albums)).cells,
      libraryCollection(favorites).cells,
    );
  });

  test('should_offerTheInboxsKindsInOrder_when_itHoldsTwoOrMore', () {
    expect(inboxKindsOffered([InboxKind.playlist, InboxKind.song, InboxKind.song]), [InboxKind.song, InboxKind.playlist]);
    expect(inboxKindsOffered([InboxKind.album]), isEmpty);
  });

  test('should_endSongsWithItsFoot_when_morePagesFollow', () {
    final cells = libraryCollection(state(LibraryTab.songs, songsMore: SongsMore.available)).cells;
    expect(cells.last, const LibraryFootCell(SongsMore.available));
  });

  test('should_giveScrollerToGridViewsAndPlaylists_when_asked', () {
    expect(LibraryTab.values.where(libraryHasFastScroller), [
      LibraryTab.all,
      LibraryTab.playlists,
      LibraryTab.artists,
      LibraryTab.albums,
    ]);
    // Playlists' handle has no labels.
    expect(libraryCollection(state(LibraryTab.playlists)).sections, isEmpty);
  });

  group('morph labels', () {
    final steps = [for (var i = 0; i <= 100; i++) i / 100];

    test('should_showEachLayoutsLabelsWhole_when_atRest', () {
      expect(libraryTitleAlpha(0), 1);
      expect(libraryTitleAlpha(1), 1);
      expect(libraryGridOnlyAlpha(0), 1);
      expect(libraryListOnlyAlpha(0), 0);
      expect(libraryGridOnlyAlpha(1), 0);
      expect(libraryListOnlyAlpha(1), 1);
    });

    test('should_hideEveryLabel_when_theCellsAreMidWay', () {
      for (final p in steps.where((p) => p >= 0.3 && p <= 0.7)) {
        expect(libraryTitleAlpha(p), 0, reason: 'title at $p');
        expect(libraryGridOnlyAlpha(p), 0, reason: 'grid subtitle at $p');
        expect(libraryListOnlyAlpha(p), 0, reason: 'list subtitle at $p');
      }
    });

    test('should_neverShowBothSubtitles_when_morphingEitherWay', () {
      for (final p in [...steps, -0.1, 1.1]) {
        expect(libraryGridOnlyAlpha(p) == 0 || libraryListOnlyAlpha(p) == 0, isTrue, reason: 'both at $p');
        expect(libraryGridTitleAlpha(p) == 0 || libraryListTitleAlpha(p) == 0, isTrue, reason: 'two titles at $p');
      }
    });
  });
}
