// Replays every picture of shared/src/commonTest/resources/golden/inbox-names.json against the Dart ports of the
// rules, the model's text and the weighing of its names: the same answers as :shared's Kotlin (InboxNamesGoldenTest).
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/song_candidates.dart';
import 'package:yoin/data/inbox/image/song_name_models.dart';

List<Object?> _song(SongCandidate c) => [
  c.title,
  c.artist,
  c.album,
  c.rule.name.toLowerCase(),
  c.lines,
  [if (c.swappable) 'swappable', if (c.doubtful) 'doubtful', if (c.sharesTitle) 'shared', if (c.weak) 'weak'].join(' '),
];

void main() {
  final golden =
      jsonDecode(File('../shared/src/commonTest/resources/golden/inbox-names.json').readAsStringSync())
          as Map<String, Object?>;
  final pictures = (golden['pictures']! as List).cast<Map<String, Object?>>();

  OcrText textOf(Map<String, Object?> picture) => OcrText([
    for (final l in (picture['lines']! as List).cast<List<Object?>>())
      OcrLine(l[0]! as String, l[1]! as int, l[2]! as int, l[3]! as int, l[4]! as int),
  ]);

  test('the rules name the same songs as the Kotlin, places of a chart left out', () {
    expect(pictures.length, greaterThan(100));
    for (final p in pictures) {
      expect(RuleSongExtractor.instance.extract(textOf(p)).map(_song), p['rules'], reason: '${p['lines']}');
    }
  });

  test('a model is given the same text as on Android, one line per row of the picture', () {
    for (final p in pictures) {
      expect(SongNamePrompt.layout(textOf(p).forNames()), p['model'], reason: '${p['lines']}');
    }
  });

  test("a model's names are weighed against the picture's rows as the Kotlin does", () {
    final asked = pictures.where((p) => p['names'] != null).toList();
    expect(asked.length, greaterThan(30));
    for (final p in asked) {
      final read = textOf(p);
      final names = [
        for (final n in (p['names']! as List).cast<List<Object?>>())
          AiSongName(n[0]! as String, n[1] as String?, n[2] as String?),
      ];
      final songs = p['plain'] == true
          ? SongNamePrompt.candidates(read, names)
          : SongNamePrompt.candidates(read.forNames(), names, read: read);
      expect(songs.map(_song), p['songs'], reason: '${p['names']} in ${p['lines']}');
    }
  });

  test('a candidate kept beside its picture comes back the same', () {
    for (final p in pictures) {
      for (final c in RuleSongExtractor.instance.extract(textOf(p))) {
        expect(SongCandidate.fromJson(jsonDecode(jsonEncode(c.toJson()))), c);
      }
    }
  });
}
