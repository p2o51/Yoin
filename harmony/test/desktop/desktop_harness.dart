// The desktop shell around the real app (AppChrome + ShellScreen + Home + the album page) with fakes:
// one Subsonic account whose covers are the app's demo covers (no network), a playing queue, lyrics.
import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/highlight/lyric_highlight.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/desktop/desktop_history.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/platform/window/window_caption.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/playback_context.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/settings/account_switch.dart' show accountSwitchPrepareProvider;
import 'package:yoin/shell/app_chrome.dart';
import 'package:yoin/shell/shell_screen.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/theme/playback_theme.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/artwork_image.dart';

import '../home/home_fakes.dart';
import '../support/fake_playback_engine.dart';
import '../support/nowplaying_fakes.dart';

/// Home's fake source with lyrics, favourites and ratings, the albums' tracks, and demo covers; with
/// [playlistWrites], playlists that take songs (Add to playlist), recorded in [playlistAdds].
class DesktopFakeSource extends HomeFakeSource implements MusicMetadata, MusicWriteActions, MusicPlaylistWrites {
  DesktopFakeSource({
    super.playlists,
    super.starred,
    super.recent,
    super.albums,
    this.lyrics = const {},
    this.playlistWrites = false,
  });

  final Map<String, Lyrics?> lyrics;

  /// How long reading them takes.
  static Duration? lyricsDelay;
  final bool playlistWrites;

  /// Each Add to playlist: the playlist and the songs.
  final List<(MediaId, List<MediaId>)> playlistAdds = [];

  @override
  Set<Capability> get capabilities => {
    ...super.capabilities,
    Capability.lyrics,
    Capability.favorites,
    Capability.rating,
    if (playlistWrites) Capability.playlistAdd,
  };

  @override
  MusicWriteActions get writeActions => playlistWrites ? this : super.writeActions;

  @override
  Future<void> setFavorite(MediaId id, bool favorite) async {}
  @override
  Future<void> setRating(MediaId trackId, int rating) async {}
  @override
  Future<void> addTracksToPlaylist(MediaId playlistId, List<MediaId> tracks) async =>
      playlistAdds.add((playlistId, tracks));
  @override
  bool acceptsTracks(Playlist playlist) => true;
  @override
  Future<Playlist> createPlaylist(String name, {List<MediaId> tracks = const [], String? description}) =>
      throw const UnsupportedSourceOperation('createPlaylist');
  @override
  Future<void> renamePlaylist(MediaId playlistId, String name) async {}
  @override
  Future<void> deletePlaylist(MediaId playlistId) async {}
  @override
  Future<void> removeFromPlaylist(MediaId playlistId, List<int> positions) async {}
  @override
  Future<void> setPlaylistTracks(MediaId playlistId, List<MediaId> tracks) async {}

  @override
  MusicMetadata get metadata => this;

  @override
  String? resolveCoverUrl(CoverRef ref, {int? size}) => DemoArtwork.url(ref.storageKey.hashCode.abs());

  @override
  Future<Lyrics?> getLyrics(Track track) async {
    if (lyricsDelay case final delay?) await Future<void>.delayed(delay);
    return lyrics[track.id.rawId];
  }

  @override
  Future<TrackNames?> alternateNames(Track track) async => null;
}

/// A 2-in-1 window's caption (the title bar hidden, the three buttons at the top right).
class FakeCaptionHost implements WindowCaptionHost {
  const FakeCaptionHost([
    this.caption = const WindowCaption(active: true, height: 40, buttonsRight: 8, buttonsWidth: 120),
  ]);

  final WindowCaption caption;

  @override
  Future<WindowCaption> read() async => caption;
  @override
  void listen(ValueChanged<WindowCaption>? onChanged) {}
  @override
  Future<void> startMoving() async {}
  @override
  Future<void> toggleMaximize() async {}
}

const _lines = [
  'Fog rises from the sea',
  'The lighthouse counts each ship',
  'You said far is just another near',
  'I left my name in the tide',
  'Night sailors never say goodbye',
  'Only the light is left on the shore',
  'The wind turns an old ticket over',
  'That line has not faded yet',
  'The letter north is still on its way',
  'We wait inside the echo',
];

