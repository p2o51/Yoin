// The rows on show between one query and the next (Android #714): the last query's stay until the typed one
// has its answer, what is on this device survives a failed service, and nothing on the page blinks.
import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart' show musicLinkLookupProvider;
import 'package:yoin/data/search/memory_search.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/library/library_search.dart';
import 'package:yoin/library/library_search_memories.dart';
import 'package:yoin/library/library_search_view.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/ui/component/yoin_loading_indicator.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

/// Answers each query with its own rows, once its gate (if any) opens.
class _Service extends LibraryFakeSource {
  final Map<String, SearchResults> answers = {};
  final Map<String, Completer<void>> gates = {};

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) async {
    searches.add(query);
    await gates[query]?.future;
    final failure = failures['search'];
    if (failure != null) throw failure;
    return answers[query] ?? const SearchResults();
  }
}

/// A service with [total] songs for any query, 20 of them first and 50 a page after.
class _Long extends _Service implements MusicSearchPages {
  static const total = 90;
  final offsets = <int>[];
  bool offline = false;

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) async =>
      SearchResults(tracks: _songs([for (var i = 0; i < 20; i++) 'n$i']).tracks, next: const SearchNext(songs: 20));

  @override
  Future<SearchMorePage> searchMore(
    String query,
    SearchMoreType type, {
    required int offset,
    bool savedLibrary = false,
  }) async {
    offsets.add(offset);
    if (offline) throw const SourceNetworkException('down');
    final end = offset + 50 < total ? offset + 50 : total;
    // One already shown comes again: it is listed once.
    return (results: _songs(['n0', for (var i = offset; i < end; i++) 'n$i']), next: end < total ? end : null);
  }
}

/// A service whose pages are written out; [membership] of its songs waits on [asked]. A page is asked for by offset.
class _Paged extends _Service implements MusicSearchPages, MusicLibraryAdds {
  final pages = <int, SearchMorePage>{};
  final offsets = <int>[];
  Completer<void>? pageGate;
  bool catalog = false;
  final memberGate = Completer<void>();

  @override
  Set<Capability> get capabilities =>
      catalog ? const {Capability.search, Capability.catalogSearch, Capability.libraryAdd} : super.capabilities;

  @override
  Future<SearchMorePage> searchMore(
    String query,
    SearchMoreType type, {
    required int offset,
    bool savedLibrary = false,
  }) async {
    offsets.add(offset);
    await pageGate?.future;
    return pages[offset]!;
  }

  @override
  Future<LibraryMembership> libraryMembership(MediaId trackId) async {
    await memberGate.future;
    return LibraryMembership.notAdded;
  }

  @override
  Future<LibraryMembership> addToLibrary(MediaId trackId) async => LibraryMembership.added;
}

class _Port implements MemorySearchPort {
  const _Port();
  @override
  Future<MemorySearchSnapshot> read() async => _ledger;
}

const _ledger = MemorySearchSnapshot(
  activeProfileId: 'p1',
  entries: [
    SearchLedgerEntry(
      id: 'song-note:1',
      kind: SearchLedgerKind.songNote,
      at: 100,
      profileId: 'p1',
      album: SearchLedgerAlbum(
        profileId: 'p1',
        provider: 'subsonic',
        albumId: 'al-1',
        name: 'Grey Album',
        artist: 'Kid',
      ),
      text: 'the bridge in the rain',
      trackTitle: 'Bridge song',
      songId: 't1',
      songProvider: 'subsonic',
      positionMs: 84000,
    ),
  ],
);

/// A link still being read until [gate] opens.
class _SlowLinks implements MusicLinkLookup {
  final gate = Completer<void>();

  @override
  Future<MusicLink?> resolve(MusicLink link) async {
    await gate.future;
    return link;
  }

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async => null;
}

SearchResults _songs(List<String> titles) =>
    SearchResults(tracks: [for (final t in titles) Track(id: MediaId.subsonic(t), title: t, artist: 'Someone')]);

final _debounce = LibrarySearchNotifier.debounce + const Duration(milliseconds: 20);

