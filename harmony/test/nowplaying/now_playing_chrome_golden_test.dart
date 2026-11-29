// The Dart Now Playing chrome rules (lib/nowplaying/now_playing_chrome.dart) against the shared golden
// vectors, which :shared Kotlin writes through NowPlayingChrome (androidHostTest) and replays on the JVM and
// the iOS simulator. A failure here means the port drifted from Android; regenerate the file only from the
// Kotlin side. Every section is replayed; a null maxWidth is unbounded, floats compare within 1e-3.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/now_playing_chrome.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/now-playing-chrome.json';

const _sections = [
  'ratingLabelFits', 'timeLabelsBeside', 'tabsInTopBar', 'isDenseTwoColumn', 'singCapsuleWidth', //
  'lyricsVisibleKeys', 'lyricsKeyFit', 'resolveDenseTwoColumn', 'denseTopRow', 'spineTwoLineRoom', 'spineFit',
];

typedef _Json = Map<String, dynamic>;

const _keys = {
  'Search': LyricsTool.search,
  'Translate': LyricsTool.translate,
  'Recenter': LyricsTool.recenter,
  'Select': LyricsTool.select,
};
const _fits = {
  'OneLine': SpineFit.oneLine,
  'LabelOverValue': SpineFit.labelOverValue,
  'TwoLines': SpineFit.twoLines,
  'Pan': SpineFit.pan,
};
const _near = 1e-3;

double _d(Object? n) => (n as num).toDouble();
double _width(Object? n) => n == null ? double.infinity : _d(n);

