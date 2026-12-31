import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/memories/copy/memory_voice.dart';
import 'package:yoin/memories/memories_motion.dart';
import 'package:yoin/memories/memories_screen.dart';
import 'package:yoin/memories/memories_ui_state.dart';
import 'package:yoin/memories/memories_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/fake_playback_engine.dart';

class _FixedDeck extends MemoriesViewModel {
  @override
  MemoriesUiState build() => MemoriesContent([for (var i = 0; i < 6; i++) _memory('$i')]);

  @override
  Future<void> ensureLoaded({int? focus}) async {}
}

MemoryEntry _memory(String id) {
  final track = MemoryTrack(
    trackId: MediaId.subsonic('$id-t1'),
    title: 'Satellites',
    artist: 'The Meridians',
    number: 1,
    playbackIndex: 0,
    rating: 8.5,
  );
  return MemoryEntry(
    sessionId: id.hashCode,
    albumId: MediaId.subsonic(id),
    albumName: 'Glass Orchard',
    artistName: 'The Meridians',
    year: 2019,
    scoreKind: MemoryScoreKind.albumRating,
    score: 8.5,
    albumRating: 8.5,
    memoryTitle: 'Glass Orchard',
    memoryTitleKind: MemoryTitleKind.album,
    proseLanguage: MemoryProseLanguage.en,
    yoinQuestion: 'What stays with you from this one?',
    excerptCandidates: const [],
    excerptCandidatesMedium: const [],
    tracks: [track],
    diaryTracks: [MemoryDiaryTrack(track, const [])],
    totalTrackCount: 1,
    ratedTrackCount: 1,
    playsInYoin: 128,
    firstHeardAt: DateTime(2026, 11, 12).millisecondsSinceEpoch,
    lastHeardAt: DateTime(2026, 11, 23).millisecondsSinceEpoch,
  );
}

class _Host extends StatefulWidget {
  const _Host();

  @override
  State<_Host> createState() => _HostState();
}

class _HostState extends State<_Host> with TickerProviderStateMixin {
  late final MemoriesRevealController _reveal = MemoriesRevealController(vsync: this)..snapTo(0);

  @override
  void dispose() {
    _reveal.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => MemoriesLayer(reveal: _reveal);
}

void main() {
  // The app's own letters: the test font's are twice as wide, and would call a line cut that fits.
  setUpAll(() async {
    final font = File('assets/fonts/GoogleSansFlex-Variable.ttf').readAsBytesSync();
    await (FontLoader('GoogleSansFlex')..addFont(Future.value(ByteData.sublistView(font)))).load();
  });

  Future<void> pump(WidgetTester tester, Size size, double scale, String language, DateTime today) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = scale;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    await tester.pumpWidget(
      ProviderScope(
        key: UniqueKey(),
        overrides: [
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
          playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
          activeSourceProvider.overrideWith((ref) async => null),
          memoriesViewModelProvider.overrideWith(_FixedDeck.new),
          memoriesClockProvider.overrideWithValue(() => today.millisecondsSinceEpoch),
        ],
        child: MaterialApp(
          locale: Locale(language),
          supportedLocales: const [Locale('en'), Locale('zh')],
          localizationsDelegates: GlobalMaterialLocalizations.delegates,
          home: const Scaffold(body: _Host()),
        ),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 600));
  }

  /// [words] stand whole on the page in front: every line of them painted, inside the window.
  void whole(WidgetTester tester, String words, String where) {
    final found = find.text(words, skipOffstage: false);
    expect(found, findsWidgets, reason: '$words · $where');
    for (final e in found.evaluate().take(1)) {
      RenderParagraph? line;
      void visit(Element c) =>
          c.renderObject is RenderParagraph ? line = c.renderObject! as RenderParagraph : c.visitChildren(visit);
      visit(e);
      final p = line!;
      expect(p.didExceedMaxLines, isFalse, reason: '$words · $where');
      final at = MatrixUtils.transformRect(p.getTransformTo(null), Offset.zero & p.size);
      expect(at.left, greaterThanOrEqualTo(0), reason: '$words · $where');
      expect(at.right, lessThanOrEqualTo(tester.view.physicalSize.width), reason: '$words · $where');
      if (p.maxLines == 1 || !p.softWrap) {
        expect(
          p.getMaxIntrinsicWidth(double.infinity),
          lessThanOrEqualTo(p.size.width + 0.5),
          reason: '$words · $where',
        );
      }
    }
  }

  void check(String name, DateTime today, String Function(String language, bool first) date) {
    testWidgets(name, (tester) async {
      for (final language in ['en', 'zh']) {
        for (final size in const [
          Size(320, 640),
          Size(360, 780),
          Size(392, 850),
          Size(860, 400),
          Size(800, 1280),
          Size(1280, 800),
        ]) {
          for (final scale in [1.0, 1.3, 2.0]) {
            final where = '$language ${size.width.toInt()}×${size.height.toInt()} at $scale';
            await pump(tester, size, scale, language, today);
            final heard = date(language, false);
            final sentence = language == 'zh' ? '上次收听于 $heard' : 'Last heard $heard';
            // Beside the dots there may be room for the day only.
            whole(tester, find.text(sentence).evaluate().isEmpty ? heard : sentence, where);
            final surface = tester.state(find.byType(MemoriesSurface)) as dynamic;
            (surface.debugDiary as MemoriesDiaryController).snapTo(1);
            await tester.pump();
            await tester.pump(const Duration(milliseconds: 600));
            final first = date(language, true);
            whole(tester, language == 'zh' ? '天，自 $first' : 'days since $first', where);
            // Twice the size, other lines of the page overflow, dates or none.
            final broken = tester.takeException();
            if (scale < 2) expect(broken, isNull, reason: where);
          }
        }
      }
    });
  }

  check(
    'should_showTheDatesWhole_when_theyAreThisYears',
    DateTime(2026, 12, 20, 12),
    (language, first) => language == 'zh' ? '11月${first ? 12 : 23}日' : 'Nov ${first ? 12 : 23}',
  );

  check(
    'should_showTheDatesWithTheirYearWhole_when_theyAreLastYears',
    DateTime(2027, 1, 1, 12),
    (language, first) => language == 'zh' ? '2026年11月${first ? 12 : 23}日' : 'Nov ${first ? 12 : 23}, 2026',
  );
}
