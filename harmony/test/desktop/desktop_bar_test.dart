// The playback bar v3e's hold-to-rate (Android DesktopPlayerBarUiTest, the Mac's BottomBarUiTest), driven
// by finger and by mouse through the whole app: rate, clear + Undo (and Undo timing out), cancel, an unrated
// song's ring, the heart that never moves, a click that likes, a right click that does nothing, the play
// key's morph and the cover's panel key.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/theme/tokens.dart';

import 'desktop_harness.dart';

const _heart = ValueKey('desktop-heart');
const _ring = ValueKey('desktop-bar-ring');
const _risingBar = ValueKey('desktop-held-rating');
const _clearFace = ValueKey('desktop-ring-clear');

double? _rating(DesktopApp app) => (app.container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating;

Rect _heartRect(WidgetTester tester) => tester.getRect(find.byKey(_heart));

/// A point [x], [y] from the heart's top-left corner, laid out (the hold's own geometry).
Offset _fromHeart(WidgetTester tester, double x, double y) => _heartRect(tester).topLeft + Offset(x, y);

/// Where the pointer sets [score] in the rising bar, 16 right of the heart's centre (the prototype's demo).
Offset _scoreAt(WidgetTester tester, double score) => _fromHeart(
  tester,
  DesktopRateGeometry.heart / 2 + 16,
  DesktopRateGeometry.barBottom - (score + 0.02) / 10 * DesktopShellTokens.rateBarHeight,
);

/// On the ring (the clear button of a rated song).
Offset _onRing(WidgetTester tester) => tester.getCenter(find.byKey(_ring));

Future<TestGesture> _hold(WidgetTester tester, PointerDeviceKind kind) async {
  final gesture = await tester.startGesture(
    tester.getCenter(find.byKey(_heart)),
    kind: kind,
    buttons: kind == PointerDeviceKind.mouse ? kPrimaryMouseButton : kPrimaryButton,
  );
  await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 40));
  await desktopFrames(tester, 6);
  return gesture;
}

Future<void> _moveTo(WidgetTester tester, TestGesture gesture, Offset to) async {
  for (var i = 0; i < 6; i++) {
    await gesture.moveTo(to + Offset(0, (5 - i) * 4.0));
    await tester.pump(const Duration(milliseconds: 16));
  }
  await desktopFrames(tester, 12);
}

Future<void> _rate(DesktopApp app, double score) async {
  await app.container.read(nowPlayingViewModelProvider.notifier).commitRating(score);
}

