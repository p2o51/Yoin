// Replays every vector of shared/src/commonTest/resources/golden/lyric-credits.json (the YOI-42 corpus, computed by
// :shared Kotlin, which Android and iOS run) against the Dart port (lib/nowplaying/lyrics_logic.dart
// LyricCreditsExtractor, lyricSheetOf): the same lines left, the same credits and notices for About.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/lyrics/lrc_parser.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/lyric-credits.json';

typedef _Json = Map<String, dynamic>;

void main() {
  final golden = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;
  final cases = [for (final v in golden['cases'] as List<dynamic>) v as _Json];

  test('should_leaveTheGoldenLinesAndCredits_when_eachCorpusLyricEntersNowPlaying', () {
    expect(cases.length, greaterThanOrEqualTo(30));
    for (final v in cases) {
      final name = v['name'] as String;
      final sheet = lyricSheetOf(LrcParser.parse(v['lrc'] as String));
      expect([for (final r in sheet.rows) r.text.trim()].where((t) => t.isNotEmpty).toList(), v['lines'], reason: name);
      final credits = [
        for (final c in sheet.credits?.roles ?? const <LyricCredit>[])
          {'role': c.role, 'names': c.names, 'headline': c.headline?.name.capitalized},
      ];
      expect(credits, [
        for (final c in v['credits'] as List<dynamic>) Map<String, dynamic>.from(c as Map),
      ], reason: name);
      expect(sheet.credits?.notices ?? const <String>[], v['notices'], reason: name);
    }
  });
}

extension on String {
  /// Dart's `composer` as Kotlin's `Composer`.
  String get capitalized => this.isEmpty ? this : '${this[0].toUpperCase()}${substring(1)}';
}
