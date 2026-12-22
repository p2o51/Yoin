// The playing song's cover backdrop holds the rounded Triangle in Library and on Home (YOI-72; Android
// PressShapeMorph.kt rememberHeldMorphShape, WidgetBackdropArtwork songId).
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/activity/activity.dart';
import 'package:yoin/data/highlight/lyric_highlight.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/home/activity_bento.dart';
import 'package:yoin/home/home_ui_state.dart';
import 'package:yoin/home/jump_back_in.dart';
import 'package:yoin/home/lyric_highlight_section.dart';
import 'package:yoin/home/lyric_highlight_view_model.dart';
import 'package:yoin/home/widgets/elastic_press.dart';
import 'package:yoin/home/widgets/home_artwork.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/library/library_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/shapes/shape_path.dart';

import '../support/library_fake_source.dart';
import '../support/nowplaying_fakes.dart';

/// `--dart-define=YOIN_SCREENSHOT_DIR=…` also writes the Library frames.
const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

final _songs = nowPlayingTracks(3);

Future<NowPlayingFakeController> _pump(WidgetTester tester, Widget child, {bool reduceMotion = false}) async {
  final playback = NowPlayingFakeController(playingState(_songs));
  await tester.pumpWidget(
    ProviderScope(
      overrides: nowPlayingOverrides(controller: playback),
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Builder(
          builder: (context) => MediaQuery(
            data: MediaQuery.of(context).copyWith(disableAnimations: reduceMotion),
            child: Material(child: Center(child: child)),
          ),
        ),
      ),
    ),
  );
  await tester.pump(const Duration(milliseconds: 100));
  return playback;
}

/// A point of the unit [inside] shape that [outside] leaves out, in [size].
Offset _only(RoundedPolygon inside, RoundedPolygon outside, Size size) {
  Path scaled(RoundedPolygon p) => p.toPath().transform(Matrix4.diagonal3Values(size.width, size.height, 1).storage);
  final a = scaled(inside);
  final b = scaled(outside);
  for (var y = 0.02; y < 1; y += 0.02) {
    for (var x = 0.02; x < 1; x += 0.02) {
      final p = Offset(x * size.width, y * size.height);
      if (a.contains(p) && !b.contains(p)) return p;
    }
  }
  throw StateError('no such point');
}

void _expectShape(WidgetTester tester, Finder cover, RoundedPolygon shape, {String? reason}) {
  final backdrop = find.descendant(
    of: cover,
    matching: find.byWidgetPredicate((w) => w is CustomPaint && w.painter is BackdropShapePainter),
  );
  final other = shape == MaterialShapes.triangle ? MaterialShapes.circle : MaterialShapes.triangle;
  final size = tester.getSize(backdrop);
  expect(
    backdrop,
    paints..path(includes: [_only(shape, other, size)], excludes: [_only(other, shape, size)]),
    reason: reason,
  );
}

Finder _coverOf(MediaId id) => find.byWidgetPredicate((w) => w is BackdropCover && w.songId == id);

HomeActivityEntry _entry(Track song) => HomeActivityEntry(
  stableId: 'a-${song.id}',
  entityType: ActivityEntityType.song,
  entityKey: 'song:${song.id.rawId}',
  title: song.title!,
  subtitle: song.artist,
  timestampMs: 0,
  target: HomePlaySong(song),
);

