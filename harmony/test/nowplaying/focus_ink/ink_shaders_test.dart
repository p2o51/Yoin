import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_shaders.dart';

const _sizes = {'float': 1, 'vec2': 2, 'vec3': 3, 'vec4': 4};

/// A shader's floats and samplers, read off its own declarations.
({Map<String, (int, int)> floats, int count, List<String> samplers}) _declared(String name) {
  final floats = <String, (int, int)>{};
  final samplers = <String>[];
  var at = 0;
  final line = RegExp(r'^\s*uniform\s+(\w+)\s+(\w+)\s*(?:\[\s*(\d+)\s*\])?\s*;', multiLine: true);
  final source = File('shaders/focus_$name.frag').readAsStringSync();
  final all = line.allMatches(source).toList();
  expect(all.length, RegExp(r'^\s*uniform\s', multiLine: true).allMatches(source).length, reason: 'a declaration this test can\'t read');
  for (final m in all) {
    if (m[1] == 'sampler2D') {
      samplers.add(m[2]!);
    } else {
      final length = _sizes[m[1]]! * int.parse(m[3] ?? '1');
      floats[m[2]!] = (at, length);
      at += length;
    }
  }
  return (floats: floats, count: at, samplers: samplers);
}

void main() {
  test('the uniform tables are the shaders\' own declarations', () {
    void check(String name, Map<String, InkSlot> slots, int floats, List<Enum> samplers) {
      final d = _declared(name);
      expect({for (final e in slots.entries) e.key: (e.value.at, e.value.length)}, d.floats, reason: name);
      expect(floats, d.count, reason: name);
      expect([for (final s in samplers) s.name], d.samplers, reason: name);
    }

    check('pool', PoolSlots.all, PoolSlots.floats, PoolSampler.values);
    check('base', BaseSlots.all, BaseSlots.floats, BaseSampler.values);
    check('cover', CoverSlots.all, CoverSlots.floats, CoverSampler.values);
    check('line', LineSlots.all, LineSlots.floats, LineSampler.values);
  });

  test('a line\'s own slots stand together at the end of its table', () {
    final own = {'uBox', 'uQuad', 'uUvR', 'uUvB', 'uLA4', 'uLB4', 'uLC4'};
    for (final e in LineSlots.all.entries) {
      expect(e.value.at >= LineSlots.uBox.at, own.contains(e.key), reason: e.key);
    }
    expect(LineSlots.uLC4.at + LineSlots.uLC4.length, LineSlots.floats);
  });

  test('programs load once, and are ready', () async {
    final programs = InkPrograms();
    expect(programs.state.value, InkProgramsState.idle);
    final first = programs.load();
    expect(programs.state.value, InkProgramsState.loading);
    final set = await first;
    expect(set, isNotNull);
    expect(programs.state.value, InkProgramsState.ready);
    expect(await programs.load(), same(set));
    expect(programs.programs, same(set));
  });

  test('a load or a first draw that fails leaves the ink unavailable, for good', () async {
    var loads = 0;
    final broken = InkPrograms(loader: () async {
      loads++;
      throw StateError('no such shader');
    });
    expect(await broken.load(), isNull);
    expect(broken.state.value, InkProgramsState.unavailable);
    expect(await broken.load(), isNull);
    expect(loads, 1);

    final undrawable = InkPrograms(warmUp: (_) async => throw StateError('no pipeline'));
    expect(await undrawable.load(), isNull);
    expect(undrawable.state.value, InkProgramsState.unavailable);
    expect(undrawable.programs, isNull);
  });
}
