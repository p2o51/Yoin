import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/cards/memory_card.dart';
import 'package:yoin/data/memory/album_memory_candidate.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/platform/cards/cards_channel.dart';

AlbumMemoryCandidate _memory(String id, {int? heardAt, int? lastPlayedAt, double? album, double? songs}) =>
    AlbumMemoryCandidate(
      profileId: 'p1',
      albumId: MediaId.subsonic(id),
      albumName: 'Album $id',
      artistName: 'Artist',
      totalTracks: 10,
      ratedTrackCount: 0,
      ratingCoverage: 0,
      albumRating: album,
      averageSongRating: songs,
      hasAlbumReview: false,
      noteCount: 0,
      lastPlayedAt: lastPlayedAt,
      isMemoryEligible: true,
      plays: heardAt == null
          ? null
          : AlbumPlays(albumId: MediaId.subsonic(id), playCount: 1, firstPlayedAt: heardAt, lastPlayedAt: heardAt),
    );

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  group('selectMemoryCandidates', () {
    test('should_keepThePoolsOrder_andListTheMostRecentlyHeardOnTheTimeline', () {
      final out = selectMemoryCandidates([
        _memory('strong', heardAt: 10),
        _memory('recent', heardAt: 30),
        _memory('visitedOnly', lastPlayedAt: 20),
      ]);
      expect(out.map((c) => c.albumId.rawId), ['strong', 'recent', 'visitedOnly']);
      // Android MemoryWidgetPool: the timeline is the most recently heard, newest first.
      expect(memoryTimeline(out), [1, 2, 0]);
    });

    test('should_listEachAlbumOnce_when_latestAlsoInRecall', () {
      final out = selectMemoryCandidates([_memory('a', heardAt: 1), _memory('a', heardAt: 1), _memory('b', heardAt: 2)]);
      expect(out.map((c) => c.albumId.rawId), ['a', 'b']);
    });

    test('should_stopAtTheLimit_when_poolIsLarge', () {
      final out = selectMemoryCandidates([for (var i = 0; i < 60; i++) _memory('a$i', heardAt: i)]);
      expect(out, hasLength(memoryCardLimit));
      expect(memoryCardLimit, 48);
      expect(memoryTimeline(out), hasLength(memoryTimelineLimit));
      expect(memoryTimeline(out).first, 47);
    });
  });

  group('wording', () {
    test('should_preferAlbumScore_when_bothScoresExist', () {
      expect(memoryCardScore(_memory('a', album: 8.5, songs: 6)), '8.5');
      expect(memoryCardScore(_memory('a', songs: 7)), '7.0');
      expect(memoryCardScore(_memory('a')), isNull);
    });
  });

  group('channel', () {
    test('should_parseMemoryTap_when_idIsASessionId', () {
      expect(CardAction.fromMap({'kind': 'memory', 'id': '42'}), isA<CardOpenMemory>().having((a) => a.sessionId, 'id', 42));
      expect(CardAction.fromMap({'kind': 'memory', 'id': 'x'}), isA<CardOpenMemory>().having((a) => a.sessionId, 'id', null));
      expect(CardAction.fromMap({'kind': 'memory'}), isNull);
    });

    test('should_sendWordedItems_when_publishMemory', () async {
      const channel = MethodChannel('yoin/cards');
      final calls = <MethodCall>[];
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, (call) async {
        calls.add(call);
        return null;
      });
      addTearDown(() => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, null));
      await const ChannelCardsHost().publishMemory([
        const MemoryCardItem(sessionId: 7, album: 'A', score: '8.0', lastPlayedAt: 1798016356017),
      ]);
      expect(calls.single.method, 'publishMemory');
      final item = ((calls.single.arguments as Map)['items'] as List).single as Map;
      expect(item['session'], '7');
      expect(item['artist'], '');
      expect(item['score'], '8.0');
      expect(item['lastPlayedAt'], '1798016356017', reason: 'the card words it, on the day it is drawn');
    });
  });

  test('should_haveEveryAgeWord_when_cardResourcesRead', () {
    const root = 'ohos/entry/src/main';
    final store = File('$root/ets/yoin/cards/CardStore.ets').readAsStringSync();
    for (final lang in ['base', 'en_US', 'zh_CN']) {
      List<String> names(String file, String key) => [
        for (final e in (jsonDecode(File('$root/resources/$lang/element/$file').readAsStringSync()) as Map)[key] as List)
          (e as Map)['name'] as String,
      ];
      expect(names('string.json', 'string'), contains('card_heard_today'), reason: lang);
      expect(names('plural.json', 'plural'), ['card_heard_days', 'card_heard_months', 'card_heard_years'], reason: lang);
    }
    for (final name in ['card_heard_today', 'card_heard_days', 'card_heard_months', 'card_heard_years']) {
      expect(store, contains("'$name'"));
    }
  });
}
