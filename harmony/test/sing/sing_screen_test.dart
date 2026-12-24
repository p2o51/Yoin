// Sing on the touch player: its key and capsule in the lyric tools, its place in the rating column, the cover's menu.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_taps.dart';
import 'package:yoin/nowplaying/haptics.dart';
import 'package:yoin/nowplaying/lyric_tools.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/rating_and_heart.dart';
import 'package:yoin/nowplaying/sing_key.dart';
import 'package:yoin/platform/haptics/haptics_host.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/playback/output/playback_router.dart';
import 'package:yoin/sing/sing_controller.dart';
import 'package:yoin/sing/sing_gain_curve.dart';

import '../playback/output/output_fakes.dart';
import 'sing_harness.dart';

final _key = find.byKey(const ValueKey('sing-key'));
final _capsule = find.byType(SingKey);
final _level = find.byKey(const ValueKey('sing-level'));
final _barLevel = find.descendant(of: find.byType(RatingColumn), matching: _level);
final _heartExit = find.byKey(const ValueKey('sing-heart-exit'));
final _search = find.byKey(const ValueKey('lyrics-tool-search'));

void main() {
  final rest = SingGainCurve.defaultPosition;

  group('no Sing', () {
    for (final (why, supported, provider) in [
      ('theDeviceCant', false, 'subsonic'),
      ('theServiceCant', true, 'spotify'),
    ]) {
      testWidgets('should_leaveNoTrace_when_$why', (tester) async {
        final app = await pumpSingPlayer(tester, supported: supported, provider: provider);
        expect(_search, findsOneWidget);
        expect(_capsule, findsNothing);
        expect(tester.getTopLeft(_search).dx, tester.getTopLeft(find.byType(LyricsActionBar)).dx);
        await app.stepBack();
        await tester.longPress(find.byKey(const ValueKey('np-stage-cover')));
        await singFrames(tester);
        expect(find.text('Keep screen on'), findsOneWidget);
        expect(find.text('Sing'), findsNothing);
      });
    }
  });

  group('the lyric tools', () {
    for (final (name, size) in const [
      ('phone', Size(406, 849)),
      ('tablet', Size(800, 1280)),
      ('desktop', Size(1280, 800)),
    ]) {
      for (final supported in [true, false]) {
        testWidgets('should_keepSelectModesKeysOnTheToolsLine_when_${name}_sing_$supported', (tester) async {
          await pumpSingPlayer(tester, size: size, supported: supported);
          final tools = tester.getRect(_search);
          // The tools themselves stand on the slot's foot, with Sing in the row or without.
          final slot = find.ancestor(of: find.byType(LyricToolsBar), matching: find.byType(Align)).first;
          expect(tools.bottom, closeTo(tester.getRect(slot).bottom, 0.1));
          // Now and through the cross-fade: the keys grow in place, their centre never off the tools' line.
          await tester.tap(find.byKey(const ValueKey('lyrics-tool-select')));
          await tester.pump();
          for (var i = 0; i < 40; i++) {
            await tester.pump(const Duration(milliseconds: 16));
            final close = find.byKey(const ValueKey('lyrics-select-close'));
            if (close.evaluate().isEmpty) continue;
            expect(tester.getCenter(close).dy, closeTo(tools.center.dy, 0.01));
          }
          final close = tester.getRect(find.byKey(const ValueKey('lyrics-select-close')));
          expect(close.top, closeTo(tools.top, 0.1));
          expect(close.bottom, closeTo(tools.bottom, 0.1));
        });
      }
    }

    testWidgets('should_leadTheRow_when_theSongCanBeSung', (tester) async {
      await pumpSingPlayer(tester);
      expect(tester.getSize(_capsule), const Size(52, 52));
      expect(tester.getTopLeft(_capsule).dx, lessThan(tester.getTopLeft(_search).dx));
      expect(find.bySemanticsLabel('Sing'), findsOneWidget);
    });

    testWidgets('should_openIntoTheLevel_when_singIsReady', (tester) async {
      final app = await pumpSingPlayer(tester);
      await tester.tap(_key);
      await singFrames(tester, 600);
      expect(app.engine.asked, ['on 0.120']);
      expect(tester.getSize(_capsule).width, 52, reason: 'still getting ready');
      expect(find.bySemanticsLabel('Preparing Sing…'), findsOneWidget);
      app.engine.says(SingPhase.on);
      await singFrames(tester, 128);
      expect(tester.getSize(_capsule).width, 52, reason: 'the bars close first');
      await singFrames(tester);
      expect(tester.getSize(_capsule).width, closeTo(124, 0.5));
      final last = find.byKey(const ValueKey('lyrics-tool-select'));
      expect(tester.getTopRight(last).dx, lessThanOrEqualTo(tester.getTopRight(find.byType(LyricsActionBar)).dx + 0.5));
      expect(tester.takeException(), isNull);
    });

    testWidgets('should_stopPreparing_when_tappedAgain', (tester) async {
      final app = await pumpSingPlayer(tester);
      await tester.tap(_key);
      await singFrames(tester, 200);
      await tester.tap(_key);
      await singFrames(tester, 200);
      expect(app.engine.asked, ['on 0.120', 'off 0.120']);
      expect(singOf(app.container).enabled, isFalse);
    });

    testWidgets('should_followTheFingerFromWhereItWas_when_dragged', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      final felt = _Haptics();
      YoinHaptics.install(felt);
      addTearDown(() => YoinHaptics.install(const NoHapticsHost()));
      final g = await tester.startGesture(tester.getCenter(_level));
      await g.moveBy(const Offset(6, 0));
      await g.moveBy(const Offset(48, 0));
      await tester.pump();
      // 54 of (124 - 16): half the way, from where it was.
      expect(singOf(app.container).position, closeTo(rest + 0.5, 0.01));
      // Near the default it catches.
      await g.moveBy(const Offset(-52, 0));
      await tester.pump();
      expect(singOf(app.container).position, rest);
      expect(felt.asked, [YoinHaptic.tick]);
      // All the way down is silent, and stays on.
      await g.moveBy(const Offset(-300, 0));
      await tester.pump();
      expect(singOf(app.container).position, 0);
      await g.up();
      await singFrames(tester);
      expect(singOf(app.container).enabled, isTrue);
      expect(app.engine.asked.last, 'gain 0.000');
    });

    testWidgets('should_leaveSing_when_pulledWellPastTheTop', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      final g = await tester.startGesture(tester.getCenter(_level));
      await g.moveBy(const Offset(6, 0));
      // To the top and a little past it: it only stretches.
      await g.moveBy(Offset((1 - rest) * 108 + 14, 0));
      await tester.pump();
      expect(singOf(app.container).position, 1);
      expect(singOf(app.container).enabled, isTrue);
      await g.moveBy(const Offset(12, 0));
      await tester.pump();
      expect(singOf(app.container).enabled, isFalse);
      // The same drag does nothing more, and the next song starts at the default.
      await g.moveBy(const Offset(-80, 0));
      await g.up();
      await singFrames(tester);
      expect(singOf(app.container).position, rest);
      expect(tester.getSize(_capsule).width, closeTo(52, 0.5));
    });

    testWidgets('should_countFromWhereItWentDown_when_theFirstMoveIsLarge', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      var g = await tester.startGesture(tester.getCenter(_level));
      await g.moveBy(const Offset(40, 0));
      await g.up();
      await tester.pump();
      expect(singOf(app.container).position, closeTo(rest + 40 / 108, 0.01));
      g = await tester.startGesture(tester.getCenter(_level));
      await g.moveBy(const Offset(200, 0));
      await g.up();
      await singFrames(tester);
      expect(singOf(app.container).enabled, isFalse, reason: 'one flick past the top');
    });

    testWidgets('should_goBackToRest_when_singStopsUnderTheFinger', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      final rested = _pulled(tester, _capsule);
      final g = await tester.startGesture(tester.getCenter(_level));
      await g.moveBy(Offset((1 - rest) * 108 + 20, 0));
      await tester.pump();
      expect(_pulled(tester, _capsule), greaterThan(rested + 2));
      app.engine.says(SingPhase.preparing, gain: 1);
      await singFrames(tester);
      expect(_pulled(tester, _capsule), closeTo(rested, 0.01));
      await g.up();
      await singFrames(tester);
      expect(_pulled(tester, _capsule), closeTo(rested, 0.01));
    });

    testWidgets('should_leaveSing_when_theMicrophoneIsTapped', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      await tester.tapAt(tester.getTopRight(_level) + const Offset(-20, 26));
      await tester.pump();
      expect(singOf(app.container).enabled, isTrue, reason: 'a tap on the level is not the microphone');
      expect(singOf(app.container).position, rest);
      await tester.tapAt(tester.getTopLeft(_level) + const Offset(14, 26));
      await tester.pump();
      expect(singOf(app.container).enabled, isFalse);
    });

    testWidgets('should_setTheLevel_when_theMouseClicksTurnsItsWheelOrTheKeysStep', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      double at() => singOf(app.container).position;
      final box = tester.getRect(_level);
      await tester.tapAt(box.centerLeft + Offset(box.width * 0.75, 0), kind: PointerDeviceKind.mouse);
      await tester.pump();
      expect(at(), closeTo(0.75, 0.01));
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowUp);
      await tester.pump();
      expect(at(), closeTo(0.8, 0.01), reason: 'the keys go where the mouse pressed');
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
      await tester.pump();
      FocusManager.instance.primaryFocus!.unfocus();
      await tester.pump();
      // A right click is not a drag.
      await tester.tapAt(box.center, kind: PointerDeviceKind.mouse, buttons: kSecondaryMouseButton);
      await tester.pump();
      expect(at(), closeTo(0.75, 0.01));

      final wheel = TestPointer(7, PointerDeviceKind.mouse)..hover(box.center);
      var time = const Duration(seconds: 1);
      Future<void> turn(double dy) async {
        time += const Duration(milliseconds: 16);
        await tester.sendEventToBinding(wheel.scroll(Offset(0, dy), timeStamp: time));
        await tester.pump(const Duration(milliseconds: 16));
      }

      await turn(-60);
      expect(at(), closeTo(0.81, 0.01));
      // A notch in small pieces gets out of the snap too.
      time += const Duration(seconds: 1);
      app.container.read(singControllerProvider.notifier).setPosition(rest);
      await tester.pump();
      for (var i = 0; i < 20; i++) {
        await turn(-6);
      }
      expect(at(), closeTo(rest + 0.12, 0.01));
      // Never past the top into off.
      for (var i = 0; i < 40; i++) {
        await turn(-60);
      }
      expect(at(), 1);
      expect(singOf(app.container).enabled, isTrue);

      app.container.read(singControllerProvider.notifier).setPosition(rest);
      await tester.pump();
      for (var i = 0; i < 12 && !_focused(tester); i++) {
        await tester.sendKeyEvent(LogicalKeyboardKey.tab);
        await tester.pump();
      }
      expect(_focused(tester), isTrue);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowUp);
      await tester.pump();
      expect(at(), closeTo(rest + 0.05, 0.001));
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
      await tester.pump();
      expect(at(), lessThan(rest));
      await tester.sendKeyEvent(LogicalKeyboardKey.enter);
      await tester.pump();
      expect(singOf(app.container).enabled, isFalse);
      expect(_focused(tester), isTrue, reason: 'the keyboard stays on the key as it closes');
    });

    testWidgets('should_sayTheLevelAndTheWayOut_when_aScreenReaderRuns', (tester) async {
      final handle = tester.ensureSemantics();
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      expect(
        tester.getSemantics(_level),
        isSemantics(
          label: 'Vocal volume',
          value: '34%',
          increasedValue: '39%',
          decreasedValue: '24%',
          isSlider: true,
          hasIncreaseAction: true,
          hasDecreaseAction: true,
        ),
      );
      tester.semantics.increase(find.semantics.byLabel('Vocal volume'));
      await tester.pump();
      expect(tester.getSemantics(_level).value, '39%');
      tester.semantics.tap(find.semantics.byLabel('Exit Sing'));
      await singFrames(tester);
      expect(singOf(app.container).enabled, isFalse);
      expect(find.bySemanticsLabel('Exit Sing'), findsNothing);
      handle.dispose();
    });

    testWidgets('should_sayWhyAndGoBackToAKey_when_itFails', (tester) async {
      final app = await pumpSingPlayer(tester);
      await tester.tap(_key);
      await singFrames(tester, 200);
      tester.takeAnnouncements();
      app.engine.fails();
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 80));
      expect(tester.takeAnnouncements().map((a) => a.message), ["Couldn't prepare Sing for this song."]);
      await singFrames(tester);
      expect(tester.getSize(_capsule).width, 52);
      expect(singOf(app.container).enabled, isFalse);
      // Its name stays; why it stopped goes with it for a while.
      expect(_hint(tester), "Couldn't prepare Sing for this song.");
      await tester.pump(const Duration(seconds: 6));
      expect(_hint(tester), isEmpty);
      app.engine.fails(SingReason.open);
      await tester.pump();
      expect(tester.takeAnnouncements().single.message, "This song can't be read for Sing right now.");
      await tester.pump(const Duration(seconds: 6));
      await singFrames(tester);
    });

    testWidgets('should_stayOnScreen_when_singIsOnAndTheToolsWouldRest', (tester) async {
      final app = await pumpSingPlayer(tester);
      final tools = LyricToolsScope.maybeOf(tester.element(find.byType(LyricToolsBar)))!;
      await singOn(tester, app.engine);
      await singFrames(tester, 6000);
      expect(tools.hidden.value, isFalse);
      await tester.tapAt(tester.getTopLeft(_level) + const Offset(14, 26));
      await singFrames(tester, 6000);
      expect(tools.hidden.value, isTrue);
    });

    testWidgets('should_openAtOnceAndOnlyDim_when_motionIsReduced', (tester) async {
      await tester.pumpWidget(singTools(singUi(SingPhase.preparing), reduced: true));
      await tester.pump();
      expect(tester.binding.transientCallbackCount, 0, reason: 'no bars swaying');
      await tester.pumpWidget(singTools(singUi(SingPhase.on), reduced: true));
      expect(tester.getSize(_capsule).width, 124);
      await tester.pumpWidget(singTools(singUi(SingPhase.failed, failures: 1), reduced: true));
      await tester.pump();
      expect(tester.getSize(_capsule).width, 52);
      expect(tester.binding.transientCallbackCount, 0, reason: 'no shake');
      await tester.pump(const Duration(seconds: 6));
    });

    testWidgets('should_beTheWayOut_when_aSpeakerPlaysTheQueue', (tester) async {
      final engine = SingFakeEngine();
      final router = singRouter(engine);
      addTearDown(router.dispose);
      final app = await pumpSingPlayer(tester, router: router, native: engine);
      await singOn(tester, engine);
      router.route.value = DlnaOutput(fakeSpeaker('uuid:a'));
      await singFrames(tester);
      expect(tester.getSize(_capsule).width, closeTo(52, 0.5), reason: 'there is no level to set there');
      expect(find.bySemanticsLabel('Exit Sing'), findsOneWidget);
      await tester.tap(_key);
      await singFrames(tester);
      expect(engine.asked.last, startsWith('off'));
      expect(singOf(app.container).enabled, isFalse);
      expect(_capsule, findsNothing);
      router.route.value = const LocalOutput();
      await singFrames(tester);
      expect(find.bySemanticsLabel('Sing'), findsOneWidget);
    });

    for (final width in [320.0, 360.0]) {
      testWidgets('should_fit_when_theWindowIs${width.round()}Wide', (tester) async {
        final app = await pumpSingPlayer(tester, size: Size(width, 720));
        await singOn(tester, app.engine);
        expect(tester.takeException(), isNull);
        expect(tester.getSize(_capsule).width, greaterThanOrEqualTo(52));
        final row = tester.getRect(find.byType(LyricsActionBar));
        final last = tester.getRect(find.byKey(const ValueKey('lyrics-tool-select')));
        expect(last.right, lessThanOrEqualTo(row.right + 0.5));
        expect(last.width, greaterThanOrEqualTo(44));
      });
    }
  });

  group('the rating column', () {
    testWidgets('should_holdTheLevel_when_theLyricKeysAreAway', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      expect(_barLevel, findsNothing);
      expect(_heartExit, findsNothing);
      await app.stepBack();
      final bar = tester.getRect(_barLevel);
      expect(bar.height, greaterThan(bar.width), reason: 'the standing bar');
      expect(bar, tester.getRect(find.byType(RatingSlider)));
      final g = await tester.startGesture(bar.bottomCenter - Offset(0, bar.height * 0.8));
      await tester.pump();
      expect(singOf(app.container).position, closeTo(0.8, 0.01));
      await g.moveTo(bar.bottomCenter + const Offset(0, 60));
      await tester.pump();
      expect(singOf(app.container).position, 0);
      expect(singOf(app.container).enabled, isTrue);
      await g.moveTo(bar.topCenter - const Offset(0, 40));
      await g.up();
      await singFrames(tester);
      expect(singOf(app.container).enabled, isFalse, reason: 'pulled past the top');
      expect(_barLevel, findsNothing);
      expect(_heartExit, findsNothing);
      // The score is what a touch sets again.
      await tester.tapAt(bar.center);
      await tester.pump();
      expect(singOf(app.container).position, rest);
    });

    testWidgets('should_goBackToRest_when_singStopsUnderTheFinger', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      await app.stepBack();
      final bar = tester.getRect(_barLevel);
      final g = await tester.startGesture(bar.center);
      await g.moveTo(bar.topCenter - const Offset(0, 20));
      await tester.pump();
      app.engine.says(SingPhase.preparing, gain: 1);
      await singFrames(tester);
      await g.up();
      await singFrames(tester);
      app.engine.says(SingPhase.on, gain: 1);
      await singFrames(tester);
      final paint = find.descendant(of: _barLevel, matching: find.byType(CustomPaint)).first;
      expect(tester.getRect(paint).top, closeTo(bar.top, 0.01));
    });

    testWidgets('should_turnTheHeartIntoTheWayOut_when_singIsOnOrPreparing', (tester) async {
      final app = await pumpSingPlayer(tester, expand: false);
      app.container.read(singControllerProvider.notifier).enter();
      await singFrames(tester);
      expect(_barLevel, findsNothing, reason: 'the bar waits until Sing is ready');
      expect(_heartExit, findsOneWidget);
      app.engine.says(SingPhase.on);
      await singFrames(tester);
      expect(_barLevel, findsOneWidget);
      await tester.tap(_heartExit);
      await singFrames(tester);
      expect(singOf(app.container).enabled, isFalse);
      expect(_heartExit, findsNothing);
    });

    testWidgets('should_takeTheFirstTap_when_backFromTheLyrics', (tester) async {
      final app = await pumpSingPlayer(tester);
      await singOn(tester, app.engine);
      // (not stepBack: nothing rebuilds the stage once the lyrics page has faded)
      app.overlay.stepBackStage();
      await singFrames(tester, 2000);
      await tester.tapAt(tester.getCenter(_heartExit));
      await singFrames(tester);
      expect(singOf(app.container).enabled, isFalse, reason: 'not a line of the lyrics page, unseen above it');
    });

    for (final reduced in [false, true]) {
      testWidgets('should_notLikeTheSong_when_theExitIsTappedTwice${reduced ? 'WithLessMotion' : ''}', (tester) async {
        if (reduced) {
          tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(
            disableAnimations: true,
          );
          addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
        }
        final app = await pumpSingPlayer(tester, expand: false);
        bool starred() => tester.widget<FavoriteHeart>(find.byType(FavoriteHeart, skipOffstage: false)).starred;
        app.container.read(singControllerProvider.notifier).enter();
        await singFrames(tester);
        app.engine.says(SingPhase.on);
        await singFrames(tester);
        expect(starred(), isFalse);
        final at = tester.getCenter(_heartExit);
        await tester.tapAt(at);
        for (var i = 0; i < 3; i++) {
          await singFrames(tester, 150);
          await tester.tapAt(at);
        }
        await singFrames(tester);
        expect(singOf(app.container).enabled, isFalse);
        expect(starred(), isFalse, reason: 'meant for the exit');
        await tester.tapAt(at);
        await singFrames(tester);
        expect(starred(), isTrue, reason: 'later on it is the heart again');
      });
    }
  });

  testWidgets('should_openTheLyricsWithSingOn_when_turnedOnFromTheCoversMenu', (tester) async {
    final app = await pumpSingPlayer(tester, expand: false);
    await tester.longPress(find.byKey(const ValueKey('np-stage-cover')));
    await singFrames(tester);
    final row = find.byKey(const ValueKey('track-menu-sing'));
    expect(row, findsOneWidget);
    expect(tester.getTopLeft(row).dy, lessThan(tester.getTopLeft(find.text('Keep screen on')).dy));
    await tester.tap(row);
    await singFrames(tester);
    expect(row, findsNothing);
    expect(app.engine.asked, ['on 0.120']);
    expect(app.overlay.stage.name, 'expanded');
    app.engine.says(SingPhase.on);
    await singFrames(tester);
    expect(tester.getSize(_capsule).width, closeTo(124, 0.5));
  });

  testWidgets('should_offerSingInTheCoversMenu_when_inFocus', (tester) async {
    final app = await pumpSingPlayer(tester, expand: false);
    app.overlay.toggleFocus();
    await singFrames(tester, 2000);
    expect(app.overlay.stage.name, 'immersive');
    // (the ink isn't drawn in a test: what a long press on its cover calls)
    final taps = find.byType(FocusInkTaps);
    tester.widget<FocusInkTaps>(taps).onCoverMenu(tester.element(taps));
    await singFrames(tester);
    final row = find.byKey(const ValueKey('track-menu-sing'));
    expect(row, findsOneWidget);
    await tester.tap(row);
    await singFrames(tester);
    expect(app.engine.asked, ['on 0.120']);
    expect(app.overlay.stage.name, 'expanded', reason: 'where its keys are');
  });

  testWidgets('should_leaveTheNextBackToThePlayer_when_turnedOnFromTheMenuInLandscape', (tester) async {
    final app = await pumpSingPlayer(tester, size: const Size(844, 390), expand: false);
    expect(app.overlay.presentation, NowPlayingPresentation.landscape);
    await tester.longPress(find.byKey(const ValueKey('np-stage-cover')));
    await singFrames(tester);
    await tester.ensureVisible(find.byKey(const ValueKey('track-menu-sing')));
    await singFrames(tester);
    await tester.tap(find.byKey(const ValueKey('track-menu-sing')));
    await singFrames(tester);
    expect(app.engine.asked, ['on 0.120']);
    expect(app.overlay.stage.name, 'compact', reason: 'the lyrics are beside the cover already');
    app.overlay.handleBack();
    await singFrames(tester);
    expect(app.overlay.expanded, isFalse);
  });

  testWidgets('should_fitTheKeyTheLevelAndTheMenuRow_when_textIsLarge', (tester) async {
    final app = await pumpSingPlayer(tester, textScale: 1.75, lang: 'zh');
    await singOn(tester, app.engine);
    expect(tester.takeException(), isNull);
    expect(tester.getSize(_capsule).width, 124);
    await app.stepBack();
    await tester.longPress(find.byKey(const ValueKey('np-stage-cover')));
    await singFrames(tester);
    expect(tester.takeException(), isNull);
    final row = tester.getRect(find.byKey(const ValueKey('track-menu-sing')));
    final word = tester.getRect(find.descendant(of: find.byKey(const ValueKey('track-menu-sing')), matching: find.text('唱歌')));
    expect(row.contains(word.topLeft) && row.contains(word.bottomRight), isTrue);
  });
}

class _Haptics implements HapticsHost {
  final List<YoinHaptic> asked = [];
  @override
  void perform(YoinHaptic haptic) => asked.add(haptic);
  @override
  bool get supportsPatterns => false;
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// How far the capsule is drawn off its place.
double _pulled(WidgetTester tester, Finder key) =>
    tester.getTopLeft(find.descendant(of: key, matching: find.byType(CustomPaint)).first).dx - tester.getTopLeft(key).dx;

/// What the key says beside its name.
String _hint(WidgetTester tester) => tester.getSemantics(find.bySemanticsLabel('Sing')).hint;

bool _focused(WidgetTester tester) {
  final focus = FocusManager.instance.primaryFocus?.context;
  return focus?.findAncestorWidgetOfExactType<SingKey>() != null;
}
