import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_art.dart';
import 'package:yoin/nowplaying/focus_ink/cover_cut.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/cover_matte.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';

/// A cover painted on the spot, held back until [gate] opens; [colour] null fails to load.
final class _Cover extends ImageProvider<_Cover> {
  _Cover(this.colour, {this.gate, this.bar = 0});
  final int? colour;
  final Future<void>? gate;
  final double bar;

  @override
  Future<_Cover> obtainKey(ImageConfiguration configuration) => SynchronousFuture(this);

  @override
  ImageStreamCompleter loadImage(_Cover key, ImageDecoderCallback decode) => OneFrameImageStreamCompleter(_paint());

  Future<ImageInfo> _paint() async {
    await gate;
    if (colour == null) throw StateError('no such cover');
    final recorder = ui.PictureRecorder();
    Canvas(recorder)
      ..drawColor(const Color(0xFFFFFFFF), BlendMode.src)
      ..drawRect(Rect.fromLTRB(200 * bar, 0, 200 - 200 * bar, 200), Paint()..color = Color(colour!));
    return ImageInfo(image: await recorder.endRecording().toImage(200, 200));
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUp(() => PaintingBinding.instance.imageCache.clear());

  late Map<String, _Cover> covers;
  late List<String> asked;
  FocusCoverArtLoader loader({int capacity = 4}) => FocusCoverArtLoader(
    capacity: capacity,
    provider: (url, width) {
      asked.add(url);
      return covers[url]!;
    },
  );
  setUp(() {
    asked = [];
    covers = {'a': _Cover(0xFF8ACE00), 'b': _Cover(0xFF101430), 'broken': _Cover(null)};
  });

  Future<int> pixel(ui.Image image, int x, int y) async {
    final data = (await image.toByteData(format: ui.ImageByteFormat.rawRgba))!;
    return data.getUint32((y * image.width + x) * 4) >> 8;
  }

  test('makes the picture, its copies and its colours', () async {
    final art = (await loader().load('a', width: 600).art)!;
    expect(art.coverKey, 'a');
    expect([art.cover!.width, art.cover128!.width, art.cover32!.width], [200, 128, 32]);
    expect([art.small.width, art.small.height, art.band.width, art.band.height], [32, 32, 32, 32]);
    expect(await pixel(art.cover128!, 64, 64), 0x8ACE00);
    expect(await pixel(art.band, 5, 5), 0x8ACE00);
    expect(art.palette.dark, isFalse);
    expect(art.matte, FocusCoverMatte.none);
    expect(art.cut.k, closeTo(focusCutDefault, 0.006));
    art.dispose();
  });

  test('blurs a letterboxed cover without its bars', () async {
    covers['bars'] = _Cover(0xFF2040A0, bar: .15);
    final art = (await loader().load('bars', width: 600).art)!;
    expect(art.matte.left, greaterThan(.149));
    expect(art.matte.wide, isTrue);
    // the picture keeps them, its blurred copies don't
    expect(await pixel(art.cover!, 2, 100), 0xFFFFFF);
    expect(await pixel(art.cover128!, 2, 64), 0x2040A0);
    expect(await pixel(art.cover32!, 0, 16), 0x2040A0);
    expect(art.palette.paper[2], greaterThan(art.palette.paper[0]));
    art.dispose();
  });

  test('keeps a cover ready, and each owner disposes of its own', () async {
    final l = loader();
    final first = (await l.load('a', width: 600).art)!;
    final second = (await l.load('a', width: 600).art)!;
    expect(asked, ['a']);
    expect(second.reading, same(first.reading));
    first
      ..dispose()
      ..dispose();
    expect(second.cover!.debugDisposed, isFalse);
    l.dispose();
    expect(second.band.debugDisposed, isFalse);
    expect(await pixel(second.cover!, 1, 1), 0x8ACE00);
    second.dispose();
    expect(second.cover!.debugDisposed, isTrue);
  });

  test('frees every texture once the cache and the owners let go', () async {
    final l = loader(capacity: 1);
    final a = (await l.load('a', width: 600).art)!;
    final handles = a.cover128!.debugGetOpenHandleStackTraces()!.length;
    expect(handles, 2);
    (await l.load('b', width: 600).art)!.dispose();
    expect(a.cover128!.debugGetOpenHandleStackTraces()!.length, 1);
    (await l.load('a', width: 600).art)!.dispose();
    expect(asked, ['a', 'b', 'a']);
    a.dispose();
    l.dispose();
  });

  test('loads a cover once however many ask', () async {
    final l = loader();
    final arts = await Future.wait([l.load('a', width: 600).art, l.load('a', width: 600).art]);
    expect(asked, ['a']);
    expect(arts[0], isNot(same(arts[1])));
    arts[0]!.dispose();
    expect(arts[1]!.cover!.debugDisposed, isFalse);
    arts[1]!.dispose();
  });

  test('gives plain grey without a picture, and tries a broken cover again', () async {
    final l = loader();
    for (final url in [null, 'broken', 'broken']) {
      final art = (await l.load(url, width: 600).art)!;
      expect(art.hasCover, isFalse);
      expect(art.palette.mono, isTrue);
      expect(await pixel(art.small, 3, 3), 0x808080);
      art.dispose();
    }
    expect(asked, ['broken', 'broken']);
  });

  test('one cancelled request leaves the other its art', () async {
    final l = loader();
    final gone = l.load('a', width: 600);
    final kept = l.load('a', width: 600);
    gone.cancel();
    expect(await gone.art, isNull);
    (await kept.art)!.dispose();
    expect(asked, ['a']);
  });

  test('the feed drops a cover that arrives after the song changed', () async {
    final gate = Completer<void>();
    covers['slow'] = _Cover(0xFFFF0000, gate: gate.future);
    final got = <FocusCoverArt>[];
    final arrived = Completer<void>();
    final feed = FocusCoverArtFeed(
      loader(),
      onArt: (art) {
        got.add(art);
        if (!arrived.isCompleted) arrived.complete();
      },
    );
    feed.want('slow', width: 600);
    feed.want('a', width: 600);
    feed.want('a', width: 600);
    expect(got, isEmpty);
    await arrived.future;
    gate.complete();
    await Future<void>.delayed(const Duration(milliseconds: 100));
    expect([for (final art in got) art.coverKey], ['a']);
    expect(asked, ['slow', 'a']);
    got.single.dispose();
  });

  test('a cover that failed is asked for again; the grey one comes only once the second try failed too', () async {
    final got = <FocusCoverArt>[];
    final feed = FocusCoverArtFeed(
      loader(),
      onArt: got.add,
      retries: const [Duration(milliseconds: 30), Duration(milliseconds: 30), Duration(milliseconds: 30)],
    )..want('broken', width: 600);
    Future<void> asks(int n) async {
      while (asked.length < n) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
    }

    await asks(1);
    await Future<void>.delayed(const Duration(milliseconds: 15));
    expect(got, isEmpty);
    await asks(3);
    expect([for (final art in got) art.hasCover], [false]);
    covers['broken'] = _Cover(0xFFFF0000);
    while (got.length < 2) {
      await Future<void>.delayed(const Duration(milliseconds: 5));
    }
    expect(got.last.hasCover, isTrue);
    final tries = asked.length;
    await Future<void>.delayed(const Duration(milliseconds: 80));
    expect(asked.length, tries);
    feed.dispose();
    for (final art in got) {
      art.dispose();
    }
  });

  test('a disposed feed hands nothing over, not even a cover that was ready', () async {
    final l = loader();
    (await l.load('a', width: 600).art)!.dispose();
    var got = 0;
    FocusCoverArtFeed(l, onArt: (_) => got++)
      ..want('a', width: 600)
      ..dispose();
    await Future<void>.delayed(const Duration(milliseconds: 20));
    expect(got, 0);
  });

  test('one cover at another size is asked for only when it has to be sharper', () async {
    final urls = <(String, int)>[];
    final got = <FocusCoverArt>[];
    final l = FocusCoverArtLoader(
      provider: (url, width) {
        urls.add((url, width));
        return _Cover(0xFF8ACE00);
      },
    );
    final feed = FocusCoverArtFeed(l, onArt: got.add);
    String url(int size) => 'https://music.example/rest/getCoverArt?id=1&size=$size';
    Future<void> settle(int n) async {
      while (got.length < n) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      await Future<void>.delayed(const Duration(milliseconds: 20));
      expect(got.length, n);
    }

    feed.want(url(1024), width: 1024);
    // (narrower again before it is even here: the one on its way will do)
    feed.want(url(768), width: 768);
    await settle(1);
    feed.want(url(512), width: 512);
    await settle(1);
    expect([for (final u in urls) u.$2], [1024]);
    feed.want(url(1280), width: 1280);
    await settle(2);
    expect([for (final u in urls) u.$2], [1024, 1280]);
    feed.dispose();
    for (final art in got) {
      art.dispose();
    }
    l.dispose();
  });

  test('decodes as wide as the window, within reason and in steps', () {
    expect(focusCoverDecodeWidth(411, 2.625), 1280);
    expect({for (var w = 1030.0; w <= 1280; w++) focusCoverDecodeWidth(w, 1)}, {1280});
    expect(focusCoverDecodeWidth(1560, 2), 1600);
    expect(focusCoverDecodeWidth(50, 1), 256);
  });

  test('reads the paper under the status bar where a letterbox stands there', () {
    // a black band above and below a bright picture
    const n = 200;
    final rgba = Uint8List(n * n * 4);
    for (var i = 0; i < n * n; i++) {
      final on = i ~/ n >= 40 && i ~/ n < 160;
      rgba.setAll(i * 4, on ? [240, 200, 60, 255] : [0, 0, 0, 255]);
    }
    final read = readFocusCover((rgba: rgba, width: n, height: n)).reading;
    expect(read.matte.top, greaterThan(.19));
    expect(read.topLuminance, relativeLuminance(read.palette.paper));
    expect(read.palette, isA<FocusInkPalette>());
  });
}
