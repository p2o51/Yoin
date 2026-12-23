// The letter cover (Android LetterCover.kt, YoinTokens.LetterCover, NewNameCoverTest): a playlist with no artwork, or
// under a failed one, wears its name's first letter on one of the theme's containers, everywhere it shows a cover.
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/cache/cover_cache.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/share_to_inbox.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/search/memory_search.dart';
import 'package:yoin/detail/playlist_detail_screen.dart';
import 'package:yoin/home/home_shelves.dart';
import 'package:yoin/home/home_ui_state.dart';
import 'package:yoin/home/widgets/home_artwork.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/inbox/share_receipt.dart';
import 'package:yoin/library/library_cells.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_search_memories.dart';
import 'package:yoin/library/library_search_tiles.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/library/playlist_picker_session.dart';
import 'package:yoin/platform/i18n/name_transliterator.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/settings/account_identity.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/add_to_playlist_sheet.dart';
import 'package:yoin/ui/component/artwork_image.dart';
import 'package:yoin/ui/component/component_strings.dart';
import 'package:yoin/ui/component/cover_art.dart';
import 'package:yoin/ui/component/desktop_context_menu.dart';
import 'package:yoin/ui/component/letter_cover.dart';
import 'package:yoin/ui/component/media_artwork.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../desktop/desktop_harness.dart';
import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';
import '../support/playlist_picker_fakes.dart';

final _light = yoinTheme(Brightness.light).colorScheme;

Playlist _playlist(String name, {CoverRef? cover, int? songs}) =>
    Playlist(id: MediaId.subsonic('pl-$name'), name: name, owner: 'me', coverArt: cover, songCount: songs);

/// The letter covers on screen, by the letter they draw ('' = the glyph).
List<String> _letters(WidgetTester tester, {Finder? within}) => [
  for (final p in tester.widgetList<CustomPaint>(
    within == null
        ? find.byType(CustomPaint)
        : find.descendant(of: within, matching: find.byType(CustomPaint), matchRoot: true),
  ))
    if (p.painter case LetterCoverPainter(:final letter)) letter,
];

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 25; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

Future<ProviderContainer> _pump(
  WidgetTester tester,
  Widget home, {
  LibraryFakeSource? source,
  InboxRepository? inbox,
}) async {
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => source ?? LibraryFakeSource()),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      nameTransliteratorProvider.overrideWithValue(const IdentityNameTransliterator()),
      if (inbox != null) inboxRepositoryProvider.overrideWithValue(inbox),
      if (inbox != null) inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Scaffold(body: home),
      ),
    ),
  );
  await _settle(tester);
  return container;
}

