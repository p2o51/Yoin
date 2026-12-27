// A mention pill's name sits on the line's baseline (YOI-150, Android NoteMentionBaselineTest): the name inside
// the pill and the same words as plain text closing the line end on the same pixel row, for Chinese, Latin and
// mixed names, in an album note's body, the share card's size and a heading (scaled). Measured on the drawn
// pixels (3x): the line is black, the mention red, and the lowest and highest inked rows of the pill's name are
// compared with the plain copy's. Fonts are the app's (HarmonyOS Sans SC from YOIN_CJK_FONT_DIR, else
// ~/Library/Fonts; without it the check still guards the layout). The pill keeps its size.
//
//   flutter test test/notes/note_mention_baseline_test.dart [--dart-define=YOIN_SCREENSHOT_DIR=/some/dir]
//
// With YOIN_SCREENSHOT_DIR it writes the sheet (\$name-all.png) and the offsets there.
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/notes/note_markup_text.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';

const _dir = String.fromEnvironment('YOIN_SCREENSHOT_DIR');
const _cjkDir = String.fromEnvironment('YOIN_CJK_FONT_DIR');

Future<void> _load(String family, List<String> files) async {
  final loader = FontLoader(family);
  for (final f in files) {
    final file = File(f);
    if (file.existsSync()) loader.addFont(Future.value(ByteData.sublistView(file.readAsBytesSync())));
  }
  await loader.load();
}

final class _Case {
  _Case(this.script, this.size, this.style, this.name, {this.heading = false});

  final String script;
  final String size;
  final TextStyle style;
  final String name;
  final bool heading;

  String get tag => '$script-$size';

  // The plain copy of the name closes the line, so both are drawn by the same fonts at the same size.
  String get text => '${heading ? '# ' : ''}在 [@$name](yoin:track/subsonic:t1) 里 $name';
}

// The album note's body (album_scrapbook_page) and the share card's note size (share_cards, NoteBig).
final _note = gsf(15, weight: noteMentionWeight, height: 1.5);
final _share = gsf(21, weight: noteMentionWeight, height: 1.38);

final _cases = [
  for (final (script, name) in const [('cjk', '嘿'), ('latin', 'Andromeda'), ('mixed', '夏天 Blue')]) ...[
    _Case(script, 'note', _note, name),
    _Case(script, 'share', _share, name),
    _Case(script, 'heading', _note, name, heading: true),
  ],
];

const _ratio = 3.0;

/// Rows (of [image]'s px) where some pixel in [left, right) is at least half ink, by the green channel, which
/// both inks (black, red) zero: against [ground]'s green.
(int, int) _inkRows(ByteData rgba, int width, int left, int right, int top, int bottom, int ground) {
  int? first;
  int? last;
  for (var y = top; y < bottom; y++) {
    for (var x = left; x < right; x++) {
      if (rgba.getUint8((y * width + x) * 4 + 1) <= ground / 2) {
        first ??= y;
        last = y;
        break;
      }
    }
  }
  if (first == null) throw StateError('no ink in [$left, $right) x [$top, $bottom)');
  return (first, last!);
}

void main() {
  setUpAll(() async {
    await _load('GoogleSansFlex', ['assets/fonts/GoogleSansFlex-Variable.ttf']);
    await _load('packages/yoin_symbols/YoinSymbols', ['../../yoin-symbols/flutter/fonts/YoinSymbols.ttf']);
    final dir = _cjkDir.isNotEmpty ? _cjkDir : '${Platform.environment['HOME']}/Library/Fonts';
    await _load('HarmonyOS Sans SC', [
      for (final w in ['Regular', 'Medium', 'Bold']) '$dir/HarmonyOS_Sans_SC_$w.ttf',
    ]);
  });

  testWidgets('should_putThePillNameOnTheLineBaseline_when_aMentionIsDrawn', (tester) async {
    await _check(tester, TextScaler.noScaling, 'note-mention');
  });

  testWidgets('should_growThePillOnceWithItsLine_when_theSystemTextIsLarger', (tester) async {
    await _check(tester, const TextScaler.linear(1.3), 'note-mention-large');
  });
}

