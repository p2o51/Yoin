/// The tide code's error correction, layouts, and clean renders read back (Android TideCodeTest and
/// TideReaderRobustnessTest; the pictures of the real-image bench are compared outside the suite).
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_mark.dart';
import 'package:yoin/data/tidecode/tide_mark_template.dart';
import 'package:yoin/data/tidecode/tide_reader.dart';
import 'package:yoin/data/tidecode/tide_rs.dart';

import 'tide_raster.dart';

void main() {
  List<int> data(math.Random rnd) => [for (var i = 0; i < TideRs.k; i++) rnd.nextInt(32)];
  List<int> places(math.Random rnd) => List.generate(TideRs.n, (i) => i)..shuffle(rnd);
  int anyId(math.Random rnd) => rnd.nextInt(1 << 20) * (1 << 20) + rnd.nextInt(1 << 20);

  group('error correction', () {
    test('corrects up to two symbols and fills up to four', () {
      final rnd = math.Random(146);
      for (var round = 0; round < 300; round++) {
        final code = TideRs.encode(data(rnd));
        expect(TideRs.syndromes(code), everyElement(0));
        final at = places(rnd);
        final bad = List.of(code);
        for (final p in at.take(rnd.nextInt(3))) {
          bad[p] ^= 1 + rnd.nextInt(31);
        }
        expect(TideRs.decode(bad)!.codeword, code);
        final erased = List.of(code);
        for (final p in at.take(4)) {
          erased[p] = rnd.nextInt(32);
        }
        expect(TideRs.decode(erased, erasures: at.take(4).toList())!.codeword, code);
      }
    });

    test('refuses a word past the budget rather than making another of it', () {
      final rnd = math.Random(7);
      for (var round = 0; round < 1000; round++) {
        final bad = TideRs.encode(data(rnd));
        for (final p in places(rnd).take(3 + rnd.nextInt(3))) {
          bad[p] ^= 1 + rnd.nextInt(31);
        }
        expect(TideRs.decode(bad), isNull);
      }
      var accepted = 0;
      for (var round = 0; round < 5000; round++) {
        if (TideRs.decode([for (var i = 0; i < TideRs.n; i++) rnd.nextInt(32)]) != null) accepted++;
      }
      expect(accepted, lessThanOrEqualTo(1));
    });

    test("spends at most v2's budget", () {
      final rnd = math.Random(203);
      for (var round = 0; round < 300; round++) {
        final code = TideRs.encode(data(rnd));
        final at = places(rnd);
        final one = List.of(code)..[at[0]] ^= 1 + rnd.nextInt(31);
        expect(TideRs.decode(one, budget: TideReader.v2Budget)!.codeword, code);
        final two = List.of(one)..[at[1]] ^= 1 + rnd.nextInt(31);
        expect(TideRs.decode(two, budget: TideReader.v2Budget), isNull);
        expect(TideRs.decode(two)!.codeword, code);
      }
    });

    test("never reads one format's bits as the other's", () {
      final rnd = math.Random(29);
      for (var round = 0; round < 2000; round++) {
        final id = anyId(rnd);
        for (final (printed, read) in [(TideFormat.v1, TideFormat.v2), (TideFormat.v2, TideFormat.v1)]) {
          expect(TideRs.decode(TideCode.bitsToSymbols(TideCode.slotBits(id, printed), read)), isNull, reason: '$id');
        }
        expect(TideCode.idOf(TideCode.bitsToSymbols(TideCode.slotBits(id), TideFormat.v2)), id);
      }
    });
  });

  group('layout', () {
    test('the mark is as tall as the dots, centred on them, at the left edge', () {
      final mark = TideCode.encode(42).mark!;
      final [x0, y0, x1, y1] = TideMark.bounds;
      expect([x0, y0, TideCode.markSize - x1, TideCode.markSize - y1], everyElement(greaterThanOrEqualTo(0)));
      expect(x1 - x0, greaterThan(0.95 * TideCode.markSize));
      final ys = [for (var i = 0; i < TideCode.slotCount; i++) TideCode.slotY(i)];
      expect(mark.y + y0, closeTo(ys.reduce(math.min) - TideCode.dotDiameter / 2, 0.5));
      expect(mark.y + y1, closeTo(ys.reduce(math.max) + TideCode.dotDiameter / 2, 0.5));
      expect(mark.x + x0, inInclusiveRange(0, 0.6));
      final firstDot = TideCode.v2Shift + TideCode.slotX(0) - TideCode.dotDiameter / 2;
      expect(mark.x + TideMarkTemplate.winX1, lessThanOrEqualTo(firstDot));
    });

    test('the dots keep clear of the mark, of each other and inside the box', () {
      for (final id in [0, TideCode.maxId, 0x5555555555, 123456789]) {
        final layout = TideCode.encode(id);
        expect(layout.rings, isEmpty);
        expect(layout.dots.length, inInclusiveRange(22, 53));
        for (final d in layout.dots) {
          expect(d.x - d.diameter / 2, greaterThanOrEqualTo(layout.mark!.x + layout.mark!.size + 3));
          expect(d.x + d.diameter / 2, lessThanOrEqualTo(layout.width));
          expect(d.y - d.diameter / 2, greaterThanOrEqualTo(0));
          expect(d.y + d.diameter / 2, lessThanOrEqualTo(layout.height));
        }
      }
      for (var i = 0; i < TideCode.slotCount; i++) {
        for (var j = i + 1; j < TideCode.slotCount; j++) {
          final dx = TideCode.slotX(i) - TideCode.slotX(j), dy = TideCode.slotY(i) - TideCode.slotY(j);
          expect(math.sqrt(dx * dx + dy * dy), greaterThanOrEqualTo(8.4 - 1e-9), reason: 'slots $i and $j');
        }
      }
    });
  });

  group('reading', () {
    test('a clean code at several sizes and angles, dark ink and light', () {
      final rnd = math.Random(51);
      for (final (height, degrees) in [
        (44.0, 0.0),
        (24.0, 0.0),
        (60.0, 7.0),
        (36.0, -12.0),
        (40.0, 20.0),
        (40.0, -20.0),
        (44.0, 32.0),
      ]) {
        for (var round = 0; round < 3; round++) {
          final id = anyId(rnd);
          final read = TideCode.decode(
            renderTide(TideCode.encode(id), height, degrees * math.pi / 180, paper: 236, ink: 38),
          );
          expect((read?.id, read?.format, read?.lightInk), (id, TideFormat.v2, false), reason: '$height px $degrees°');
        }
      }
      final light = TideCode.decode(renderTide(TideCode.encode(0x0123456789), 40, 0.05, paper: 30, ink: 220));
      expect((light?.id, light?.lightInk), (0x0123456789, true));
    });

    test('a large clean code, whose dots look like small marks', () {
      final rnd = math.Random(88);
      for (final (height, degrees) in [(84.0, 0.0), (88.0, 4.0), (120.0, -5.0), (140.0, 6.0)]) {
        final id = anyId(rnd);
        final picture = renderTide(TideCode.encode(id), height, degrees * math.pi / 180, paper: 236, ink: 38);
        expect(TideCode.decode(picture)?.id, id, reason: '$height px $degrees°');
      }
    });

    test('the codes of the first prototype', () {
      final rnd = math.Random(51);
      for (final (height, angle) in [(44.0, 0.0), (30.0, 0.0), (60.0, 0.12), (36.0, -0.2), (44.0, 3.1)]) {
        final id = anyId(rnd);
        final read = TideCode.decode(
          renderTide(TideCode.encode(id, TideFormat.v1), height, angle, paper: 236, ink: 38),
        );
        expect((read?.id, read?.format), (id, TideFormat.v1), reason: '$height px $angle');
      }
      final light = renderTide(TideCode.encode(0x0123456789, TideFormat.v1), 40, 0.05, paper: 30, ink: 220);
      expect(TideCode.decode(light)?.id, 0x0123456789);
    });

    test('nothing in a blank picture, in the mark alone, or in a code that lost its dots', () {
      expect(TideCode.decode(TideGray(300, 120, Uint8List(300 * 120)..fillRange(0, 300 * 120, 200))), isNull);
      expect(TideCode.decode(TideGray(1, 1, Uint8List(1))), isNull);
      final v1 = TideCode.encode(42, TideFormat.v1);
      final v2 = TideCode.encode(42);
      for (final layout in [
        TideCodeLayout(v1.width, v1.height, v1.dots.take(1).toList(), v1.rings),
        TideCodeLayout(v2.width, v2.height, const [], const [], v2.mark),
        TideCodeLayout(v2.width, v2.height, v2.dots.take(6).toList(), const [], v2.mark),
      ]) {
        expect(TideCode.decode(renderTide(layout, 44, 0, paper: 236, ink: 38)), isNull);
      }
    });

    test('refuses a code whose gaps are inked, before the error correction is asked', () {
      final code = TideCode.encode(0x2468ACE135, TideFormat.v1);
      final rnd = math.Random(9);
      final inked = TideCodeLayout(code.width, code.height, [
        ...code.dots,
        for (var i = 0; i < 1500; i++) TideDot(14 + rnd.nextDouble() * 156, 1 + rnd.nextDouble() * 42, 3),
      ], code.rings);
      expect(TideCode.decode(renderTide(code, 44, 0, paper: 236, ink: 38))?.id, 0x2468ACE135);
      final picture = renderTide(inked, 44, 0, paper: 236, ink: 38);
      expect(TideCode.decode(picture), isNull);
      final lines = <String>[];
      TideReader.trace = lines.add;
      addTearDown(() => TideReader.trace = null);
      expect(TideReader(picture, const TideReadOptions(v2: false)).read(), isNull);
      expect(lines, isNot(contains('bits')));
    });
  });
}
