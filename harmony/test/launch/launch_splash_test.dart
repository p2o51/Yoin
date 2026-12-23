// The launch splash over the whole app (YoinApp): it stands in for the start window from the first frame, holds until
// the window has its form and Home is built, and leaves for Home's own mark or by itself.
//
// Renders, off by default: `--dart-define=YOIN_SCREENSHOT_DIR=/some/dir`.
import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/shareelsewhere/friends_apps_store.dart';
import 'package:yoin/desktop/desktop_history.dart';
import 'package:yoin/desktop/desktop_home_header.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/home/home_greeting_intro.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/landing/landing_mascot.dart';
import 'package:yoin/landing/landing_screen.dart';
import 'package:yoin/landing/landing_store.dart';
import 'package:yoin/launch/launch_splash.dart';
import 'package:yoin/launch/launch_splash_overlay.dart';
import 'package:yoin/launch/launch_tokens.dart';
import 'package:yoin/main.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/platform/window/start_window.dart';
import 'package:yoin/platform/window/window_caption.dart';
import 'package:yoin/ui/component/yoin_mark.dart';

import '../desktop/desktop_harness.dart' show loadDesktopFonts;
import '../home/home_fakes.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');

/// Answers nothing until [open].
final class _SlowSource extends HomeFakeSource {
  _SlowSource({super.playlists, super.starred, super.recent, required this.open});
  final Future<void> open;

  @override
  Future<List<Album>> getAlbumList(AlbumListType type, {int size = 20, int offset = 0}) =>
      open.then((_) => super.getAlbumList(type, size: size, offset: offset));
  @override
  Future<List<Playlist>> getPlaylists() => open.then((_) => super.getPlaylists());
  @override
  Future<Starred> getStarred() => open.then((_) => super.getStarred());
}

/// Its answer comes once [read] completes.
final class _SlowLandingStore implements LandingStore {
  _SlowLandingStore(this.read);
  final Future<void> read;

  @override
  Future<bool> isDone() => read.then((_) => false);
  @override
  Future<void> markDone() async {}
}

final class _Caption implements WindowCaptionHost {
  _Caption(this.caption);
  WindowCaption caption;
  ValueChanged<WindowCaption>? _listener;
  void emit(WindowCaption next) => _listener?.call(caption = next);

  @override
  Future<WindowCaption> read() async => caption;
  @override
  void listen(ValueChanged<WindowCaption>? onChanged) => _listener = onChanged;
  @override
  Future<void> startMoving() async {}
  @override
  Future<void> toggleMaximize() async {}
}

final class _StartWindow implements StartWindowHost {
  int releases = 0;
  @override
  Future<void> release() async => releases++;
}

const _pc = WindowCaption(active: true, height: 52, buttonsRight: 12, buttonsWidth: 120, buttonsTop: 10, buttonsHeight: 32);
const _phone = Size(400, 860);
const _desktop = Size(1280, 800);

typedef _App = ({ProviderContainer container, GlobalKey boundary, _StartWindow start});

