// One Focus frame made of plain values, for the shader and renderer tests (and for looking at, see INK_RENDERS).
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_atlas.dart';
import 'package:yoin/nowplaying/focus_ink/ink_images.dart';
import 'package:yoin/nowplaying/focus_ink/ink_renderer.dart';
import 'package:yoin/nowplaying/focus_ink/ink_uniforms.dart';

/// Set INK_RENDERS to a folder to keep the test's pictures.
Future<void> keep(ui.Image image, String name) async {
  final folder = Platform.environment['INK_RENDERS'];
  if (folder == null) return;
  final png = await image.toByteData(format: ui.ImageByteFormat.png);
  File('$folder/$name.png').writeAsBytesSync(png!.buffer.asUint8List());
}

/// (Small unless the pictures are to be looked at: the host draws the shaders in software.)
bool get _keeping => Platform.environment['INK_RENDERS'] != null;

/// The app's own type, and the host's CJK, Arabic and emoji fonts where it has them (macOS).
Future<bool> loadInkFonts() async {
  Future<bool> load(String family, String path) async {
    final file = File(path);
    if (!file.existsSync()) return false;
    final bytes = file.readAsBytesSync();
    await (FontLoader(family)..addFont(Future.value(ByteData.sublistView(bytes)))).load();
    return true;
  }

  await load('GoogleSansFlex', 'assets/fonts/GoogleSansFlex-Variable.ttf');
  final all = [
    await load('HarmonyOS Sans SC', '/System/Library/Fonts/Hiragino Sans GB.ttc'),
    await load('Arabic', '/System/Library/Fonts/SFArabic.ttf'),
    await load('Emoji', '/System/Library/Fonts/Apple Color Emoji.ttc'),
  ];
  return all.every((ok) => ok);
}

Future<List<int>> pixels(ui.Image image) async => (await image.toByteData())!.buffer.asUint8List();

ui.Image picture(int w, int h, void Function(ui.Canvas) draw) {
  final recorder = ui.PictureRecorder();
  draw(ui.Canvas(recorder));
  final made = recorder.endRecording();
  final image = made.toImageSync(w, h);
  made.dispose();
  return image;
}

const _violet = InkInks(
  area: [
    [.34, .055, -.075],
    [.42, .10, -.04],
    [.30, .02, -.09],
    [.50, .08, .03],
  ],
  accent: [.72, .13, .09],
  paper: [.22, .14, .33],
  current: [1, .97, .96],
  rest: [.84, .76, .86],
  inverse: [.06, .04, .10],
  dark: true,
);

const _sand = InkInks(
  area: [
    [.86, .02, .05],
    [.78, .05, .07],
    [.82, -.03, .04],
    [.72, .06, .02],
  ],
  accent: [.62, .15, .08],
  paper: [.90, .80, .66],
  current: [.12, .07, .05],
  rest: [.34, .24, .19],
  inverse: [1, .98, .94],
  dark: false,
);

/// A cover with something at each corner, so a wrong crop or a flipped axis shows.
ui.Image _cover(bool dark) => picture(600, 600, (c) {
      const r = ui.Rect.fromLTWH(0, 0, 600, 600);
      c.drawRect(
        r,
        ui.Paint()
          ..shader = ui.Gradient.linear(
            const ui.Offset(0, 0),
            const ui.Offset(600, 600),
            dark ? [const ui.Color(0xFF3B1E6E), const ui.Color(0xFFB0405F)] : [const ui.Color(0xFFF1DCB4), const ui.Color(0xFFD98C5F)],
          ),
      );
      c.drawCircle(const ui.Offset(190, 210), 120, ui.Paint()..color = dark ? const ui.Color(0xFFF08A5D) : const ui.Color(0xFF6E3B24));
      c.drawRect(const ui.Rect.fromLTWH(400, 60, 140, 60), ui.Paint()..color = const ui.Color(0xFFF5E9D8));
      c.drawCircle(const ui.Offset(470, 450), 80, ui.Paint()..color = const ui.Color(0xFF2B6F77));
      c.drawRect(const ui.Rect.fromLTWH(40, 480, 220, 30), ui.Paint()..color = const ui.Color(0xFFF9F871));
    });

