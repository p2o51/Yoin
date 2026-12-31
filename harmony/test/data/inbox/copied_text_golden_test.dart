// Replays every vector of shared/src/commonTest/resources/golden/copied-text.json against the Dart ports
// (lib/data/inbox/copied_text.dart, answer_text.dart, text_song_list.dart): the same answers as :shared's Kotlin.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/copied_text.dart';
import 'package:yoin/data/inbox/text_song_list.dart';
import 'package:yoin/data/openin/kotlin_text.dart';
import 'package:yoin/data/openin/music_link.dart';

List<Object?>? _song(TextSong? s) => s == null ? null : [s.title, s.artist, s.line, s.ambiguous];

void main() {
  final golden =
      jsonDecode(File('../shared/src/commonTest/resources/golden/copied-text.json').readAsStringSync())
          as Map<String, Object?>;
  List<Map<String, Object?>> section(String name) => (golden[name]! as List).cast<Map<String, Object?>>();
  final rules = {
    'Auto': TextSongRule.auto,
    'TitleFirst': TextSongRule.titleFirst,
    'ArtistFirst': TextSongRule.artistFirst,
    'WholeLine': TextSongRule.wholeLine,
  };

  test('a copied text is what the Kotlin takes it for, and splits the same by every rule', () {
    final texts = section('texts');
    expect(texts.length, greaterThan(50));
    for (final v in texts) {
      final input = v['input']! as String;
      final read = CopiedTextReader.read(input);
      expect(read.kind.name, (v['kind']! as String).toLowerCase(), reason: input);
      expect(read.name, v['name'], reason: input);
      expect(read.list.songs, hasLength(v['songs']! as int), reason: input);
      expect(
        [
          for (final l in read.links) {'url': l.url, 'host': l.host, 'key': l.key, 'isSong': l.isSong},
        ],
        v['links'],
        reason: input,
      );
      for (final MapEntry(:key, value: answer) in (v['rules']! as Map<String, Object?>).entries) {
        final list = CopiedTextReader.split(input, rules[key]!);
        expect(
          {
            'title': list.title,
            'markedLines': list.markedLines,
            'isList': list.isList,
            'lines': [
              for (final l in list.lines) [l.text, _song(l.song)],
            ],
          },
          answer,
          reason: '$key: $input',
        );
        expect([for (final l in list.lines) ?l.song], list.songs);
      }
    }
  });

  test('two lines joined and one line on its own read the same by every rule', () {
    for (final v in section('joined')) {
      for (final MapEntry(:key, :value) in (v['rules']! as Map<String, Object?>).entries) {
        final song = CopiedTextReader.join(v['first']! as String, v['second']! as String, rules[key]!);
        expect(_song(song), value, reason: '$key: $v');
      }
    }
    for (final v in section('lines')) {
      for (final MapEntry(:key, :value) in (v['rules']! as Map<String, Object?>).entries) {
        expect(_song(CopiedTextReader.line(v['input']! as String, rules[key]!)), value, reason: '$key: $v');
      }
    }
  });

  test('a hundred lines are a hundred songs, and at most 500 are read', () {
    String lines(int n) => [for (var i = 1; i <= n; i++) '$i. Song number $i / Band ${i % 7}'].join('\n');
    expect(CopiedTextReader.read(lines(100)).list.songs, hasLength(100));
    final long = CopiedTextReader.read(lines(620)).list;
    expect(long.songs, hasLength(500));
    expect(long.lines, hasLength(620));
    expect(long.lines.last.song, isNull);
  });

  test('every link of a text in its order, the same item once', () {
    const album = 'https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL';
    const track = 'https://open.spotify.com/track/7k8L9m0N1o2P3q4R5s6T7u';
    final links = MusicLinkParser.findAll('$track and $album?si=1, then $album?si=2 and $track');
    expect([for (final l in links) l.kind], [MusicLinkKind.track, MusicLinkKind.album]);
    expect(MusicLinkParser.findAll('  '), isEmpty);
  });

  test("a Kotlin pattern keeps Java's whitespace and word boundary", () {
    expect(ktRegExp(r'a\sb').hasMatch('a\u3000b'), isFalse);
    expect(ktRegExp(r'[^\s]').hasMatch('\u3000'), isTrue);
    expect(ktRegExp(r'(?i)\bWWW').hasMatch('听www'), isFalse);
    expect(ktRegExp(r'[a]](x)').hasMatch('a](x)'.replaceAll('(x)', 'x')), isTrue);
  });
}
