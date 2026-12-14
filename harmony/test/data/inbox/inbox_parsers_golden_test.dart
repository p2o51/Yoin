// Replays every vector of shared/src/commonTest/resources/golden/inbox-parsers.json against the Dart ports
// (lib/data/inbox/text_song_list.dart, navidrome_share.dart): the same answers as :shared's Kotlin parsers.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/navidrome_share.dart';
import 'package:yoin/data/inbox/text_song_list.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/inbox-parsers.json';

typedef _Json = Map<String, dynamic>;

Map<String, Object?>? _link(NavidromeShareLink? link) => link == null
    ? null
    : {
        'shareId': link.shareId,
        'base': link.base,
        'pageUrl': link.pageUrl,
        'host': link.host,
        'streamUrl': link.streamUrl('TOKEN'),
        'coverUrl': link.coverUrl('TOKEN'),
        'downloadUrl': link.downloadUrl,
      };

Map<String, Object?>? _info(NavidromeShareInfo? info) => info == null
    ? null
    : {
        'id': info.id,
        'description': info.description,
        'title': info.title,
        'imageUrl': info.imageUrl,
        'downloadable': info.downloadable,
        'oneAlbum': info.oneAlbum,
        'tracks': [
          for (final t in info.tracks)
            {'token': t.token, 'title': t.title, 'artist': t.artist, 'album': t.album, 'durationSec': t.durationSec},
        ],
      };

void main() {
  final root = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;

  List<_Json> vectors(String name) {
    final list = (root[name] as List).cast<_Json>();
    expect(list, isNotEmpty, reason: name);
    return list;
  }

  test('should_splitTextLikeKotlin_when_everyTextListVectorIsReplayed', () {
    for (final v in vectors('textLists')) {
      final input = v['input'] as String;
      final list = TextSongListParser.parse(input);
      final actual = {
        'input': input,
        'title': list.title,
        'markedLines': list.markedLines,
        'isList': list.isList,
        'songs': [
          for (final s in list.songs)
            {
              'title': s.title,
              'artist': s.artist,
              'line': s.line,
              'ambiguous': s.ambiguous,
              'swappedTitle': s.swapped().title,
              'swappedArtist': s.swapped().artist,
            },
        ],
      };
      expect(actual, v, reason: input);
    }
  });

  test('should_parseShareLinksLikeKotlin_when_everyLinkVectorIsReplayed', () {
    for (final v in vectors('shareLinks')) {
      final input = v['input'] as String;
      expect(_link(NavidromeShareParser.parse(input)), v['link'], reason: input);
    }
  });

  test('should_findShareAndLoginLinksLikeKotlin_when_everyTextIsReplayed', () {
    for (final v in vectors('shareFind')) {
      final input = v['input'] as String;
      expect(_link(NavidromeShareParser.findFirst(input)), v['findFirst'], reason: input);
      expect(NavidromeShareParser.findLoginLink(input), v['findLoginLink'], reason: input);
    }
  });

  test('should_readHostsLikeKotlin_when_everyHostVectorIsReplayed', () {
    for (final v in vectors('hosts')) {
      final input = v['input'] as String;
      expect(NavidromeShareParser.hostOf(input), v['host'], reason: input);
    }
  });

  test('should_decodeSharePagesLikeKotlin_when_everyPageIsReplayed', () {
    for (final v in vectors('sharePages')) {
      expect(_info(NavidromeSharePage.decode(v['html'] as String)), v['info'], reason: v['name'] as String);
    }
  });
}
