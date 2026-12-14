// Screenshots of Library's collection (Android PR #436): All as a grid of shaped covers, the same as
// rows, Albums with its kind filter, Playlists, Favorites (artists, albums and songs), and a frame
// mid-morph. Phone (412 × 915) and tablet (1280 × 800 landscape, 800 × 1280 portrait), light and dark,
// with the app's fonts. Off by default:
//
//   flutter test test/library/parity_library_collection_screenshots_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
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
import 'package:yoin/data/release/release_marks.dart';
import 'package:yoin/home/widgets/cover_palette.dart';
import 'package:yoin/library/library_collection.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_stores.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/artwork_image.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

CoverRef _demo(int i) => CoverUrl(DemoArtwork.url(i));

class _DemoSource extends LibraryFakeSource {
  _DemoSource({super.artists, super.albums, super.playlists, super.starred});

  @override
  String? resolveCoverUrl(CoverRef ref, {int? size}) =>
      ref is CoverUrl ? ref.url : super.resolveCoverUrl(ref, size: size);
}

const _names = [
  ('Blue', 'Joni Mitchell', ReleaseType.album),
  ('Section.80 - EP', 'Kendrick Lamar', ReleaseType.ep),
  ('In Rainbows', 'Radiohead', ReleaseType.album),
  ('HUMBLE. - Single', 'Kendrick Lamar', ReleaseType.single),
  ('Court and Spark', 'Joni Mitchell', ReleaseType.album),
  ('Kid A', 'Radiohead', ReleaseType.album),
  ('Fearless', 'Taylor Swift', ReleaseType.album),
  ('Now 100', 'Various Artists', ReleaseType.compilation),
  ('Hounds of Love', 'Kate Bush', ReleaseType.album),
  ('Ys', 'Joanna Newsom', ReleaseType.album),
  ('OK Computer', 'Radiohead', ReleaseType.album),
  ('Hejira', 'Joni Mitchell', ReleaseType.album),
];

final _albums = [
  for (final (i, (name, artist, type)) in _names.indexed)
    Album(
      id: MediaId.subsonic('al$i'),
      name: name,
      artist: artist,
      coverArt: _demo(i),
      releaseType: type,
      contentRating: i == 1 ? ContentRating.explicit : null,
      year: 1970 + i * 4,
    ),
];

final _artists = [
  for (final (i, name) in ['Joni Mitchell', 'Kendrick Lamar', 'Radiohead', 'Kate Bush', 'Taylor Swift'].indexed)
    Artist(id: MediaId.subsonic('ar$i'), name: name, albumCount: 2 + i, coverArt: _demo(i + 2)),
];

final _playlists = [
  for (final (i, name) in ['Road trip', 'Late night', 'Focus', 'Sunday morning', 'Running', 'Rainy day'].indexed)
    Playlist(
      id: MediaId.subsonic('pl$i'),
      name: name,
      owner: i.isEven ? 'me' : 'Yoin',
      coverArt: _demo(i + 1),
      songCount: 12 + i * 7,
      durationSec: 2400 + i * 900,
    ),
];

final _tracks = [
  for (final (i, (title, album)) in [
    ('A Case of You', 'Blue'),
    ('Reckoner', 'In Rainbows'),
    ('Running Up That Hill', 'Hounds of Love'),
    ('Help Me', 'Court and Spark'),
  ].indexed)
    Track(
      id: MediaId.subsonic('t$i'),
      title: title,
      artist: _albums.firstWhere((a) => a.name == album).artist,
      album: album,
      coverArt: _demo(i * 2),
      durationSec: 200 + i * 31,
    ),
];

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

Future<void> _warmCovers(WidgetTester tester) async {
  await tester.runAsync(() async {
    for (var i = 0; i < DemoArtwork.count; i++) {
      await CoverPaletteCache.instance.colorsFor(DemoArtwork.url(i), DemoArtwork(i));
    }
  });
}

Future<void> _settle(WidgetTester tester, {int frames = 25}) async {
  for (var i = 0; i < frames; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
  await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 300)));
  for (var i = 0; i < 5; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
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

const _sizes = {'phone': Size(412, 915), 'tablet-land': Size(1280, 800), 'tablet-port': Size(800, 1280)};

void main() {
  setUpAll(_loadFonts);

  Future<void> shoot(WidgetTester tester, String device, Brightness brightness, String lang) async {
    final tag = '$device-${brightness.name}-$lang';
    tester.view.physicalSize = _sizes[device]! * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    await _warmCovers(tester);
    final source = _DemoSource(
      artists: _artists,
      albums: _albums,
      playlists: _playlists,
      starred: Starred(artists: _artists.take(3).toList(), albums: _albums.take(4).toList(), tracks: _tracks),
    );
    final c = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => source),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      ],
    );
    addTearDown(c.dispose);
    c.read(shellSectionProvider.notifier).select(YoinSection.library);
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: UncontrolledProviderScope(
          container: c,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(brightness),
            locale: Locale(lang),
            supportedLocales: const [Locale('en'), Locale('zh')],
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            home: const Scaffold(body: LibraryScreen()),
          ),
        ),
      ),
    );
    final vm = c.read(libraryViewModelProvider.notifier);
    final layout = c.read(libraryLayoutProvider.notifier);
    await _settle(tester);
    await _capture(tester, boundary, 'all-grid-$tag');
    layout.choose(LibraryLayout.list);
    // Mid-morph: the covers on their way, the labels gone.
    for (var i = 0; i < 9; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    await _capture(tester, boundary, 'all-morph-$tag');
    await _settle(tester);
    await _capture(tester, boundary, 'all-list-$tag');
    layout.choose(LibraryLayout.grid);
    await _settle(tester);
    await vm.selectTab(LibraryTab.albums);
    // Mid-switch: All's artists and playlists leaving, the albums on their way.
    for (var i = 0; i < 8; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    await _capture(tester, boundary, 'albums-switch-$tag');
    await _settle(tester);
    await _capture(tester, boundary, 'albums-grid-$tag');
    vm.selectAlbumKindFilter(ReleaseKindFilter.singlesAndEps);
    await _settle(tester);
    await _capture(tester, boundary, 'albums-singles-eps-$tag');
    await vm.selectTab(LibraryTab.playlists);
    await _settle(tester);
    await _capture(tester, boundary, 'playlists-grid-$tag');
    layout.choose(LibraryLayout.list);
    await _settle(tester);
    await _capture(tester, boundary, 'playlists-list-$tag');
    layout.choose(LibraryLayout.grid);
    await vm.selectTab(LibraryTab.favorites);
    await _settle(tester);
    await _capture(tester, boundary, 'favorites-grid-$tag');
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(milliseconds: 1));
  }

  for (final device in _sizes.keys) {
    for (final brightness in Brightness.values) {
      for (final lang in ['en', 'zh']) {
        if (lang == 'zh' && device != 'phone') continue;
        testWidgets(
          'library collection $device ${brightness.name} $lang',
          (tester) => shoot(tester, device, brightness, lang),
          skip: _dir.isEmpty,
        );
      }
    }
  }
}
