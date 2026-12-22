// The playback bar's hold-to-rate, bar v3f (owner 2026-12-05, YOI-43: "long-press the score ring for the
// rating bar; the heart's long-press is the playlist"; Android DesktopPlayerBarUiTest, the Mac's
// BottomBarUiTest), driven by finger and by mouse through the whole app: the ring held rates, clears (with
// Undo, and Undo timing out) and cancels; a long-press let go on the ring clears nothing; an unrated song's
// ring; the ring and heart that never move; a click on the ring says how; the heart likes on a click and
// opens Add to playlist when held; right clicks do nothing; the play key's morph and the cover's panel key.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/desktop/desktop_tip.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/add_to_playlist_sheet.dart';

import 'desktop_harness.dart';

const _heart = ValueKey('desktop-heart');
const _ring = ValueKey('desktop-bar-ring');
const _risingBar = ValueKey('desktop-held-rating');
const _clearFace = ValueKey('desktop-ring-clear');

double? _rating(DesktopApp app) => (app.container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating;

int _likes(DesktopApp app) => app.player.calls.where((c) => c == 'toggleFavorite').length;

Rect _heartRect(WidgetTester tester) => tester.getRect(find.byKey(_heart));
Rect _ringRect(WidgetTester tester) => tester.getRect(find.byKey(_ring));

/// A point [x], [y] from the ring's top-left corner, laid out (the hold's own geometry).
Offset _fromRing(WidgetTester tester, double x, double y) => _ringRect(tester).topLeft + Offset(x, y);

/// Where the pointer sets [score] in the rising bar, 16 right of the ring's centre (the prototype's demo).
Offset _scoreAt(WidgetTester tester, double score) => _fromRing(
  tester,
  DesktopRateGeometry.ring / 2 + 16,
  DesktopRateGeometry.barBottom - (score + 0.02) / 10 * DesktopShellTokens.rateBarHeight,
);

/// On the ring (the clear button of a rated song).
Offset _onRing(WidgetTester tester) => tester.getCenter(find.byKey(_ring));

Future<TestGesture> _press(WidgetTester tester, ValueKey<String> key, PointerDeviceKind kind) async {
  final gesture = await tester.startGesture(
    tester.getCenter(find.byKey(key)),
    kind: kind,
    buttons: kind == PointerDeviceKind.mouse ? kPrimaryMouseButton : kPrimaryButton,
  );
  await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 40));
  await desktopFrames(tester, 6);
  return gesture;
}

