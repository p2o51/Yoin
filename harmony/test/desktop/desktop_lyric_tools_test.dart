// The desktop shell's lyric tools (the Mac's LyricsTools.kt): the pill at the foot of the panel's Lyrics page and
// beside Focus's leave key, the line menu, the keys, and the sheets that open over the whole window.
import 'dart:async';

import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/lyrics/lyric_provider.dart';
import 'package:yoin/data/lyrics/lyrics_registry.dart';
import 'package:yoin/data/lyrics/lyrics_repository.dart';
import 'package:yoin/data/ai/ai_service.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_lyric_tools.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/haptics.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';
import 'package:yoin/nowplaying/lyrics_sheets.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/note_logic.dart';
import 'package:yoin/nowplaying/playhead_clock.dart';
import 'package:yoin/nowplaying/share_sheet.dart';
import 'package:yoin/platform/haptics/haptics_host.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../support/nowplaying_fakes.dart';
import 'desktop_harness.dart';

const _search = ValueKey('lyrics-tool-search');
const _translate = ValueKey('lyrics-tool-translate');
const _recenter = ValueKey('lyrics-tool-recenter');
const _select = ValueKey('lyrics-tool-select');
const _done = ValueKey('lyrics-select-close');
const _copy = ValueKey('lyrics-select-copy');
const _share = ValueKey('lyrics-select-share');
const _edit = ValueKey('lyrics-select-edit');
/// The Translate symbol while it moves.
final _moving = find.descendant(
  of: find.byKey(_translate),
  matching: find.byKey(const ValueKey('translate-symbol-moving')),
);
const _count = ValueKey('lyrics-select-count');

/// Answers Translate with [next], when [gate] opens.
class _Translations extends LyricsRepository {
  _Translations(Ref ref)
    : super(
        registry: ref.watch(lyricsRegistryProvider),
        cache: null,
        aiSettings: () async => const AiSettings(),
        ai: ref.watch(aiServiceProvider),
      );

  static LyricsTranslationResult next = const LyricsApiKeyMissing();
  static Completer<void>? gate;
  static int asked = 0;

  @override
  Future<LyricsTranslationResult> translateLyrics({
    required Track track,
    required LyricSheet sheet,
    required String? currentProviderName,
    required String? currentProviderSongId,
  }) async {
    asked++;
    await gate?.future;
    return next;
  }

  @override
  Future<void> applySwitch(Track track, LyricsSwitchOffer offer) async {}
}

/// Finds one song, and gives its lyrics when [gate] opens.
class _SlowProvider extends LyricProvider {
  final Completer<void> gate = Completer<void>();

  @override
  String get name => 'lrclib';
  @override
  bool get automatic => false;
  @override
  Future<SongMatch?> search(String title, String artist, {int? durationMs}) async =>
      const SongMatch(songId: '1', title: 'Found song', artist: 'Someone');
  @override
  Future<String?> fetchLyric(String songId) async {
    await gate.future;
    return '[00:01.00]found line';
  }
}

/// The panel's page for a song without lyrics, with its real keys, alone in the window.
class _NoLyricsPage extends ConsumerStatefulWidget {
  const _NoLyricsPage();

  @override
  ConsumerState<_NoLyricsPage> createState() => _NoLyricsPageState();
}

class _NoLyricsPageState extends ConsumerState<_NoLyricsPage> {
  late final DesktopLyricSession _session = DesktopLyricSession(
    ref: ref,
    context: () => context,
    mounted: () => mounted,
    notes: () => const [],
  );
  final PlayheadClock _clock = PlayheadClock(now: () => 0);

