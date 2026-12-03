import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/now_playing_pill.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/playback_context.dart';
import 'package:yoin/shell/app_chrome.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/nowplaying_fakes.dart';

// With nothing playing the shell's ways into Now Playing go to Library instead of an empty player
// (Android openNowPlayingFromShell, PR #440, owner 2026-12-02): the bar's pill (up while it tells why
// playback stopped) and the Now Playing key.

/// A phone held portrait (the bottom bar), or on its side (the edge capsules, whose pill stays up to tell
/// why playback stopped when there is no song).
void _window(WidgetTester tester, {bool landscape = false}) {
  tester.view.physicalSize = (landscape ? const Size(844, 390) : const Size(412, 915)) * 2;
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
}

Future<ProviderContainer> _pump(WidgetTester tester, NowPlayingState state, {bool landscape = false}) async {
  _window(tester, landscape: landscape);
  final controller = NowPlayingFakeController(state);
  await tester.pumpWidget(
    ProviderScope(
      overrides: nowPlayingOverrides(controller: controller),
      child: MaterialApp(
        navigatorKey: appNavigatorKey,
        builder: (context, child) => YoinWindowScope.measured(child: AppChrome(child: child!)),
        home: const Scaffold(body: SizedBox.expand()),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return ProviderScope.containerOf(tester.element(find.byType(AppChrome)));
}

Finder get _player => find.text('PLAYING FROM ALBUM');

void main() {
  testWidgets('should_openLibrary_when_thePillIsTappedWithNothingPlaying', (tester) async {
    // No song, but a playback error to tell: the edge capsules' pill stays up.
    final container = await _pump(tester, const NowPlayingState(phase: PlaybackPhase.error), landscape: true);
    appNavigatorKey.currentState!.push(
      MaterialPageRoute<void>(
        builder: (_) => const Scaffold(body: Center(child: Text('pushed'))),
      ),
    );
    await tester.pumpAndSettle();
    expect(container.read(shellSectionProvider), YoinSection.home);
    await tester.tap(find.byType(NowPlayingPillVertical));
    await tester.pumpAndSettle();
    expect(container.read(shellSectionProvider), YoinSection.library);
    expect(find.text('pushed'), findsNothing, reason: 'the pages over the shell give way');
    expect(find.text('Nothing playing'), findsNothing, reason: 'no empty player');
  });

  testWidgets('should_openLibrary_when_theNowPlayingKeyIsPressedWithNothingPlaying', (tester) async {
    final container = await _pump(tester, NowPlayingState.idle);
    await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
    await tester.sendKeyDownEvent(LogicalKeyboardKey.shiftLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyP);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.shiftLeft);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
    await tester.pumpAndSettle();
    expect(container.read(shellSectionProvider), YoinSection.library);
    expect(find.text('Nothing playing'), findsNothing);
  });

  testWidgets('should_stillOpenThePlayer_when_thePillIsTappedWithASong', (tester) async {
    final album = AlbumPlaybackContext(albumId: MediaId.subsonic('al'), name: 'Album');
    final container = await _pump(tester, playingState(nowPlayingTracks(2), context: album));
    await tester.tap(find.byType(NowPlayingPill));
    await tester.pumpAndSettle();
    expect(container.read(shellSectionProvider), YoinSection.home);
    expect(find.text('Nothing playing'), findsNothing);
    expect(_player, findsOneWidget);
  });
}
