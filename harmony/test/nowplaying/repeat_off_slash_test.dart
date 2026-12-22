import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/repeat_off_slash.dart';
import 'package:yoin/nowplaying/transport.dart';
import 'package:yoin/playback/play_mode.dart';
import 'package:yoin/theme/tokens.dart';

const _side = 240;

/// A red square for a symbol, struck through in blue, over green: its pixels, by (x, y).
Future<Color Function(int, int)> _plate(WidgetTester tester, double progress) async {
  final key = GlobalKey();
  await tester.pumpWidget(
    Center(
      child: RepaintBoundary(
        key: key,
        child: SizedBox.square(
          dimension: _side.toDouble(),
          child: ColoredBox(
            color: const Color(0xFF00FF00),
            child: RepeatOffSlash(
              progress: progress,
              color: const Color(0xFF0000FF),
              child: const ColoredBox(color: Color(0xFFFF0000), child: SizedBox.expand()),
            ),
          ),
        ),
      ),
    ),
  );
  final data = await tester.runAsync(() async {
    final image = await (key.currentContext!.findRenderObject()! as RenderRepaintBoundary).toImage();
    return image.toByteData(format: ui.ImageByteFormat.rawRgba);
  });
  return (x, y) {
    final i = (y * _side + x) * 4;
    return Color.fromARGB(255, data!.getUint8(i), data.getUint8(i + 1), data.getUint8(i + 2));
  };
}

void main() {
  test('should_matchTheSharedTokens_when_readFromKotlin', () {
    final kotlin = File('../shared/src/commonMain/kotlin/com/gpo/yoin/shared/tokens/YoinTokens.kt').readAsStringSync();
    final slash = kotlin.substring(kotlin.indexOf('object RepeatOffSlash'));
    double token(String name) => double.parse(RegExp('const val $name = ([0-9.]+)').firstMatch(slash)!.group(1)!);
    expect(RepeatOffSlashTokens.stroke, token('STROKE'));
    expect(RepeatOffSlashTokens.halo, token('HALO'));
    expect(RepeatOffSlashTokens.inset, token('INSET'));
  });

  testWidgets('should_weighWhatTheSymbolLinesDo_when_struck', (tester) async {
    final px = await _plate(tester, 1);
    final across = [for (var x = 0; x < _side; x++) px(x, _side - 1 - x)];
    final line = across.where((c) => c.b > 0.5 && c.r < 0.5).length * math.sqrt2;
    final cleared = across.where((c) => c.r < 0.5).length * math.sqrt2;
    // Yoin Symbols: 1.5 on the 24 artboard.
    expect(line, closeTo(_side * 1.5 / 24, 3));
    expect(cleared, closeTo(_side * 1.5 / 24 * RepeatOffSlashTokens.halo, 3));
    // The gap is cut in the symbol only: what is behind shows.
    final gap = (_side * RepeatOffSlashTokens.stroke * 0.8 / math.sqrt2).floor();
    expect(px(_side ~/ 2 + gap, _side ~/ 2 - gap).g, greaterThan(0.9));
  });

  testWidgets('should_drawFromTheTopLeft_when_partWay', (tester) async {
    final half = await _plate(tester, 0.5);
    expect(half(_side ~/ 4, _side ~/ 4).b, greaterThan(0.9));
    expect(half(_side * 3 ~/ 4, _side * 3 ~/ 4).r, greaterThan(0.9));
    final none = await _plate(tester, 0);
    expect(none(_side ~/ 4, _side ~/ 4).r, greaterThan(0.9));
  });

  testWidgets('should_strikeThePhoneButton_when_repeatOff', (tester) async {
    Future<double> progress(PlayMode mode) async {
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: PlayModeButton(mode: mode, onSetPlayMode: (_) {}),
          ),
        ),
      );
      await tester.pumpAndSettle();
      return tester.widget<RepeatOffSlash>(find.byType(RepeatOffSlash)).progress;
    }

    expect(await progress(PlayMode.repeatAll), 0);
    expect(await progress(PlayMode.repeatOff), closeTo(1, 0.001));
    expect(await progress(PlayMode.repeatOne), closeTo(0, 0.001));
  });
}