class InkScene {
  InkScene({this.wide = true, this.light = false, double? dpr}) : dpr = dpr ?? (_keeping ? 1.5 : .5) {
    cover = _cover(!light);
    ui.Image small(ui.Image from, int side, [double blur = 0]) => picture(side, side, (c) {
          c.drawImageRect(
            from,
            ui.Rect.fromLTWH(0, 0, from.width.toDouble(), from.height.toDouble()),
            ui.Rect.fromLTWH(0, 0, side.toDouble(), side.toDouble()),
            ui.Paint()
              ..filterQuality = ui.FilterQuality.medium
              ..imageFilter = blur > 0 ? ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur, tileMode: ui.TileMode.clamp) : null,
          );
        });
    final at128 = small(cover, 128);
    final at32 = small(at128, 32);
    textures = InkCoverTextures(full: cover, at128: at128, at32: at32, small: small(at32, 32, 1), band: small(at32, 32, 3));
  }

  final bool wide;
  final bool light;
  final double dpr;
  late final ui.Image cover;
  late final InkCoverTextures textures;

  ui.Size get size => wide ? const ui.Size(960, 600) : const ui.Size(412, 915);
  double get lyricX => wide ? 510 : 28;
  double get lyricWidth => wide ? 410 : 356;
  double get side => wide ? 456 : 412;
  static const type = InkLyricType(25.6, fallback: ['Arabic', 'Emoji']);

  static const rows = [
    ['The river turns to light'],
    ['I heard you calling out', 'my name across the water'],
    ['\u6625\u98CE\u53C8\u7EFF\u6C5F\u5357\u5CB8 \u{1F60A}'],
    ['\u0645\u0631\u062D\u0628\u0627 \u064A\u0627 \u0642\u0645\u0631'],
    ['And let the colours run'],
  ];
  static final lines = [for (final r in rows) InkAtlasLine(r, r.length * 25.6 * 1.5)];

  void dispose() {
    for (final i in [cover, textures.at128!, textures.at32!, textures.small, textures.band]) {
      i.dispose();
    }
  }

  InkFrame frame({
    double time = 40,
    bool statusBar = false,
    double coverTop = .1,
    double melt = 1,
    double corner = 0,
    double current = 1,
    InkTrackChange? track,
    InkEntry? entry,
    InkImpulses? impulses,
    bool withLines = true,
    ui.Size? stage,
  }) {
    final s = stage ?? size;
    var y = wide ? 150.0 : side + 30;
    final out = <InkLine>[];
    for (var i = 0; i < lines.length; i++) {
      final cur = i == 1 ? current : 0.0;
      final scale = .875 + .125 * cur;
      out.add(InkLine(
        index: i,
        y: y,
        height: lines[i].height,
        width: 340,
        current: cur,
        scale: scale,
        tone: i <= 1 ? 0 : (.2 * i).clamp(0, .6).toDouble(),
        exit: i == 0,
        start: i == 0 ? 1 : 0,
        soak: i == 0 ? .35 : 0,
        entry: i == 4 ? .4 : 0,
        drift: i == 0 ? const ui.Offset(-14, 3) : i == 4 ? const ui.Offset(-12, 6) : ui.Offset.zero,
        moving: i == 0 || i == 4,
      ));
      y += lines[i].height * scale + 26;
    }
    return InkFrame(
      size: s,
      devicePixelRatio: dpr,
      poolPx: inkPoolPx(s),
      inks: light ? _sand : _violet,
      fieldTime: time,
      poolSeed: const ui.Offset(3.7, 1.9),
      cover: ui.Rect.fromLTWH(0, 0, side, side),
      layout: wide
          ? InkStageLayout(
              edges: const [0, 0, 1, 1],
              far: const [1, 1, 0, 0],
              pivot: ui.Offset(lyricX - 20, s.height * .54),
              direction: -1,
              patternScale: 1.3,
              sideFeather: 1.8,
              bottomFeather: 1.35,
              bleedWobble: 3,
              bleedReach: 1.4,
              bleedSwirl: 2.4,
              flowTear: 1,
              inkEnd: lyricX + 8,
            )
          : const InkStageLayout(edges: [0, 0, 0, 1], far: [1, 0, 1, 0], pivot: ui.Offset(290, 640)),
      edge: const InkEdgeShape(seedX: 31, seedY: 77),
      melt: melt,
      coverCorner: corner,
      track: track,
      entry: entry,
      impulses: impulses,
      lines: withLines ? out : const [],
      window: InkLyricWindow(
        left: lyricX,
        width: lyricWidth,
        top: wide ? 150 : side + 30,
        bottom: s.height - 130,
        controlsTop: s.height - 70,
        edgeFade: wide ? 1 : 0,
        wholePhrases: wide,
      ),
      text: InkTextGround(
        block: ui.Rect.fromLTWH(24, s.height - 120, 300, 56),
        ink: light ? const [.34, .24, .19] : const [.84, .76, .86],
      ),
      statusBar: statusBar,
      coverTopLuminance: coverTop,
    );
  }
}

/// What [renderer] paints, in device px.
ui.Image shot(FocusInkRenderer renderer, ui.Size size, double dpr) =>
    picture((size.width * dpr).ceil(), (size.height * dpr).ceil(), (c) {
      c.scale(dpr);
      renderer.paint(c);
    });

/// Mean luma (0..255) of [of] in [r] (px).
double meanLuma(List<int> of, int width, ui.Rect r) {
  var sum = 0.0;
  var n = 0;
  for (var y = r.top.toInt(); y < r.bottom; y++) {
    for (var x = r.left.toInt(); x < r.right; x++) {
      final i = (y * width + x) * 4;
      sum += .2126 * of[i] + .7152 * of[i + 1] + .0722 * of[i + 2];
      n++;
    }
  }
  return sum / math.max(1, n);
}

/// Mean absolute difference per channel (0..255).
double difference(List<int> a, List<int> b) {
  expect(a.length, b.length);
  var sum = 0.0;
  for (var i = 0; i < a.length; i++) {
    sum += (a[i] - b[i]).abs();
  }
  return sum / a.length;
}
