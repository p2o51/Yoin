/// What a tide code's 40 bits say (YOI-246, Android TideCodeContentTest).
library;

import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';

void main() {
  test('reads back what was printed, for numbers of 33 bits and more', () {
    final rnd = Random(246);
    final numbers = [
      1,
      1440316771,
      6817316271,
      (1 << 33) + 7,
      TideCodeContent.maxNumber,
      for (var i = 0; i < 500; i++) 1 + rnd.nextInt(1 << 17) * (1 << 17) + rnd.nextInt(1 << 17),
    ];
    for (final kind in TideCodeKind.values) {
      for (final number in numbers) {
        final printed = TideCodeContent.of(kind, '$number')!;
        expect(printed.id, inInclusiveRange(0, TideCode.maxId));
        expect(TideCodeContent.read(printed.id), TideCodeContent(kind, number));
      }
    }
    expect(TideCodeContent.of(TideCodeKind.song, '5')!.id, isNot(TideCodeContent.of(TideCodeKind.album, '5')!.id));
  });

  test('is no code for every reserved kind, and for no number', () {
    for (var tag = 0; tag < 32; tag++) {
      if (tag == 1 || tag == 2) continue;
      expect(TideCodeContent.read((tag << 35) | 1440316771), isNull, reason: 'kind $tag');
    }
    for (final id in [1 << 35, 2 << 35, 0, -1, TideCode.maxId + 1]) {
      expect(TideCodeContent.read(id), isNull, reason: '$id');
    }
  });

  test('prints nothing for what is no catalogue number', () {
    for (final raw in [
      '', '0', '00', '-5', '+5', ' 5', '5\n', 'i.abc123', 'library:i.x', 'pl.abc', '12a', '34359738368', //
      '99999999999999999999',
    ]) {
      expect(TideCodeContent.of(TideCodeKind.song, raw), isNull, reason: '"$raw"');
    }
    expect(TideCodeContent.of(TideCodeKind.song, '34359738367')?.number, TideCodeContent.maxNumber);
  });
}
