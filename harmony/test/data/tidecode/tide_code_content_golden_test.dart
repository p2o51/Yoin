/// The 40 bits of a tide code and the slots a card prints for them, against the vectors :shared Kotlin writes
/// (Android TideCodeContentGoldenTest): a card shared from one platform opens on every other.
library;

import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';

import 'tide_raster.dart';

void main() {
  final golden =
      jsonDecode(File('../shared/src/commonTest/resources/golden/tide-code-content.json').readAsStringSync())
          as Map<String, Object?>;
  List<Map<String, Object?>> rows(String key) => (golden[key]! as List).cast<Map<String, Object?>>();
  String slots(int id) => TideCode.slotBits(id).map((on) => on ? '1' : '0').join();

  test('the songs and albums print the golden ids and slots, and read back', () {
    expect(rows('known'), hasLength(greaterThan(5)));
    for (final row in rows('known')) {
      final kind = TideCodeKind.values.byName((row['kind']! as String).toLowerCase());
      final content = TideCodeContent.of(kind, row['number']! as String)!;
      expect('${content.id}', row['id'], reason: '$row');
      expect(slots(content.id), row['slots'], reason: '$row');
      expect(TideCodeContent.read(content.id), content);
      final picture = renderTide(TideCode.encode(content.id), 40, 0, paper: 236, ink: 38);
      expect(TideCode.decode(picture)?.id, content.id);
    }
  });

  test('the ids that are no code Yoin knows', () {
    expect(rows('unknown'), hasLength(greaterThan(4)));
    for (final row in rows('unknown')) {
      final id = int.parse(row['id']! as String);
      expect(slots(id), row['slots'], reason: '$row');
      expect(TideCodeContent.read(id), isNull, reason: '$row');
    }
  });
}
