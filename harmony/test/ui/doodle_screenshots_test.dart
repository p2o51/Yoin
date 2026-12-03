// Screenshots of the empty / error state doodles (parity of Android PR #440): Library with nothing in it and
// failing to load, its search finding nothing and failing, Home and an album page failing to load, an empty
// playlist (phone and Wide), Memories with nothing kept and failing, Now Playing with no lyrics (at rest and
// expanded) and with nothing playing. A phone held portrait (412 × 915) unless named, light and dark,
// Chinese, with the app's fonts (Google Sans Flex, HarmonyOS Sans SC, Yoin Symbols); each doodle drawn in
// and resting. Off by default:
//
//   flutter test test/ui/doodle_screenshots_test.dart \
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
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/home/home_greeting_intro.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/memories/memories_motion.dart';
import 'package:yoin/memories/memories_screen.dart';
import 'package:yoin/memories/memories_ui_state.dart';
import 'package:yoin/memories/memories_view_model.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../home/home_fakes.dart';
import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';
import '../support/nowplaying_fakes.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

const _phone = Size(412, 915);
const _wide = Size(1280, 800);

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
  // The sibling checkout pubspec.yaml builds Yoin Symbols from.
  await load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
  final cjk = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
  await load('HarmonyOS Sans SC', [
    for (final w in ['Regular', 'Medium', 'Bold']) '$cjk/HarmonyOS_Sans_SC_$w.ttf',
  ]);
}

class _FixedMemories extends MemoriesViewModel {
  _FixedMemories(this.fixed);
  final MemoriesUiState fixed;

  @override
  MemoriesUiState build() => fixed;

  @override
  Future<void> ensureLoaded({int? focus}) async {}
}

/// The Memories layer, revealed.
class _MemoriesHost extends StatefulWidget {
  const _MemoriesHost();

  @override
  State<_MemoriesHost> createState() => _MemoriesHostState();
}

class _MemoriesHostState extends State<_MemoriesHost> with TickerProviderStateMixin {
  late final MemoriesRevealController _reveal = MemoriesRevealController(vsync: this);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _reveal.snapTo(0));
  }

  @override
  void dispose() {
    _reveal.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => MemoriesLayer(reveal: _reveal);
}

