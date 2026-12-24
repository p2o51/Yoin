// Sing on the playback engine: the real ArkTS (ohos/entry/src/main/ets/yoin/playback and .../sing) runs in node on
// simulated players with a clock of their own (test/sing/ark). Every case says what the listener hears, moment by
// moment. Skipped where there is no node that can run it (22.15 or later).
@Timeout(Duration(minutes: 2))
library;

import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

const _cases = 'test/sing/ark/sing_session_test.mjs';

void main() {
  if (!_nodeCan()) {
    test('sing session', () {}, skip: 'no node here that runs it');
    return;
  }
  final listed = Process.runSync('node', ['--no-warnings', _cases, '--list'], stdoutEncoding: utf8);
  final names = const LineSplitter().convert('${listed.stdout}').where((l) => l.isNotEmpty).toList();
  test('should_listCases_when_asked', () => expect(names, isNotEmpty, reason: '${listed.stderr}'));
  for (final name in names) {
    test('should_hold_when_running: $name', () async {
      final result = await Process.run('node', ['--no-warnings', _cases, name], stderrEncoding: utf8);
      expect(result.exitCode, 0, reason: '${result.stdout}\n${result.stderr}');
    });
  }
}

bool _nodeCan() {
  const asks = "const m=require('module');process.exit(m.registerHooks&&m.stripTypeScriptTypes?0:1)";
  try {
    return Process.runSync('node', ['--no-warnings', '-e', asks]).exitCode == 0;
  } on ProcessException {
    return false;
  }
}