Future<_App> _launch(
  WidgetTester tester, {
  Size size = _phone,
  double dpr = 2,
  Brightness brightness = Brightness.light,
  Future<void>? data,
  WindowCaptionHost? caption,
  WindowCaption initial = WindowCaption.none,
  bool landed = true,
  Future<void>? landingRead,
  bool splash = true,
  bool log = true,
}) async {
  DesktopHistory.instance.reset();
  HomeViewModel.clearProcessCache();
  HomeScreen.resetProcessState();
  HomeIntroLatch.reset();
  LaunchSplash.reset();
  addTearDown(LaunchSplash.reset);
  tester.view.physicalSize = size * dpr;
  tester.view.devicePixelRatio = dpr;
  tester.platformDispatcher.platformBrightnessTestValue = brightness;
  addTearDown(tester.view.reset);
  addTearDown(tester.platformDispatcher.clearAllTestValues);
  final store = InMemoryStore()..values[FriendsAppsStore.promptSeenKey] = 'true';
  if (landed) store.values[KeyValueLandingStore.key] = 'true';
  final h = await homeContainer(
    withAccount: landed,
    store: store,
    landingStore: landingRead == null ? null : _SlowLandingStore(landingRead),
    source: _SlowSource(
      open: data ?? Future<void>.value(),
      playlists: [for (var i = 0; i < 6; i++) playlist('p$i')],
      recent: [for (var i = 0; i < 10; i++) album('r$i')],
      starred: Starred(albums: [for (var i = 0; i < 12; i++) album('n$i', starred: '2026-11-0${1 + i % 9}T00:00:00Z')]),
    ),
    log: MemoryActivityLog([
      if (log)
        for (var i = 0; i < 12; i++)
          i % 3 == 1 ? playlistEvent('p${i ~/ 3}', minutesAgo: i * 7) : albumEvent('a$i', minutesAgo: i * 7),
    ]),
  );
  final boundary = GlobalKey();
  final start = _StartWindow();
  if (splash) LaunchSplash.begin();
  await tester.pumpWidget(
    RepaintBoundary(
      key: boundary,
      child: UncontrolledProviderScope(
        container: h.container,
        child: YoinApp(
          windowCaption: caption ?? const SystemTitleBarHost(),
          initialCaption: initial,
          startWindow: start,
        ),
      ),
    ),
  );
  return (container: h.container, boundary: boundary, start: start);
}

Future<void> _finish(WidgetTester tester, _App app) async {
  await tester.pumpWidget(const SizedBox.shrink());
  await tester.pump(const Duration(seconds: 5));
  app.container.dispose();
  await tester.pump(const Duration(seconds: 1));
}

Future<void> _frames(WidgetTester tester, int n) async {
  for (var i = 0; i < n; i++) {
    await tester.pump(const Duration(milliseconds: 16));
  }
}

/// Frame by frame until [done]; how many it took.
Future<int> _until(WidgetTester tester, bool Function() done, {int most = 400}) async {
  for (var i = 0; i < most; i++) {
    if (done()) return i;
    await tester.pump(const Duration(milliseconds: 16));
  }
  fail('never came');
}

Finder get _splash => find.descendant(of: find.byType(LaunchSplashOverlay), matching: find.byType(CustomPaint));

Future<ui.Image> _shot(_App app, double dpr) =>
    (app.boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary).toImage(pixelRatio: dpr);

Future<Color> _pixel(WidgetTester tester, _App app, Offset at) async => (await tester.runAsync(() async {
  final image = await _shot(app, 1);
  final bytes = (await image.toByteData())!;
  final i = (at.dy.floor() * image.width + at.dx.floor()) * 4;
  return Color.fromARGB(bytes.getUint8(i + 3), bytes.getUint8(i), bytes.getUint8(i + 1), bytes.getUint8(i + 2));
}))!;

Future<void> _save(WidgetTester tester, _App app, String name) => tester.runAsync(() async {
  final png = await (await _shot(app, 2)).toByteData(format: ui.ImageByteFormat.png);
  Directory(_dir).createSync(recursive: true);
  File('$_dir/$name.png').writeAsBytesSync(png!.buffer.asUint8List());
});

