// Dragging the wave bar shows the song there before it seeks; sliding up onto the return mark calls it off
// (YOI-70; Android NowPlayingTransportSignal.scrubPreview / ScrubCancelMark.kt), on the whole Now Playing screen.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/playhead_clock.dart';
import 'package:yoin/nowplaying/scrub_cancel_mark.dart';
import 'package:yoin/nowplaying/wave_progress_bar.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/nowplaying_fakes.dart';

/// `--dart-define=YOIN_SCREENSHOT_DIR=…` also writes the frames.
const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

final _boundary = GlobalKey();

Future<NowPlayingFakeController> _pump(WidgetTester tester, Size size) async {
  tester.view.physicalSize = size * 2;
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  final tracks = [
    for (var i = 0; i < 2; i++)
      Track(id: MediaId.subsonic('t$i'), title: 'Song $i', artist: 'Artist $i', album: 'Album', durationSec: 200),
  ];
  final playback = NowPlayingFakeController(playingState(tracks));
  final source = NowPlayingFakeSource(
    lyrics: {
      't0': SyncedLyrics([for (var i = 0; i < 48; i++) LyricLine(i * 4000, 'line $i')]),
    },
  );
  final controller = NowPlayingOverlayController(vsync: tester);
  addTearDown(controller.dispose);
  final info = YoinWindowInfo(size.width, size.height);
  controller.window = info;
  controller.height = size.height;
  await tester.pumpWidget(
    RepaintBoundary(
      key: _boundary,
      child: ProviderScope(
        overrides: [
          ...nowPlayingOverrides(controller: playback, source: source),
          upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
        ],
        child: MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: yoinTheme(Brightness.light),
          home: YoinWindowScope(
            info: info,
            child: Material(
              child: NowPlayingOverlayScope(
                controller: controller,
                child: NowPlayingScreen(controller: controller),
              ),
            ),
          ),
        ),
      ),
    ),
  );
  controller.openPlayer();
  _playhead(tester, 21000);
  await _settle(tester);
  return playback;
}

void _playhead(WidgetTester tester, int ms) => ProviderScope.containerOf(tester.element(find.byType(NowPlayingScreen)))
    .read(playheadProvider.notifier)
    .update(Playhead(positionMs: ms, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 200000));

Future<void> _settle(WidgetTester tester) async {
  // Marquees and the wave never settle: pump a fixed time.
  for (var i = 0; i < 60; i++) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

Future<void> _shot(WidgetTester tester, String name) async {
  if (_dir.isEmpty) return;
  final render = _boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  await tester.runAsync(() async {
    final image = await render.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(_dir).createSync(recursive: true);
    File('$_dir/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
  });
}

void main() {
  setUpAll(() async {
    if (_dir.isEmpty) return;
    Future<void> load(String family, String path) async {
      final file = File(path);
      if (!file.existsSync()) return;
      await (FontLoader(family)..addFont(Future.value(ByteData.sublistView(file.readAsBytesSync())))).load();
    }

    await load('GoogleSansFlex', 'assets/fonts/GoogleSansFlex-Variable.ttf');
    await load('packages/yoin_symbols/YoinSymbols', '../../yoin-symbols/flutter/fonts/YoinSymbols.ttf');
  });

  final window = find.byKey(const ValueKey('np-lyrics-window'));
  Finder line(int i) => find.descendant(of: window, matching: find.text('line $i'));

  for (final size in const [Size(393, 852), Size(1000, 760)]) {
    final tag = '${size.width.toInt()}x${size.height.toInt()}';

    testWidgets('should_moveTheLyricsAndTimeBeforeAnySeek_when_dragged_$tag', (tester) async {
      final playback = await _pump(tester, size);
      await _shot(tester, 'scrub-$tag-0-rest');
      expect(find.text('0:21'), findsOneWidget);
      final bar = tester.getRect(find.byType(WaveProgressBar));
      final finger = await tester.startGesture(Offset(bar.left + bar.width * 0.1, bar.center.dy));
      await finger.moveTo(Offset(bar.left + bar.width * 0.3, bar.center.dy));
      await finger.moveTo(Offset(bar.left + bar.width * 0.6 + 0.5, bar.center.dy));
      await _settle(tester);
      await _shot(tester, 'scrub-$tag-1-drag');
      expect(find.text('2:00'), findsWidgets);
      expect(find.text('0:21'), findsNothing);
      final seat = tester.getRect(window);
      expect(seat.contains(tester.getCenter(line(30))), isTrue, reason: 'the line at 2:00');
      expect(playback.calls.where((c) => c.startsWith('seekTo')), isEmpty);

      // Up onto the return mark: back to the song's own time, and lifting there seeks nothing.
      await finger.moveTo(Offset(bar.left + bar.width * 0.6, bar.top - WaveBarMetrics.cancelLift));
      await _settle(tester);
      await _shot(tester, 'scrub-$tag-2-mark');
      expect(find.text('0:21'), findsOneWidget);
      expect(seat.contains(tester.getCenter(line(5))), isTrue, reason: 'the line at 0:21');
      await finger.up();
      await _settle(tester);
      expect(playback.calls.where((c) => c.startsWith('seekTo')), isEmpty);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('should_drawTheReturnMarkOverTheScreen_when_dragging', (tester) async {
    await _pump(tester, const Size(393, 852));
    final mark = find.descendant(of: find.byType(ScrubCancelMark), matching: find.byType(CustomPaint));
    expect(tester.renderObject(mark), paintsNothing);
    final bar = tester.getRect(find.byType(WaveProgressBar));
    final finger = await tester.startGesture(Offset(bar.left + 40, bar.center.dy));
    await finger.moveTo(Offset(bar.left + 80, bar.center.dy));
    await finger.moveTo(Offset(bar.left + 120, bar.center.dy));
    await tester.pump();
    expect(
      tester.renderObject(mark),
      paints..rrect(
        rrect: RRect.fromRectAndRadius(
          Rect.fromCenter(
            center: Offset(bar.left + 120, bar.top - WaveBarMetrics.cancelLift),
            width: WaveBarMetrics.cancelWidth,
            height: WaveBarMetrics.cancelHeight,
          ),
          const Radius.circular(WaveBarMetrics.cancelHeight / 2),
        ),
      ),
    );
    await finger.up();
    await tester.pump();
    expect(tester.renderObject(mark), paintsNothing);
    await tester.pump(const Duration(milliseconds: scrubHoldMaxMs));
  });

  testWidgets('should_holdTheSoughtLine_when_theSeekIsStillLanding', (tester) async {
    final playback = await _pump(tester, const Size(393, 852));
    final bar = tester.getRect(find.byType(WaveProgressBar));
    final finger = await tester.startGesture(Offset(bar.left + bar.width * 0.1, bar.center.dy));
    await finger.moveTo(Offset(bar.left + bar.width * 0.3, bar.center.dy));
    await finger.moveTo(Offset(bar.left + bar.width * 0.6 + 0.5, bar.center.dy));
    await finger.up();
    expect(playback.calls.where((c) => c.startsWith('seekTo')), hasLength(1));
    // The engine still reports where the song was.
    _playhead(tester, 21500);
    await _settle(tester);
    expect(find.text('2:00'), findsWidgets);
    expect(tester.getRect(window).contains(tester.getCenter(line(30))), isTrue);
    _playhead(tester, 120500);
    await tester.pump(const Duration(milliseconds: scrubHoldMaxMs));
    expect(find.text('2:00'), findsWidgets);
  });
}
