import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/library/library_collection.dart';
import 'package:yoin/library/library_collection_view.dart';
import 'package:yoin/library/library_morph_cell.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_stores.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/yoin_fast_scroller.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

/// Library's collection (Android LibraryCollection, #436): one grid the chips filter, its cells keyed
/// alike across views, so a switch moves the cells two views share; grid ↔ list for the whole of it,
/// kept on the device.

Future<(ProviderContainer, InMemoryStore)> _pump(
  WidgetTester tester,
  LibraryFakeSource source, {
  InMemoryStore? store,
  bool reduceMotion = false,
  Size size = const Size(412, 915),
  ValueNotifier<bool>? shown,
}) async {
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = size;
  addTearDown(tester.view.reset);
  final kv = store ?? InMemoryStore();
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => source),
      keyValueStoreProvider.overrideWithValue(kv),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Builder(
          builder: (context) => MediaQuery(
            data: MediaQuery.of(context).copyWith(disableAnimations: reduceMotion),
            // As the shell keeps the page behind Home: mounted, its clocks standing still.
            child: ValueListenableBuilder(
              valueListenable: shown ?? ValueNotifier(true),
              builder: (context, on, child) => TickerMode(enabled: on, child: child!),
              child: const Scaffold(body: LibraryScreen()),
            ),
          ),
        ),
      ),
    ),
  );
  await _settle(tester);
  return (container, kv);
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 25; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

