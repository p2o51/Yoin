import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/now_playing_screen.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/wave_progress_bar.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';
import 'package:yoin/ui/component/track_menu_sheet.dart';

import '../support/nowplaying_fakes.dart';

/// Device QA (MateBook / Mate 70 Air, 2026-11-15): Now Playing fixes.
Future<NowPlayingOverlayController> _pump(WidgetTester tester, Size size) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final tracks = [
    for (var i = 0; i < 2; i++)
      Track(id: MediaId.subsonic('t$i'), title: 'Song $i', artist: 'Artist $i', album: 'Album', durationSec: 200),
  ];
  final playback = NowPlayingFakeController(playingState(tracks));
  final source = NowPlayingFakeSource(
    lyrics: {
      't0': SyncedLyrics([for (var i = 0; i < 30; i++) LyricLine(i * 4000, 'line $i')]),
    },
  );
  final controller = NowPlayingOverlayController(vsync: tester);
  addTearDown(controller.dispose);
  controller.window = YoinWindowInfo(size.width, size.height);
  controller.height = size.height;
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        ...nowPlayingOverrides(controller: playback, source: source),
        upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
      ],
      child: MaterialApp(
        home: Material(
          child: NowPlayingOverlayScope(
            controller: controller,
            child: NowPlayingScreen(controller: controller),
          ),
        ),
      ),
    ),
  );
  controller.openPlayer();
  await tester.pumpAndSettle();
  return controller;
}

final _cover = find.byKey(const ValueKey('np-stage-cover'));

Future<void> _expectMenuOnLongPressAndRightClick(WidgetTester tester) async {
  expect(_cover, findsOneWidget);
  await tester.longPress(_cover);
  await tester.pumpAndSettle();
  expect(find.byType(TrackMenuSheet), findsOneWidget);
  Navigator.of(tester.element(find.byType(TrackMenuSheet))).pop();
  await tester.pumpAndSettle();
  expect(find.byType(TrackMenuSheet), findsNothing);
  await tester.tap(_cover, buttons: kSecondaryButton);
  await tester.pumpAndSettle();
  expect(find.byType(TrackMenuSheet), findsOneWidget);
}

