// The real-image bench's Dart side (Android :shared TideRealImageTest, docs/tidecode-prototype.md "Real-image test"):
// every degraded share card in <dir>/out/index.csv read as the Inbox reads a picture, to <dir>/out/results-dart.csv.
// Off by default:
//
//   flutter test test/data/tidecode/tide_real_image_test.dart --dart-define=YOIN_TIDECODE_REAL=/…/build/tidecode-real
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_pictures.dart';

const _root = String.fromEnvironment('YOIN_TIDECODE_REAL');
const _only = String.fromEnvironment('YOIN_TIDECODE_ONLY');

void main() {
  testWidgets(
    'should_readTheDegradedCards',
    (tester) async {
      await tester.runAsync(() async {
        final index = File('$_root/out/index.csv').readAsLinesSync();
        final columns = index.first.split(',');
        final (path, decode, id) = (columns.indexOf('path'), columns.indexOf('decode'), columns.indexOf('id'));
        final rows = [
          for (final line in index.skip(1))
            if (line.isNotEmpty && line.startsWith('out/$_only')) line.split(','),
        ];
        final out = File('$_root/out/results-dart.csv').openWrite()
          ..writeln('path,read,ms,corrected,erased,foundCorners,format');
        var next = 0;
        var hits = 0;
        var wrong = 0;
        Future<void> work() async {
          while (next < rows.length) {
            final row = rows[next++];
            final watch = Stopwatch()..start();
            final reading = await TidePictures.readingOf('$_root/${row[decode]}');
            final read = reading?.id;
            if (read != null) read == int.parse(row[id]) ? hits++ : wrong++;
            out.writeln(
              [
                row[path],
                read ?? '',
                watch.elapsedMilliseconds,
                reading?.correctedSymbols ?? '',
                reading?.erasedSymbols ?? '',
                reading?.corners.map((v) => v.toStringAsFixed(1)).join(' ') ?? '',
                reading?.format.name ?? '',
              ].join(','),
            );
          }
        }

        await Future.wait([for (var i = 0; i < 4; i++) work()]);
        await out.close();
        // ignore: avoid_print
        print('tidecode real: ${rows.length} images, $hits read right, $wrong read wrong');
        expect(wrong, 0);
      });
    },
    skip: _root.isEmpty,
    timeout: Timeout.none,
  );
}
