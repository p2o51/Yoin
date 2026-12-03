import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/cache/detail_cache_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/detail_cache.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/library_fake_source.dart';

/// Apple Music's Songs (Android LibraryTabDataLoaderTest, PR #437): the library's songs read as pages,
/// [read] answering each `(offset, size)` ask.
class _PagedSongsSource extends LibraryFakeSource implements MusicLibraryCollection {
  _PagedSongsSource(this.read);

  Future<List<Track>> Function(int offset, int size) read;
  final asked = <int>[];

  @override
  String get provider => MediaId.providerAppleMusic;

  @override
  Set<Capability> get capabilities => const {Capability.search, Capability.librarySongs, Capability.playlistsRead};

  @override
  Future<SearchResults> searchLibrary(String query) async => const SearchResults();

  @override
  Future<List<Track>> librarySongs({int size = 100, int offset = 0}) {
    asked.add(offset);
    return read(offset, size);
  }
}

Track _song(String id, String title) => Track(id: MediaId(MediaId.providerAppleMusic, id), title: title, artist: 'Artist');

/// Page [page] of library songs, [size] of them, titled so later pages sort before earlier ones.
List<Track> _page(int page, int size) => [
  for (var n = 0; n < size; n++) _song('s${page * 100 + n}', 'Song ${(499 - (page * 100 + n)).toString().padLeft(3, '0')}'),
];