void main() {
  group('cover song menu', () {
    testWidgets('should_openSongMenu_when_phoneCoverLongPressed', (tester) async {
      await _pump(tester, const Size(412, 892));
      await _expectMenuOnLongPressAndRightClick(tester);
    });

    testWidgets('should_openSongMenu_when_landscapeCoverLongPressed', (tester) async {
      await _pump(tester, const Size(892, 412));
      await _expectMenuOnLongPressAndRightClick(tester);
    });

    testWidgets('should_openSongMenu_when_dualPaneCoverLongPressed', (tester) async {
      final c = await _pump(tester, const Size(1280, 800));
      if (!c.fullscreen) {
        c.toggleFullscreen();
        await tester.pumpAndSettle();
      }
      expect(c.frame.presentation, NowPlayingPresentation.dualPane);
      await _expectMenuOnLongPressAndRightClick(tester);
    });

    testWidgets('should_stillFocus_when_coverTapped', (tester) async {
      final c = await _pump(tester, const Size(412, 892));
      await tester.tap(_cover);
      await tester.pumpAndSettle();
      expect(c.stage, NowPlayingStage.immersive);
    });
  });

  testWidgets('should_enableRecenterKeyOnlyWhileScrolledAway_when_expanded', (tester) async {
    final c = await _pump(tester, const Size(412, 892));
    c.expandStage();
    await tester.pumpAndSettle();
    expect(c.stage, NowPlayingStage.expanded);
    final key = find.byKey(const ValueKey('lyrics-tool-recenter'));
    bool enabled() => tester.widget<Semantics>(key).properties.enabled ?? false;
    expect(key, findsOneWidget, reason: 'Android keeps Recenter in the tools row, disabled while following');
    expect(enabled(), isFalse);

    await tester.drag(find.text('line 6').last, const Offset(0, -300));
    await tester.pumpAndSettle();
    expect(enabled(), isTrue);

    await tester.tap(key);
    await tester.pumpAndSettle();
    expect(enabled(), isFalse);
  });

  group('lyricsEdgeMask', () {
    /// The mask's alpha [y] down a window [height] tall.
    double alphaAt(({List<Color> colors, List<double> stops}) mask, double y, double height) {
      final t = y / height;
      final i = mask.stops.lastIndexWhere((s) => s <= t).clamp(0, mask.stops.length - 2);
      final span = mask.stops[i + 1] - mask.stops[i];
      final k = span <= 0 ? 0.0 : (t - mask.stops[i]) / span;
      return mask.colors[i].a + (mask.colors[i + 1].a - mask.colors[i].a) * k;
    }

    test('should_fadeAsAndroid_when_smallWindow', () {
      const height = 124.0;
      final mask = lyricsEdgeMask(height, fadeTop: 16, fadeBottom: 24, eased: true);
      expect(mask.colors.length, mask.stops.length);
      for (var i = 1; i < mask.stops.length; i++) {
        expect(mask.stops[i], greaterThanOrEqualTo(mask.stops[i - 1]));
      }
      // Android's edgeFade(top = 16, bottom = 24): smoothstep, from opaque to nothing at the very edge.
      for (final (up, alpha) in const [(0.0, 0.0), (4.8, .104), (9.6, .352), (14.4, .648), (19.2, .896), (24.0, 1.0)]) {
        expect(alphaAt(mask, height - up, height), closeTo(alpha, 1e-6), reason: '$up over the foot');
        expect(alphaAt(mask, up * 16 / 24, height), closeTo(alpha, 1e-6), reason: '${up * 16 / 24} under the top');
      }
      // Under a sung line of two rows on a phone, the next line's middle is 11 dp over the foot: still to be read.
      expect(alphaAt(mask, height - 11, height), greaterThan(.4));
    });

    /// What the small lyric pane on screen keeps of its lines, down its window: the alpha its mask really draws.
    Future<({double height, double Function(double y) at})> drawnMask(WidgetTester tester) async {
      final pane = find.byKey(const ValueKey('np-lyrics-window'));
      final found = find.descendant(of: pane, matching: find.byType(ShaderMask)).first;
      final size = tester.getSize(found);
      final shader = tester.widget<ShaderMask>(found).shaderCallback(Offset.zero & size);
      final recorder = ui.PictureRecorder();
      Canvas(recorder).drawRect(Offset.zero & size, Paint()..shader = shader);
      final picture = recorder.endRecording();
      final bytes = await tester.runAsync(() async {
        final image = await picture.toImage(1, size.height.floor());
        final data = await image.toByteData();
        image.dispose();
        return data!;
      });
      picture.dispose();
      return (height: size.height, at: (double y) => bytes!.getUint8(y.floor() * 4 + 3) / 255);
    }

    testWidgets('should_drawAndroidsRamp_when_smallPaneOnScreen', (tester) async {
      await _pump(tester, const Size(412, 892));
      final mask = await drawnMask(tester);
      final android = lyricsEdgeMask(mask.height, fadeTop: 16, fadeBottom: 24, eased: true);
      for (var y = 0.5; y < 24; y += 1) {
        expect(mask.at(y), closeTo(alphaAt(android, y, mask.height), .02), reason: '$y under the top');
        final foot = (mask.height.floor() - y).floorToDouble() + .5;
        expect(mask.at(foot), closeTo(alphaAt(android, foot, mask.height), .02), reason: '$y over the foot');
      }
    });

    test('should_keepSymmetricFades_when_fullList', () {
      final mask = lyricsEdgeMask(400, fadeTop: 64, fadeBottom: 64);
      expect(mask.stops, [0, 64 / 400, 336 / 400, 1]);
      expect(mask.colors.map((c) => c.a).toList(), [0, 1, 1, 0]);
    });
  });

  group('focusSeatOffset', () {
    const pad = NowPlayingTokens.lyricsListPadding;
    test('should_keepSungLineAbove_when_roomEnough', () {
      final offset = focusSeatOffset(currentTop: 300, currentHeight: 30, aboveTop: 250, viewport: 400);
      expect(offset, 250 - pad);
    });

    test('should_letSungLineGiveWay_when_currentWouldReachTransport', () {
      // A two-row sung line (64) over a 30 dp current line in a 120 dp window.
      final offset = focusSeatOffset(currentTop: 300, currentHeight: 30, aboveTop: 236, viewport: 120);
      final currentBottomInWindow = 300 + 30 - offset;
      expect(currentBottomInWindow, lessThanOrEqualTo(120 - NowPlayingTokens.lyricsFadeBottom + 1e-9));
      expect(300 - offset, greaterThanOrEqualTo(pad));
    });
  });

  test('should_drawTrackInInkRole_when_anyScheme', () {
    for (final b in Brightness.values) {
      final colors = ColorScheme.fromSeed(seedColor: const Color(0xFF7A4FB0), brightness: b);
      final track = waveTrackColor(colors);
      expect(track.a, closeTo(WaveBarMetrics.trackAlpha, 1e-3));
      expect(track.withValues(alpha: 1), colors.onSurfaceVariant.withValues(alpha: 1));
    }
  });
}
