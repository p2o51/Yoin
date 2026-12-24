import 'dart:typed_data';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/cards/memory_card.dart';
import 'package:yoin/cards/play_card.dart';
import 'package:yoin/data/activity/activity.dart';
import 'package:yoin/platform/cards/cards_channel.dart';

import '../support/fake_music_source.dart';

ActivityEvent _event(ActivityEntityType type, String id, int ts, {ActivityActionType action = ActivityActionType.played}) =>
    ActivityEvent(entityType: type, actionType: action, entityId: id, title: 'T $id', timestampMs: ts);

void main() {
  group('selectPlayEvents', () {
    test('should_keepOnlyPlayedAlbumsAndPlaylists_when_logHasVisitsSongsAndArtists', () {
      final out = selectPlayEvents([
        _event(ActivityEntityType.album, 'a1', 10),
        _event(ActivityEntityType.album, 'a2', 20, action: ActivityActionType.visited),
        _event(ActivityEntityType.song, 's1', 30),
        _event(ActivityEntityType.artist, 'r1', 40),
        _event(ActivityEntityType.playlist, 'p1', 50),
      ]);
      expect(out.map((e) => e.entityId), ['p1', 'a1']);
    });

    test('should_orderNewestFirst_when_eventsArriveOutOfOrder', () {
      final out = selectPlayEvents([
        _event(ActivityEntityType.album, 'old', 1),
        _event(ActivityEntityType.album, 'new', 3),
        _event(ActivityEntityType.album, 'mid', 2),
      ]);
      expect(out.map((e) => e.entityId), ['new', 'mid', 'old']);
    });

    test('should_listEachEntityOnce_when_itWasPlayedTwice', () {
      final out = selectPlayEvents([
        _event(ActivityEntityType.album, 'a1', 1),
        _event(ActivityEntityType.album, 'a1', 5),
        _event(ActivityEntityType.playlist, 'a1', 3),
      ]);
      expect(out.map((e) => '${e.entityType.name}:${e.entityId}:${e.timestampMs}'), ['album:a1:5', 'playlist:a1:3']);
    });

    test('should_stopAtTheLimit_when_moreItemsWerePlayed', () {
      final out = selectPlayEvents([for (var i = 0; i < 10; i++) _event(ActivityEntityType.album, 'a$i', i)]);
      expect(out, hasLength(playCardLimit));
      expect(out.first.entityId, 'a9');
    });
  });

  group('CardAction.fromMap', () {
    test('should_parseOpenAndPlay_when_entityAndIdArePresent', () {
      final open = CardAction.fromMap({'kind': 'open', 'entity': 'album', 'id': 'subsonic:al-1'});
      final play = CardAction.fromMap({'kind': 'play', 'entity': 'playlist', 'id': 'subsonic:pl-1'});
      expect(open, isA<CardOpen>().having((a) => a.id, 'id', 'subsonic:al-1'));
      expect(play, isA<CardPlay>().having((a) => a.entity, 'entity', 'playlist'));
    });

    test('should_returnNull_when_kindIsUnknownOrIdMissing', () {
      expect(CardAction.fromMap({'kind': 'open', 'entity': 'album'}), isNull);
      expect(CardAction.fromMap({'kind': 'shuffle'}), isNull);
      expect(CardAction.fromMap({'kind': 'app'}), isA<CardOpenApp>());
    });
  });

  group('the letter cover (Android LetterCover)', () {
    ActivityEvent played(ActivityEntityType type, String title, int ts) => ActivityEvent(
      entityType: type,
      actionType: ActivityActionType.played,
      entityId: 'e$ts',
      title: title,
      timestampMs: ts,
    );

    test('should_sendThePlaylistsLetterAndTone_when_theCardIsPublished', () async {
      final host = _ItemsHost();
      final container = ProviderContainer(
        overrides: [
          cardsHostProvider.overrideWithValue(host),
          activeSourceProvider.overrideWith((ref) async => FakeMusicSource()),
          activityLogProvider.overrideWith(
            (ref) async => _FixedLog([
              played(ActivityEntityType.playlist, 'Road trip', 4),
              played(ActivityEntityType.playlist, '「夜路」', 3),
              played(ActivityEntityType.playlist, '!!!', 2),
              played(ActivityEntityType.album, 'Road album', 1),
            ]),
          ),
          memoryCardPublisherProvider.overrideWith((ref) => MemoryCardPublisher(ref, host)),
          playCardPublisherProvider.overrideWith((ref) {
            final publisher = PlayCardPublisher(ref, host, glyphs: () async => const {});
            publisher.start();
            ref.onDispose(publisher.dispose);
            return publisher;
          }),
        ],
      );
      addTearDown(container.dispose);
      container.read(playCardPublisherProvider);
      await Future<void>.delayed(const Duration(milliseconds: 1200));

      final sent = [for (final item in host.items) item.toMap()];
      expect(
        [for (final m in sent) (m['title'], m['letter'], m['tone'])],
        [
          ('Road trip', 'R', 1 + 'r'.codeUnitAt(0) % 3),
          ('「夜路」', '夜', 1 + '夜'.codeUnitAt(0) % 3),
          ('!!!', '', 0), // no letter: the playlist symbol on the neutral tone
          ('Road album', '', -1), // an album keeps the plain placeholder
        ],
      );
    });
  });
}

final class _FixedLog implements ActivityLog {
  _FixedLog(this.events);
  final List<ActivityEvent> events;

  @override
  Future<List<ActivityEvent>> recent({int limit = ActivityLog.cap}) async => events;

  @override
  Stream<List<ActivityEvent>> watchRecent({int limit = ActivityLog.cap}) => Stream.value(events);

  @override
  Future<void> record(ActivityEvent event) async {}

  @override
  Future<void> forget(ActivityEntityType entityType, String entityId) async {}

  @override
  Future<void> retitle(ActivityEntityType entityType, String entityId, String title) async {}
}

final class _ItemsHost implements CardsHost {
  List<PlayCardItem> items = const [];

  @override
  Future<void> listen(void Function(CardAction action) handler) async {}

  @override
  Future<void> openDetail(String entity, String id) async {}

  @override
  Future<void> publishMemory(List<MemoryCardItem> items) async {}

  @override
  Future<void> publishPlay(List<PlayCardItem> items, {PlayCardHero? hero, required Map<String, Uint8List> glyphs}) async {
    this.items = items;
  }
}
