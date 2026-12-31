// The Apple Music album page's library row (YOI-242): what the ▾ menu says as an album goes into the library, over a
// fake Apple Music API. With --dart-define=YOIN_SCREENSHOT_DIR=/some/dir the last group writes PNGs of the menu
// (phone, English and Chinese), as album_header_screenshots_test.dart does.
import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/album_detail_screen.dart';
import 'package:yoin/library/album_library.dart';
import 'package:yoin/library/playlist_writes.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/app_messages.dart';
import 'package:yoin/shell/detail_chrome.dart';
import 'package:yoin/shell/yoin_bottom_bar.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/apple_album_fakes.dart';
import '../support/fake_playback_engine.dart';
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

void main() {
  final boundary = GlobalKey();
  late ProviderContainer container;
  final said = <String>[];

  setUpAll(() async {
    if (_dir.isNotEmpty) await _loadFonts();
  });
  setUp(() {
    said.clear();
    AppleMusicSource.albumSaveConfirmWaits = const [Duration.zero, Duration.zero];
    AlbumLibrary.now = DateTime.now;
  });

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 20; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  /// The album's page with the window's bar over it, as the shell has them.
  Future<void> open(WidgetTester tester, MusicSource source, {String lang = 'en'}) async {
    tester.view.physicalSize = const Size(412, 915) * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    container = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        playlistAccountProvider.overrideWith((ref) async => 'a'),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        appMessageSinkProvider.overrideWithValue(said.add),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
    );
    addTearDown(container.dispose);
    final navigator = GlobalKey<NavigatorState>();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: UncontrolledProviderScope(
          container: container,
          child: MaterialApp(
            navigatorKey: navigator,
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(Brightness.light).copyWith(splashFactory: NoSplash.splashFactory),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            builder: (context, child) => YoinWindowScope.measured(child: child!),
            home: Scaffold(
              body: Stack(
                children: [
                  Positioned.fill(child: AlbumDetailScreen(albumId: FakeAppleAlbums.album)),
                  Align(
                    alignment: Alignment.bottomCenter,
                    child: BarMenuNavigator(
                      navigator: navigator,
                      child: Consumer(
                        builder: (context, ref, _) => YoinBottomBar(
                          selected: YoinSection.library,
                          onSelect: (_) {},
                          detailActions: ref.watch(topDetailActionsProvider),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
    await settle(tester);
  }

  Future<void> openMenu(WidgetTester tester) async {
    await tester.tap(find.bySemanticsLabel(RegExp(r'^(More|更多).*')).last);
    await settle(tester);
  }

  Future<void> close(WidgetTester tester) async {
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(milliseconds: 1));
    await tester.pump(const Duration(milliseconds: 1));
  }

  testWidgets('should_sayWhereTheAlbumIs_when_itGoesIntoTheLibrary', (tester) async {
    final api = FakeAppleAlbums();
    await open(tester, api.source());
    await openMenu(tester);
    // Android's place: after Add to playlist, before Open in Apple Music.
    double y(String label) => tester.getCenter(find.text(label)).dy;
    expect(y('Save to library'), greaterThan(y('Add to playlist')));
    expect(y('Save to library'), lessThan(y('Open in Apple Music')));

    api.addGate = Completer();
    await tester.tap(find.text('Save to library'));
    await settle(tester);
    expect(find.text('Save to library'), findsNothing);
    await openMenu(tester);
    expect(find.text('Saving to library…'), findsOneWidget);
    // The row only says so.
    await tester.tap(find.text('Saving to library…'));
    await settle(tester);
    expect(find.text('Saving to library…'), findsOneWidget);
    expect(api.posts, hasLength(1));

    // Apple shows it while the menu is open: the row follows.
    api.addGate!.complete();
    await settle(tester);
    expect(find.text('In library'), findsOneWidget);
    await tester.tap(find.text('In library'));
    await settle(tester);
    expect(find.text('In library'), findsOneWidget);
    expect(find.text('Open in Apple Music'), findsOneWidget);
    expect(find.textContaining('Remove'), findsNothing);
    expect(api.posts, hasLength(1));
    await close(tester);
  });

  testWidgets('should_sayItFailed_andOfferItAgain_when_appleRefuses', (tester) async {
    final api = FakeAppleAlbums()..addStatus = 404;
    await open(tester, api.source());
    await openMenu(tester);
    await tester.tap(find.text('Save to library'));
    await settle(tester);
    expect(said, ["Couldn't save to library"]);
    await openMenu(tester);
    expect(find.text('Save to library'), findsOneWidget);
    await close(tester);
  });

  testWidgets('should_askAgain_when_theAppComesBack', (tester) async {
    var now = DateTime(2026, 12, 31, 12);
    AlbumLibrary.now = () => now;
    addTearDown(() => AlbumLibrary.now = DateTime.now);
    final api = FakeAppleAlbums();
    await open(tester, api.source());
    expect(container.read(albumLibraryRowProvider(FakeAppleAlbums.album)), AlbumLibraryRow.save);
    // Added in Apple Music's own app.
    for (final s in [AppLifecycleState.inactive, AppLifecycleState.hidden, AppLifecycleState.paused]) {
      tester.binding.handleAppLifecycleStateChanged(s);
    }
    api.inLibrary.addAll(api.songs);
    now = now.add(const Duration(minutes: 1));
    for (final s in [AppLifecycleState.hidden, AppLifecycleState.inactive, AppLifecycleState.resumed]) {
      tester.binding.handleAppLifecycleStateChanged(s);
    }
    await settle(tester);
    expect(container.read(albumLibraryRowProvider(FakeAppleAlbums.album)), AlbumLibraryRow.inLibrary);
    await close(tester);
  });

  testWidgets('should_leaveTheRowOut_when_theServiceHasNone', (tester) async {
    final album = LibraryFixtures.album('900', tracks: [LibraryFixtures.track('t1')]);
    await open(tester, LibraryFakeSource(albumDetails: {FakeAppleAlbums.album: album}));
    await openMenu(tester);
    expect(find.text('Add to queue'), findsOneWidget);
    expect(find.text('Save to library'), findsNothing);
    await close(tester);
  });

  group('pictures', () {
    const titles = {
      '11': 'Harbour Lights',
      '12': 'Slow Water',
      '13': 'The Last Boat',
      '14': 'Salt on the Rail',
      '15': 'Night Ferry',
    };
    for (final lang in ['en', 'zh']) {
      testWidgets('album library row $lang', (tester) async {
        Future<void> shoot(String name) => tester.runAsync(() async {
          final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
          final image = await render.toImage(pixelRatio: 2);
          final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
          Directory(_dir).createSync(recursive: true);
          File('$_dir/apple-album-harmony-$lang-$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
        });
        final api = FakeAppleAlbums(songs: titles.keys.toList(), titles: titles);
        await open(tester, api.source(), lang: lang);
        await openMenu(tester);
        await shoot('1-save');
        api.addGate = Completer();
        await tester.tap(find.text(lang == 'zh' ? '保存到资料库' : 'Save to library'));
        await settle(tester);
        await openMenu(tester);
        await shoot('2-saving');
        api.addGate!.complete();
        await settle(tester);
        await shoot('3-in-library');
        await close(tester);
      }, skip: _dir.isEmpty);
    }
  });
}
