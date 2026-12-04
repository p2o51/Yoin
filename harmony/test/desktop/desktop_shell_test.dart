import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_frame.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/shell/shell_screen.dart';
import 'package:yoin/shell/yoin_bottom_bar.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/cover_art.dart';

import 'desktop_harness.dart';

DesktopShellControls _controls(WidgetTester tester) =>
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

double? _rating(DesktopApp app) => (app.container.read(nowPlayingViewModelProvider) as NowPlayingContent).rating;

/// The bar's own alpha (the frame's Opacity right above it).
double _barAlpha(WidgetTester tester) => tester
    .widget<Opacity>(find.ancestor(of: find.byType(DesktopPlayerBar), matching: find.byType(Opacity)).first)
    .opacity;

Future<void> _openAlbum(WidgetTester tester) async {
  fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
  await desktopFrames(tester, 60);
}

void main() {
  group('when the shell applies', () {
    testWidgets('should_showDesktopShell_when_layoutOnAndWindowBigEnough', (tester) async {
      final app = await pumpDesktopApp(tester);
      expect(find.byType(DesktopShellFrame), findsOneWidget);
      expect(find.byType(YoinBottomBar), findsNothing, reason: 'no touch bar in the desktop shell');
      expect(find.byType(DesktopPlayerBar), findsOneWidget);
      expect(tester.takeException(), isNull);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_keepTouchShell_when_autoWithoutDesktopWindow', (tester) async {
      final app = await pumpDesktopApp(tester, mode: DesktopLayoutMode.auto);
      expect(find.byType(DesktopShellFrame), findsNothing);
      expect(find.byType(YoinBottomBar), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_showDesktopShell_when_autoInA2in1CaptionedWindow', (tester) async {
      final app = await pumpDesktopApp(tester, mode: DesktopLayoutMode.auto, caption: const FakeCaptionHost());
      expect(find.byType(DesktopShellFrame), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_keepTouchShell_when_windowSmallerThan960x600', (tester) async {
      for (final size in const [Size(940, 800), Size(1280, 580)]) {
        final app = await pumpDesktopApp(tester, size: size);
        expect(find.byType(DesktopShellFrame), findsNothing, reason: '$size');
        await finishDesktopApp(tester, app);
      }
    });

    testWidgets('should_keepTouchShell_when_off', (tester) async {
      final app = await pumpDesktopApp(tester, mode: DesktopLayoutMode.off, caption: const FakeCaptionHost());
      expect(find.byType(DesktopShellFrame), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_keepThePagesState_when_windowCrossesIntoTheShell', (tester) async {
      final app = await pumpDesktopApp(tester, size: const Size(900, 800));
      expect(find.byType(DesktopShellFrame), findsNothing);
      final shell = tester.state(find.byType(ShellScreen));
      tester.view.physicalSize = const Size(1280, 800) * 2;
      await desktopFrames(tester, 30);
      expect(find.byType(DesktopShellFrame), findsOneWidget);
      expect(identical(tester.state(find.byType(ShellScreen)), shell), isTrue, reason: 'the Navigator was reparented');
      await finishDesktopApp(tester, app);
    });
  });

  group('narrow windows', () {
    testWidgets('should_narrowPanelAndKeepStage_when_960WindowOpensPanel', (tester) async {
      final app = await pumpDesktopApp(tester, size: const Size(960, 640));
      _controls(tester).openPanel();
      await desktopFrames(tester, 40);
      expect(tester.getSize(find.byType(DesktopNowPlayingPanel)).width, closeTo(292, 0.5));
      expect(tester.getSize(find.byType(ShellScreen)).width, greaterThanOrEqualTo(DesktopShellTokens.stageMinWidth));
      expect(tester.takeException(), isNull);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_dropGreeting_when_rowNarrowerThan1100', (tester) async {
      final wide = await pumpDesktopApp(tester, size: const Size(1280, 800));
      expect(find.text('Good morning'), findsOneWidget);
      await finishDesktopApp(tester, wide);
      final narrow = await pumpDesktopApp(tester, size: const Size(1000, 700));
      expect(find.text('Good morning'), findsNothing);
      await finishDesktopApp(tester, narrow);
    });
  });

  group('the bar', () {
    testWidgets('should_writeNothing_when_heartHeldWithoutDrag', (tester) async {
      final app = await pumpDesktopApp(tester);
      expect(_rating(app), isNull);
      final heart = tester.getCenter(find.byKey(const ValueKey('desktop-heart')));
      final gesture = await tester.startGesture(heart);
      await tester.pump(const Duration(milliseconds: 700));
      expect(find.byKey(const ValueKey('desktop-held-rating')), findsOneWidget, reason: 'the rating bar stands up');
      await gesture.up();
      await desktopFrames(tester, 20);
      expect(find.byKey(const ValueKey('desktop-held-rating')), findsNothing);
      expect(_rating(app), isNull, reason: 'a hold let go where it started writes nothing');
      expect(app.player.calls.where((c) => c == 'toggleFavorite'), isEmpty, reason: 'a hold is not a like');
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_writeOnceOnRelease_when_heartHeldAndDragged', (tester) async {
      final app = await pumpDesktopApp(tester);
      final heart = tester.getCenter(find.byKey(const ValueKey('desktop-heart')));
      final gesture = await tester.startGesture(heart);
      await tester.pump(const Duration(milliseconds: 700));
      for (var i = 0; i < 8; i++) {
        await gesture.moveBy(const Offset(0, -10));
        await tester.pump(const Duration(milliseconds: 16));
      }
      expect(_rating(app), isNull, reason: 'a draft while dragging');
      await gesture.up();
      await desktopFrames(tester, 10);
      expect(_rating(app), 5.0);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_like_when_heartClicked', (tester) async {
      final app = await pumpDesktopApp(tester);
      await tester.tap(find.byKey(const ValueKey('desktop-heart')));
      await desktopFrames(tester, 10);
      expect(app.player.calls, contains('toggleFavorite'));
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_beALittleTallerThanItsCover_when_laidOut', (tester) async {
      final app = await pumpDesktopApp(tester);
      final bar = find.byType(DesktopPlayerBar);
      expect(tester.getSize(bar).height, DesktopShellTokens.barHeight);
      expect(DesktopShellTokens.barHeight, 72);
      final cover = find.descendant(of: bar, matching: find.byType(CoverArt));
      expect(tester.getSize(cover), const Size.square(56));
      expect(tester.takeException(), isNull);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_driveThePlayer_when_transportKeysPressed', (tester) async {
      final app = await pumpDesktopApp(tester);
      await tester.tap(find.byKey(const ValueKey('desktop-bar-previous')));
      await tester.tap(find.byKey(const ValueKey('desktop-bar-play')));
      await tester.tap(find.byKey(const ValueKey('desktop-bar-next')));
      await desktopFrames(tester, 10);
      expect(app.player.calls, containsAllInOrder(['previous', 'pause', 'next']));
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_stepThePlayMode_when_playModeKeyTapped', (tester) async {
      final app = await pumpDesktopApp(tester);
      await tester.tap(find.byKey(const ValueKey('desktop-bar-play-mode')));
      await desktopFrames(tester, 10);
      expect(app.player.calls, contains('setMode:shuffle'), reason: 'list loop → shuffle');
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_showABareGlyphLitWithADot_when_modeLeavesListLoop', (tester) async {
      final app = await pumpDesktopApp(tester);
      final key = find.byKey(const ValueKey('desktop-bar-play-mode'));
      final colors = Theme.of(tester.element(key)).colorScheme;
      expect(tester.getSize(key), const Size.square(40), reason: 'a 40 hit box');
      expect(
        find.descendant(
          of: key,
          matching: find.byWidgetPredicate(
            (w) =>
                w is DecoratedBox &&
                w.decoration is BoxDecoration &&
                (w.decoration as BoxDecoration).borderRadius != null &&
                (w.decoration as BoxDecoration).color != Colors.transparent,
          ),
        ),
        findsNothing,
        reason: 'no circle or segments behind the glyph',
      );
      double dotAlpha() => tester
          .widget<Opacity>(
            find.descendant(of: find.byKey(const ValueKey(('play-mode-dot', 'start'))), matching: find.byType(Opacity)),
          )
          .opacity;
      Color glyph() => tester.widget<Icon>(find.descendant(of: key, matching: find.byType(Icon))).color!;
      expect(dotAlpha(), 0, reason: 'list loop: no dot');
      expect(glyph(), isSameColorAs(colors.onSurfaceVariant));
      expect(find.descendant(of: key, matching: find.bySemanticsLabel('Play mode')), findsOneWidget);

      await tester.tap(key);
      await desktopFrames(tester, 40);
      expect(dotAlpha(), closeTo(1, 0.01), reason: 'shuffle: the dot');
      expect(glyph(), isSameColorAs(colors.primary));
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_setTheLocalVolume_when_sliderMovedOrMuted', (tester) async {
      final app = await pumpDesktopApp(tester);
      double volume() => app.container.read(desktopVolumeProvider);
      expect(volume(), 1);
      final slider = find.byKey(const ValueKey('desktop-bar-volume'));
      await tester.tapAt(tester.getCenter(slider));
      await desktopFrames(tester, 10);
      expect(volume(), closeTo(0.5, 0.05));
      await tester.tap(find.byKey(const ValueKey('desktop-bar-mute')));
      await desktopFrames(tester, 10);
      expect(volume(), 0);
      expect(find.byTooltip('Unmute'), findsOneWidget);
      await tester.tap(find.byKey(const ValueKey('desktop-bar-mute')));
      await desktopFrames(tester, 10);
      expect(volume(), closeTo(0.5, 0.05), reason: 'unmuting returns to the level before');
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_orderTheEndGroup_when_laidOut', (tester) async {
      final app = await pumpDesktopApp(tester);
      double x(Finder f) => tester.getCenter(f).dx;
      final mode = x(find.byKey(const ValueKey('desktop-bar-play-mode')));
      final volume = x(find.byKey(const ValueKey('desktop-bar-mute')));
      final note = x(find.byTooltip('Write a note  ·  Ctrl N'));
      final queue = x(find.byTooltip('Queue'));
      final focus = x(find.byTooltip('Focus  ·  Ctrl L'));
      expect([mode, volume, note, queue, focus], orderedEquals([mode, volume, note, queue, focus]..sort()));
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_dropTheVolumeSlider_when_windowNarrow', (tester) async {
      final app = await pumpDesktopApp(tester, size: const Size(960, 640));
      expect(find.byType(DesktopPlayerBar), findsOneWidget);
      expect(find.byKey(const ValueKey('desktop-bar-volume')), findsNothing);
      expect(find.byKey(const ValueKey('desktop-bar-mute')), findsOneWidget);
      expect(tester.takeException(), isNull, reason: 'no overflow at the narrowest shell');
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_openNotePanelWriting_when_noteKeyPressed', (tester) async {
      final app = await pumpDesktopApp(tester);
      await tester.tap(find.byTooltip('Write a note  ·  Ctrl N'));
      await desktopFrames(tester, 30);
      expect(find.byType(DesktopNowPlayingPanel), findsOneWidget);
      expect(_controls(tester).page.name, 'note');
      await finishDesktopApp(tester, app);
    });
  });

  group('the album page', () {
    testWidgets('should_openScrapbookOnTheSong_when_songClickedOnce', (tester) async {
      final app = await pumpDesktopApp(tester);
      await _openAlbum(tester);
      expect(find.byType(AlbumDesktopPage), findsOneWidget);
      final close = find.byKey(const ValueKey('desktop-scrapbook-close'));
      expect(close, findsNothing, reason: 'no scrapbook until a song is clicked');
      await tester.tap(find.text('Copper Wire'));
      await desktopFrames(tester, 40);
      expect(close, findsOneWidget);
      expect(app.player.calls.where((c) => c.startsWith('play')), isEmpty, reason: 'a single click never plays');
      await tester.tap(close);
      await desktopFrames(tester, 40);
      expect(close, findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_goBackAndForward_when_titleRowKeysPressed', (tester) async {
      final app = await pumpDesktopApp(tester);
      await _openAlbum(tester);
      expect(find.byType(AlbumDesktopPage), findsOneWidget);
      await tester.tap(find.byTooltip('Back').first);
      await desktopFrames(tester, 40);
      expect(find.byType(AlbumDesktopPage), findsNothing);
      await tester.tap(find.byTooltip('Forward'));
      await desktopFrames(tester, 60);
      expect(find.byType(AlbumDesktopPage), findsOneWidget);
      await finishDesktopApp(tester, app);
    });
  });

  group('Focus and the keyboard', () {
    testWidgets('should_fadeBarAfter4s_when_pointerRestsInFocus', (tester) async {
      final app = await pumpDesktopApp(tester);
      _controls(tester).focusOpen = true;
      await desktopFrames(tester, 30);
      expect(find.byType(DesktopFocus), findsOneWidget);
      expect(_barAlpha(tester), 1);
      await tester.pump(const Duration(milliseconds: DesktopShellTokens.focusIdleMs));
      await desktopFrames(tester, 40);
      expect(_barAlpha(tester), lessThan(0.01));
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer(location: const Offset(400, 400));
      await mouse.moveTo(const Offset(420, 420));
      await desktopFrames(tester, 40);
      expect(_barAlpha(tester), greaterThan(0.99));
      await mouse.removePointer();
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_leaveFocusThenPanel_when_escPressed', (tester) async {
      final app = await pumpDesktopApp(tester);
      _controls(tester).openPanel();
      _controls(tester).focusOpen = true;
      await desktopFrames(tester, 20);
      await tester.sendKeyEvent(LogicalKeyboardKey.escape);
      await desktopFrames(tester, 20);
      expect(_controls(tester).focusOpen, isFalse);
      expect(_controls(tester).panelOpen, isTrue);
      await tester.sendKeyEvent(LogicalKeyboardKey.escape);
      await desktopFrames(tester, 20);
      expect(_controls(tester).panelOpen, isFalse);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_toggleShellKeys_when_ctrlChordsPressed', (tester) async {
      final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
      Future<void> chord(LogicalKeyboardKey key) async {
        await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
        await tester.sendKeyEvent(key);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
        await desktopFrames(tester, 20);
      }

      await chord(LogicalKeyboardKey.keyB);
      expect(_controls(tester).railExpanded, isTrue);
      await chord(LogicalKeyboardKey.keyL);
      expect(_controls(tester).focusOpen, isTrue);
      await chord(LogicalKeyboardKey.keyL);
      expect(_controls(tester).focusOpen, isFalse);
      await chord(LogicalKeyboardKey.keyN);
      expect(_controls(tester).panelOpen, isTrue);
      expect(tester.takeException(), isNull);
      await finishDesktopApp(tester, app);
    });
  });
}