void main() {
  setUpAll(loadDesktopFonts);

  testWidgets('should_drawTheStartWindowsPixels_when_firstFrame', (tester) async {
    for (final (brightness, folder) in [(Brightness.light, 'base'), (Brightness.dark, 'dark')]) {
      final app = await _launch(tester, brightness: brightness, data: Completer<void>().future);
      expect(_splash, findsOneWidget);
      expect(await _pixel(tester, app, const Offset(5, 5)), LaunchTokens.surface(brightness), reason: folder);
      // The mark, pixel for pixel, where the system centres its picture.
      await tester.runAsync(() async {
        final shot = await _shot(app, 2);
        final frame = (await shot.toByteData())!.buffer.asUint8List();
        final codec = await ui.instantiateImageCodec(
          File('ohos/entry/src/main/resources/xldpi/media/launch_mark.png').readAsBytesSync(),
        );
        final picture = (await codec.getNextFrame()).image;
        final recorder = ui.PictureRecorder();
        Canvas(recorder)
          ..drawColor(LaunchTokens.surface(brightness), BlendMode.src)
          ..drawImage(picture, Offset((shot.width - picture.width) / 2, (shot.height - picture.height) / 2), Paint());
        final start = await recorder.endRecording().toImage(shot.width, shot.height);
        final system = (await start.toByteData())!.buffer.asUint8List();
        var worst = 0;
        for (var i = 0; i < frame.length; i++) {
          final d = (frame[i] - system[i]).abs();
          if (d > worst) worst = d;
        }
        expect(worst, lessThanOrEqualTo(6));
      });
      await _finish(tester, app);
    }
  });

  testWidgets('should_holdUntilHomeIsBuilt_when_dataIsSlow', (tester) async {
    final data = Completer<void>();
    final app = await _launch(tester, data: data.future, log: false);
    await _frames(tester, 50); // 0.8 s
    expect(LaunchSplash.phase.value, LaunchPhase.waiting);
    expect(app.start.releases, 1, reason: 'the start window went once, as soon as ours was up');
    expect(await _pixel(tester, app, const Offset(5, 5)), LaunchTokens.surfaceLight);
    data.complete();
    await _until(tester, () => LaunchSplash.homeReady);
    // The feed under it is in place, not on its way in.
    await _until(tester, () => LaunchSplash.phase.value == LaunchPhase.landed);
    await _frames(tester, 6);
    expect(_splash, findsNothing);
    await _finish(tester, app);
  });

  testWidgets('should_goAnyway_when_homeNeverComes', (tester) async {
    final app = await _launch(tester, data: Completer<void>().future, log: false);
    final frames = await _until(tester, () => _splash.evaluate().isEmpty);
    // An empty Home gets a second for its shelves, then the way out; never past 2.5 s.
    expect(frames * 16, inInclusiveRange(1000, 2500 + 900));
    await _finish(tester, app);
  });

  testWidgets('should_holdNoLongerThanTheLimit_when_windowNeverSettles', (tester) async {
    const pending = WindowCaption(pending: true);
    final app = await _launch(tester, size: _desktop, caption: _Caption(pending), initial: pending);
    final frames = await _until(
      tester,
      () => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay))) != null,
    );
    expect(frames * 16, inInclusiveRange(2480, 2540));
    expect(app.start.releases, 1);
    await _finish(tester, app);
  });

  testWidgets('should_flyIntoHomesMark_when_homeIsReady', (tester) async {
    final app = await _launch(tester);
    Rect markBox() => tester.getRect(find.descendant(of: find.byType(HomeIntro), matching: find.byType(YoinMark)));
    double markOpacity() => tester
        .widgetList<Opacity>(find.ancestor(of: find.byType(YoinMark), matching: find.byType(Opacity)))
        .fold(1, (a, o) => a * o.opacity);
    LaunchPicture? picture() => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay)));
    await _until(tester, () => picture() != null);
    final from = picture()!.box;
    expect(from.width, closeTo(190, .5));
    var last = from;
    while (LaunchSplash.covers) {
      await tester.pump(const Duration(milliseconds: 16));
      final now = picture()!.box;
      // Never a jump: at most a fifth of the way in a frame.
      expect((now.center - last.center).distance, lessThan((markBox().center - from.center).distance / 5));
      last = now;
    }
    // Landed exactly on Home's mark, in the theme's colours, over a surface long gone.
    final landed = picture()!;
    final scheme = Theme.of(tester.element(find.byType(HomeIntro))).colorScheme;
    expect((landed.box.center - markBox().center).distance, lessThan(.01));
    expect(landed.box.width, closeTo(markBox().width, .01));
    expect(landed.arms, [scheme.tertiary, scheme.primary, scheme.secondary]);
    expect(landed.surface, 0);
    // Home's own is open under it before it goes.
    await tester.pump(const Duration(milliseconds: 16));
    final own = tester.widget<YoinMark>(find.descendant(of: find.byType(HomeIntro), matching: find.byType(YoinMark)));
    expect(own.transforms.every((t) => t.scale == 1 && t.alpha == 1 && t.rotationDeg == 0), isTrue);
    expect(markOpacity(), 1);
    await _frames(tester, 5);
    expect(_splash, findsNothing);
    // And carries on into the greeting.
    await _frames(tester, 120);
    expect(find.byType(YoinMark), findsNothing);
    expect(HomeIntroLatch.running.value, isFalse);
    await _finish(tester, app);
  });

  testWidgets('should_neverShowTheTouchShell_when_pcWindowSettlesLate', (tester) async {
    final caption = _Caption(const WindowCaption(pending: true));
    final app = await _launch(tester, size: _desktop, caption: caption, initial: caption.caption);
    await _frames(tester, 40);
    expect(find.byType(DesktopShellHost), findsNothing);
    expect(await _pixel(tester, app, const Offset(5, 5)), LaunchTokens.surfaceLight);
    expect(app.start.releases, 0, reason: 'the window still wears its title bar');
    caption.emit(_pc);
    await _until(tester, () => app.start.releases == 1);
    expect(find.byType(DesktopShellHost), findsOneWidget);
    // Whatever shows through from here on is the desktop shell, Home built.
    await _until(tester, () => !LaunchSplash.covers);
    expect(find.byType(DesktopPlayerBar), findsOneWidget);
    expect(find.byType(HomeDesktopHeader), findsOneWidget);
    expect(LaunchSplash.homeReady, isTrue);
    await _until(tester, () => _splash.evaluate().isEmpty);
    await _finish(tester, app);
  });

  testWidgets('should_drawTheDesktopShellAtOnce_when_captionIsKnownBeforeTheFirstFrame', (tester) async {
    final app = await _launch(tester, size: _desktop, caption: _Caption(_pc), initial: _pc);
    await _frames(tester, 2);
    expect(find.byType(DesktopShellHost), findsOneWidget);
    await _finish(tester, app);
  });

  testWidgets('should_openAndFadeWithoutACut_when_noMarkToLandOn', (tester) async {
    final app = await _launch(tester, size: _desktop, caption: _Caption(_pc), initial: _pc);
    LaunchPicture? picture() => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay)));
    await _until(tester, () => picture() != null);
    expect(LaunchSplash.phase.value, LaunchPhase.skipped);
    var surface = 1.0, mark = 1.0, turn = 0.0;
    while (_splash.evaluate().isNotEmpty) {
      final now = picture()!;
      expect(surface - now.surface, lessThan(.2));
      expect(mark - now.mark, lessThan(.25));
      // The mark goes with the page still over the app: never a ghost on what is under it.
      expect(now.mark, lessThanOrEqualTo(now.surface + 1e-6));
      if (now.surface < .5) expect(now.mark, lessThan(.06));
      (surface, mark, turn) = (now.surface, now.mark, turn > now.pose[0].rotationDeg ? turn : now.pose[0].rotationDeg);
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(surface, lessThan(.01));
    expect(mark, lessThan(.01));
    expect(turn, greaterThan(LaunchTokens.openTurn * .9));
    await _finish(tester, app);
  });

  testWidgets('should_onlyFade_when_reducedMotion', (tester) async {
    tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(disableAnimations: true);
    final app = await _launch(tester);
    LaunchPicture? picture() => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay)));
    await _until(tester, () => picture() != null);
    final box = picture()!.box;
    while (_splash.evaluate().isNotEmpty) {
      expect(picture()!.box, box);
      expect(picture()!.pose, everyElement(const YoinArmTransform()));
      expect(picture()!.surface, picture()!.mark);
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(find.byType(YoinMark), findsNothing);
    await _finish(tester, app);
  });

  testWidgets('should_giveWayAtOnce_when_landingOpens', (tester) async {
    final app = await _launch(tester, landed: false, data: Completer<void>().future);
    final frames = await _until(tester, () => !LaunchSplash.covers);
    expect(frames * 16, lessThan(400));
    await _finish(tester, app);
  });

  testWidgets('should_goStraightToTheLanding_when_theFirstRunCheckIsSlow', (tester) async {
    // Within the landing host's own patience (1.5 s), and past it.
    for (final wait in [900, 1800]) {
      final read = Completer<void>();
      final app = await _launch(tester, landed: false, landingRead: read.future);
      await _frames(tester, wait ~/ 16);
      expect(LaunchSplash.homeReady, isTrue, reason: 'an accountless Home is up below');
      expect(LaunchSplash.phase.value, LaunchPhase.waiting, reason: '$wait ms: nobody knows yet what opens');
      read.complete();
      await _until(tester, () => !LaunchSplash.covers, most: 30);
      expect(find.byType(LandingScreen), findsOneWidget);
      expect(tester.widget<LandingScreen>(find.byType(LandingScreen)).fadeIn, isFalse, reason: 'nothing to fade over');
      await _finish(tester, app);
    }
  });

  testWidgets('should_holdStillWhileTheStartWindowFades_when_theExitCannotWaitForHome', (tester) async {
    const pending = WindowCaption(pending: true);
    for (final late in [false, true]) {
      final app = late
          ? await _launch(tester, size: _desktop, caption: _Caption(pending), initial: pending)
          : await _launch(tester, landed: false);
      final released = await _until(tester, () => app.start.releases == 1);
      final held = await _until(
        tester,
        () => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay))) != null,
      );
      expect(held * 16, greaterThanOrEqualTo(LaunchTokens.startWindowFade.inMilliseconds - 16), reason: 'late: $late');
      expect((released + held) * 16, lessThanOrEqualTo(LaunchTokens.holdLimit.inMilliseconds + 40));
      await _finish(tester, app);
    }
  });

  testWidgets('should_startTheMascotOnceItCanBeSeen_when_landingOpensUnderTheSplash', (tester) async {
    final app = await _launch(tester, landed: false);
    LandingMascotState mascot() => tester.widget<LandingMascot>(find.byType(LandingMascot)).state;
    bool moving() => mascot().fins.any((f) => f.dx.value != 0 || f.dy.value != 0);
    await _until(tester, () => !LaunchSplash.covers);
    expect(moving(), isFalse);
    expect(mascot().alpha.value, 0, reason: 'at rest it would show under the leaving splash, then vanish');
    // Its own beat of waiting is counted from here, not from under the splash.
    await _frames(tester, 12);
    expect(moving(), isFalse);
    await _until(tester, moving, most: 10);
    await _finish(tester, app);
  });

  testWidgets('should_neverStandInTheWay_when_appCarriesOn', (tester) async {
    final app = await _launch(tester, splash: false);
    expect(_splash, findsNothing);
    await _frames(tester, 10);
    // Home blooms its own mark, as ever.
    expect(find.byType(YoinMark), findsOneWidget);
    expect(app.start.releases, 0);
    await _finish(tester, app);
  });

  testWidgets('renders the landing', skip: _dir.isEmpty, (tester) async {
    final app = await _launch(tester, landed: false);
    await _until(tester, () => !LaunchSplash.covers);
    for (var ms = 0; ms <= 1600; ms += 16) {
      if (const [0, 80, 160, 240, 320, 400, 560, 1600].contains(ms)) await _save(tester, app, 'landing-${ms}ms');
      await tester.pump(const Duration(milliseconds: 16));
    }
    await _finish(tester, app);
  });

  for (final brightness in Brightness.values) {
    for (final (name, size) in [('phone', _phone), ('desktop', _desktop)]) {
      testWidgets('renders $name ${brightness.name}', skip: _dir.isEmpty, (tester) async {
        final pc = name == 'desktop';
        final app = await _launch(
          tester,
          size: size,
          brightness: brightness,
          caption: pc ? _Caption(_pc) : null,
          initial: pc ? _pc : WindowCaption.none,
        );
        final tag = '$name-${brightness.name}';
        await _save(tester, app, '$tag-0-start');
        LaunchPicture? picture() => debugLaunchPicture(tester.state(find.byType(LaunchSplashOverlay)));
        await _until(tester, () => picture() != null);
        for (var ms = 0; ms <= 640; ms += 16) {
          if (ms > 0) await tester.pump(const Duration(milliseconds: 16));
          if (const [48, 80, 112, 160, 208, 240, 320, 480, 640].contains(ms)) await _save(tester, app, '$tag-1-exit-${ms}ms');
        }
        await _frames(tester, 100);
        await _save(tester, app, '$tag-2-end');
        await _finish(tester, app);
      });
    }
  }
}