void main() {
  group('BackdropCover', () {
    Widget cover(MediaId? songId, {bool pressMorph = false}) =>
        BackdropCover(cover: null, kind: HomeCardKind.song, size: 100, songId: songId, pressMorph: pressMorph);

    testWidgets('should_holdTheTriangle_when_itsSongIsTheCurrentOne', (tester) async {
      await _pump(tester, cover(_songs[0].id));
      _expectShape(tester, find.byType(BackdropCover), MaterialShapes.triangle);
    });

    testWidgets('should_springThereAndBack_when_theSongComesAndGoes', (tester) async {
      final playback = await _pump(tester, cover(_songs[1].id));
      final it = find.byType(BackdropCover);
      _expectShape(tester, it, MaterialShapes.circle);
      BackdropShapePainter painter() => tester
          .widgetList<CustomPaint>(find.descendant(of: it, matching: find.byType(CustomPaint)))
          .map((p) => p.painter)
          .whereType<BackdropShapePainter>()
          .single;
      expect(painter().morph, same(kAlwaysDismissedAnimation), reason: 'a cell that never played has no spring');
      playback.emit(playingState(_songs, index: 1));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 60));
      expect(painter().morph.value, inExclusiveRange(0, 1), reason: 'on its way');
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.triangle);
      playback.emit(playingState(_songs, index: 2));
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.circle);
    });

    testWidgets('should_holdTheTriangle_when_theSongIsPaused', (tester) async {
      final playback = await _pump(tester, cover(_songs[0].id));
      playback.emit(playingState(_songs, playWhenReady: false));
      await tester.pumpAndSettle();
      _expectShape(tester, find.byType(BackdropCover), MaterialShapes.triangle);
    });

    testWidgets('should_changeAtOnce_when_motionIsReduced', (tester) async {
      final playback = await _pump(tester, cover(_songs[1].id), reduceMotion: true);
      playback.emit(playingState(_songs, index: 1));
      await tester.pump();
      await tester.pump();
      _expectShape(tester, find.byType(BackdropCover), MaterialShapes.triangle);
    });

    testWidgets('should_stayItsOwnShape_when_noSongIsNamed', (tester) async {
      await _pump(tester, cover(null));
      _expectShape(tester, find.byType(BackdropCover), MaterialShapes.circle);
    });

    testWidgets('should_keepTheTriangle_when_thePlayingCardIsPressedAndLetGo', (tester) async {
      final playback = await _pump(tester, ElasticPress(onTap: () {}, child: cover(_songs[0].id, pressMorph: true)));
      final it = find.byType(BackdropCover);
      final finger = await tester.startGesture(tester.getCenter(it));
      await tester.pump(const Duration(milliseconds: 300));
      await finger.up();
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.triangle);
      // Another song: a press still morphs it, and it lets go to the circle.
      playback.emit(playingState(_songs, index: 1));
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.circle);
      final again = await tester.startGesture(tester.getCenter(it));
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.triangle);
      await again.up();
      await tester.pumpAndSettle();
      _expectShape(tester, it, MaterialShapes.circle);
    });
  });

  group('Home', () {
    final card = HomeWidgetCard(
      stableId: 'c',
      kind: HomeCardKind.song,
      title: 'Song 0',
      subtitle: 'Artist 0',
      target: HomePlaySong(_songs[0]),
    );
    final places = <String, Widget>{
      'aJumpBackInCover': JbiCoverCell(card: card, coverSide: 128),
      'aSignalCard': JbiSignalCard(
        card: HomeWidgetCard(
          stableId: 's',
          kind: HomeCardKind.song,
          title: 'Song 0',
          subtitle: 'Artist 0',
          target: HomePlaySong(_songs[0]),
          signal: const JbiSignal(scoreText: '9.0'),
        ),
        coverSide: 128,
      ),
      'theActivityHero': ActivityHeroCard(entry: _entry(_songs[0]), timeAgo: 'now'),
      'aSmallActivity': ActivitySmallCard(entry: _entry(_songs[0]), timeAgo: 'now'),
      'aWideActivity': ActivityWideCard(entry: _entry(_songs[0]), timeAgo: 'now'),
      'aLyricCard': LyricHighlightCard(
        card: HomeLyricHighlight(
          songId: _songs[0].id,
          title: 'Song 0',
          artist: 'Artist 0',
          album: 'Album',
          albumId: null,
          coverKey: null,
          durationMs: 200000,
          text: 'a line',
          startMs: 0,
          kind: LyricHighlightBucket.user,
        ),
        onPlay: () {},
      ),
    };
    for (final MapEntry(key: name, value: place) in places.entries) {
      testWidgets('should_turnTheTriangleOnlyWhileItsSongPlays_when_$name', (tester) async {
        final playback = await _pump(tester, SizedBox(width: 340, height: 300, child: place));
        _expectShape(tester, find.byType(BackdropCover), MaterialShapes.triangle);
        playback.emit(playingState(_songs, index: 1));
        await tester.pump();
        for (var i = 0; i < 60; i++) {
          await tester.pump(const Duration(milliseconds: 16));
        }
        _expectShape(tester, find.byType(BackdropCover), MaterialShapes.circle);
        await tester.pumpWidget(const SizedBox());
        await tester.pump(const Duration(seconds: 1));
      });
    }

    test('should_nameNoSong_when_theCardOpensAnAlbum', () {
      final album = HomeOpenArtist(MediaId.subsonic('ar'), 'A');
      expect(homeTargetSongId(album), isNull);
      expect(homeTargetSongId(HomePlaySong(_songs[0])), _songs[0].id);
    });
  });

  testWidgets('should_turnOnlyThePlayingSong_when_libraryListsSongs', (tester) async {
    tester.view.devicePixelRatio = 1;
    tester.view.physicalSize = const Size(412, 700);
    addTearDown(tester.view.reset);
    if (_dir.isNotEmpty) {
      await (FontLoader('GoogleSansFlex')..addFont(
            Future.value(ByteData.sublistView(File('assets/fonts/GoogleSansFlex-Variable.ttf').readAsBytesSync())),
          ))
          .load();
    }
    final playback = NowPlayingFakeController(playingState(_songs));
    final container = ProviderContainer(
      overrides: [
        ...nowPlayingOverrides(
          controller: playback,
          source: LibraryFakeSource(starred: Starred(tracks: _songs)),
        ),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
      ],
    );
    addTearDown(container.dispose);
    container.read(shellSectionProvider.notifier).select(YoinSection.library);
    final boundary = GlobalKey();
    await tester.pumpWidget(
      RepaintBoundary(
        key: boundary,
        child: UncontrolledProviderScope(
          container: container,
          child: MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: yoinTheme(Brightness.light),
            home: const Scaffold(body: LibraryScreen()),
          ),
        ),
      ),
    );
    Future<void> settle() async {
      for (var i = 0; i < 25; i++) {
        await tester.pump(const Duration(milliseconds: 100));
      }
    }

    Future<void> shot(String name) async {
      if (_dir.isEmpty) return;
      final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
      await tester.runAsync(() async {
        final image = await render.toImage(pixelRatio: 2);
        final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
        Directory(_dir).createSync(recursive: true);
        File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
      });
    }

    await settle();
    await container.read(libraryViewModelProvider.notifier).selectTab(LibraryTab.favorites);
    await settle();
    void expectPlaying(int playing) {
      for (var i = 0; i < _songs.length; i++) {
        _expectShape(
          tester,
          _coverOf(_songs[i].id),
          i == playing ? MaterialShapes.triangle : MaterialShapes.circle,
          reason: 'song $i while $playing plays',
        );
      }
    }

    expectPlaying(0);
    await shot('library-playing-0');
    playback.emit(playingState(_songs, index: 1));
    await settle();
    expectPlaying(1);
    await shot('library-playing-1');
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 1));
  });
}
