// Replays every vector of shared/src/commonTest/resources/golden/instrumental-lyrics.json against the Dart port
// (lib/nowplaying/lyrics_logic.dart InstrumentalLyrics, lyricSheetOf): lyrics that only say the song has no words
// are no lyrics (owner 2026-12-01).
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/lyrics/lrc_parser.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/instrumental-lyrics.json';

typedef _Json = Map<String, dynamic>;

void main() {
  final golden = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;
  List<_Json> section(String name) => [for (final v in golden[name] as List<dynamic>) v as _Json];

  test('should_answerEveryGoldenCase_when_askedWhetherTheLinesAreAPlaceholder', () {
    final vectors = section('lines');
    expect(vectors, isNotEmpty);
    for (final v in vectors) {
      final lines = [for (final l in v['lines'] as List<dynamic>) l as String];
      expect(InstrumentalLyrics.isPlaceholder(lines), v['placeholder'], reason: v['name'] as String);
    }
  });

  test('should_answerEveryGoldenPhrase_when_askedWhetherALineIsAPlaceholderPhrase', () {
    final vectors = section('phrases');
    expect(vectors, isNotEmpty);
    for (final v in vectors) {
      expect(InstrumentalLyrics.isPlaceholderPhrase(v['line'] as String), v['phrase'], reason: v['line'] as String);
    }
  });

  test('should_leaveTheGoldenLinesAndCredits_when_eachLrcEntersNowPlaying', () {
    final vectors = section('lrc');
    expect(vectors, isNotEmpty);
    for (final v in vectors) {
      final sheet = lyricSheetOf(LrcParser.parse(v['lrc'] as String));
      final name = v['name'] as String;
      expect([for (final r in sheet.rows) r.text], v['lines'], reason: name);
      final credits = [
        for (final c in sheet.credits?.roles ?? const <LyricCredit>[])
          {'role': c.role, 'names': c.names, 'headline': c.headline?.name.capitalized},
      ];
      expect(credits, [
        for (final c in v['credits'] as List<dynamic>) Map<String, dynamic>.from(c as Map),
      ], reason: name);
    }
  });
}

extension on String {
  /// Dart's `composer` as Kotlin's `Composer`.
  String get capitalized => this.isEmpty ? this : '${this[0].toUpperCase()}${substring(1)}';
}
