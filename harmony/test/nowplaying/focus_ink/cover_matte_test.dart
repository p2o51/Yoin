import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/cover_matte.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';

import 'jpeg_loss.dart';

/// Android FocusCoverMatteTest: covers printed with white or black bars. Focus finds the picture inside them, and
/// leaves every other cover alone.
const int size = 600;

/// Drawn art through a JPEG's losses (quality [q]; null: as drawn).
Future<Uint32List> cover(void Function(Canvas) draw, {double? q = 0.8}) async {
  final recorder = ui.PictureRecorder();
  draw(Canvas(recorder));
  final picture = recorder.endRecording();
  final image = await picture.toImage(size, size);
  picture.dispose();
  final data = (await image.toByteData(format: ui.ImageByteFormat.rawRgba))!;
  image.dispose();
  final out = Uint32List(size * size);
  for (var i = 0; i < out.length; i++) {
    final p = data.getUint32(i * 4);
    out[i] = 0xFF000000 | (p >> 8);
  }
  return q == null ? out : throughJpeg(out, size, size, q);
}

Paint fill(Color c) => Paint()..color = c;
const white = Color(0xFFFFFFFF);
const black = Color(0xFF000000);

void sheet(Canvas canvas, Color c) =>
    canvas.drawRect(const Rect.fromLTWH(0, 0, 600, 600), fill(c)..isAntiAlias = false);

/// A harbour at dusk: a gradient, a pale moon, dark hills.
void picture(Canvas canvas, double x, double y, double w, double h) {
  final r = Rect.fromLTWH(x, y, w, h);
  canvas
    ..save()
    ..clipRect(r, doAntiAlias: false)
    ..drawRect(
      r,
      Paint()
        ..isAntiAlias = false
        ..shader = ui.Gradient.linear(r.topLeft, r.bottomLeft, const [
          Color.fromARGB(255, 214, 92, 60),
          Color.fromARGB(255, 40, 52, 110),
        ]),
    )
    ..drawOval(Rect.fromLTWH(x + w * .55, y + h * .2, w * .16, w * .16), fill(const Color.fromARGB(255, 250, 244, 232)))
    ..drawOval(Rect.fromLTWH(x + w * .05, y + h * .75, w * .7, h * .5), fill(const Color.fromARGB(255, 28, 34, 60)))
    ..restore();
}

Future<Uint32List> framed(Color bar, double l, double t, double r, double b, {double? q = 0.8}) => cover((c) {
  sheet(c, bar);
  picture(c, l * size, t * size, (1 - l - r) * size, (1 - t - b) * size);
}, q: q);

FocusCoverMatte read(Uint32List px) => focusCoverMatte(px, size, size);

void expectBars(FocusCoverMatte m, double l, double t, double r, double b) {
  // never short of the bar (a sliver of white), at most a few pixels into the picture
  for (final (got, want) in [(m.left, l), (m.top, t), (m.right, r), (m.bottom, b)]) {
    if (want == 0) {
      expect(got, 0, reason: '$m');
    } else {
      expect(got >= want && got <= want + 0.018, isTrue, reason: '$m: $got for $want');
    }
  }
}

Uint32List softened(Uint32List sharp) {
  final out = Uint32List(size * size);
  for (var y = 0; y < size; y++) {
    for (var x = 0; x < size; x++) {
      int ch(int s) {
        var sum = 0;
        for (var dy = -1; dy <= 1; dy++) {
          for (var dx = -1; dx <= 1; dx++) {
            sum += (sharp[(y + dy).clamp(0, size - 1) * size + (x + dx).clamp(0, size - 1)] >> s) & 0xFF;
          }
        }
        return sum ~/ 9;
      }

      out[y * size + x] = 0xFF000000 | (ch(16) << 16) | (ch(8) << 8) | ch(0);
    }
  }
  return out;
}

