// Sing's native core (ohos/entry/src/main/cpp/sing/*.h) runs on this machine: sing_core_test.cpp is compiled with the
// sanitizers and every case runs in its own process. The live mix also replays the vectors :shared Kotlin writes and
// checks (golden/sing-mix.json), frame by frame. Skipped where there is no C++ compiler.
@Timeout(Duration(minutes: 5))
library;

import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

const _core = 'ohos/entry/src/main/cpp/sing';

void main() {
  final compiler = _compiler();
  if (compiler == null) {
    test('sing core', () {}, skip: 'no C++ compiler here');
    return;
  }

  final golden = jsonDecode(File('../shared/src/commonTest/resources/golden/sing-mix.json').readAsStringSync())
      as Map<String, dynamic>;
  late Directory dir;
  late String checked;
  late String threaded;

  Future<void> compile(String out, List<String> flags) async {
    final result = await Process.run(compiler, [
      '-std=c++17', '-O1', '-g', '-Wall', '-Wextra', '-Werror', ...flags, //
      '-I', _core, 'test/sing/sing_core_test.cpp', '-o', out, '-lpthread',
    ]);
    expect(result.exitCode, 0, reason: '${result.stderr}');
  }

  Future<List<String>> run(String program, String name, [String input = '']) async {
    final process = await Process.start(program, [name]);
    final output = process.stdout.transform(utf8.decoder).join();
    final errors = process.stderr.transform(utf8.decoder).join();
    process.stdin.write(input);
    await process.stdin.flush().catchError((Object _) {});
    await process.stdin.close().catchError((Object _) {});
    final text = await output;
    expect(await process.exitCode, 0, reason: '$name\n$text\n${await errors}');
    return const LineSplitter().convert(text);
  }

  setUpAll(() async {
    dir = Directory.systemTemp.createTempSync('sing_core');
    checked = '${dir.path}/checked';
    threaded = '${dir.path}/threaded';
    await Future.wait([
      compile(checked, ['-fsanitize=address,undefined', '-fno-sanitize-recover=all']),
      compile(threaded, ['-fsanitize=thread']),
    ]);
  });
  tearDownAll(() => dir.deleteSync(recursive: true));

  test('should_matchConstants_when_comparedWithShared', () async {
    final c = golden['constants'] as Map<String, dynamic>;
    expect(await run(checked, 'constants'),
        ['${c['availabilityRampMs']} ${c['sliderRampMs']} ${c['cutInGlideMs']} ${c['cutOutGlideMs']}']);
  });

  test('should_matchCurves_when_replayingGolden', () async {
    final input = StringBuffer();
    final want = <double>[];
    for (final curve in (golden['curves'] as Map<String, dynamic>).entries) {
      for (final point in (curve.value as List<dynamic>).cast<List<dynamic>>()) {
        input.writeln('${curve.key} ${point[0]}');
        want.add((point[1] as num).toDouble());
      }
    }
    final got = await run(checked, 'replay-curves', '$input');
    expect(got.length, want.length);
    for (var i = 0; i < want.length; i++) {
      expect(double.parse(got[i]), closeTo(want[i], 2e-6), reason: 'point $i');
    }
  });

  for (final entry in (golden['live'] as List<dynamic>).cast<Map<String, dynamic>>()) {
    test('should_matchLiveMix_when_replaying: ${entry['name']}', () async {
      final frames = entry['frames'] as int;
      final events = entry['events'] as Map<String, dynamic>;
      final mix = (entry['mix'] as List<dynamic>).cast<num>();
      final vocal = (entry['vocal'] as List<dynamic>).cast<num>();
      final input = StringBuffer('${golden['liveRate']} ${entry['initialGain']} $frames\n');
      for (var n = 0; n < frames; n++) {
        final e = events['$n'] as Map<String, dynamic>?;
        input.writeln([
          switch (e?['op']) {
            null => '-',
            'cutIn' => 'cutIn ${e!['target']}',
            'ramp' => 'ramp ${e!['target']} ${e['ms']} ${e['curve']}',
            'set' => 'set ${e!['gain']}',
            final op => fail('unknown event $op'),
          },
          for (final flag in ['want', 'inVocal', 'inSong']) (entry[flag] as String)[n],
          mix[2 * n], mix[2 * n + 1], vocal[2 * n], vocal[2 * n + 1], //
        ].join(' '));
      }
      final got = await run(checked, 'replay-live', '$input');
      expect(got.length, frames);
      double at(String key, int i) => ((entry[key] as List<dynamic>)[i] as num).toDouble();
      for (var n = 0; n < frames; n++) {
        final values = got[n].split(' ').map(double.parse).toList();
        final want = [at('gain', n), at('availability', n), at('out', 2 * n), at('out', 2 * n + 1)];
        for (var k = 0; k < 4; k++) {
          expect(values[k], closeTo(want[k], 2e-6), reason: 'frame $n, value $k');
        }
      }
    });
  }

  for (final name in _cases()) {
    test('should_hold_when_running: $name', () async {
      if (name != 'threads together') await run(checked, name);
      if (name == 'threads together' || name.startsWith('http')) await run(threaded, name);
    });
  }
}

/// The cases sing_core_test.cpp lists, except those that take input.
List<String> _cases() => RegExp(r'^    \{"([^"]+)", \w+\},$', multiLine: true)
    .allMatches(File('test/sing/sing_core_test.cpp').readAsStringSync())
    .map((m) => m[1]!)
    .where((name) => !name.startsWith('replay-') && name != 'constants')
    .toList();

String? _compiler() {
  for (final name in ['c++', 'clang++', 'g++']) {
    try {
      if (Process.runSync(name, ['--version']).exitCode == 0) return name;
    } on ProcessException {
      // Not here.
    }
  }
  return null;
}