/// Draws the cases with [scaler], measures the pill names against the plain copies, and writes [file]-*.
Future<void> _check(WidgetTester tester, TextScaler scaler, String file) async {
  tester.view.physicalSize = const Size(460 * _ratio, 900 * _ratio);
  tester.view.devicePixelRatio = _ratio;
  addTearDown(tester.view.reset);
  final boundary = GlobalKey();
  await tester.pumpWidget(
    MaterialApp(
      theme: yoinTheme(Brightness.light),
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context).copyWith(textScaler: scaler),
        child: child!,
      ),
      home: Scaffold(
        backgroundColor: Colors.white,
        body: RepaintBoundary(
          key: boundary,
          child: ColoredBox(
            color: Colors.white,
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  for (final c in _cases)
                    Padding(
                      key: ValueKey(c.tag),
                      padding: const EdgeInsets.symmetric(vertical: 6),
                      child: SizedBox(
                        width: 420,
                        child: NoteMarkupText(
                          c.text,
                          style: c.style.copyWith(color: Colors.black),
                          mentionColor: Colors.red,
                          isMentionResolved: (_) => true,
                          artworkUrl: (_) => null,
                          interactive: false,
                        ),
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();

  final render = boundary.currentContext!.findRenderObject()! as RenderRepaintBoundary;
  final origin = render.localToGlobal(Offset.zero);
  late final ui.Image image;
  late final ByteData rgba;
  await tester.runAsync(() async {
    image = await render.toImage(pixelRatio: _ratio);
    rgba = (await image.toByteData())!;
  });
  int px(double logical) => (logical * _ratio).round();

  final report = StringBuffer(
    'case\tpill name bottom - plain bottom (px)\tpill name top - plain top (px)\tpill centre - line centre (px)\n',
  );
  final offsets = <String, int>{};
  for (final c in _cases) {
    final root = find.byKey(ValueKey(c.tag));
    final pill = tester.getRect(find.descendant(of: root, matching: find.byType(MentionPill))).shift(-origin);
    // The note's own paragraph (the pill's slot in it): the outermost.
    final line = tester.renderObject<RenderParagraph>(find.descendant(of: root, matching: find.byType(RichText)).first);
    final lineRect = (line.localToGlobal(Offset.zero) - origin) & line.size;
    // The pill is as tall as its line's words ask, scaled once with them (YOI-152).
    final em = scaler.scale(c.style.fontSize! * (c.heading ? 1.15 : 1));
    expect(pill.height, moreOrLessEquals(em * NoteMentionTokens.pillHeightEm, epsilon: 0.01), reason: c.tag);

    // The name in the pill starts after its lead, cover and gap; the plain copy closes the line.
    final nameLeft =
        px(
          pill.left +
              em * (NoteMentionTokens.pillPadStartEm + NoteMentionTokens.pillThumbEm + NoteMentionTokens.pillGapEm),
        ) +
        2;
    final plainText = line.text.toPlainText();
    final at = plainText.lastIndexOf(c.name);
    final boxes = line.getBoxesForSelection(TextSelection(baseOffset: at, extentOffset: at + c.name.length));
    final plainLeft = boxes.map((b) => b.left).reduce((a, b) => a < b ? a : b) + lineRect.left;
    final plainRight = boxes.map((b) => b.right).reduce((a, b) => a > b ? a : b) + lineRect.left;
    final top = px(pill.top - em).clamp(px(lineRect.top), image.height);
    final bottom = px(pill.bottom + em).clamp(0, px(lineRect.bottom));
    final ground = rgba.getUint8((px(pill.center.dy) * image.width + px(pill.right) - 4) * 4 + 1);
    final name = _inkRows(rgba, image.width, nameLeft, px(pill.right) - 2, top, bottom, ground);
    final plain = _inkRows(rgba, image.width, px(plainLeft) + 1, px(plainRight) - 1, top, bottom, 255);
    offsets[c.tag] = name.$2 - plain.$2;
    report.writeln(
      '${c.tag}\t${name.$2 - plain.$2}\t${name.$1 - plain.$1}\t${px(pill.center.dy - lineRect.center.dy)}',
    );
  }

  if (_dir.isNotEmpty) {
    await tester.runAsync(() async {
      final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
      Directory(_dir).createSync(recursive: true);
      File('$_dir/$file-all.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    });
    File('$_dir/$file-offsets.txt').writeAsStringSync(report.toString());
  }
  image.dispose();
  // ignore: avoid_print
  print(report);

  for (final c in _cases) {
    expect(offsets[c.tag]!.abs(), lessThanOrEqualTo(1), reason: '${c.tag}: the pill name ends off the line ($report)');
  }
}