/// The album the queue plays from: nine songs.
Album desktopAlbum() => Album(
  id: MediaId.subsonic('al0'),
  name: 'Glass Orchard',
  artist: 'The Meridians',
  coverArt: const CoverSourceRelative('al0'),
  year: 2019,
  songCount: 9,
  tracks: desktopTracks(),
);

List<Track> desktopTracks() => [
  for (final (i, title) in const [
    'Neon Saints',
    'Glass Orchard',
    'Copper Wire',
    'Paper Crowns',
    'Satellites',
    'Running Lights',
    'Coastline',
    'Wildfire Season',
    'Goodnight, Tokyo',
  ].indexed)
    Track(
      id: MediaId.subsonic('t$i'),
      title: title,
      artist: 'The Meridians',
      album: 'Glass Orchard',
      albumId: MediaId.subsonic('al0'),
      coverArt: const CoverSourceRelative('al0'),
      durationSec: 200 + i * 11,
      trackNumber: i + 1,
    ),
];

typedef DesktopApp = ({
  ProviderContainer container,
  NowPlayingFakeController player,
  GlobalKey boundary,
  DesktopFakeSource source,
});

/// Pumps the whole app at [size] with Settings › Appearance › Desktop layout = [mode]. [lyrics] by raw track id
/// (default: ten synced lines for the playing song, t4).
Future<DesktopApp> pumpDesktopApp(
  WidgetTester tester, {
  Size size = const Size(1280, 800),
  DesktopLayoutMode mode = DesktopLayoutMode.on,
  Brightness brightness = Brightness.dark,
  String lang = 'en',
  bool playing = true,
  WindowCaptionHost? caption,
  int frames = 40,
  bool playlistWrites = false,
  PlaybackEngine? engine,
  Future<void> Function()? onSwitchPrepare,
  Map<String, Lyrics?>? lyrics,
  List<Override> overrides = const [],
  double dpr = 2,
}) async {
  DesktopHistory.instance.reset();
  HomeViewModel.clearProcessCache();
  HomeScreen.resetProcessState();
  tester.view.physicalSize = size * dpr;
  tester.view.devicePixelRatio = dpr;
  addTearDown(tester.view.reset);
  final store = InMemoryStore();
  store.values[LyricHighlightStore.introSeenKey] = '1';
  store.values[DesktopLayoutPreference.key] = mode.key;
  final album = desktopAlbum();
  final source = DesktopFakeSource(
    playlists: [for (var i = 0; i < 6; i++) playlist('p$i')],
    recent: [for (var i = 0; i < 10; i++) album_('r$i')],
    starred: Starred(albums: [for (var i = 0; i < 12; i++) album_('n$i', starred: '2026-11-0${1 + i % 9}T00:00:00Z')]),
    albums: {'al0': album},
    lyrics: lyrics ?? {
      't4': SyncedLyrics([for (var i = 0; i < _lines.length; i++) LyricLine(i * 4000, _lines[i])]),
    },
    playlistWrites: playlistWrites,
  );
  final tracks = album.tracks;
  final player = NowPlayingFakeController(
    playing
        ? playingState(
            tracks,
            index: 4,
            context: AlbumPlaybackContext(albumId: album.id, name: album.name),
          )
        : NowPlayingState.idle,
  );
  final container = ProviderContainer(
    overrides: [
      keyValueStoreProvider.overrideWithValue(store),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      playbackEngineProvider.overrideWithValue(engine ?? FakePlaybackEngine()),
      activeSourceProvider.overrideWith((ref) async => source),
      musicSourceFactoryProvider.overrideWithValue((_) => source),
      activityLogProvider.overrideWith(
        (ref) async => MemoryActivityLog([
          albumEvent('al0', minutesAgo: 1, title: 'Glass Orchard'),
          for (var i = 1; i < 12; i++)
            i % 3 == 0 ? playlistEvent('p$i', minutesAgo: i * 7) : albumEvent('a$i', minutesAgo: i * 7),
        ]),
      ),
      homeClockProvider.overrideWithValue(() => homeTestNow),
      homeActivityDebounceProvider.overrideWithValue(const Duration(milliseconds: 5)),
      playbackControllerProvider.overrideWith(() => player),
      coverColorLoaderProvider.overrideWithValue(NowPlayingFakeColorLoader()),
      if (onSwitchPrepare != null) accountSwitchPrepareProvider.overrideWithValue(onSwitchPrepare),
      ...overrides,
    ],
  );
  await container
      .read(profileRepositoryProvider)
      .add(
        provider: MediaId.providerSubsonic,
        displayName: 'Navidrome',
        credentials: const SubsonicCredentials(baseUrl: 'https://music.test', username: 'u', password: 'p'),
      );
  final boundary = GlobalKey();
  await tester.pumpWidget(
    RepaintBoundary(
      key: boundary,
      child: UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: yoinTheme(brightness),
          locale: Locale(lang),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          navigatorKey: appNavigatorKey,
          navigatorObservers: [DesktopHistory.instance],
          builder: (context, child) => YoinWindowCaption(
            host: caption ?? const SystemTitleBarHost(),
            child: YoinWindowScope.measured(child: AppChrome(child: child!)),
          ),
          home: const ShellScreen(),
        ),
      ),
    ),
  );
  await desktopFrames(tester, frames);
  return (container: container, player: player, boundary: boundary, source: source);
}

