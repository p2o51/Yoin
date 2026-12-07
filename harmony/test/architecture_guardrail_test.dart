import 'dart:io';
import 'package:flutter_test/flutter_test.dart';

/// Mechanically enforces HarmonyOS architectural boundaries that previously lived
/// as prose in `harmony/AGENTS.md` and `harmony/docs/windows.md`.
void main() {
  final libDir = Directory('lib');

  List<File> dartFilesUnder(Directory dir) => dir
      .listSync(recursive: true)
      .whereType<File>()
      .where((f) => f.path.endsWith('.dart'))
      .toList()
    ..sort((a, b) => a.path.compareTo(b.path));

  String stripLineComment(String line) {
    final trimmed = line.trimLeft();
    if (trimmed.startsWith('//')) return '';
    final idx = line.indexOf('//');
    return idx >= 0 ? line.substring(0, idx) : line;
  }

  test('should_useYoinSymbolsOnly_when_scanningHarmonyLib', () {
    final violations = <String>[];
    final pattern = RegExp(r'\b(?:Icons|CupertinoIcons)\.\w+');
    for (final file in dartFilesUnder(libDir)) {
      final lines = file.readAsLinesSync();
      for (var i = 0; i < lines.length; i++) {
        final code = stripLineComment(lines[i]);
        if (pattern.hasMatch(code)) {
          violations.add('${file.path}:${i + 1}: ${lines[i].trim()}');
        }
      }
    }
    expect(violations, isEmpty, reason: violations.join('\n'));
  });

  test('should_restrictPlatformChannelsAndPopScope_when_scanningFeatureCode', () {
    final violations = <String>[];
    final channelPattern = RegExp(r'\b(?:MethodChannel|EventChannel)\b');
    final popPattern = RegExp(r'\b(?:PopScope|WillPopScope)\b');

    for (final file in dartFilesUnder(libDir)) {
      final rel = file.path.replaceAll('\\', '/');
      final lines = file.readAsLinesSync();
      for (var i = 0; i < lines.length; i++) {
        final code = stripLineComment(lines[i]);
        if (!rel.startsWith('lib/platform/') && channelPattern.hasMatch(code)) {
          violations.add('$rel:${i + 1}: platform channels belong in lib/platform/ only');
        }
        if (rel != 'lib/shell/chrome_back.dart' && popPattern.hasMatch(code)) {
          violations.add('$rel:${i + 1}: use ChromeBackEntry instead of raw PopScope/WillPopScope');
        }
      }
    }
    expect(violations, isEmpty, reason: violations.join('\n'));
  });

  test('should_keepNeutralModelsProviderAgnostic_when_scanningDataModel', () {
    final modelDir = Directory('lib/data/model');
    if (!modelDir.existsSync()) return;
    final violations = <String>[];
    final dtoImport = RegExp(r'''^\s*import\s+['"].*(?:subsonic|spotify|applemusic).*['"]''');
    for (final file in dartFilesUnder(modelDir)) {
      final lines = file.readAsLinesSync();
      for (var i = 0; i < lines.length; i++) {
        if (dtoImport.hasMatch(lines[i])) {
          violations.add('${file.path}:${i + 1}: ${lines[i].trim()}');
        }
      }
    }
    expect(violations, isEmpty, reason: violations.join('\n'));
  });
}
