// A picture file read for its tide code (YOI-246): wherever the code stands, in a screenshot too long to read whole, and
// nothing for a picture without one, or that is none.
import 'dart:io';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';
import 'package:yoin/data/tidecode/tide_pictures.dart';

import 'tide_raster.dart';

void main() {
  late Directory dir;
  setUp(() => dir = Directory.systemTemp.createTempSync('tide-pictures'));
  tearDown(() => dir.deleteSync(recursive: true));

  final song = TideCodeContent(TideCodeKind.song, 1440316771);

  /// A [width] × [height] picture with [id]'s code [codeHeight] tall in it.
  Future<String> picture(int width, int height, {int? id, double codeHeight = 60, int x = 90, int y = 200}) async {
    final rgba = Uint8List(width * height * 4)..fillRange(0, width * height * 4, 255);
    if (id != null) {
      final code = renderTide(TideCode.encode(id), codeHeight, 0, paper: 255, ink: 30);
      for (var cy = 0; cy < code.height; cy++) {
        for (var cx = 0; cx < code.width; cx++) {
          final at = ((y + cy) * width + x + cx) * 4;
          rgba.fillRange(at, at + 3, code.luma[cy * code.width + cx]);
        }
      }
    }
    final buffer = await ui.ImmutableBuffer.fromUint8List(rgba);
    final raw = ui.ImageDescriptor.raw(buffer, width: width, height: height, pixelFormat: ui.PixelFormat.rgba8888);
    final image = (await (await raw.instantiateCodec()).getNextFrame()).image;
    final png = await image.toByteData(format: ui.ImageByteFormat.png);
    final file = File('${dir.path}/$width-$height-$id.png')..writeAsBytesSync(png!.buffer.asUint8List());
    return file.path;
  }

  testWidgets('a code is read in a picture, and none where there is none', (tester) async {
    await tester.runAsync(() async {
      expect(await TidePictures.read(await picture(700, 900, id: song.id)), song);
      expect(await TidePictures.read(await picture(700, 900)), isNull);
    });
  });

  testWidgets('a long screenshot is halved, and once more, before it is read', (tester) async {
    await tester.runAsync(() async {
      expect(await TidePictures.read(await picture(700, 4000, id: song.id, y: 3000)), song);
      expect(await TidePictures.read(await picture(900, 7000, id: song.id, codeHeight: 100, y: 5000)), song);
    });
  });

  testWidgets('a code that says nothing Yoin knows is none', (tester) async {
    await tester.runAsync(() async {
      expect(await TidePictures.read(await picture(700, 900, id: 7 << TideCodeContent.numberBits | 5)), isNull);
    });
  });

  testWidgets('what is no picture reads as no code', (tester) async {
    await tester.runAsync(() async {
      final file = File('${dir.path}/text.png')..writeAsStringSync('no picture');
      expect(await TidePictures.read(file.path), isNull);
      expect(await TidePictures.read('${dir.path}/gone.png'), isNull);
    });
  });
}