void main() {
  late Directory temp;
  late DetailCacheStore store;
  late InMemoryStore kv;
  late String profileId;

  setUp(() async {
    temp = Directory.systemTemp.createTempSync('yoin_songs');
    store = DetailCacheStore(() async => temp);
    kv = InMemoryStore();
    profileId = (await _addAccount(kv, 'ann')).id;
  });
  tearDown(() => temp.deleteSync(recursive: true));

  ProviderContainer container(_PagedSongsSource source) {
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        keyValueStoreProvider.overrideWithValue(kv),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        detailCacheStoreProvider.overrideWithValue(store),
      ],
    );
    addTearDown(c.dispose);
    c.listen(libraryViewModelProvider, (_, _) {});
    return c;
  }

  LibraryContent content(ProviderContainer c) => c.read(libraryViewModelProvider) as LibraryContent;
  List<String>? titles(ProviderContainer c) => content(c).songs?.map((t) => t.title ?? '').toList();

  Future<void> settled(ProviderContainer c) async {
    await _until(() => c.read(libraryViewModelProvider) is LibraryContent);
    await _pump();
  }

  Future<List<Track>?> kept(String profile) async {
    await store.flush();
    return (await store.readLibrarySongs(profile, MediaId.providerAppleMusic))?.value();
  }

  test('should_showFirstPageBeforeOtherPagesFinish_when_appleSongsArePaged', () async {
    final pages = List.generate(5, (_) => Completer<List<Track>>());
    final source = _PagedSongsSource((offset, size) => pages[offset ~/ 100].future);
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    unawaited(vm.selectTab(LibraryTab.songs));
    await _until(() => source.asked.length == 4);
    await _pump();
    expect(content(c).songs, isNull);
    // Four pages are asked for at once; the fifth waits for a free read.
    expect(source.asked, [0, 100, 200, 300]);

    // The first page lands while the others are still out: it shows at once, in title order.
    pages[0].complete(_page(0, 100));
    await _until(() => content(c).songs != null);
    expect(titles(c), hasLength(100));
    expect(titles(c), [...titles(c)!]..sort());
    expect(source.asked, [0, 100, 200, 300, 400]);

    // The rest land and join it, sorted into place; a short fifth page is the library's end.
    pages[2].complete(_page(2, 100));
    await _until(() => titles(c)!.length == 200);
    pages[1].complete(_page(1, 100));
    pages[3].complete(_page(3, 100));
    pages[4].complete(_page(4, 40));
    await _until(() => titles(c)!.length == 440);
    await _pump();

    expect(titles(c), [...titles(c)!]..sort());
    expect(content(c).selected, LibraryTab.songs);
    expect(content(c).songsMore, SongsMore.none);
    // The complete read is kept for the account, in Library's order.
    expect((await kept(profileId))?.map((t) => t.id).toList(), content(c).songs!.map((t) => t.id).toList());
  });

  test('should_stopEveryPageReadStillOut_when_songsAreLeft', () async {
    final pages = List.generate(5, (_) => Completer<List<Track>>());
    final source = _PagedSongsSource((offset, size) => pages[offset ~/ 100].future);
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    final selecting = vm.selectTab(LibraryTab.songs);
    await _until(() => source.asked.length == 4);
    pages[0].complete(_page(0, 100));
    await _until(() => content(c).songs != null);

    // Leaving Songs stops its load: nothing more is asked for, and what the reads still out bring is dropped.
    await vm.selectTab(LibraryTab.artists);
    await selecting;
    for (final (i, page) in pages.indexed.skip(1)) {
      page.complete(_page(i, 100));
    }
    await _pump();
    await _settle();

    // The fifth went out as the first page freed a read; nothing after leaving.
    expect(source.asked, [0, 100, 200, 300, 400]);
    expect(content(c).selected, LibraryTab.artists);
    // The page that had shown goes too, so the next visit starts whole; nothing was kept.
    expect(content(c).songs, isNull);
    expect(content(c).notice, isNull);
    expect(await kept(profileId), isNull);
  });

  test('should_stopPageReads_when_libraryLeavesTheScreen', () async {
    final pages = List.generate(5, (_) => Completer<List<Track>>());
    final source = _PagedSongsSource((offset, size) => pages[offset ~/ 100].future);
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    unawaited(vm.selectTab(LibraryTab.songs));
    await _until(() => source.asked.length == 4);
    // Leaving with every read still out: the fifth is never asked for.
    vm.onHidden();
    for (final (i, page) in pages.indexed) {
      page.complete(_page(i, 100));
    }
    await _settle();

    expect(source.asked, [0, 100, 200, 300]);
    expect(content(c).songs, isNull);
    expect(await kept(profileId), isNull);
  });

  test('should_showKeptSongsFirstThenReplaceThem_when_songsWereReadBefore', () async {
    await store.writeLibrarySongs(profileId, MediaId.providerAppleMusic, [_song('old', 'Old song')]);
    final firstPage = Completer<List<Track>>();
    final source = _PagedSongsSource(
      (offset, size) => offset == 0 ? firstPage.future : Future.value(offset == 100 ? [_song('b', 'Beta')] : const []),
    );
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    unawaited(vm.selectTab(LibraryTab.songs));
    await _until(() => content(c).songs != null);
    await _until(() => source.asked.length >= 2);
    await _settle();
    // The kept list shows at once; a page landing early doesn't cut it down to that page.
    expect(titles(c), ['Old song']);

    firstPage.complete([for (var n = 0; n < 100; n++) _song('a$n', 'Alpha ${n.toString().padLeft(3, '0')}')]);
    await _until(() => titles(c)!.length == 101);
    await _pump();

    expect(titles(c)!.last, 'Beta');
    expect(titles(c), isNot(contains('Old song')));
    expect((await kept(profileId))?.map((t) => t.title), titles(c));
  });

  test('should_keepKeptSongsSilently_when_theirRefreshFails', () async {
    await store.writeLibrarySongs(profileId, MediaId.providerAppleMusic, [_song('old', 'Old song')]);
    final source = _PagedSongsSource((offset, size) async => throw const SourceNetworkException('offline'));
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    await vm.selectTab(LibraryTab.songs);
    await _settle();

    expect(content(c).selected, LibraryTab.songs);
    expect(titles(c), ['Old song']);
    expect(content(c).notice, isNull);
    expect((await kept(profileId))?.map((t) => t.title), ['Old song']);
  });

  test('should_keepPagesReadAndNotKeepThem_when_aMiddlePageFails', () async {
    final source = _PagedSongsSource((offset, size) async {
      final page = offset ~/ 100;
      if (page == 1) throw const SourceServerException('429');
      return _page(page, page == 4 ? 10 : 100);
    });
    final c = container(source);
    await settled(c);
    final vm = c.read(libraryViewModelProvider.notifier);

    await vm.selectTab(LibraryTab.songs);
    await _settle();

    // The pages read stay and the failure is named; the partial list isn't kept.
    expect(content(c).selected, LibraryTab.songs);
    expect(content(c).songs, hasLength(310));
    expect(content(c).notice?.tab, LibraryTab.songs);
    expect(content(c).notice?.error, isA<SourceServerException>());
    expect(await kept(profileId), isNull);
  });

  test('should_stepBackAndNameSongs_when_nothingCouldBeRead', () async {
    final source = _PagedSongsSource((offset, size) async => throw const SourceNetworkException('offline'));
    final c = container(source);
    await settled(c);

    await c.read(libraryViewModelProvider.notifier).selectTab(LibraryTab.songs);
    await _pump();

    expect(content(c).selected, LibraryTab.all);
    expect(content(c).songs, isNull);
    expect(content(c).notice?.tab, LibraryTab.songs);
  });

  test('should_openWithThisAccountsKeptSongsOnly_when_anotherAccountKeptSome', () async {
    // The first account kept its Songs; the second (now active) has none kept.
    await store.writeLibrarySongs(profileId, MediaId.providerAppleMusic, [_song('ann', 'Ann song')]);
    final other = (await _addAccount(kv, 'bob')).id;
    final firstPage = Completer<List<Track>>();
    final source = _PagedSongsSource((offset, size) => offset == 0 ? firstPage.future : Future.value(const []));
    final c = container(source);
    await settled(c);

    unawaited(c.read(libraryViewModelProvider.notifier).selectTab(LibraryTab.songs));
    await _until(() => source.asked.length >= 2);
    await _settle();
    expect(content(c).songs, isNull);

    firstPage.complete([_song('bob', 'Bob song')]);
    await _until(() => content(c).songs != null);
    await _pump();

    expect(titles(c), ['Bob song']);
    expect((await kept(other))?.map((t) => t.title), ['Bob song']);
    expect((await kept(profileId))?.map((t) => t.title), ['Ann song']);
  });

  test('should_keepLibrarySongsPerAccount_when_writtenAndForgotten', () async {
    await store.writeLibrarySongs('p1', MediaId.providerAppleMusic, [_song('2', 'Beta'), _song('1', 'Alpha')]);
    await store.writeLibrarySongs('p2', MediaId.providerAppleMusic, [_song('3', 'Gamma')]);

    // In the order written (Library's), per account.
    expect((await kept('p1'))?.map((t) => t.title), ['Beta', 'Alpha']);
    expect((await kept('p2'))?.map((t) => t.title), ['Gamma']);
    expect(await store.readLibrarySongs('p3', MediaId.providerAppleMusic), isNull);

    // A name-region change drops the account's kept Songs; another account's stay.
    await store.remove('p1', DetailCacheStore.kindLibrarySongs, MediaId.providerAppleMusic);
    expect(await kept('p1'), isNull);
    expect((await kept('p2'))?.map((t) => t.title), ['Gamma']);
  });
}

Future<Profile> _addAccount(InMemoryStore kv, String name) => ProfileRepository(kv, InMemoryStore()).add(
  provider: MediaId.providerAppleMusic,
  displayName: name,
  credentials: const SubsonicCredentials(baseUrl: 'https://music.test', username: 'u', password: 'p'),
);

Future<void> _pump([int times = 30]) async {
  for (var i = 0; i < times; i++) {
    await Future<void>.delayed(Duration.zero);
  }
}

/// Lets file reads and writes land (they finish outside the microtask queue).
Future<void> _settle() async {
  for (var i = 0; i < 10; i++) {
    await Future<void>.delayed(const Duration(milliseconds: 5));
  }
}

Future<void> _until(bool Function() condition) async {
  for (var i = 0; i < 400 && !condition(); i++) {
    await Future<void>.delayed(const Duration(milliseconds: 5));
  }
  expect(condition(), isTrue, reason: 'condition never held');
}