Future<void> _frames(WidgetTester tester, int n) async {
  for (var i = 0; i < n; i++) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

LibraryViewModel _vm(ProviderContainer c) => c.read(libraryViewModelProvider.notifier);

Finder _cell(String key) => find.byKey(ValueKey(key));

/// Where a cell draws now: its content, carried by the switch.
Rect _drawn(WidgetTester tester, String key) =>
    tester.getRect(find.descendant(of: _cell(key), matching: find.byType(LibraryMorphCell)).first);

final _source = LibraryFakeSource(
  artists: [for (var i = 0; i < 4; i++) LibraryFixtures.artist('ar$i', name: 'Artist $i', albumCount: 1)],
  albums: [for (var i = 0; i < 8; i++) LibraryFixtures.album('al$i', name: 'Album $i', artist: 'Artist ${i % 4}')],
  playlists: [Playlist(id: MediaId.subsonic('pl0'), name: 'Road trip', owner: 'me')],
);

void main() {
  group('filters over one collection', () {
    testWidgets('should_keepEachCellsKeyAndElement_when_switchingFilters', (tester) async {
      final (c, _) = await _pump(tester, _source);
      final albumKey = 'album:${MediaId.subsonic('al5')}';
      expect(_cell(albumKey), findsOneWidget, reason: 'All lists the album under its own key');
      final head = tester.element(_cell(const LibraryHeadCell().key));
      final collection = tester.element(find.byKey(libraryCollectionKey));

      await _vm(c).selectTab(LibraryTab.albums);
      await _settle(tester);

      expect(_cell(albumKey), findsOneWidget, reason: 'Albums lists it under the same key');
      expect(tester.element(_cell(const LibraryHeadCell().key)), same(head), reason: 'the head stays in place');
      expect(tester.element(find.byKey(libraryCollectionKey)), same(collection), reason: 'one scroll, not a page');
      expect(_cell('artist:${MediaId.subsonic('ar0')}'), findsNothing);
      expect(find.byKey(const ValueKey('library-kind-all')), findsNothing, reason: 'one kind on the shelf: no pill');
    });

    testWidgets('should_glideSharedCells_when_filterSwitches', (tester) async {
      final (c, _) = await _pump(tester, _source);
      final albumKey = 'album:${MediaId.subsonic('al5')}';
      final before = _drawn(tester, albumKey);

      await _vm(c).selectTab(LibraryTab.albums);
      await _frames(tester, 4);
      final mid = _drawn(tester, albumKey);
      await _settle(tester);
      final after = _drawn(tester, albumKey);

      expect(after.topLeft, isNot(before.topLeft), reason: 'the album has a new place in Albums');
      final travelled = (mid.topLeft - before.topLeft).distance;
      final total = (after.topLeft - before.topLeft).distance;
      expect(travelled, greaterThan(1), reason: 'it has left its old place');
      expect((after.topLeft - mid.topLeft).distance, greaterThan(1), reason: 'and is still on its way');
      expect(travelled, lessThan(total + 40));
    });

    testWidgets('should_beInPlaceAlready_when_itChangedBehindHome', (tester) async {
      final shown = ValueNotifier(true);
      addTearDown(shown.dispose);
      final (c, _) = await _pump(tester, _source, shown: shown);
      final key = 'playlist:${MediaId.subsonic('pl0')}';
      final before = _drawn(tester, key);
      shown.value = false;
      await tester.pump();
      await _vm(c).selectTab(LibraryTab.playlists);
      await _frames(tester, 4);
      shown.value = true;
      await tester.pump();
      final first = _drawn(tester, key);
      await _settle(tester);
      final rest = _drawn(tester, key);
      expect((rest.topLeft - before.topLeft).distance, greaterThan(100), reason: 'it has another place now');
      expect((rest.topLeft - first.topLeft).distance, lessThan(1), reason: 'nothing flies in when the page is shown');
      // On screen again, a switch glides as ever.
      await _vm(c).selectTab(LibraryTab.all);
      await tester.pump();
      expect((_drawn(tester, key).topLeft - rest.topLeft).distance, lessThan(1));
    });

    testWidgets('should_growFromItsOldSize_when_theNewViewHasLargerCells', (tester) async {
      final (c, _) = await _pump(tester, _source, size: const Size(1100, 800));
      final key = 'playlist:${MediaId.subsonic('pl0')}';
      final before = _drawn(tester, key);
      await _vm(c).selectTab(LibraryTab.playlists);
      await tester.pump();
      final first = _drawn(tester, key);
      expect(first.width, closeTo(before.width, 0.5));
      expect((first.topLeft - before.topLeft).distance, lessThan(0.5));
      await _frames(tester, 6);
      final between = _drawn(tester, key).width;
      await _settle(tester);
      final after = _drawn(tester, key).width;
      expect(after, greaterThan(before.width + 10));
      expect(between, inExclusiveRange(before.width + 1, after - 1));
    });

    testWidgets('should_fadeOutWhatLeaves_when_filterSwitches', (tester) async {
      final (c, _) = await _pump(tester, _source);
      expect(find.text('Artist 0'), findsWidgets);

      await _vm(c).selectTab(LibraryTab.albums);
      await _frames(tester, 2);
      final ghost = find.descendant(of: find.byType(IgnorePointer), matching: find.text('Road trip'));
      expect(ghost, findsOneWidget, reason: 'the playlist leaving still draws where it was, fading');
      await _settle(tester);
      expect(find.text('Road trip'), findsNothing);
    });

    testWidgets('should_jumpWithoutGlide_when_reducedMotion', (tester) async {
      final (c, _) = await _pump(tester, _source, reduceMotion: true);
      final albumKey = 'album:${MediaId.subsonic('al5')}';

      await _vm(c).selectTab(LibraryTab.albums);
      await tester.pump(const Duration(milliseconds: 16));
      final first = _drawn(tester, albumKey);
      await _settle(tester);
      expect(_drawn(tester, albumKey), first, reason: 'in its new place from the first frame');
    });

    testWidgets('should_offerTheKindFilter_when_albumsMixKinds', (tester) async {
      final source = LibraryFakeSource(
        albums: [
          Album(id: MediaId.subsonic('a'), name: 'Whole', releaseType: ReleaseType.album),
          Album(id: MediaId.subsonic('s'), name: 'Short', releaseType: ReleaseType.single),
        ],
      );
      final (c, _) = await _pump(tester, source);
      await _vm(c).selectTab(LibraryTab.albums);
      await _settle(tester);
      // The kinds are Albums' split pill in the chip row (YOI-92), not a line of the grid.
      expect(find.byKey(const ValueKey('library-kind-all')), findsOneWidget);

      // On a phone the pill runs past the row's end: the row scrolls on to the part.
      await tester.ensureVisible(find.byKey(const ValueKey('library-kind-singlesAndEps')));
      await tester.tap(find.byKey(const ValueKey('library-kind-singlesAndEps')));
      await _settle(tester);
      expect(_cell('album:${MediaId.subsonic('a')}'), findsNothing);
      expect(_cell('album:${MediaId.subsonic('s')}'), findsOneWidget);
    });

    testWidgets('should_giveThePlaylistsAScroller_when_playlistsIsOn', (tester) async {
      final (c, _) = await _pump(tester, _source);
      bool enabled() => tester.widget<YoinFastScroller>(find.byType(YoinFastScroller)).enabled;
      expect(enabled(), isTrue, reason: 'All');
      await _vm(c).selectTab(LibraryTab.playlists);
      await _settle(tester);
      expect(enabled(), isTrue, reason: 'Playlists: the handle alone');
      expect(tester.widget<YoinFastScroller>(find.byType(YoinFastScroller)).marks, isEmpty);
      await _vm(c).selectTab(LibraryTab.favorites);
      await _settle(tester);
      expect(enabled(), isFalse, reason: 'Favorites has none');
    });
  });

  group('grid and list', () {
    testWidgets('should_morphToRowsAndKeepIt_when_layoutToggled', (tester) async {
      final (c, store) = await _pump(tester, _source);
      final albumKey = 'album:${MediaId.subsonic('al0')}';
      final grid = tester.getSize(_cell(albumKey));
      expect(grid.height, greaterThan(grid.width), reason: 'a card: the cover and the lines under it');

      await tester.tap(find.byTooltip('Show as list'));
      await _frames(tester, 3);
      expect(c.read(libraryLayoutProvider), LibraryLayout.list);
      await _settle(tester);

      final row = tester.getSize(_cell(albumKey));
      expect(row.height, LibraryTokens.listThumb);
      expect(row.width, 412 - 32, reason: 'one row the page wide on a phone');
      expect(find.byTooltip('Show as grid'), findsOneWidget);
      expect(store.values['library.layout.v1'], 'list', reason: 'kept on the device');

      await tester.tap(find.byTooltip('Show as grid'));
      await _settle(tester);
      expect(tester.getSize(_cell(albumKey)), grid);
      expect(store.values['library.layout.v1'], 'grid');
    });

    testWidgets('should_carryTheLayoutAcrossFilters_when_switching', (tester) async {
      final (c, _) = await _pump(tester, _source);
      await tester.tap(find.byTooltip('Show as list'));
      await _settle(tester);
      await _vm(c).selectTab(LibraryTab.artists);
      await _settle(tester);
      expect(tester.getSize(_cell('artist:${MediaId.subsonic('ar0')}')).height, LibraryTokens.listThumb);
      expect(find.text('1 album'), findsWidgets, reason: "an artist row's line counts its albums");
    });

    testWidgets('should_openAsRows_when_theDeviceKeptTheList', (tester) async {
      final store = InMemoryStore()..values['library.layout.v1'] = 'list';
      await _pump(tester, _source, store: store);
      expect(tester.getSize(_cell('album:${MediaId.subsonic('al0')}')).height, LibraryTokens.listThumb);
      expect(find.byTooltip('Show as grid'), findsOneWidget);
    });

    testWidgets('should_sitRowsSideBySide_when_wideWindow', (tester) async {
      final (_, _) = await _pump(tester, _source);
      tester.view.physicalSize = const Size(1280, 800);
      await _settle(tester);
      await tester.tap(find.byTooltip('Show as list'));
      await _settle(tester);
      final columns = libraryListColumns(1280, compactHeight: false);
      expect(columns, greaterThan(1));
      final width = tester.getSize(_cell('album:${MediaId.subsonic('al0')}')).width;
      expect(width, closeTo((1280 - 32 - LibraryTokens.gridGutterH * (columns - 1)) / columns, 0.5));
    });
  });
}