/// Album [id] with a demo cover.
Album album_(String id, {String? starred}) => album(id, starred: starred);

Future<void> desktopFrames(WidgetTester tester, int n) async {
  for (var i = 0; i < n; i++) {
    await tester.pump(const Duration(milliseconds: 32));
  }
}

/// Unmounts the app, disposes its providers and lets its timers run out.
Future<void> finishDesktopApp(WidgetTester tester, DesktopApp app) async {
  await tester.pumpWidget(const SizedBox.shrink());
  await tester.pump(const Duration(seconds: 5));
  app.container.dispose();
  await tester.pump(const Duration(seconds: 1));
}

const desktopScreenshotDir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

Future<void> loadDesktopFonts() async {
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

Future<void> captureDesktop(WidgetTester tester, GlobalKey boundary, String name) async {
  if (desktopScreenshotDir.isEmpty) return;
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: 1.5);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(desktopScreenshotDir).createSync(recursive: true);
    File('$desktopScreenshotDir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

/// [finder]'s box (grown by [margin]) out of the window, at [pixelRatio] (the bar on its own, for review).
Future<void> captureDesktopPart(
  WidgetTester tester,
  GlobalKey boundary,
  Finder finder,
  String name, {
  double margin = 8,
  double pixelRatio = 2,
}) async {
  if (desktopScreenshotDir.isEmpty) return;
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  final part = tester.getRect(finder).inflate(margin).intersect(Offset.zero & render.size);
  await tester.runAsync(() async {
    final whole = await render.toImage(pixelRatio: pixelRatio);
    final recorder = ui.PictureRecorder();
    final src = Rect.fromLTWH(
      part.left * pixelRatio,
      part.top * pixelRatio,
      part.width * pixelRatio,
      part.height * pixelRatio,
    );
    Canvas(recorder).drawImageRect(whole, src, Offset.zero & src.size, Paint());
    final image = await recorder.endRecording().toImage(src.width.round(), src.height.round());
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(desktopScreenshotDir).createSync(recursive: true);
    File('$desktopScreenshotDir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

/// The app Navigator's context (the stage's pages).
BuildContext desktopNavigatorContext() => appNavigatorKey.currentContext!;

/// Unawaited futures a test starts on purpose.
void fire(Future<void> f) => unawaited(f);

/// The window's strip [fromTop] above its bottom edge (the bar and what rises over the page), at [pixelRatio].
Future<void> captureDesktopBottom(
  WidgetTester tester,
  GlobalKey boundary,
  String name, {
  double fromTop = 340,
  double pixelRatio = 1.5,
}) async {
  if (desktopScreenshotDir.isEmpty) return;
  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  final size = render.size;
  final part = Rect.fromLTRB(0, size.height - fromTop, size.width, size.height);
  await tester.runAsync(() async {
    final whole = await render.toImage(pixelRatio: pixelRatio);
    final recorder = ui.PictureRecorder();
    final src = Rect.fromLTWH(
      part.left * pixelRatio,
      part.top * pixelRatio,
      part.width * pixelRatio,
      part.height * pixelRatio,
    );
    Canvas(recorder).drawImageRect(whole, src, Offset.zero & src.size, Paint());
    final image = await recorder.endRecording().toImage(src.width.round(), src.height.round());
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(desktopScreenshotDir).createSync(recursive: true);
    File('$desktopScreenshotDir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}