  @override
  void dispose() {
    _session.dispose();
    _clock.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => LyricsView(
    mode: LyricsListMode.full,
    lyrics: const LyricsReady(LyricSheet.empty),
    songKey: 'a',
    title: 'Song',
    artist: 'Artist',
    clock: _clock,
    autoFollow: _session.follow,
    onSeek: (_) {},
    emptyKeys: DesktopNoLyricsKeys(session: _session),
    emptyKeysReserve: DesktopLyricToolsMetrics.emptyKeysReserve,
  );
}

DesktopShellControls _controls(WidgetTester tester) =>
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

Future<DesktopApp> _pump(
  WidgetTester tester, {
  bool focus = false,
  bool panel = true,
  Map<String, Lyrics?>? lyrics,
  Size size = const Size(1280, 800),
  FakeCaptionHost? caption,
  List<LyricProvider> providers = const [],
}) async {
  _Translations.gate = null;
  _Translations.asked = 0;
  final app = await pumpDesktopApp(
    tester,
    size: size,
    lyrics: lyrics,
    caption: caption,
    overrides: [
      lyricsRegistryProvider.overrideWithValue(LyricsProviderRegistry(providers: providers)),
      lyricsRepositoryProvider.overrideWith(_Translations.new),
    ],
  );
  if (panel) _controls(tester).openPanel();
  if (focus) _controls(tester).focusOpen = true;
  await desktopFrames(tester, 40);
  return app;
}

/// A mouse's click: the pointer comes over [at] first (in Focus that brings the rested keys back).
Future<void> _click(
  WidgetTester tester,
  Offset at, {
  int buttons = kPrimaryButton,
  int frames = 25,
  Finder? target,
}) async {
  final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse, buttons: buttons);
  await mouse.addPointer(location: at + const Offset(1, 0));
  await mouse.moveTo(at);
  await desktopFrames(tester, 12);
  if (target != null) expect(target.hitTestable(), findsOneWidget);
  await mouse.down(at);
  await mouse.up();
  await mouse.removePointer();
  await desktopFrames(tester, frames);
}

Future<void> _tap(WidgetTester tester, Finder finder) =>
    _click(tester, tester.getCenter(finder), target: finder);

Future<void> _key(WidgetTester tester, LogicalKeyboardKey key, {bool ctrl = false}) async {
  if (ctrl) await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
  await tester.sendKeyEvent(key);
  if (ctrl) await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
  await desktopFrames(tester, 25);
}

Future<void> _rightClick(WidgetTester tester, Finder finder) async {
  await _click(tester, tester.getCenter(finder), buttons: kSecondaryButton);
}

Finder _row(String label) => find.byKey(ValueKey('desktop-menu-row-$label'));
Finder _line(String text) => find.descendant(of: find.byType(DesktopFollowingLyrics), matching: find.text(text));
String _picked(WidgetTester tester) => tester.widget<Text>(find.byKey(_count)).data!;

List<String> _clipboard(WidgetTester tester) {
  final copied = <String>[];
  tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
    if (call.method == 'Clipboard.setData') copied.add((call.arguments as Map)['text'] as String);
    return null;
  });
  addTearDown(() => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, null));
  return copied;
}

Map<String, Lyrics?> _lines(int n) => {
  't4': SyncedLyrics([for (var i = 0; i < n; i++) LyricLine(i * 4000, 'line $i')]),
};

/// The song after the playing one (t5) starts, with lyrics of its own.
Future<void> _nextSong(WidgetTester tester, DesktopApp app) async {
  app.player.emit(playingState(desktopTracks(), index: 5));
  await desktopFrames(tester, 40);
}

final Map<String, Lyrics?> _twoSongs = {
  ..._lines(6),
  't5': const SyncedLyrics([LyricLine(0, 'another song'), LyricLine(4000, 'its second line')]),
};