void main() {
  late _Service service;
  late ProviderContainer c;

  setUp(() {
    service = _Service();
    c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => service),
        memorySearchPortProvider.overrideWithValue(const _Port()),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
      ],
    );
  });
  tearDown(() => c.dispose());

  LibrarySearchState state() => c.read(librarySearchProvider);
  LibrarySearchNotifier search() => c.read(librarySearchProvider.notifier);

  group('state', () {
    setUp(() async {
      c.listen(librarySearchProvider, (_, _) {});
      await c.read(activeSourceProvider.future);
    });
    Future<void> settle() => Future<void>.delayed(_debounce);

    test('should_keepTheLastRows_when_typingOn', () async {
      service.answers['ab'] = _songs(['abba']);
      service.gates['abc'] = Completer();
      search().search('ab');
      await settle();
      search().search('abc');
      expect(state().isSearching, isTrue, reason: 'said as soon as the words change');
      await settle();

      expect(service.searches, ['ab', 'abc']);
      expect(state().rows.query, 'ab');
      expect(state().rows.results!.tracks.single.title, 'abba');
      expect(librarySearchPhase(state()), 'results');

      service.gates['abc']!.complete();
      await pumpEventQueue();
      expect(librarySearchPhase(state()), 'empty');
    });

    test('should_askNothing_when_typedBackToTheRowsOnShow', () async {
      service.answers['ab'] = _songs(['abba']);
      search().search('ab');
      await settle();
      search().search('abc');
      search().search('ab');
      await settle();
      expect(service.searches, ['ab']);
      expect(state().isSearching, isFalse);
      expect(state().rows.results!.tracks.single.title, 'abba');
    });

    test('should_dropTheOlderAnswer_when_typedBackWhileItWasAsked', () async {
      service.answers['ab'] = _songs(['abba']);
      service.answers['abc'] = _songs(['other']);
      service.gates['abc'] = Completer();
      search().search('ab');
      await settle();
      search().search('abc');
      await settle();
      search().search('ab');
      service.gates['abc']!.complete();
      await settle();
      expect(state().isSearching, isFalse);
      expect(state().rows.results!.tracks.single.title, 'abba');
    });

    test('should_showTheNote_when_theServiceCannotBeReached', () async {
      service.failures['search'] = const SourceNetworkException('down');
      search().search('rain');
      await settle();
      expect(state().error, isA<SourceNetworkException>());
      expect(librarySearchPhase(state()), 'results');
      search().setFilter(LibrarySearchFilter.memories);
      expect(librarySearchPhase(state()), 'results');
      // Nothing of a type the service alone has: the whole page says why.
      search().setFilter(LibrarySearchFilter.songs);
      expect(librarySearchPhase(state()), 'error');
    });

    test('should_sayNothingFoundOnlyOnceAnswered_when_searching', () async {
      service.gates['zzz'] = Completer();
      search().search('zzz');
      expect(librarySearchPhase(state()), 'searching');
      await settle();
      expect(librarySearchPhase(state()), 'searching');
      service.gates['zzz']!.complete();
      await pumpEventQueue();
      expect(librarySearchPhase(state()), 'empty');
    });

    test('should_searchAgain_when_aFailedSearchIsEditedAndRestored', () async {
      service.failures['search'] = const SourceNetworkException('down');
      search().search('abba');
      await settle();
      service.failures.clear();
      service.answers['abba'] = _songs(['abba']);
      search().search('abb');
      search().search('abba');
      await settle();
      expect(state().error, isNull);
      expect(state().rows.results!.tracks.single.title, 'abba');
    });
  });

  group('further pages', () {
    late _Paged paged;
    Future<void> settle() async {
      await Future<void>.delayed(_debounce);
      await pumpEventQueue();
    }

    setUp(() async {
      service = paged = _Paged();
      c.listen(librarySearchProvider, (_, _) {});
      await c.read(activeSourceProvider.future);
    });

    Future<void> searched(String query, SearchResults first, {int? next}) async {
      paged.answers[query] = SearchResults(tracks: first.tracks, next: SearchNext(songs: next));
      search().search(query);
      await Future<void>.delayed(_debounce);
      await pumpEventQueue();
      search().setFilter(LibrarySearchFilter.songs);
    }

    Future<void> more() async {
      await search().loadMore();
      await pumpEventQueue();
    }

    List<String> titles() => [for (final t in state().rows.results!.tracks) t.title!];

    test('should_keepTheRowsOwnMemories_when_readingOnAfterTypingOnAndBack', () async {
      paged.pages[20] = (results: _songs(['b']), next: null);
      await searched('rain', _songs(['a']), next: 20);
      // The next words' notes are read while the service is still asked.
      paged.gates['rainbow'] = Completer();
      search().search('rainbow');
      await settle();
      search().search('rain');
      final memories = state().resultsMemories;
      expect(memories!.isEmpty, isFalse);
      expect(state().memories.isEmpty, isTrue, reason: "another query's");
      await more();
      expect(titles(), ['a', 'b']);
      expect(state().resultsMemories, same(memories));
    });

    test('should_goOnFromTheLastPage_when_theWordsAreEditedAndRestored', () async {
      paged.pages[20] = (results: _songs(['b']), next: 70);
      paged.pages[70] = (results: _songs(['c']), next: null);
      await searched('ab', _songs(['a']), next: 20);
      await more();
      search().search('abc');
      search().search('ab');
      await more();
      expect(paged.offsets, [20, 70]);
      expect(titles(), ['a', 'b', 'c']);
    });

    test('should_takeThePage_when_theWordsAreRestoredWhileItIsRead', () async {
      paged.pages[20] = (results: _songs(['b']), next: null);
      paged.pageGate = Completer();
      await searched('ab', _songs(['a']), next: 20);
      unawaited(search().loadMore());
      search().search('abc');
      search().search('ab');
      paged.pageGate!.complete();
      await pumpEventQueue();
      expect(titles(), ['a', 'b']);
    });

    test('should_readOn_when_aPageHoldsOnlyRowsAlreadyShown', () async {
      paged.pages[20] = (results: _songs(['a']), next: 70);
      paged.pages[70] = (results: _songs(['b']), next: null);
      await searched('ab', _songs(['a']), next: 20);
      await more();
      expect(paged.offsets, [20, 70]);
      expect(titles(), ['a', 'b']);
    });

    test('should_stopAsking_when_theServiceIgnoresTheOffset', () async {
      for (final at in [20, 70, 120, 170]) {
        paged.pages[at] = (results: _songs(['a', 'b']), next: at + 50);
      }
      await searched('ab', _songs(['a']), next: 20);
      await more();
      await more();
      await more();
      expect(paged.offsets, [20, 70], reason: 'the second page is the first again: it does not page');
      expect(titles(), ['a', 'b']);
    });

    test('should_giveUp_when_pageAfterPageBringsNothingNew', () async {
      for (var i = 0; i < 9; i++) {
        paged.pages[20 + i * 50] = (results: _songs(i.isEven ? ['a'] : ['b']), next: 70 + i * 50);
      }
      await searched('ab', _songs(['a', 'b']), next: 20);
      await more();
      await more();
      expect(paged.offsets, hasLength(4));
    });

    test('should_goByTheServicesCount_when_fewerRowsAreShown', () async {
      paged.pages[25] = (results: _songs(['z']), next: null);
      await searched('ab', _songs([for (var i = 0; i < 19; i++) 'n$i']), next: 25);
      await more();
      expect(paged.offsets, [25]);
      expect(titles(), hasLength(20));
    });

    test('should_askNothing_when_theFirstAnswerWasAll', () async {
      await searched('ab', _songs([for (var i = 0; i < 20; i++) 'n$i']));
      await more();
      expect(paged.offsets, isEmpty);
    });

    test('should_sayWhichSongsAreInTheLibrary_when_theWordsAreEditedAndRestored', () async {
      paged.catalog = true;
      final account = ProviderContainer(
        overrides: [
          activeSourceProvider.overrideWith((ref) async => service),
          memorySearchPortProvider.overrideWithValue(const _Port()),
        ],
      );
      addTearDown(account.dispose);
      account.listen(librarySearchProvider, (_, _) {});
      await account.read(activeSourceProvider.future);
      await pumpEventQueue();
      final search = account.read(librarySearchProvider.notifier)..setScope(LibrarySearchScope.catalog);
      paged.answers['ab'] = _songs(['a', 'b', 'c', 'd', 'e']);
      search.search('ab');
      await Future<void>.delayed(_debounce);
      await pumpEventQueue();
      search.search('abc');
      search.search('ab');
      paged.memberGate.complete();
      await pumpEventQueue();
      expect(account.read(librarySearchProvider).membership, hasLength(5));
    });
  });

  test('should_finish_when_aLinkIsEditedAndRestoredWhileItIsRead', () async {
    final links = _SlowLinks();
    final linked = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => service),
        memorySearchPortProvider.overrideWithValue(const _Port()),
        musicLinkLookupProvider.overrideWithValue(links),
      ],
    );
    addTearDown(linked.dispose);
    linked.listen(librarySearchProvider, (_, _) {});
    await linked.read(activeSourceProvider.future);
    const url = 'https://open.spotify.com/track/4PTG3Z6ehGkBFwjybzWkR8';
    final search = linked.read(librarySearchProvider.notifier);
    search.search(url);
    await Future<void>.delayed(_debounce);
    // The link comes back while a letter is missing; then the letter is typed again, all within the typing pause.
    search.search(url.substring(0, url.length - 1));
    links.gate.complete();
    await pumpEventQueue();
    search.search(url);
    await Future<void>.delayed(_debounce);
    await pumpEventQueue();
    expect(linked.read(librarySearchProvider).isSearching, isFalse);
    expect(linked.read(librarySearchProvider).results, isNotNull);
  });

  test('should_searchTheWordsAgain_when_theAccountChangesUnderThem', () async {
    final other = _Service()..answers['rain'] = _songs(['Other rain']);
    service.answers['rain'] = _songs(['Rain']);
    final account = NotifierProvider<_Account, MusicSource>(() => _Account(service));
    final both = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => ref.watch(account)),
        memorySearchPortProvider.overrideWithValue(const _Port()),
      ],
    );
    addTearDown(both.dispose);
    // The album's page covers the search: nobody listens while the account changes.
    var page = both.listen(librarySearchProvider, (_, _) {});
    await both.read(activeSourceProvider.future);
    both.read(librarySearchProvider.notifier).search('rain');
    await Future<void>.delayed(_debounce);
    expect(both.read(librarySearchProvider).results!.tracks.single.title, 'Rain');
    page.pause();
    both.read(account.notifier).switchTo(other);
    await both.read(activeSourceProvider.future);
    await pumpEventQueue();

    page.resume();
    expect(both.read(librarySearchProvider).query, 'rain');
    expect(librarySearchPhase(both.read(librarySearchProvider)), 'searching', reason: 'never an empty page');
    await pumpEventQueue();
    expect(both.read(librarySearchProvider).results!.tracks.single.title, 'Other rain');
    expect(other.searches, ['rain']);
    page.close();
  });

  group('page', () {
    Future<void> open(WidgetTester tester) async {
      await tester.pumpWidget(
        UncontrolledProviderScope(
          container: c,
          child: const MaterialApp(home: Scaffold(body: LibrarySearchSurface())),
        ),
      );
      await tester.pumpAndSettle();
    }

    Future<void> type(WidgetTester tester, String text) async {
      await tester.enterText(find.byType(TextField), text);
      await tester.pump(LibrarySearchNotifier.debounce);
      await tester.pump();
    }

    /// The page goes before the container: closing the search clears it after the frame.
    Future<void> close(WidgetTester tester) async {
      await tester.pumpWidget(const SizedBox());
      await tester.pump();
    }

    /// Everything between [finder] and the page's root multiplied: how much of it is seen.
    double seen(WidgetTester tester, Finder finder) {
      var alpha = 1.0;
      tester.element(finder).visitAncestorElements((e) {
        if (e.widget case FadeTransition(:final opacity)) alpha *= opacity.value;
        if (e.widget case Opacity(:final opacity)) alpha *= opacity;
        return true;
      });
      return alpha;
    }

    testWidgets('should_keepClearInReach_when_searching', (tester) async {
      service.gates['ab'] = Completer();
      await open(tester);
      await type(tester, 'ab');
      expect(state().isSearching, isTrue);
      expect(find.byTooltip('Clear search'), findsOneWidget);
      expect(find.byType(YoinLoadingIndicator), findsWidgets);
      await tester.tap(find.byTooltip('Clear search'));
      service.gates['ab']!.complete();
      await tester.pumpAndSettle();
      expect(state().query, isEmpty);
      expect(find.byType(YoinLoadingIndicator), findsNothing);
      await close(tester);
    });

    testWidgets('should_sayTheFailureOverTheNote_when_offline', (tester) async {
      service.failures['search'] = const SourceNetworkException('down');
      await open(tester);
      await type(tester, 'rain');
      await tester.pumpAndSettle();
      expect(find.text('the bridge in the rain'), findsOneWidget);
      expect(find.text('Retry'), findsOneWidget);

      service.failures.clear();
      service.answers['rain'] = _songs(['Rain song']);
      await tester.tap(find.text('Retry'));
      await tester.pumpAndSettle();
      expect(find.text('Rain song'), findsWidgets);
      expect(find.text('the bridge in the rain'), findsOneWidget);
      expect(find.text('Retry'), findsNothing);
      await close(tester);
    });

    testWidgets('should_neverBlink_when_aTileStaysAndAnotherJoins', (tester) async {
      service.answers['z'] = _songs(['zola', 'zoda', 'zilk']);
      service.answers['zo'] = _songs(['zola', 'zoda', 'zone']);
      await open(tester);
      await type(tester, 'z');
      await tester.pumpAndSettle();
      service.gates['zo'] = Completer();
      await type(tester, 'zo');
      await tester.pump(const Duration(milliseconds: 400));
      expect(seen(tester, find.text('zoda')), closeTo(1, 0.01), reason: 'the last rows stay while the service is asked');

      service.gates['zo']!.complete();
      await tester.pump();
      await tester.pump();
      expect(find.text('zone'), findsOneWidget);
      // The page is never blank: what stays is as it was, what went is still there as what is new comes in.
      expect(seen(tester, find.text('zoda').last), closeTo(1, 0.01));
      expect(seen(tester, find.text('zilk')), greaterThan(0.5));
      expect(seen(tester, find.text('zone')), lessThan(0.5));
      await tester.pumpAndSettle();
      expect(find.text('zilk'), findsNothing);
      expect(seen(tester, find.text('zone')), closeTo(1, 0.01));

      // Backspace: the same the other way.
      service.gates['z'] = Completer()..complete();
      await type(tester, 'z');
      await tester.pump();
      expect(seen(tester, find.text('zoda').last), closeTo(1, 0.01));
      await tester.pumpAndSettle();
      expect(find.text('zone'), findsNothing);
      expect(find.text('zilk'), findsOneWidget);
      await close(tester);
    });

    testWidgets('should_slideToItsNewPlace_when_whatStaysChangesColumnOrLine', (tester) async {
      tester.view
        ..physicalSize = const Size(410, 900)
        ..devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      service.answers['z'] = _songs(['za', 'zb', 'zc', 'zd', 'zoe', 'zof', 'zog']);
      service.answers['zo'] = _songs(['zoa', 'zof', 'zog']);
      await open(tester);
      await type(tester, 'z');
      await tester.pumpAndSettle();
      Offset at(String title) => tester.getTopLeft(find.text(title).last);
      final (oldF, oldG) = (at('zof'), at('zog'));
      service.gates['zo'] = Completer();
      await type(tester, 'zo');
      await tester.pump(const Duration(milliseconds: 400));
      expect((at('zof'), at('zog')), (oldF, oldG));

      service.gates['zo']!.complete();
      await tester.pump();
      await tester.pump();
      expect(find.text('zoa'), findsWidgets);
      expect((at('zof') - oldF).distance, lessThan(1), reason: 'the first frame shows it where it was');
      expect((at('zog') - oldG).distance, lessThan(1));
      await tester.pumpAndSettle();
      expect(at('zof').dy, lessThan(oldF.dy - 50), reason: 'a line up');
      expect(at('zog').dy, closeTo(at('zof').dy, 1));
      await close(tester);
    });

    testWidgets('should_readOn_when_aTypesListIsScrolledToItsEnd', (tester) async {
      final long = _Long();
      service = long;
      await open(tester);
      await type(tester, 'n');
      await tester.pumpAndSettle();
      expect(long.offsets, isEmpty, reason: 'All leads with the first rows');
      search().setFilter(LibrarySearchFilter.songs);
      await tester.pumpAndSettle();
      long.offline = true;
      final list = find.descendant(of: find.byType(LibrarySearchResults), matching: find.byType(ListView));
      await tester.drag(list, const Offset(0, -900));
      await tester.pumpAndSettle();
      expect(long.offsets.toSet(), {20});
      final asked = long.offsets.length;
      expect(asked, 1, reason: 'a failure waits for its Retry');
      expect(state().rows.results!.tracks, hasLength(20));
      await tester.drag(list, const Offset(0, -900));
      await tester.pumpAndSettle();
      expect(long.offsets, hasLength(asked));
      expect(find.text('Retry'), findsOneWidget);

      long.offline = false;
      await tester.tap(find.text('Retry'));
      await tester.pumpAndSettle();
      expect(find.text('Retry'), findsNothing);
      for (var i = 0; i < 12; i++) {
        await tester.drag(list, const Offset(0, -900));
        await tester.pumpAndSettle();
      }
      expect(state().rows.results!.tracks.map((t) => t.title), [for (var i = 0; i < _Long.total; i++) 'n$i']);
      expect(long.offsets.skip(asked), [20, 70]);
      expect(find.text('n89'), findsOneWidget);
      await close(tester);
    });

    for (final (filter, more) in [
      (LibrarySearchFilter.songs, _songs(['far'])),
      (
        LibrarySearchFilter.albums,
        SearchResults(
          albums: [Album(id: MediaId.subsonic('far'), name: 'far', artist: 'Someone')],
        ),
      ),
    ]) {
      testWidgets('should_offerRetryAtTheEnd_when_aShortListOf${filter.name}CannotReadOn', (tester) async {
        final paged = _Paged();
        service = paged;
        paged.answers['n'] = SearchResults(
          tracks: _songs(['near']).tracks,
          albums: [Album(id: MediaId.subsonic('near'), name: 'near', artist: 'Someone')],
          next: const SearchNext(songs: 20, albums: 20),
        );
        await open(tester);
        await type(tester, 'n');
        await tester.pumpAndSettle();
        // No page 20 yet: reading it fails.
        search().setFilter(filter);
        await tester.pumpAndSettle();
        expect(paged.offsets, [20]);
        expect(find.text('near'), findsOneWidget);
        expect(find.text('Retry'), findsOneWidget);

        paged.pages[20] = (results: more, next: null);
        await tester.tap(find.text('Retry'));
        await tester.pumpAndSettle();
        expect(find.text('far'), findsOneWidget);
        expect(find.text('Retry'), findsNothing);
        await close(tester);
      });
    }

    testWidgets('should_replaceRowsAtOnce_when_motionIsReduced', (tester) async {
      tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(
        disableAnimations: true,
      );
      addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
      service.answers['z'] = _songs(['zola', 'zilk', 'zoda']);
      service.answers['zo'] = _songs(['zola', 'zone', 'zoda']);
      await open(tester);
      await type(tester, 'z');
      await tester.pump();
      await type(tester, 'zo');
      await tester.pump();
      expect(find.text('zilk'), findsNothing);
      expect(seen(tester, find.text('zone')), 1);
      await close(tester);
    });
  });
}

class _Account extends Notifier<MusicSource> {
  _Account(this.first);
  final MusicSource first;
  @override
  MusicSource build() => first;
  void switchTo(MusicSource source) => state = source;
}