void main() {
  group('tone (NewNameCoverTest)', () {
    test('should_keepTheEmptyCover_when_thereIsNoLetter', () {
      expect(LetterCoverTokens.tone(''), 0);
      expect(LetterCoverTokens.tone(monogramOf('  ')), 0);
      expect(LetterCoverTokens.tone(monogramOf('🎧🎧')), 0);
    });

    test('should_pickTheSameTone_when_onlyTheCaseOrTheRestOfTheNameDiffers', () {
      final tone = LetterCoverTokens.tone(monogramOf('late drives'));
      expect(tone, inInclusiveRange(1, LetterCoverTokens.tones));
      expect(LetterCoverTokens.tone(monogramOf('Lost')), tone);
      expect(LetterCoverTokens.tone('l'), tone);
    });

    test('should_giveNeighbouringLettersDifferentTones', () {
      expect({for (final l in ['A', 'B', 'C']) LetterCoverTokens.tone(l)}, hasLength(3));
      expect(LetterCoverTokens.tone('玉'), inInclusiveRange(1, LetterCoverTokens.tones));
    });

    test('should_pickKotlinsTone_when_codeUnitsAreTheSame', () {
      // 1 + letter.lowercase().first().code % 3, worked out from the code units.
      const kotlin = {'A': 2, 'B': 3, 'C': 1, 'L': 1, '7': 2, 'É': 3, '玉': 1, '陈': 1, 'ß': 2, '𠮷': 1};
      expect({for (final l in kotlin.keys) l: LetterCoverTokens.tone(l)}, kotlin);
    });

    test('should_mirrorYoinTokens', () {
      final kotlin = File('../shared/src/commonMain/kotlin/com/gpo/yoin/shared/tokens/YoinTokens.kt').readAsStringSync();
      final block = kotlin.substring(kotlin.indexOf('object LetterCover {'));
      double value(String name) => double.parse(RegExp('const val $name = ([0-9.]+)').firstMatch(block)!.group(1)!);
      expect(LetterCoverTokens.letterFraction, value('LETTER_FRACTION'));
      expect(LetterCoverTokens.glyphFraction, value('GLYPH_FRACTION'));
      expect(LetterCoverTokens.tones, value('TONES'));
    });
  });

  test('should_takeTheContainersOfTheTone', () {
    void check(String letter, Color face, Color ink, Color backdrop) {
      final c = LetterCoverColors.of(letter, _light);
      expect((c.face, c.ink, c.backdrop), (face, ink, backdrop), reason: letter);
    }

    check('', _light.secondaryContainer, _light.onSecondaryContainer, _light.secondaryContainer);
    check('C', _light.primaryContainer, _light.onPrimaryContainer, _light.tertiaryContainer);
    check('A', _light.tertiaryContainer, _light.onTertiaryContainer, _light.secondaryContainer);
    check('B', _light.secondaryContainer, _light.onSecondaryContainer, _light.primaryContainer);
  });

  test('should_giveTheCardTheAppsColours', () {
    // The service card can't read the theme: its colour resources are Yoin's own scheme, written out.
    for (final (folder, brightness) in [('base', Brightness.light), ('dark', Brightness.dark)]) {
      final json = jsonDecode(
        File('ohos/entry/src/main/resources/$folder/element/color.json').readAsStringSync(),
      );
      final colors = {for (final c in json['color'] as List) c['name'] as String: c['value'] as String};
      String hex(Color c) => '#${c.toARGB32().toRadixString(16).toUpperCase()}';
      final s = yoinTheme(brightness).colorScheme;
      expect(colors['card_backdrop_1'], hex(s.primaryContainer));
      expect(colors['card_on_backdrop_1'], hex(s.onPrimaryContainer));
      expect(colors['card_pill'], hex(s.tertiaryContainer));
      expect(colors['card_on_pill'], hex(s.onTertiaryContainer));
      expect(colors['card_shelf'], hex(s.secondaryContainer));
      expect(colors['card_on_shelf'], hex(s.onSecondaryContainer));
    }
  });

  group('artwork', () {
    Widget box(Widget child) => Center(child: SizedBox.square(dimension: 96, child: child));

    testWidgets('should_wearTheLetter_when_aPlaylistHasNoUrl', (tester) async {
      await _pump(
        tester,
        box(const MediaArtwork(url: null, fallbackIcon: YoinSymbols.playlist, letterName: '#7 server')),
      );
      expect(_letters(tester), ['7']);
      expect(find.byIcon(YoinSymbols.playlist), findsNothing);
    });

    testWidgets('should_keepTheIcon_when_thereIsNoLetterName', (tester) async {
      await _pump(tester, box(const MediaArtwork(url: null, fallbackIcon: YoinSymbols.album)));
      expect(_letters(tester), isEmpty);
      expect(find.byIcon(YoinSymbols.album), findsOneWidget);
    });

    testWidgets('should_wearTheLetter_when_theCoverFails', (tester) async {
      imageCache.clear();
      ArtworkImages.install(
        CoverDiskCache(fetch: (_) async => CoverResponse(statusCode: 404, bytes: Uint8List(0))),
      );
      addTearDown(() {
        imageCache.clear();
        ArtworkImages.debugReset();
      });
      await _pump(
        tester,
        box(const CoverArt(cover: CoverSourceRelative('gone'), size: 96, radius: 4, letterName: '夜行')),
      );
      for (var i = 0; i < 4; i++) {
        await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
        await tester.pump();
      }
      expect(_letters(tester), ['夜']);
    });

    Color shapeOf(WidgetTester tester) => tester
        .widgetList<CustomPaint>(find.byType(CustomPaint))
        .map((p) => p.painter)
        .whereType<BackdropShapePainter>()
        .single
        .color;

    testWidgets('should_tintTheShapeBehindIt_when_aPlaylistHasNoArtwork', (tester) async {
      Widget cover(HomeCardKind kind, String name) =>
          Center(child: BackdropCover(cover: null, kind: kind, size: 100, letterName: name));
      await _pump(tester, cover(HomeCardKind.playlist, 'Cinema'));
      expect(_letters(tester), ['C']);
      expect(shapeOf(tester), _light.tertiaryContainer);
      await _pump(tester, cover(HomeCardKind.playlist, 'Blue'));
      expect(shapeOf(tester), _light.primaryContainer);
      await _pump(tester, cover(HomeCardKind.album, 'Cinema'));
      expect(_letters(tester), isEmpty, reason: 'an album keeps its icon');
      expect(shapeOf(tester), _light.secondaryContainer);
    });
  });

  group('places', () {
    testWidgets('should_showLetters_in_librarysGridAndList', (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(412, 915);
      addTearDown(tester.view.reset);
      final c = await _pump(
        tester,
        const LibraryScreen(),
        source: LibraryFakeSource(
          artists: [LibraryFixtures.artist('ar1')],
          albums: [LibraryFixtures.album('al1')],
          playlists: [_playlist('Road trip'), _playlist('陈的歌'), _playlist('🎧🎶')],
        ),
      );
      await c.read(libraryViewModelProvider.notifier).selectTab(LibraryTab.playlists);
      await _settle(tester);
      expect(_letters(tester), unorderedEquals(['R', '陈', '']));
      await tester.tap(find.byTooltip('Show as list'));
      await _settle(tester);
      expect(_letters(tester), unorderedEquals(['R', '陈', '']));
    });

    testWidgets('should_showLetters_in_libraryCellsAndRows', (tester) async {
      await _pump(
        tester,
        Column(
          children: [
            SizedBox(width: 160, child: PlaylistGridCell(playlist: _playlist('Night'), onTap: () {})),
            LibraryListRow(
              url: null,
              fallbackIcon: YoinSymbols.playlist,
              letterName: 'Dawn',
              title: 'Dawn',
              onTap: () {},
            ),
          ],
        ),
      );
      expect(_letters(tester), ['N', 'D']);
    });

    testWidgets('should_showLetters_in_searchsBestMatchAndTiles', (tester) async {
      final scroll = ScrollController();
      addTearDown(scroll.dispose);
      final results = SearchResults(playlists: [_playlist('rain'), _playlist('rain two'), _playlist('rain three')]);
      final page = buildLibrarySearchPage('rain', results, MemorySearchMatches.empty, const MemorySearchSnapshot());
      await _pump(
        tester,
        SearchAllTiles(
          page: page,
          query: 'rain',
          actions: SearchTileActions(
            onSong: (_) {},
            onSongLongPress: null,
            onNote: (_, _) {},
            onAlbum: (_, _) {},
            onLedgerAlbum: (_) {},
            onArtist: (_) {},
            onPlaylist: (_) {},
            onShowAll: (_) {},
          ),
          controller: scroll,
          columns: 3,
        ),
      );
      expect(_letters(tester), ['R', 'R', 'R', 'R'], reason: 'the best match and the three tiles');
    });

    testWidgets('should_showTheLetter_in_homesPlaylistCard', (tester) async {
      await _pump(tester, PlaylistShelfCard(playlist: _playlist('late drives')));
      expect(_letters(tester), ['L']);
    });

    testWidgets('should_showTheLetter_on_theEmptyPlaylistsPage', (tester) async {
      final playlist = _playlist('Élodie', songs: 0);
      await _pump(
        tester,
        PlaylistDetailScreen(playlistId: playlist.id),
        source: LibraryFakeSource(playlistDetails: {playlist.id: playlist}),
      );
      expect(_letters(tester), isNotEmpty);
      expect(_letters(tester).toSet(), {'É'});
    });

    testWidgets('should_showLetters_in_addToPlaylist', (tester) async {
      final session = PlaylistPickerSession(
        tracks: [fakeTrack('t1')],
        backend: FakePlaylistBackend(playlists: [_playlist('Road'), _playlist('夜')], songs: {}),
        strings: ComponentStrings.en,
        notice: (_, {actionLabel, onAction}) {},
      );
      await _pump(
        tester,
        Builder(
          builder: (context) =>
              TextButton(onPressed: () => showAddToPlaylistSheet(context, session: session), child: const Text('open')),
        ),
      );
      await tester.tap(find.text('open'));
      await _settle(tester);
      expect(_letters(tester, within: find.byType(AddToPlaylistSheet)), unorderedEquals(['R', '夜']));
    });

    testWidgets('should_showLetters_in_theInboxAndItsShareReceipt', (tester) async {
      final repository = InboxRepository(MemoryInboxBookStorage(), newId: () => 'e1', debug: false);
      await repository.add(
        const InboxDraft(kind: InboxKind.playlist, title: 'Mixtape', artist: 'Ann', origin: InboxOrigin.shared),
      );
      final c = await _pump(tester, const LibraryScreen(), inbox: repository);
      c.read(libraryInboxOnProvider.notifier).set(true);
      await _settle(tester);
      expect(_letters(tester), ['M']);

      final kept = ValueNotifier<ShareToInboxState>(
        const ShareToInboxKept(entryId: 'e1', kind: InboxKind.playlist, title: 'Zine', resolving: false),
      );
      addTearDown(kept.dispose);
      await _pump(tester, ShareReceipt(state: kept, onDone: () {}), inbox: repository);
      expect(_letters(tester), ['Z']);
    });

    testWidgets('should_showLetters_in_theDesktopRailAndActivities', (tester) async {
      final app = await pumpDesktopApp(tester);
      // The recent playlists carry no artwork: the rail's covers and Activities' cards.
      expect(_letters(tester), isNotEmpty);
      expect(_letters(tester).toSet(), {'P'});
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_showTheLetter_in_theDesktopMenusHead', (tester) async {
      await _pump(
        tester,
        Builder(
          builder: (context) => TextButton(
            onPressed: () => showDesktopContextMenu(
              context,
              position: const Offset(40, 40),
              builder: (_) => const DesktopMenu(
                header: DesktopMenuHeader(title: 'Dusk', letterName: 'Dusk', fallbackIcon: YoinSymbols.playlist),
                groups: [],
              ),
            ),
            child: const Text('open'),
          ),
        ),
      );
      await tester.tap(find.text('open'));
      await _settle(tester);
      expect(_letters(tester), ['D']);
    });
  });
}