/// Holds the ring past the long-press.
Future<TestGesture> _hold(WidgetTester tester, PointerDeviceKind kind) => _press(tester, _ring, kind);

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
      testWidgets('should_rate_when_ringHeldAndReleasedInTheBar', (tester) async {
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
        expect(find.byKey(const ValueKey('snackbar-score-badge')), findsOneWidget);
        expect(
          find.descendant(of: find.byKey(const ValueKey('snackbar-score-badge')), matching: find.text('8.6')),
          findsOneWidget,
        );
        expect(find.text('Rated 8.6 · Satellites'), findsNothing);
        expect(_likes(app), 0, reason: 'a hold is not a like');
        expect(find.byType(AddToPlaylistSheet), findsNothing);
        await desktopFrames(tester, 30);
        expect(find.byKey(_risingBar), findsNothing, reason: 'the bar goes once let go');
        await finishDesktopApp(tester, app);
      });

      testWidgets('should_clearWithUndo_when_releasedBackOnTheRingOfARatedSong', (tester) async {
        final app = await pumpDesktopApp(tester);
        await _rate(app, 7.4);
        await desktopFrames(tester, 10);
        final gesture = await _hold(tester, kind);
        expect(find.byKey(_clearFace), findsOneWidget, reason: 'a rated song: the ring turns into the clear button');
        expect(find.text('Release to clear'), findsNothing, reason: 'the press itself is not on the clear button');
        await _moveTo(tester, gesture, _scoreAt(tester, 5));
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

      testWidgets('should_cancel_when_ringHeldAndReleasedElsewhere', (tester) async {
        final app = await pumpDesktopApp(tester);
        await _rate(app, 5.0);
        await desktopFrames(tester, 10);
        final gesture = await _hold(tester, kind);
        await _moveTo(tester, gesture, _scoreAt(tester, 9.0));
        // Off the bar and the ring: nothing to release on.
        await _moveTo(tester, gesture, _fromRing(tester, -200, -60));
        expect(find.text('Drag up to rate'), findsOneWidget);
        await gesture.up();
        await desktopFrames(tester, 20);
        expect(_rating(app), 5.0, reason: 'cancelled: the score stays');
        expect(find.textContaining('Rated'), findsNothing);
        expect(_likes(app), 0);
        await finishDesktopApp(tester, app);
      });

      testWidgets('should_openAddToPlaylist_when_heartHeld', (tester) async {
        final app = await pumpDesktopApp(tester, playlistWrites: true);
        final gesture = await _press(tester, _heart, kind);
        await desktopFrames(tester, 20);
        expect(find.byType(AddToPlaylistSheet), findsOneWidget, reason: 'the heart held: Add to playlist');
        expect(find.byKey(_risingBar), findsNothing, reason: 'the heart no longer rates');
        await gesture.up();
        await desktopFrames(tester, 30);
        expect(_likes(app), 0, reason: 'a hold is not a like');
        expect(find.byType(AddToPlaylistSheet), findsOneWidget, reason: 'letting go leaves the sheet open');
        await tester.tap(find.descendant(of: find.byType(AddToPlaylistSheet), matching: find.text('Playlist p2')));
        await desktopFrames(tester, 10);
        expect(app.source.playlistAdds, isEmpty, reason: 'Saved in stages a tick; leaving the sheet writes it');
        await tester.tap(find.bySemanticsLabel('Close and save'));
        await desktopFrames(tester, 30);
        expect(find.byType(AddToPlaylistSheet), findsNothing);
        expect(app.source.playlistAdds, hasLength(1));
        expect(app.source.playlistAdds.single.$1, MediaId.subsonic('p2'));
        expect(app.source.playlistAdds.single.$2, [MediaId.subsonic('t4')], reason: 'the playing song goes in');
        expect(find.text('Added to Playlist p2'), findsOneWidget);
        expect(find.text('Undo'), findsOneWidget);
        await finishDesktopApp(tester, app);
      });

      testWidgets('should_like_when_heartClicked', (tester) async {
        final app = await pumpDesktopApp(tester, playlistWrites: true);
        final click = await tester.startGesture(
          tester.getCenter(find.byKey(_heart)),
          kind: kind,
          buttons: kind == PointerDeviceKind.mouse ? kPrimaryMouseButton : kPrimaryButton,
        );
        await tester.pump(const Duration(milliseconds: 80));
        await click.up();
        await desktopFrames(tester, 20);
        expect(_likes(app), 1);
        expect(find.byType(AddToPlaylistSheet), findsNothing, reason: 'a click is not a hold');
        expect(find.byKey(_risingBar), findsNothing, reason: 'a click never raises the bar');
        await finishDesktopApp(tester, app);
      });
    });
  }

  testWidgets('should_keepTheClear_when_undoNotPressedWithin5s', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 6.0);
    await desktopFrames(tester, 10);
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    await _moveTo(tester, gesture, _scoreAt(tester, 3));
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

  testWidgets('should_clearNothing_when_ringHeldAndLetGoInPlace', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 7.0);
    await desktopFrames(tester, 10);
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), 7.0, reason: 'let go where it pressed: neither the clear button nor the bar');
    expect(find.text('Rating cleared'), findsNothing);
    expect(_likes(app), 0);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_neverMorphTheRing_when_theSongIsUnrated', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await _hold(tester, PointerDeviceKind.mouse);
    expect(find.byKey(_clearFace), findsNothing, reason: 'nothing to clear');
    await _moveTo(tester, gesture, _scoreAt(tester, 4));
    await _moveTo(tester, gesture, _onRing(tester));
    expect(find.byKey(_clearFace), findsNothing);
    expect(find.text('Release to clear'), findsNothing);
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_rating(app), isNull);
    expect(find.text('Rating cleared'), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepTheRingAndHeartStill_when_heldAndDragged', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _rate(app, 7.0);
    await desktopFrames(tester, 10);
    final heartBefore = _heartRect(tester);
    final ringBefore = _ringRect(tester);
    final gesture = await _hold(tester, PointerDeviceKind.touch);
    expect(_ringRect(tester), ringBefore);
    await _moveTo(tester, gesture, _scoreAt(tester, 3.0));
    expect(_ringRect(tester), ringBefore, reason: 'the ring never moves: it morphs in place');
    await _moveTo(tester, gesture, _onRing(tester));
    expect(_ringRect(tester), ringBefore, reason: 'nor when it swells under the pointer');
    expect(_heartRect(tester), heartBefore, reason: 'nor does the heart');
    await _moveTo(tester, gesture, _scoreAt(tester, 3.0));
    await gesture.up();
    await desktopFrames(tester, 30);
    expect(_ringRect(tester), ringBefore);
    expect(_rating(app), 3.0);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_sayHowToRate_when_ringClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byKey(_ring));
    await desktopFrames(tester, 20);
    expect(find.text('Long-press the ring, then drag up into the bar to rate'), findsOneWidget);
    expect(find.byKey(_risingBar), findsNothing);
    expect(_rating(app), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_doNothing_when_heartHeldWithoutPlaylistWrites', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await _press(tester, _heart, PointerDeviceKind.touch);
    await desktopFrames(tester, 20);
    expect(find.byType(AddToPlaylistSheet), findsNothing, reason: 'the account files no songs into playlists');
    await gesture.up();
    await desktopFrames(tester, 20);
    expect(_likes(app), 0, reason: 'a hold is still not a like');
    await finishDesktopApp(tester, app);
  });

  for (final key in const [_ring, _heart]) {
    testWidgets('should_doNothing_when_${key.value}RightClicked', (tester) async {
      final app = await pumpDesktopApp(tester, playlistWrites: true);
      final right = await tester.startGesture(
        tester.getCenter(find.byKey(key)),
        kind: PointerDeviceKind.mouse,
        buttons: kSecondaryMouseButton,
      );
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 100));
      await desktopFrames(tester, 10);
      expect(find.byKey(_risingBar), findsNothing);
      expect(find.byType(AddToPlaylistSheet), findsNothing);
      await right.up();
      await desktopFrames(tester, 10);
      expect(_likes(app), 0);
      await finishDesktopApp(tester, app);
    });
  }

  testWidgets('should_rate_when_aMousePressOnTheRingReportsNoButton', (tester) async {
    final app = await pumpDesktopApp(tester);
    final gesture = await tester.startGesture(
      tester.getCenter(find.byKey(_ring)),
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
    final tip = tester.widget<DesktopTip>(find.ancestor(of: cover, matching: find.byType(DesktopTip)));
    expect(tip.label, 'Close lyrics, About and Note');
    expect(tip.shortcut, 'Ctrl ⇧ P');
    await tester.tap(cover);
    await desktopFrames(tester, 40);
    expect(find.byType(DesktopNowPlayingPanel), findsNothing);
    await finishDesktopApp(tester, app);
  });
}
