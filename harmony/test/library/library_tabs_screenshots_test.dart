// Screenshots of Library's one-row tabs (YOI-92, Android #595): the Inbox, Playlists, Albums, Songs and Favorites,
// the chip on grown into its split pill, on a phone (393) and a tablet in portrait (800), light and dark, in 中文.
// Off by default:
//
//   flutter test test/library/library_tabs_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
//
// Writes PNGs into YOIN_SCREENSHOT_DIR; HarmonyOS Sans SC is read from YOIN_CJK_FONT_DIR, else ~/Library/Fonts.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

Future<void> _loadFonts() async {
  Future<void> load(String family, List<String> files) async {
    final loader = FontLoader(family);
    for (final f in files) {
      final file = File(f);
      if (file.existsSync()) loader.addFont(Future.value(ByteData.sublistView(file.readAsBytesSync())));
    }
    await loader.load();
  }

  await load('GoogleSansFlex', ['assets/fonts/GoogleSansFlex-Variable.ttf']);
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

LibraryFakeSource _source() {
  const names = ['Harbour Lights', 'Low Tide', 'Paper Moon', 'Night Walks', 'Amber Rooms', 'Saltwater', 'Glow On'];
  final albums = [
    for (var i = 0; i < names.length; i++)
      Album(
        id: MediaId.subsonic('al$i'),
        name: names[i],
        artist: 'Artist ${i % 4}',
        coverArt: CoverSourceRelative('al$i'),
        releaseType: i % 3 == 1 ? ReleaseType.single : (i % 3 == 2 ? ReleaseType.ep : ReleaseType.album),
      ),
  ];
  final tracks = [
    for (var i = 0; i < 6; i++)
      Track(id: MediaId.subsonic('s$i'), title: 'Song $i', artist: 'Artist ${i % 4}', album: albums[i].name),
  ];
  return LibraryFakeSource(
    artists: [for (var i = 0; i < 4; i++) LibraryFixtures.artist('ar$i', name: 'Artist $i', albumCount: 2)],
    albums: albums,
    playlists: [
      Playlist(id: MediaId.subsonic('pl0'), name: 'Road trip', owner: 'me', ownedByMe: true),
      Playlist(id: MediaId.subsonic('pl1'), name: 'Late night', owner: 'friend', ownedByMe: false),
      Playlist(id: MediaId.subsonic('pl2'), name: 'Run club', owner: 'me', ownedByMe: true),
    ],
    starred: Starred(artists: [LibraryFixtures.artist('ar1', name: 'Artist 1')], albums: albums.take(2).toList(), tracks: tracks),
  );
}

Future<InboxRepository> _inbox() async {
  var seq = 0;
  var now = DateTime.now().millisecondsSinceEpoch - 3600 * 1000;
  final repository =
      InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', clock: () => now += 60000, debug: false);
  for (final (kind, title) in [
    (InboxKind.song, 'Ajala'),
    (InboxKind.album, 'Blue Rev'),
    (InboxKind.song, 'Image'),
    (InboxKind.playlist, 'City Pop Essentials'),
    (InboxKind.album, 'Cherry Blossom'),
  ]) {
    await repository.add(InboxDraft(kind: kind, title: title, artist: 'Artist', origin: InboxOrigin.searched));
  }
  return repository;
}

Future<void> _capture(WidgetTester tester, GlobalKey boundary, String name) async {
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(_dir).createSync(recursive: true);
    File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 25; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

void main() {
  for (final (frame, size) in [('phone', const Size(393, 852)), ('tablet', const Size(800, 1280))]) {
    for (final brightness in Brightness.values) {
      final theme = brightness == Brightness.light ? 'light' : 'dark';
      testWidgets('library tabs $frame $theme', (tester) async {
        await tester.runAsync(_loadFonts);
        tester.view.devicePixelRatio = 1;
        tester.view.physicalSize = size;
        addTearDown(tester.view.reset);
        final repository = await tester.runAsync(_inbox);
        final container = ProviderContainer(
          overrides: [
            activeSourceProvider.overrideWith((ref) async => _source()),
            keyValueStoreProvider.overrideWithValue(InMemoryStore()),
            secretStoreProvider.overrideWithValue(InMemoryStore()),
            activityLogProvider.overrideWith((ref) async => null),
            playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
            inboxRepositoryProvider.overrideWithValue(repository!),
            inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
          ],
        );
        addTearDown(container.dispose);
        container.read(shellSectionProvider.notifier).select(YoinSection.library);
        final boundary = GlobalKey();
        await tester.pumpWidget(
          UncontrolledProviderScope(
            container: container,
            child: MaterialApp(
              theme: yoinTheme(brightness),
              locale: const Locale('zh'),
              supportedLocales: const [Locale('en'), Locale('zh')],
              localizationsDelegates: GlobalMaterialLocalizations.delegates,
              home: RepaintBoundary(key: boundary, child: const Scaffold(body: LibraryScreen())),
            ),
          ),
        );
        await _settle(tester);
        final vm = container.read(libraryViewModelProvider.notifier);
        container.read(libraryInboxOnProvider.notifier).set(true);
        await _settle(tester);
        await _capture(tester, boundary, 'harmony-$frame-$theme-inbox');
        container.read(libraryInboxOnProvider.notifier).set(false);
        for (final tab in [LibraryTab.playlists, LibraryTab.albums, LibraryTab.songs, LibraryTab.favorites]) {
          await vm.selectTab(tab);
          await _settle(tester);
          await _capture(tester, boundary, 'harmony-$frame-$theme-${tab.name}');
        }
      }, skip: _dir.isEmpty);
    }
  }
}