void main() {
  final golden = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;
  List<_Json> section(String name) => (golden[name] as List).cast<_Json>();

  test('should_coverEverySection_when_read', () {
    for (final s in _sections) {
      expect(golden[s], isA<List<dynamic>>(), reason: s);
      expect((golden[s] as List), isNotEmpty, reason: s);
    }
    final known = {..._sections, 'about', 'constants'};
    expect(golden.keys.where((k) => !known.contains(k)), isEmpty, reason: 'a new section needs replaying here');
  });

  test('should_matchKotlinConstants_when_read', () {
    final c = golden['constants'] as _Json;
    expect(_d(c['ratingColumn']), NowPlayingChrome.ratingColumn);
    expect(_d(c['ratingLabelMinVertical']), NowPlayingChrome.ratingLabelMinVertical);
    expect(_d(c['ratingLabelMinHorizontal']), NowPlayingChrome.ratingLabelMinHorizontal);
    expect(_d(c['denseMaxHeight']), NowPlayingChrome.denseMaxHeight);
    expect(_d(c['lyricsKeyGap']), NowPlayingChrome.lyricsKeyGap);
    expect(_d(c['lyricsKeyMinGap']), NowPlayingChrome.lyricsKeyMinGap);
    expect(_d(c['lyricsKeyMinWidth']), NowPlayingChrome.lyricsKeyMinWidth);
    expect(_d(c['dualPaneRatingSide']), NowPlayingChrome.dualPaneRatingSide);
    expect(_d(c['denseTransportMin']), NowPlayingChrome.denseTransportMin);
    expect(_d(c['denseLeftMaxShare']), closeTo(NowPlayingChrome.denseLeftMaxShare, 1e-6));
    expect(_d(c['denseRightMin']), NowPlayingChrome.denseRightMin);
    expect(_d(c['denseColumnGap']), NowPlayingChrome.denseColumnGap);
    expect(_d(c['denseCoverToControls']), NowPlayingChrome.denseCoverToControls);
    expect(_d(c['denseTopRowHeight']), NowPlayingChrome.denseTopRowHeight);
    expect(_d(c['denseTopRowGap']), NowPlayingChrome.denseTopRowGap);
    expect(_d(c['denseLabelMinWidth']), NowPlayingChrome.denseLabelMinWidth);
    expect(_d(c['denseFramePadding']), NowPlayingChrome.denseFramePadding);
    expect(_d(c['denseFrameVertical']), NowPlayingChrome.denseFrameVertical);
    expect(_d(c['denseRowGap']), NowPlayingChrome.denseRowGap);
    expect(_d(c['denseControlSize']), NowPlayingChrome.denseControlSize);
    expect(c['focusIdleMs'], NowPlayingChrome.focusIdleMs);
    expect(_d(c['spineTwoLineAir']), NowPlayingChrome.spineTwoLineAir);
    expect((c['lyricsKeyOrder'] as List).map((k) => _keys[k]!).toList(), LyricsTool.values);
  });

  test('should_answerRatingLabelFits_when_replayed', () {
    for (final v in section('ratingLabelFits')) {
      expect(
        NowPlayingChrome.ratingLabelFits(_d(v['length']), vertical: v['vertical'] as bool),
        v['fits'],
        reason: '$v',
      );
    }
  });

  test('should_answerTimeLabelsBesideAndTabsInTopBar_when_replayed', () {
    for (final v in section('timeLabelsBeside')) {
      expect(NowPlayingChrome.timeLabelsBeside(twoColumns: v['twoColumns'] as bool), v['beside'], reason: '$v');
    }
    for (final v in section('tabsInTopBar')) {
      expect(NowPlayingChrome.tabsInTopBar(lyricOneLine: v['lyricOneLine'] as bool), v['inTopBar'], reason: '$v');
    }
  });

  test('should_answerIsDenseTwoColumn_when_replayed', () {
    for (final v in section('isDenseTwoColumn')) {
      expect(NowPlayingChrome.isDenseTwoColumn(_d(v['windowHeight'])), v['dense'], reason: '$v');
    }
  });

  test('should_answerSingCapsuleWidth_when_replayed', () {
    for (final v in section('singCapsuleWidth')) {
      expect(NowPlayingChrome.singCapsuleWidth(_d(v['iconSize'])), closeTo(_d(v['width']), _near), reason: '$v');
    }
  });

  test('should_answerLyricsVisibleKeys_when_replayed', () {
    for (final v in section('lyricsVisibleKeys')) {
      final keys = NowPlayingChrome.lyricsVisibleKeys(
        _width(v['maxWidth']),
        _d(v['iconSize']),
        singSupported: v['singSupported'] as bool,
      );
      expect(keys, (v['keys'] as List).map((k) => _keys[k]!).toList(), reason: '$v');
    }
  });

  test('should_answerLyricsKeyFit_when_replayed', () {
    for (final v in section('lyricsKeyFit')) {
      final fit = NowPlayingChrome.lyricsKeyFit(
        _width(v['maxWidth']),
        _d(v['iconSize']),
        keyCount: v['keyCount'] as int,
        singSupported: v['singSupported'] as bool,
        singExpanded: v['singExpanded'] as bool,
      );
      expect(fit.keyWidth, closeTo(_d(v['keyWidth']), _near), reason: '$v');
      expect(fit.gap, closeTo(_d(v['gap']), _near), reason: '$v');
      expect(fit.capsuleMax, closeTo(_d(v['capsuleMax']), _near), reason: '$v');
    }
  });

  test('should_answerResolveDenseTwoColumn_when_replayed', () {
    for (final v in section('resolveDenseTwoColumn')) {
      final r = NowPlayingChrome.resolveDenseTwoColumn(
        _d(v['rowWidth']),
        _d(v['height']),
        controls: _d(v['controls']),
        controlsAtEase: _d(v['controlsAtEase']),
      );
      expect(r.leftWidth, closeTo(_d(v['leftWidth']), _near), reason: '$v');
      expect(r.restCover, closeTo(_d(v['restCover']), _near), reason: '$v');
      expect(r.focusCover, closeTo(_d(v['focusCover']), _near), reason: '$v');
      expect(r.easeCover, closeTo(_d(v['easeCover']), _near), reason: '$v');
    }
  });

  test('should_answerDenseTopRow_when_replayed', () {
    for (final v in section('denseTopRow')) {
      final w = _d(v['width']);
      final back = _d(v['back']);
      final tabs = _d(v['tabs']);
      final icons = _d(v['icons']);
      expect(
        NowPlayingChrome.denseTopRowOneLine(w, back: back, tabs: tabs, icons: icons),
        v['oneLine'],
        reason: '$v',
      );
      final label = NowPlayingChrome.denseTopRowLabelWidth(w, back: back, tabs: tabs, icons: icons);
      if (v['labelWidth'] == null) {
        expect(label, isNull, reason: '$v');
      } else {
        expect(label, closeTo(_d(v['labelWidth']), _near), reason: '$v');
      }
    }
  });

  test('should_answerSpineTwoLineRoom_when_replayed', () {
    for (final v in section('spineTwoLineRoom')) {
      expect(NowPlayingChrome.spineTwoLineRoom(_d(v['thickness']), _d(v['lineHeight'])), v['room'], reason: '$v');
    }
  });

  test('should_answerSpineFit_when_replayed', () {
    for (final v in section('spineFit')) {
      final fit = NowPlayingChrome.spineFit(
        _d(v['oneLineWidth']),
        _d(v['usable']),
        twoLineRoom: v['twoLineRoom'] as bool,
        twoLinesFit: v['twoLinesFit'] as bool,
        labelOverValueFits: v['labelOverValueFits'] as bool,
      );
      expect(fit, _fits[v['fit']]!, reason: '$v');
    }
  });
}