void close(List<double> want, List<double> got, double tol) {
  expect(got.length, want.length);
  for (var i = 0; i < want.length; i++) {
    expect(got[i], closeTo(want[i], tol), reason: '[$i] of $got');
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('finds thin white bars on all four sides', () async {
    for (final q in [null, 0.95, 0.8, 0.6]) {
      final m = read(await framed(white, .02, .02, .02, .02, q: q));
      expectBars(m, .02, .02, .02, .02);
      expect(m.wide, isFalse);
    }
  });

  test('finds wide bars and stands inside them', () async {
    final m = read(await framed(white, .12, .12, .12, .12));
    expectBars(m, .12, .12, .12, .12);
    expect(m.wide, isTrue);
    expect(m.window, m.picture);
  });

  test('finds black bars above and below', () async {
    for (final d in [.03, .125, .22]) {
      expectBars(read(await framed(black, 0, d, 0, d)), 0, d, 0, d);
    }
  });

  test('finds white bars at the sides only', () async {
    for (final d in [.03, .15, .25]) {
      expectBars(read(await framed(const Color.fromARGB(255, 250, 249, 246), d, 0, d, 0)), d, 0, d, 0);
    }
  });

  test('takes uneven bars when roughly alike or a whole frame', () async {
    expectBars(read(await framed(white, .10, 0, .12, 0)), .10, 0, .12, 0);
    // an instant print: its foot is deeper
    expectBars(read(await framed(white, .05, .05, .05, .16)), .05, .05, .05, .16);
  });

  test('takes a soft edge with the bar', () async {
    // the picture's edge lands between pixels and is blurred over two of them
    final soft = softened(await framed(white, .0407, .0407, .0407, .0407, q: null));
    expectBars(read(soft), .0407, .0407, .0407, .0407);
  });

  test('leaves no trace of the bar when the cover was scaled up', () async {
    const n = 1600;
    final small = softened(await framed(white, .14, 0, .14, 0, q: null));
    final big = bilinearResample(small, size, size, 0, 0, 600, 600, n, n);
    final m = focusCoverMatte(big, n, n);
    final x = (m.left * n).toInt();
    expect(x, greaterThan(0));
    for (final y in [n ~/ 8, n ~/ 3]) {
      for (final s in [16, 8, 0]) {
        expect((big[y * n + x] >> s) & 0xFF, closeTo((big[y * n + x + 6] >> s) & 0xFF, 4), reason: 'row $y');
      }
    }
  });

  void leftAlone(String name, Uint32List px) => expect(read(px), FocusCoverMatte.none, reason: name);

  test('leaves a cover alone when nothing frames it', () async {
    leftAlone('borderless', await cover((c) => picture(c, 0, 0, 600, 600)));
    leftAlone('solid white', await cover((c) => sheet(c, white)));
    leftAlone('solid black', await cover((c) => sheet(c, black)));
    leftAlone('one light side', await framed(white, .12, 0, 0, 0));
    leftAlone('one light top', await framed(white, 0, .15, 0, 0));
    leftAlone('sides that differ', await framed(white, .08, 0, .24, 0));
    leftAlone(
      'white over, black under',
      await cover((c) {
        sheet(c, white);
        c.drawRect(const Rect.fromLTWH(0, 500, 600, 100), fill(black));
        picture(c, 0, 100, 600, 400);
      }),
    );
    leftAlone(
      'a coloured frame is the design',
      await framed(const Color.fromARGB(255, 196, 30, 40), .08, .08, .08, .08),
    );
    leftAlone('too small to tell', Uint32List(0));
  });

  test("leaves a cover alone when its paper is the bars' colour", () async {
    leftAlone(
      'a drawing on white',
      await cover((c) {
        sheet(c, white);
        c
          ..drawOval(const Rect.fromLTWH(180, 180, 240, 240), fill(const Color.fromARGB(255, 200, 40, 40)))
          ..drawRect(const Rect.fromLTWH(80, 60, 300, 26), fill(black));
      }),
    );
    leftAlone(
      'a white sheet with a ruled line',
      await cover((c) {
        sheet(c, white);
        c
          ..drawRect(
            const Rect.fromLTWH(36, 36, 528, 528),
            fill(black)
              ..style = PaintingStyle.stroke
              ..strokeWidth = 4,
          )
          ..drawOval(const Rect.fromLTWH(260, 260, 80, 80), fill(black));
      }),
    );
    leftAlone(
      'words across black',
      await cover((c) {
        sheet(c, black);
        c.drawRect(const Rect.fromLTWH(40, 270, 520, 60), fill(const Color.fromARGB(255, 230, 200, 60)));
      }),
    );
    // a square plate in the middle of a white cover: the white is the design
    leftAlone('a plate on white', await framed(white, .25, .25, .25, .25));
    leftAlone(
      'a light vignette',
      await cover((c) {
        c.drawRect(
          const Rect.fromLTWH(0, 0, 600, 600),
          Paint()
            ..shader = ui.Gradient.radial(
              const Offset(300, 300),
              420,
              const [Color.fromARGB(255, 60, 90, 140), Color.fromARGB(255, 230, 232, 236), white],
              const [0, .75, 1],
            ),
        );
      }),
    );
  });

  test('reads the picture only when the palette is taken', () async {
    FocusInkPalette inked(Uint32List px, FocusCoverMatte m) {
      final w = m.window;
      final x = (w[0] * size).toInt();
      final y = (w[1] * size).toInt();
      final n = (w[2] * size).toInt();
      final inside = Uint32List.fromList([for (var i = 0; i < n * n; i++) px[(y + i ~/ n) * size + x + i % n]]);
      return focusCoverInk(FocusInkSource.from(inside, n, n)!);
    }

    final bare = inked(await cover((c) => picture(c, 0, 0, 600, 600)), FocusCoverMatte.none);
    final bars = await framed(white, .12, .12, .12, .12);
    double far(Rgb a, Rgb b) => [for (var i = 0; i < 3; i++) (a[i] - b[i]).abs()].reduce((x, y) => x + y);
    expect(far(bare.paper, inked(bars, read(bars)).paper), lessThan(0.12));
    // (the white used to be the paper)
    expect(far(bare.paper, inked(bars, FocusCoverMatte.none).paper), greaterThan(0.5));
  });

  test('paints the bars over for the blurred copies', () async {
    final px = await framed(white, .12, .03, .12, .03);
    final filled = focusMatteFilled(px, size, size, read(px));
    for (var i = 0; i < size; i++) {
      for (final at in [i, (size - 1) * size + i, i * size, i * size + size - 1]) {
        expect([16, 8, 0].every((s) => (filled[at] >> s) & 0xFF > 225), isFalse);
      }
    }
    expect(filled[300 * size + 300], px[300 * size + 300]);
  });

  test('keeps a plain cover exactly as it was', () {
    for (final k in [0.0, .37, 1.0]) {
      expect(focusMatteSampling(FocusCoverMatte.none, const [0, 0, 0, 0], k), [0, 0, 1, 1, 0, 0, 1, 1]);
    }
    const rect = [0.0, 20.0, 400.0, 400.0];
    expect(identical(rect, focusMatteRect(rect, const [0, 0, 0, 0], 1)), isTrue);
    const edges = [0.0, 0.0, 0.0, 1.0];
    const far = [1.0, 0.0, 1.0, 0.0];
    final lay = focusMatteEdges(edges, far, const [0, 0, 0, 0], 1, .4);
    expect(identical(lay.edges, edges) && identical(lay.far, far), isTrue);
  });

  /// Where the screen shows the cover's point ([u], [v]), for the rect and the sampling of one frame.
  (double, double) onScreen(double u, double v, FocusCoverMatte m, List<double> inset, double k) {
    final r = focusMatteRect(const [0, 0, 400, 400], inset, k);
    final s = focusMatteSampling(m, inset, k);
    return (r[0] + (u - s[0]) / s[2] * r[2], r[1] + (v - s[1]) / s[3] * r[3]);
  }

  test('eases wide bars off without moving the picture under them', () {
    const m = FocusCoverMatte(.12, 0, .14, 0);
    for (var step = 0; step <= 20; step++) {
      final (x, y) = onScreen(.4, .7, m, m.inset, step / 20);
      expect(x, closeTo(160, 0.01));
      expect(y, closeTo(280, 0.01));
    }
    close([.12, 0, .74, 1, .12, 0, .86, 1], focusMatteSampling(m, m.inset, 1), 1e-5);
  });

  test('grows the picture smoothly and evenly when the bars are thin', () {
    const m = FocusCoverMatte(.05, .02, .05, .02);
    var last = onScreen(.8, .2, m, m.inset, 0);
    expect(last.$1, closeTo(320, 0.01));
    for (var step = 1; step <= 50; step++) {
      final s = focusMatteSampling(m, m.inset, step / 50);
      expect(s[3], closeTo(s[2], 1e-5));
      final now = onScreen(.8, .2, m, m.inset, step / 50);
      expect(math.sqrt(math.pow(now.$1 - last.$1, 2) + math.pow(now.$2 - last.$2, 2)), lessThan(1.2));
      last = now;
    }
    final s = focusMatteSampling(m, m.inset, 1);
    expect(s[0] >= .04999 && s[1] >= .01999 && s[0] + s[2] <= .95001 && s[1] + s[3] <= .98001, isTrue);
  });

  test('holds both covers in place when a bordered one gives way to a plain one', () {
    const m = FocusCoverMatte(0, .15, 0, .15);
    for (var step = 0; step <= 10; step++) {
      final gliding = [for (final v in m.inset) v * (1 - step / 10)];
      for (final c in [m, FocusCoverMatte.none]) {
        final (x, y) = onScreen(.5, .3, c, gliding, 1);
        expect(x, closeTo(200, 0.01));
        expect(y, closeTo(120, 0.01));
      }
      // the leaving one never shows its bars again, though the rect opens past them
      close([0, .15, 1, .85], focusMatteSampling(m, gliding, 1).sublist(4), 1e-5);
    }
  });

  test('dissolves the sides that drew in, and only those', () {
    const edges = [0.0, 0.0, 0.0, 1.0];
    const far = [1.0, 0.0, 1.0, 0.0];
    const m = FocusCoverMatte(.12, 0, .12, 0);
    final lay = focusMatteEdges(edges, far, m.inset, 1, .4);
    expect(lay.edges, [.4, 0, .4, 1]);
    expect(lay.far, [0, 0, 0, 0]);
    // and they come up with the melt, from nothing
    expect(focusMatteEdges(edges, far, m.inset, .01, .4).edges[0], lessThan(.02));
  });
}