void main() {
  setUpAll(_loadFonts);

  Future<void> settle(WidgetTester tester, [int frames = 40]) async {
    for (var i = 0; i < frames; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  Widget app(Brightness brightness, Widget home, {YoinWindowInfo? window}) => MaterialApp(
    debugShowCheckedModeBanner: false,
    // No InkSparkle: this toolchain can't load its shader.
    theme: yoinTheme(brightness).copyWith(splashFactory: NoSplash.splashFactory),
    locale: const Locale('zh'),
    supportedLocales: const [Locale('en'), Locale('zh')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    builder: (context, child) =>
        window == null ? YoinWindowScope.measured(child: child!) : YoinWindowScope(info: window, child: child!),
    home: home,
  );

  /// Sizes the window (with a status bar), pumps [build]'s tree in a capture boundary, runs [then], writes [name].
  Future<void> shoot(
    WidgetTester tester, {
    required String name,
    Size size = _phone,
    required Widget Function(GlobalKey boundary) build,
    Future<void> Function()? then,
  }) async {
    tester.view.physicalSize = size * 2;
    tester.view.devicePixelRatio = 2;
    tester.view.padding = const FakeViewPadding(top: 36 * 2, bottom: 16 * 2);
    addTearDown(tester.view.reset);
    final boundary = GlobalKey();
    await tester.pumpWidget(build(boundary));
    await settle(tester, 10);
    if (then != null) await then();
    await settle(tester);
    final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
    await tester.runAsync(() async {
      final image = await render.toImage(pixelRatio: 2);
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    await tester.pumpWidget(const SizedBox());
    // Home's debounces and the pages' timers run out before the test ends.
    await tester.pump(const Duration(seconds: 1));
    await tester.pump(const Duration(milliseconds: 1));
  }

  ProviderContainer libraryContainer(LibraryFakeSource source) {
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
    );
    c.read(shellSectionProvider.notifier).select(YoinSection.library);
    return c;
  }

  Widget scoped(GlobalKey boundary, ProviderContainer c, Widget child) => RepaintBoundary(
    key: boundary,
    child: UncontrolledProviderScope(container: c, child: child),
  );

  const offline = SourceNetworkException('offline');

  for (final brightness in Brightness.values) {
    final tag = '${brightness.name}-zh';

    testWidgets('library empty $tag', (tester) async {
      final c = libraryContainer(LibraryFakeSource());
      addTearDown(c.dispose);
      await shoot(
        tester,
        name: 'library-empty-$tag',
        build: (b) => scoped(b, c, app(brightness, const Scaffold(body: LibraryScreen()))),
      );
    }, skip: _dir.isEmpty);

    testWidgets('library error $tag', (tester) async {
      final source = LibraryFakeSource();
      for (final call in ['getArtists', 'getAlbumList', 'getPlaylists', 'getStarred']) {
        source.failures[call] = offline;
      }
      final c = libraryContainer(source);
      addTearDown(c.dispose);
      await shoot(
        tester,
        name: 'library-error-$tag',
        build: (b) => scoped(b, c, app(brightness, const Scaffold(body: LibraryScreen()))),
      );
    }, skip: _dir.isEmpty);

    for (final failing in [false, true]) {
      testWidgets('search ${failing ? 'error' : 'no results'} $tag', (tester) async {
        final source = LibraryFakeSource(
          albums: [LibraryFixtures.album('al1', name: 'Odelay', artist: 'Beck')],
        );
        if (failing) source.failures['search'] = offline;
        final c = libraryContainer(source);
        addTearDown(c.dispose);
        await shoot(
          tester,
          name: 'search-${failing ? 'error' : 'no-results'}-$tag',
          build: (b) => scoped(b, c, app(brightness, const Scaffold(body: LibraryScreen()))),
          then: () async {
            await tester.tap(find.text('搜索资料库').first);
            await settle(tester, 10);
            await tester.enterText(find.byType(TextField).last, 'zzz');
            await settle(tester, 10);
            await tester.testTextInput.receiveAction(TextInputAction.search);
          },
        );
      }, skip: _dir.isEmpty);
    }

    testWidgets('home error $tag', (tester) async {
      HomeViewModel.clearProcessCache();
      HomeScreen.resetProcessState();
      HomeIntroLatch.reset(played: true);
      final h = await homeContainer(log: MemoryActivityLog()..failReads = true);
      await shoot(
        tester,
        name: 'home-error-$tag',
        build: (b) => scoped(b, h.container, app(brightness, const Scaffold(body: HomeScreen()))),
      );
      // Home's own timers go with its container.
      h.container.dispose();
      await tester.pump(const Duration(seconds: 5));
    }, skip: _dir.isEmpty);

    testWidgets('album error $tag', (tester) async {
      final source = LibraryFakeSource()..failures['getAlbum'] = offline;
      final c = libraryContainer(source);
      addTearDown(c.dispose);
      await shoot(
        tester,
        name: 'album-error-$tag',
        build: (b) => scoped(
          b,
          c,
          app(
            brightness,
            Builder(
              builder: (context) => Scaffold(
                body: Center(
                  child: TextButton(
                    onPressed: () => DetailRoutes.openAlbum(context, MediaId.subsonic('al1')),
                    child: const Text('open'),
                  ),
                ),
              ),
            ),
          ),
        ),
        then: () => tester.tap(find.text('open')),
      );
    }, skip: _dir.isEmpty);

    for (final (window, size) in [('phone', _phone), ('wide', _wide)]) {
      testWidgets('playlist empty $window $tag', (tester) async {
        final id = MediaId.subsonic('pl1');
        final playlist = Playlist(id: id, name: '周末', owner: 'me', songCount: 0, tracks: const []);
        final c = libraryContainer(LibraryFakeSource(playlists: [playlist], playlistDetails: {id: playlist}));
        addTearDown(c.dispose);
        await shoot(
          tester,
          name: 'playlist-empty-$window-$tag',
          size: size,
          build: (b) => scoped(
            b,
            c,
            app(
              brightness,
              Builder(
                builder: (context) => Scaffold(
                  body: Center(
                    child: TextButton(
                      onPressed: () => DetailRoutes.openPlaylist(context, id),
                      child: const Text('open'),
                    ),
                  ),
                ),
              ),
            ),
          ),
          then: () => tester.tap(find.text('open')),
        );
      }, skip: _dir.isEmpty);
    }

    for (final state in const <MemoriesUiState>[MemoriesEmpty(), MemoriesError()]) {
      final kind = state is MemoriesEmpty ? 'empty' : 'error';
      testWidgets('memories $kind $tag', (tester) async {
        final c = ProviderContainer(
          overrides: [
            keyValueStoreProvider.overrideWithValue(InMemoryStore()),
            playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
            activeSourceProvider.overrideWith((ref) async => null),
            memoriesViewModelProvider.overrideWith(() => _FixedMemories(state)),
          ],
        );
        addTearDown(c.dispose);
        await shoot(
          tester,
          name: 'memories-$kind-$tag',
          build: (b) => scoped(b, c, app(brightness, const Scaffold(body: _MemoriesHost()))),
        );
      }, skip: _dir.isEmpty);
    }

    for (final pose in ['lyrics-rest', 'lyrics-expanded', 'idle']) {
      testWidgets('now playing $pose $tag', (tester) async {
        final tracks = [
          Track(id: MediaId.subsonic('t0'), title: '晴天', artist: '周杰伦', album: '叶惠美', durationSec: 269),
          Track(id: MediaId.subsonic('t1'), title: '七里香', artist: '周杰伦', album: '七里香', durationSec: 299),
        ];
        final playback = NowPlayingFakeController(pose == 'idle' ? NowPlayingState.idle : playingState(tracks));
        final controller = NowPlayingOverlayController(vsync: tester);
        addTearDown(controller.dispose);
        final info = YoinWindowInfo(_phone.width, _phone.height);
        controller.window = info;
        controller.height = _phone.height;
        await shoot(
          tester,
          name: 'np-$pose-$tag',
          build: (b) => RepaintBoundary(
            key: b,
            child: ProviderScope(
              overrides: [
                // No lyrics for either song.
                ...nowPlayingOverrides(controller: playback, source: NowPlayingFakeSource()),
                keyValueStoreProvider.overrideWithValue(InMemoryStore()),
                secretStoreProvider.overrideWithValue(InMemoryStore()),
              ],
              child: app(
                brightness,
                Material(
                  child: NowPlayingOverlayScope(
                    controller: controller,
                    child: NowPlayingScreen(controller: controller),
                  ),
                ),
                window: info,
              ),
            ),
          ),
          then: () async {
            controller.openPlayer();
            await settle(tester, 20);
            if (pose == 'lyrics-expanded') controller.expandStage();
          },
        );
      }, skip: _dir.isEmpty);
    }
  }
}