void main() {
  setUpAll(loadDesktopFonts);

  testWidgets('should_answerAScreenReadersTap_when_keyIsEnabled', (tester) async {
    final semantics = tester.ensureSemantics();
    final app = await _pump(tester, lyrics: _lines(6));
    bool taps(String label) =>
        tester.getSemantics(find.bySemanticsLabel(label)).getSemanticsData().hasAction(SemanticsAction.tap);
    for (final label in ['Search lyrics', 'Translate lyrics', 'Select lyrics']) {
      expect(taps(label), isTrue, reason: label);
    }
    final select = tester.getSemantics(find.bySemanticsLabel('Select lyrics'));
    select.owner!.performAction(select.id, SemanticsAction.tap);
    await desktopFrames(tester, 25);
    expect(find.byKey(_done), findsOneWidget);
    expect(taps('Edit lyrics'), isTrue);
    // Nothing picked yet: the key waits, for a screen reader too.
    expect(taps('Copy selected lyrics'), isFalse);
    semantics.dispose();
    await finishDesktopApp(tester, app);
  });

  group('A song change', () {
    testWidgets('should_closeTheEditorAndApplyNothing_when_songChanges', (tester) async {
      final app = await _pump(tester, lyrics: _twoSongs);
      await _tap(tester, find.byKey(_select));
      await _tap(tester, find.byKey(_edit));
      expect(find.byType(LyricsEditorDialog), findsOneWidget);
      await _nextSong(tester, app);
      expect(find.byType(LyricsEditorDialog), findsNothing);
      expect(_line('another song'), findsOneWidget);
      expect(find.text('Lyrics applied'), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_closeTheSearchAndDropItsPick_when_songChangesWhileFetching', (tester) async {
      final provider = _SlowProvider();
      final app = await _pump(tester, lyrics: _twoSongs, providers: [provider]);
      await _tap(tester, find.byKey(_search));
      await desktopFrames(tester, 20);
      await _tap(tester, find.text('Found song'));
      await _nextSong(tester, app);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      provider.gate.complete();
      await desktopFrames(tester, 30);
      expect(_line('another song'), findsOneWidget);
      expect(_line('found line'), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_keepTheShareSheet_when_songChanges', (tester) async {
      final app = await _pump(tester, lyrics: _twoSongs);
      await _tap(tester, find.byKey(_select));
      await _tap(tester, _line('line 1'));
      await _tap(tester, find.byKey(_share));
      await _nextSong(tester, app);
      expect(find.byType(ShareSheet), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_closeTheLineMenu_when_songChanges', (tester) async {
      final app = await _pump(tester, lyrics: _twoSongs);
      await _rightClick(tester, _line('line 1'));
      expect(_row('Play from here'), findsOneWidget);
      await _nextSong(tester, app);
      expect(_row('Play from here'), findsNothing);
      await finishDesktopApp(tester, app);
    });
  });

  for (final focus in [false, true]) {
    testWidgets('should_bringTheServersLyricsBack_when_automaticAskedForIn${focus ? 'Focus' : 'Panel'}', (tester) async {
      final provider = _SlowProvider()..gate.complete();
      final app = await _pump(tester, lyrics: _lines(6), focus: focus, providers: [provider]);
      await _tap(tester, find.byKey(_search));
      await desktopFrames(tester, 20);
      // Nothing was picked for this song: these are the automatic ones already.
      expect(find.text('Use automatic lyrics'), findsNothing);
      await _tap(tester, find.text('Found song'));
      await desktopFrames(tester, 40);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      expect(find.text('found line'), findsWidgets);
      expect(find.text('line 1'), findsNothing);

      await _tap(tester, find.byKey(_search));
      await desktopFrames(tester, 20);
      await _tap(tester, find.text('Use automatic lyrics'));
      await desktopFrames(tester, 40);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      expect(find.text('Automatic lyrics are back'), findsOneWidget);
      expect(find.text('line 1'), findsWidgets);
      expect(find.text('found line'), findsNothing);
      await finishDesktopApp(tester, app);
    });
  }

  group('Translate', () {
    for (final focus in [false, true]) {
      final where = focus ? 'Focus' : 'Panel';
      testWidgets('should_showTranslation_when_translatedFrom$where', (tester) async {
        final app = await _pump(tester, focus: focus);
        _Translations.next = const LyricsTranslated({0: '雾从海上升起', 1: '灯塔数着每一艘船'});
        final gate = _Translations.gate = Completer<void>();
        final motor = RecordingHapticsHost(supportsPatterns: true);
        final before = YoinHaptics.host;
        addTearDown(() => YoinHaptics.host = before);
        YoinHaptics.host = motor;
        await _tap(tester, find.byKey(_translate));
        expect(_moving, findsOneWidget);
        expect(motor.performed, isEmpty);
        gate.complete();
        await desktopFrames(tester, 30);
        expect(find.text('Lyrics translated'), findsOneWidget);
        expect(find.text('雾从海上升起'), findsWidgets);
        await desktopFrames(tester, 40);
        expect(_moving, findsNothing);
        expect(motor.patterns, [pluckPulses(opening: true)]);
        await captureDesktop(tester, app.boundary, 'lyric_tools_translated_$where');
        // Again: the layer is hidden, nothing is fetched.
        await _tap(tester, find.byKey(_translate));
        final now = app.container.read(nowPlayingViewModelProvider) as NowPlayingContent;
        expect(now.showTranslation, isFalse);
        expect(motor.patterns, [pluckPulses(opening: true), pluckPulses(opening: false)]);
        expect(_Translations.asked, 1);
        await finishDesktopApp(tester, app);
      });

      testWidgets('should_sayWhatHappened_when_translateHasNoResultIn$where', (tester) async {
        final app = await _pump(tester, focus: focus);
        for (final (result, message) in <(LyricsTranslationResult, String)>[
          (const LyricsApiKeyMissing(), 'Gemini API key missing'),
          (const LyricsAlreadyTargetLanguage('English'), 'Lyrics already appear to be English'),
          (const LyricsTranslationFailed('No answer'), 'No answer'),
        ]) {
          _Translations.next = result;
          await _tap(tester, find.byKey(_translate));
          expect(find.text(message), findsWidgets);
          await desktopFrames(tester, 200);
        }
        await finishDesktopApp(tester, app);
      });
    }

    testWidgets('should_switchSource_when_snackbarActionPressedOverFocus', (tester) async {
      final app = await _pump(tester, focus: true);
      _Translations.next = const LyricsSwitchAvailable(
        LyricsSwitchOffer(
          providerName: 'netease',
          providerSongId: '5',
          sheet: LyricSheet([LyricRow('Fog rises', startMs: 0), LyricRow('Ships', startMs: 4000)]),
          rawLrc: '[00:00.00]Fog rises\n[00:04.00]Ships',
          translations: {0: '起雾', 1: '船'},
        ),
      );
      await _tap(tester, find.byKey(_translate));
      expect(find.text('NetEase translation is available'), findsOneWidget);
      await _tap(tester, find.text('Switch'));
      expect(find.text('起雾'), findsWidgets);
      expect(_controls(tester).focusOpen, isTrue);
      expect(find.text('Lyrics translated from NetEase'), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_showTheWait_when_animationsAreOff', (tester) async {
      tester.platformDispatcher.accessibilityFeaturesTestValue = const FakeAccessibilityFeatures(
        disableAnimations: true,
      );
      addTearDown(tester.platformDispatcher.clearAccessibilityFeaturesTestValue);
      final app = await _pump(tester);
      _Translations.next = const LyricsTranslated({0: '雾从海上升起'});
      final gate = _Translations.gate = Completer<void>();
      final glyph = find.descendant(of: find.byKey(_translate), matching: find.byIcon(YoinSymbols.translate));
      double alpha() => tester
          .widget<Opacity>(find.ancestor(of: glyph, matching: find.byType(Opacity)).first)
          .opacity;
      expect(alpha(), 1);
      await _tap(tester, find.byKey(_translate));
      var low = 1.0;
      for (var i = 0; i < 60; i++) {
        await desktopFrames(tester, 1);
        expect(_moving, findsNothing);
        if (alpha() < low) low = alpha();
      }
      expect(low, lessThan(0.45));
      gate.complete();
      await desktopFrames(tester, 60);
      expect(alpha(), closeTo(1, 0.001));
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_translateOnCtrlT_butNotWhileTyping', (tester) async {
      final app = await _pump(tester);
      _Translations.next = const LyricsApiKeyMissing();
      await _key(tester, LogicalKeyboardKey.keyT, ctrl: true);
      expect(_Translations.asked, 1);
      await _key(tester, LogicalKeyboardKey.keyK, ctrl: true);
      await _key(tester, LogicalKeyboardKey.keyT, ctrl: true);
      expect(_Translations.asked, 1);
      await finishDesktopApp(tester, app);
    });
  });

  group('Select', () {
    testWidgets('should_copyThePickAndLeave_when_ctrlCOrCopyPressed', (tester) async {
      final app = await _pump(tester);
      final copied = _clipboard(tester);
      await _tap(tester, find.byKey(_select));
      expect(_picked(tester), '0 / 15');
      // Nothing picked: the key is the window's.
      await _key(tester, LogicalKeyboardKey.keyC, ctrl: true);
      expect(copied, isEmpty);
      await _tap(tester, _line('Fog rises from the sea'));
      await _tap(tester, _line('The lighthouse counts each ship'));
      expect(_picked(tester), '2 / 15');
      expect(app.player.calls.where((c) => c.startsWith('seekTo')), isEmpty);
      await captureDesktop(tester, app.boundary, 'lyric_tools_selecting');
      await _key(tester, LogicalKeyboardKey.keyC, ctrl: true);
      expect(copied.single, startsWith('Fog rises from the sea\nThe lighthouse counts each ship'));
      expect(copied.single, contains('Satellites'));
      expect(find.text('Copied 2 lines'), findsOneWidget);
      expect(find.byKey(_done), findsNothing);

      await _tap(tester, find.byKey(_select));
      await _tap(tester, _line('Fog rises from the sea'));
      await _tap(tester, find.byKey(_copy));
      expect(copied.last, startsWith('Fog rises from the sea'));
      expect(find.byKey(_done), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_refuseTheSixteenthLine_when_pickIsFull', (tester) async {
      final app = await _pump(tester, focus: true, lyrics: _lines(30), size: const Size(1600, 1400));
      await _tap(tester, find.byKey(_select));
      for (var i = 0; i < 15; i++) {
        await tester.ensureVisible(_line('line $i'));
        await tester.pump();
        await _click(tester, tester.getCenter(_line('line $i')), frames: 1);
      }
      expect(_picked(tester), '15 / 15');
      await tester.ensureVisible(_line('line 15'));
      await _tap(tester, _line('line 15'));
      expect(_picked(tester), '15 / 15');
      final error = Theme.of(tester.element(find.byKey(_count))).colorScheme.error;
      expect(tester.widget<Text>(find.byKey(_count)).style!.color!.toARGB32(), error.toARGB32());
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_leaveSelectThenFocusThenPanel_when_escPressed', (tester) async {
      final app = await _pump(tester, focus: true);
      await _tap(tester, find.byKey(_select));
      expect(find.byKey(_done), findsOneWidget);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byKey(_done), findsNothing);
      expect(_controls(tester).focusOpen, isTrue);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(_controls(tester).focusOpen, isFalse);
      expect(_controls(tester).panelOpen, isTrue);
      await _tap(tester, find.byKey(_select));
      // System back goes the same way.
      await tester.binding.handlePopRoute();
      await desktopFrames(tester, 25);
      expect(find.byKey(_done), findsNothing);
      expect(_controls(tester).panelOpen, isTrue);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(_controls(tester).panelOpen, isFalse);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_endSelectMode_when_songOrPageChanges', (tester) async {
      final app = await _pump(
        tester,
        lyrics: {
          ..._lines(6),
          't5': const SyncedLyrics([LyricLine(0, 'another song')]),
        },
      );
      await _tap(tester, find.byKey(_select));
      await _tap(tester, _line('line 1'));
      app.player.emit(playingState(desktopTracks(), index: 5));
      await desktopFrames(tester, 40);
      expect(_line('another song'), findsOneWidget);
      expect(find.byKey(_done), findsNothing);

      // The panel's other page, and Focus over it.
      await _tap(tester, find.byKey(_select));
      expect(find.byKey(_done), findsOneWidget);
      _controls(tester).writeNote();
      await desktopFrames(tester, 40);
      _controls(tester).openPanel();
      _controls(tester).page = NowPlayingDetailPage.lyrics;
      await desktopFrames(tester, 40);
      expect(find.byKey(_done), findsNothing);
      await _tap(tester, find.byKey(_select));
      _controls(tester).focusOpen = true;
      await desktopFrames(tester, 40);
      expect(find.byKey(_done), findsNothing);
      await finishDesktopApp(tester, app);
    });
  });

  group('The list', () {
    testWidgets('should_openOnTheTitleCardInThePanel_butNotBesideTheCoverInFocus', (tester) async {
      final app = await _pump(tester);
      final list = find.byType(LyricsView);
      expect(list, findsOneWidget);
      expect(find.descendant(of: list, matching: find.text('Satellites')), findsOneWidget);
      expect(find.descendant(of: list, matching: find.text('The Meridians')), findsOneWidget);
      _controls(tester).focusOpen = true;
      await desktopFrames(tester, 60);
      final beside = find.descendant(of: find.byType(DesktopFocus), matching: list);
      expect(beside, findsOneWidget);
      expect(find.descendant(of: beside, matching: find.text('Satellites')), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_offerRecenter_only_while_wheelScrolledAway', (tester) async {
      final app = await _pump(tester, lyrics: _lines(40));
      expect(find.byKey(_recenter), findsNothing);
      Future<void> wheel() async {
        final pointer = TestPointer(9, PointerDeviceKind.mouse);
        await tester.sendEventToBinding(pointer.hover(tester.getCenter(find.byType(DesktopFollowingLyrics))));
        await tester.sendEventToBinding(pointer.scroll(const Offset(0, 300)));
        await tester.sendEventToBinding(pointer.removePointer());
        await desktopFrames(tester, 25);
      }

      await wheel();
      expect(find.byKey(_recenter), findsOneWidget);
      final away = tester.getTopLeft(_line('line 3')).dy;
      await _tap(tester, find.byKey(_recenter));
      expect(find.byKey(_recenter), findsNothing);
      expect(tester.getTopLeft(_line('line 3')).dy, greaterThan(away + 100));
      // Left alone, it follows again by itself.
      await wheel();
      expect(find.byKey(_recenter), findsOneWidget);
      await desktopFrames(tester, 160);
      expect(find.byKey(_recenter), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_offerSearchAndAdd_when_noLyrics', (tester) async {
      final app = await _pump(tester, lyrics: const {});
      expect(find.text('No lyrics available'), findsOneWidget);
      await captureDesktop(tester, app.boundary, 'lyric_tools_none');
      await _tap(tester, find.byKey(const ValueKey('lyrics-empty-add')));
      expect(find.byType(LyricsEditorDialog), findsOneWidget);
      await _tap(tester, find.text('Cancel'));
      await _tap(tester, find.byKey(const ValueKey('lyrics-empty-search')));
      expect(find.byType(LyricsSearchSurface), findsOneWidget);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      // Focus: the search key in the pill.
      _controls(tester).focusOpen = true;
      await desktopFrames(tester, 40);
      await _tap(tester, find.byKey(_search));
      expect(find.byType(LyricsSearchSurface), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    for (final size in const [Size(320, 420), Size(400, 640)]) {
      testWidgets('should_fitTheKeysUnderNoLyrics_when_textIsLargeIn_$size', (tester) async {
        tester.view.physicalSize = size;
        tester.view.devicePixelRatio = 1;
        tester.platformDispatcher.textScaleFactorTestValue = 2;
        addTearDown(tester.view.reset);
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        await tester.pumpWidget(const ProviderScope(child: MaterialApp(home: Material(child: _NoLyricsPage()))));
        await tester.pumpAndSettle();
        expect(tester.takeException(), isNull);
        for (final key in const ['lyrics-empty-search', 'lyrics-empty-add']) {
          await tester.ensureVisible(find.byKey(ValueKey(key)));
          await tester.pumpAndSettle();
          expect(find.byKey(ValueKey(key)).hitTestable(), findsOneWidget);
        }
      });
    }

    testWidgets('should_openTheLineMenu_when_rightClicked', (tester) async {
      final app = await _pump(tester);
      final copied = _clipboard(tester);
      const line = 'You said far is just another near';
      await _rightClick(tester, _line(line));
      for (final label in [
        'Play from here',
        'Copy line',
        'Share as image…',
        'Select lyrics',
        'Translate lyrics',
        'Search lyrics',
        'Edit lyrics',
      ]) {
        expect(_row(label), findsOneWidget, reason: label);
      }
      await captureDesktop(tester, app.boundary, 'lyric_tools_menu');
      await _tap(tester, _row('Play from here'));
      expect(app.player.calls, contains('seekTo:8000'));
      await _rightClick(tester, _line(line));
      await _tap(tester, _row('Copy line'));
      expect(copied.single, startsWith(line));
      await _rightClick(tester, _line(line));
      await _tap(tester, _row('Select lyrics'));
      expect(_picked(tester), '1 / 15');
      await _rightClick(tester, _line(line));
      expect(_row('Select lyrics'), findsNothing);
      await _tap(tester, _row('Share as image…'));
      expect(find.byType(ShareSheet), findsOneWidget);
      await finishDesktopApp(tester, app);
    });
  });

  group('Over the window', () {
    testWidgets('should_openAboveFocusAndCloseAlone_when_escPressed', (tester) async {
      final app = await _pump(tester, focus: true, caption: const FakeCaptionHost());
      final controls = _controls(tester);

      Future<void> opens(Finder key, Finder sheet) async {
        await _tap(tester, key);
        await desktopFrames(tester, 20);
        expect(sheet, findsOneWidget);
        expect(controls.focusOpen, isTrue);
        // Over Focus: its keys are out of reach.
        expect(find.byKey(_search).hitTestable(), findsNothing);
        expect(find.byIcon(YoinSymbols.fullscreenExit).hitTestable(), findsNothing);
      }

      await opens(find.byKey(_search), find.byType(LyricsSearchSurface));
      // Text entry works, under the caption strip; the window's keys wait.
      await tester.tap(find.byKey(const ValueKey('lyrics-search-field')));
      await tester.enterText(find.byKey(const ValueKey('lyrics-search-field')), 'tide');
      await desktopFrames(tester, 10);
      expect(tester.getTopLeft(find.byKey(const ValueKey('lyrics-search-field'))).dy, greaterThanOrEqualTo(40));
      await captureDesktop(tester, app.boundary, 'lyric_tools_search');
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      expect(controls.focusOpen, isTrue);

      // System back closes it alone too.
      await opens(find.byKey(_search), find.byType(LyricsSearchSurface));
      await tester.binding.handlePopRoute();
      await desktopFrames(tester, 25);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      expect(controls.focusOpen, isTrue);

      await _tap(tester, find.byKey(_select));
      await opens(find.byKey(_edit), find.byType(AlertDialog));
      expect(find.byKey(_done), findsNothing);
      // Tab stays in the dialog.
      for (var i = 0; i < 6; i++) {
        await _key(tester, LogicalKeyboardKey.tab);
        expect(FocusManager.instance.primaryFocus!.context!.findAncestorWidgetOfExactType<AlertDialog>(), isNotNull);
      }
      await _tap(tester, find.byKey(const ValueKey('lyrics-editor-field')));
      // Typed words outlive the first Esc, which leaves the field.
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byType(LyricsEditorDialog), findsOneWidget);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byType(LyricsEditorDialog), findsNothing);
      expect(controls.focusOpen, isTrue);

      await _tap(tester, find.byKey(_select));
      await _tap(tester, _line('Fog rises from the sea'));
      await opens(find.byKey(_share), find.byType(ShareSheet));
      await captureDesktop(tester, app.boundary, 'lyric_tools_share');
      await _key(tester, LogicalKeyboardKey.escape);
      expect(find.byType(ShareSheet), findsNothing);
      // The pick is still there: the sheet alone went.
      expect(_picked(tester), '1 / 15');
      expect(controls.focusOpen, isTrue);
      await _key(tester, LogicalKeyboardKey.escape);
      await _key(tester, LogicalKeyboardKey.escape);
      expect(controls.focusOpen, isFalse);
      expect(tester.takeException(), isNull);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_applyEditedLyrics_when_openedFromThePanel', (tester) async {
      final app = await _pump(tester, lyrics: const {});
      await _tap(tester, find.byKey(const ValueKey('lyrics-empty-add')));
      await tester.enterText(find.byKey(const ValueKey('lyrics-editor-field')), '[00:01.00]pasted line');
      await tester.pump();
      await _tap(tester, find.text('Apply'));
      await desktopFrames(tester, 30);
      expect(_line('pasted line'), findsOneWidget);
      expect(find.text('Lyrics applied'), findsOneWidget);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_closeTheSheet_when_anotherPageIsAskedFor', (tester) async {
      final app = await _pump(tester);
      await _tap(tester, find.byKey(_search));
      await desktopFrames(tester, 20);
      expect(find.byType(LyricsSearchSurface), findsOneWidget);
      await _key(tester, LogicalKeyboardKey.digit1, ctrl: true);
      await desktopFrames(tester, 20);
      expect(find.byType(LyricsSearchSurface), findsNothing);
      await finishDesktopApp(tester, app);
    });

    testWidgets('should_restWithTheBar_butStayWhilePicking_in_focus', (tester) async {
      final app = await _pump(tester, focus: true, caption: const FakeCaptionHost());
      double alpha() => tester
          .widgetList<Opacity>(find.ancestor(of: find.byKey(_search), matching: find.byType(Opacity)))
          .fold(1, (a, o) => a * o.opacity);
      final key = tester.getRect(find.byKey(_search));
      final exit = tester.getRect(find.byIcon(YoinSymbols.fullscreenExit));
      final last = tester.getRect(find.byKey(_select));
      // Before the leave key, in the corner under the window's buttons (128 at the end, 40 tall), clear of the lines.
      expect(last.right, lessThan(exit.left));
      final leave = tester.getRect(find.widgetWithIcon(IconButton, YoinSymbols.fullscreenExit));
      expect(leave.right, closeTo(1280 - DesktopShellTokens.focusExitEnd, 0.5));
      expect(leave.top, greaterThanOrEqualTo(40));
      expect(key.top, greaterThanOrEqualTo(40));
      expect(key.bottom, lessThanOrEqualTo(tester.getTopLeft(find.byType(DesktopFollowingLyrics)).dy));
      expect(alpha(), closeTo(1, 0.01));
      await captureDesktop(tester, app.boundary, 'lyric_tools_focus');
      await desktopFrames(tester, 260);
      expect(alpha(), lessThan(0.01));
      await _click(tester, const Offset(300, 600));
      expect(alpha(), closeTo(1, 0.01));
      await _tap(tester, find.byKey(_select));
      await desktopFrames(tester, 260);
      final done = tester
          .widgetList<Opacity>(find.ancestor(of: find.byKey(_done), matching: find.byType(Opacity)))
          .fold<double>(1, (a, o) => a * o.opacity);
      expect(done, closeTo(1, 0.01));
      await finishDesktopApp(tester, app);
    });
  });
}