void main() {
  for (final kind in const [PointerDeviceKind.touch, PointerDeviceKind.mouse]) {
    group('by ${kind.name}', () {
      testWidgets('should_rate_when_heldAndReleasedInTheBar', (tester) async {
        final app = await pumpDesktopApp(tester);
        expect(_rating(app), isNull);
        final gesture = await _hold(tester, kind);
        expect(find.byKey(_risingBar), findsOneWidget, reason: 'the rating bar rises');
        expect(find.text('Drag up to rate'), findsOneWidget);
        await _moveTo(tester, gesture, _scoreAt(tester, 8.6));
        expect(find.text('Release to rate'), findsOneWidget);
        expect(
          find.bySemanticsLabel('Rated 8.6 out of 10'),
          findsOneWidget,
          reason: 'the score follows the pointer, live',
        );
        expect(_rating(app), isNull, reason: 'nothing is written while held');
        await gesture.up();
        await desktopFrames(tester, 20);
        expect(_rating(app), 8.6);
        expect(find.text('Rated 8.6 · Satellites'), findsOneWidget);
        expect(app.player.calls.where((c) => c == 'toggleFavorite'), isEmpty, reason: 'a hold is not a like');
        await desktopFrames(tester, 30);
        expect(find.byKey(_risingBar), findsNothing, reason: 'the bar goes once let go');
        await finishDesktopApp(tester, app);
      });

      testWidgets('should_clearWithUndo_when_releasedOnTheRingOfARatedSong', (tester) async {
        final app = await pumpDesktopApp(tester);
        await _rate(app, 7.4);
        await desktopFrames(tester, 10);
        final gesture = await _hold(tester, kind);
        expect(find.byKey(_clearFace), findsOneWidget, reason: 'a rated song: the ring turns into the clear button');
        await _moveTo(tester, gesture, _onRing(tester));
        expect(find.text('Release to clear'), findsOneWidget);
        await gesture.up();
        await desktopFrames(tester, 20);
        expect(_rating(app), isNull);
        expect(find.text('Rating cleared'), findsOneWidget);
        await tester.tap(find.text('Undo'));
        await desktopFrames(tester, 20);
        expect(_rating(app), 7.4, reason: 'Undo puts the score back');
        await finishDesktopApp(tester, app);
      });
    });
  }

  testWidgets('should_keepTheClear_when_undoNotPressedWithin5s', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 6.0);
    await desktopFrames(tester, 10);
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    await _moveTo(tester, gesture, _onRing(tester));
    await gesture.up();
    await desktopFrames(tester, 10);
    expect(find.text('Undo'), findsOneWidget);
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.undoSnackbarMs - 1000));
    expect(find.text('Undo'), findsOneWidget, reason: 'Undo stays for 5 s');
    await tester.pump(const Duration(milliseconds: 1200));
    await desktopFrames(tester, 40);
    expect(find.text('Undo'), findsNothing);
    expect(_rating(app), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_cancel_when_releasedElsewhere', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 5.0);
    await desktopFrames(tester, 10);
    final gesture = await _hold(tester, PointerDeviceKind.mouse);
    await _moveTo(tester, gesture, _scoreAt(tester, 9.0));
    // Off the bar and the ring: nothing to release on.
    await _moveTo(tester, gesture, _fromHeart(tester, -200, -60));
    expect(find.text('Drag up to rate'), findsOneWidget);
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), 5.0, reason: 'cancelled: the score stays');
    expect(find.textContaining('Rated'), findsNothing);
    expect(app.player.calls.where((c) => c == 'toggleFavorite'), isEmpty);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_writeNothing_when_heldWithoutMoving', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), isNull, reason: 'let go on the heart: neither the ring nor the bar');
    expect(app.player.calls.where((c) => c == 'toggleFavorite'), isEmpty, reason: 'a hold is not a like');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_neverMorphTheRing_when_theSongIsUnrated', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await _hold(tester, PointerDeviceKind.mouse);
    expect(find.byKey(_clearFace), findsNothing, reason: 'nothing to clear');
    await _moveTo(tester, gesture, _onRing(tester));
    expect(find.byKey(_clearFace), findsNothing);
    expect(find.text('Release to clear'), findsNothing);
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), isNull);
    expect(find.text('Rating cleared'), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepTheHeartStill_when_heldAndDragged', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 7.0);
    await desktopFrames(tester, 10);
    final before = _heartRect(tester);
    final ringBefore = tester.getRect(find.byKey(_ring));
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    expect(_heartRect(tester), before);
    await _moveTo(tester, gesture, _scoreAt(tester, 3.0));
    expect(_heartRect(tester), before, reason: 'the heart never moves');
    expect(tester.getRect(find.byKey(_ring)), ringBefore, reason: 'nor does the ring: it morphs in place');
    await gesture.up();
    await desktopFrames(tester, 30);
    expect(_heartRect(tester), before);
    expect(_rating(app), 3.0);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_like_when_clickedByMouseOrTapped', (tester) async {
    final app = await pumpDesktopApp(tester);
    final mouse = await tester.startGesture(
      tester.getCenter(find.byKey(_heart)),
      kind: PointerDeviceKind.mouse,
      buttons: kPrimaryMouseButton,
    );
    await tester.pump(const Duration(milliseconds: 80));
    await mouse.up();
    await desktopFrames(tester, 10);
    expect(app.player.calls.where((c) => c == 'toggleFavorite'), hasLength(1));
    await tester.tap(find.byKey(_heart));
    await desktopFrames(tester, 10);
    expect(app.player.calls.where((c) => c == 'toggleFavorite'), hasLength(2));
    expect(find.byKey(_risingBar), findsNothing, reason: 'a click never raises the bar');
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_neitherLikeNorHold_when_rightClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    final right = await tester.startGesture(
      tester.getCenter(find.byKey(_heart)),
      kind: PointerDeviceKind.mouse,
      buttons: kSecondaryMouseButton,
    );
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 100));
    expect(find.byKey(_risingBar), findsNothing);
    await right.up();
    await desktopFrames(tester, 10);
    expect(app.player.calls.where((c) => c == 'toggleFavorite'), isEmpty);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_rate_when_aMousePressReportsNoButton', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await tester.startGesture(
      tester.getCenter(find.byKey(_heart)),
      kind: PointerDeviceKind.mouse,
      buttons: 0,
    );
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 40));
    await _moveTo(tester, gesture, _scoreAt(tester, 8.6));
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), 8.6);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_morphThePlayKey_when_playbackPauses', (tester) async {
    final app = await pumpDesktopApp(tester);
    final play = find.byKey(const ValueKey('desktop-bar-play'));
    expect(tester.getSize(play), const Size(DesktopShellTokens.barPlayPillWidth, DesktopShellTokens.barPlaySize));
    await tester.tap(play);
    await desktopFrames(tester, 40);
    expect(app.player.calls, contains('pause'));
    expect(tester.getSize(play).width, closeTo(DesktopShellTokens.barPlaySize, 0.01), reason: 'paused: a circle');
    expect(tester.getSize(play).height, DesktopShellTokens.barPlaySize);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_togglePanel_when_coverClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    final cover = find.byKey(const ValueKey('desktop-bar-cover'));
    await tester.tap(cover);
    await desktopFrames(tester, 40);
    expect(find.byType(DesktopNowPlayingPanel), findsOneWidget);
    expect(find.byTooltip('Close lyrics, About and Note  ·  Ctrl ⇧ P'), findsOneWidget);
    await tester.tap(cover);
    await desktopFrames(tester, 40);
    expect(find.byType(DesktopNowPlayingPanel), findsNothing);
    await finishDesktopApp(tester, app);
  });
}
