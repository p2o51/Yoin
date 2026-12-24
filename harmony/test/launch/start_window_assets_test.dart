// The start window's resources (ohos/entry/src/main) against the Flutter splash that takes over from them: the
// colours in the two themes, the picture in each density folder, and the metadata that keeps it up until then.
//
// `flutter test test/launch/start_window_assets_test.dart --dart-define=YOIN_WRITE_LAUNCH_MARK=true` draws the
// pictures anew (they are the app's own YoinMark in the launcher's colours, on nothing).
import 'dart:convert';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/launch/launch_tokens.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/yoin_mark.dart';

const _main = 'ohos/entry/src/main';
const _write = bool.fromEnvironment('YOIN_WRITE_LAUNCH_MARK');

/// Each density folder and the display scale it serves; `base` is for any other.
const _densities = {'base': 2.0, 'mdpi': 1.0, 'ldpi': 1.5, 'xldpi': 2.0, 'xxldpi': 3.0, 'xxxldpi': 3.5};

Future<ui.Image> _draw(int side) {
  final recorder = ui.PictureRecorder();
  final canvas = Canvas(recorder);
  final box = side * LaunchTokens.mark / LaunchTokens.canvas;
  canvas.translate(
    side / 2 - LaunchTokens.pivot.dx / 1024 * box,
    side / 2 - LaunchTokens.pivot.dy / 1024 * box,
  );
  YoinMarkPainter(
    transforms: const [YoinArmTransform(), YoinArmTransform(), YoinArmTransform()],
    colors: LaunchTokens.brand,
    lineColor: LaunchTokens.line,
  ).paint(canvas, Size.square(box));
  return recorder.endRecording().toImage(side, side);
}

Future<ui.Image> _decode(File file) async =>
    (await (await ui.instantiateImageCodec(file.readAsBytesSync())).getNextFrame()).image;

String _colour(String theme) {
  final json = jsonDecode(File('$_main/resources/$theme/element/color.json').readAsStringSync()) as Map;
  final entry = (json['color'] as List).cast<Map>().firstWhere(
    (c) => c['name'] == 'start_window_background',
    orElse: () => const {},
  );
  return '${entry['value']}'.toUpperCase();
}

void main() {
  String hex(Color c) => '#${c.toARGB32().toRadixString(16).padLeft(8, '0').toUpperCase()}';

  test('should_startOnThePageColour_when_lightAndDark', () {
    expect(_colour('base'), hex(LaunchTokens.surfaceLight));
    expect(_colour('dark'), hex(LaunchTokens.surfaceDark));
    for (final b in Brightness.values) {
      expect(LaunchTokens.surface(b), yoinTheme(b).colorScheme.surfaceContainerLow, reason: b.name);
    }
  });

  test('should_keepTheStartWindowUntilTheAppHasDrawn_when_moduleDeclaresIt', () {
    final module = File('$_main/module.json5').readAsStringSync();
    expect(module, contains(r'"startWindowIcon": "$media:launch_mark"'));
    expect(module, matches(RegExp(r'"name": "enable\.remove\.starting\.window",\s*"value": "true"')));
    // The launcher's icon is its own.
    expect(module, contains(r'"icon": "$media:layered_image"'));
  });

  // The process outlives its window while music plays: the next window has a new engine, and nothing of the last one.
  test('should_startAfresh_when_reopenedInTheSameProcess', () {
    final plugin = File('$_main/ets/yoin/window/WindowPlugin.ets').readAsStringSync();
    final ability = File('$_main/ets/entryability/EntryAbility.ets').readAsStringSync();
    String body(String source, String signature) {
      final start = source.indexOf(signature);
      expect(start, isNonNegative, reason: signature);
      return source.substring(start, source.indexOf('\n  }\n', start));
    }

    // Its Dart has drawn nothing yet: the start window stays until this one says so.
    expect(body(plugin, 'onAttachedToEngine('), contains('YoinStartWindow.expectRelease()'));
    expect(body(plugin, 'static expectRelease('), contains('released = false'));
    // Its title bar is still to be hidden.
    expect(body(ability, 'onWindowStageDestroy('), contains('YoinWindowHost.detach()'));
    final detach = body(plugin, 'static detach(');
    expect(detach, contains('win = null'));
    expect(detach, contains('active = false'));
    expect(detach, contains("pending = deviceInfo.deviceType === '2in1'"));
    // And the old engine's caption listener went with it.
    expect(body(plugin, 'onDetachedFromEngine('), contains('YoinWindowHost.offChange('));
  });

  // Seen on a MateBook: the system puts a new window's title bar back just after the first call that hides it. Taken
  // for gone, it stayed on top of the app's own title row, and the launch mark jumped down by half of it.
  test('should_countTheTitleBarAsGone_when_itHasStayedHidden', () {
    final plugin = File('$_main/ets/yoin/window/WindowPlugin.ets').readAsStringSync();
    final attach = plugin.substring(plugin.indexOf('static attach('), plugin.indexOf('static keepHidden('));
    expect(attach, contains('YoinWindowHost.keepHidden('));
    expect(attach, isNot(contains('active = true')));
    final keep = plugin.substring(plugin.indexOf('static keepHidden('), plugin.indexOf('static settle('));
    expect(keep, contains('win.getWindowDecorVisible()'));
    expect(keep, contains('stayed >= HIDDEN_LOOKS'));
  });

  for (final MapEntry(key: folder, value: dpr) in _densities.entries) {
    testWidgets('should_showTheAppsFlatMark_when_startWindowDraws_$folder', (tester) async {
      await tester.runAsync(() async {
        final file = File('$_main/resources/$folder/media/launch_mark.png');
        final side = launchCanvasPx(dpr);
        final drawn = await _draw(side);
        if (_write) {
          file.parent.createSync(recursive: true);
          final png = await drawn.toByteData(format: ui.ImageByteFormat.png);
          file.writeAsBytesSync(png!.buffer.asUint8List());
        }
        final image = await _decode(file);
        expect((image.width, image.height), (side, side));
        final a = (await image.toByteData())!.buffer.asUint8List();
        final b = (await drawn.toByteData())!.buffer.asUint8List();
        var worst = 0;
        for (var i = 0; i < a.length; i++) {
          final d = (a[i] - b[i]).abs();
          if (d > worst) worst = d;
        }
        expect(worst, lessThanOrEqualTo(4), reason: 'the picture and the mark Flutter draws differ');
        // Nothing behind the mark: clear all around the edge.
        for (var i = 0; i < side; i++) {
          for (final p in [i, (side - 1) * side + i, i * side, i * side + side - 1]) {
            expect(a[p * 4 + 3], 0);
          }
        }
      });
    });
  }

  test('should_landOnThePicturesOwnPixels_when_flutterDrawsTheMark', () {
    for (final (dpr, size) in [(1.5, const Size(1040, 693)), (3.25, const Size(400, 860)), (2.0, const Size(800, 1280))]) {
      final box = launchMarkBox(size, dpr);
      expect(box.width * dpr, closeTo(launchCanvasPx(dpr) * 0.95, 1e-6));
      final pivot = box.topLeft + LaunchTokens.pivot / 1024 * box.width;
      expect(pivot.dx, closeTo(size.width / 2, 1e-6));
      expect(pivot.dy, closeTo(size.height / 2, 1e-6));
      // About the same size whatever the display's density.
      expect(box.width, inInclusiveRange(165, 260));
    }
  });
}
