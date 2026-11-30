import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/platform/posture/display_posture.dart';
import 'package:yoin/playback/playback_context.dart';
import 'package:yoin/shell/app_chrome.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/nowplaying_fakes.dart';

/// Half folded on the kickstand, the crease across the middle of a 1280 × 800 window.
const _halfFold = DisplayPosture(foldStatus: FoldStatus.halfFolded, creaseRects: [Rect.fromLTWH(0, 396, 1280, 8)]);

Widget _app(List<Override> overrides, DisplayPosture posture) => ProviderScope(
  overrides: overrides,
  child: MaterialApp(
    navigatorKey: appNavigatorKey,
    builder: (context, child) => YoinWindowScope.measured(
      posture: posture,
      child: AppChrome(child: child!),
    ),
    home: const Scaffold(body: SizedBox.expand()),
  ),
);

final _album = AlbumPlaybackContext(albumId: MediaId.subsonic('al'), name: 'Album');

Finder get _hinge => find.byKey(const ValueKey('np-hinge'));
Finder get _close => find.descendant(of: _hinge, matching: find.byTooltip('Close Now Playing'));
Finder get _previous => find.bySemanticsLabel('Skip previous');

Future<void> _settle(WidgetTester tester) async {
  // Marquees and the wave never settle: pump a fixed time.
  for (var i = 0; i < 90; i++) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

void main() {
  late NowPlayingFakeController controller;

  Future<void> openOnKickstand(WidgetTester tester, {DisplayPosture posture = _halfFold}) async {
    tester.view.physicalSize = const Size(1280, 800) * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    controller = NowPlayingFakeController(playingState(nowPlayingTracks(2), context: _album));
    await tester.pumpWidget(_app(nowPlayingOverrides(controller: controller), posture));
    await tester.pump(const Duration(seconds: 1));
    await tester.tap(find.bySemanticsLabel(RegExp('Open player')));
    await _settle(tester);
  }

  testWidgets('should_splitPlayerOnTheHinge_when_halfFolded', (tester) async {
    await openOnKickstand(tester);
    expect(_close, findsOneWidget);
    expect(find.text('PLAYING FROM ALBUM'), findsOneWidget);
    // Above the crease: the top bar, the cover with its rating column, the title and the tabs over the page.
    expect(tester.getRect(find.text('Song 0').first).bottom, lessThan(396));
    for (final tab in ['Lyrics', 'About', 'Note']) {
      expect(tester.getRect(find.text(tab).first).bottom, lessThan(396), reason: tab);
    }
    expect(find.byType(RatingSlider), findsOneWidget);
    expect(find.byType(FavoriteHeart), findsOneWidget);
    // Below it: the standard 56 controls (times beside the wave) and the page's action row.
    expect(tester.getRect(_previous).top, greaterThan(404));
    expect(tester.getSize(_previous), const Size.square(NowPlayingTokens.controlSize));
    expect(find.byKey(const ValueKey('lyrics-tool-select')), findsOneWidget);
    expect(tester.getRect(find.byKey(const ValueKey('lyrics-tool-select'))).top, greaterThan(404));
    // The back arrow sits top-left, tinted like every top bar.
    expect(tester.getRect(_close).left, lessThan(80));
    expect(tester.takeException(), isNull);
  });

  testWidgets('should_fitWithoutOverflow_when_flipPhoneIsHalfFolded', (tester) async {
    // A flip phone on its kickstand: 400 × 880, the crease across the middle.
    tester.view.physicalSize = const Size(400, 880) * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    controller = NowPlayingFakeController(playingState(nowPlayingTracks(2), context: _album));
    const flip = DisplayPosture(foldStatus: FoldStatus.halfFolded, creaseRects: [Rect.fromLTWH(0, 436, 400, 8)]);
    await tester.pumpWidget(_app(nowPlayingOverrides(controller: controller), flip));
    await tester.pump(const Duration(seconds: 1));
    await tester.tap(find.bySemanticsLabel(RegExp('Open player')));
    await _settle(tester);
    expect(_close, findsOneWidget);
    expect(tester.getRect(_previous).top, greaterThan(444));
    expect(tester.takeException(), isNull, reason: 'nothing overflows');
  });

  testWidgets('should_openAboutAndNote_when_tabsTappedAboveTheHinge', (tester) async {
    await openOnKickstand(tester);
    await tester.tap(find.text('Note').first);
    await _settle(tester);
    expect(tester.takeException(), isNull);
    await tester.tap(find.text('About').first);
    await _settle(tester);
    expect(tester.takeException(), isNull);
  });

  testWidgets('should_closeFromChevron_when_tapped', (tester) async {
    await openOnKickstand(tester);
    await tester.tap(_close);
    await _settle(tester);
    expect(_close, findsNothing);
    expect(find.bySemanticsLabel(RegExp('Song 0, Open player')), findsOneWidget);
  });

  testWidgets('should_swapPostures_when_deviceFoldsWhileOpen', (tester) async {
    tester.view.physicalSize = const Size(1280, 800) * 2;
    tester.view.devicePixelRatio = 2;
    addTearDown(tester.view.reset);
    controller = NowPlayingFakeController(playingState(nowPlayingTracks(2), context: _album));
    final overrides = nowPlayingOverrides(controller: controller);
    // Flat: the side panel opens.
    await tester.pumpWidget(_app(overrides, DisplayPosture.flat));
    await tester.pump(const Duration(seconds: 1));
    await tester.tap(find.bySemanticsLabel(RegExp('Open player')));
    await _settle(tester);
    expect(_close, findsNothing);
    // Folded halfway while open: the hinge layout fades and scales in.
    await tester.pumpWidget(_app(overrides, _halfFold));
    await tester.pump(const Duration(milliseconds: 32));
    expect(_close, findsOneWidget);
    await _settle(tester);
    expect(_close, findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
