// The widgets redesign on HarmonyOS (11-23, owner's 11-29 rules): Continue playing's hero, the Memories
// card's day pick (the same rule as iOS WidgetMemoryPick), its excerpt and its
// colours, and the new card actions (pause / play, next).
import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/cards/memory_card.dart';
import 'package:yoin/cards/play_card.dart';
import 'package:yoin/data/activity/activity.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/memories/palette/memory_palette.dart';
import 'package:yoin/platform/cards/cards_channel.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/playback_context.dart';

final _albumId = MediaId('subsonic', 'al-1');
Track _track(String id, String title) =>
    Track(id: MediaId('subsonic', id), title: title, album: 'Titanic Rising', artist: 'Weyes Blood', albumId: _albumId);

NowPlayingState _state({bool playing = false, int index = 1, int nextIndex = 2}) => NowPlayingState(
  queue: [_track('t1', 'A Lot’s Gonna Change'), _track('t2', 'Andromeda'), _track('t3', 'Everyday')],
  index: index,
  playWhenReady: playing,
  isPlaying: playing,
  nextIndex: nextIndex,
  context: AlbumPlaybackContext(albumId: _albumId, name: 'Titanic Rising', artist: 'Weyes Blood'),
);

ActivityEvent _played(String id, String title) => ActivityEvent(
  entityType: ActivityEntityType.album,
  actionType: ActivityActionType.played,
  entityId: id,
  title: title,
  subtitle: 'Clairo',
  timestampMs: 1,
);

void main() {
  group('Jump Back In hero', () {
    test('should_showTheSongWithNext_when_playing', () {
      final hero = selectJumpHero(_state(playing: true), const [], playedThisSession: true)!;
      expect(hero.state, 'playing');
      expect(hero.title, 'Andromeda');
      expect(hero.subtitle, 'Titanic Rising · Weyes Blood');
      expect(hero.canSkip, isTrue);
      expect(hero.id, _albumId.toString());
    });

    test('should_showPaused_when_pausedAfterPlayingThisSession', () {
      final hero = selectJumpHero(_state(), const [], playedThisSession: true)!;
      expect(hero.state, 'paused');
    });

    test('should_resumeWhereItStopped_when_theRestoredQueueIsIdle', () {
      final hero = selectJumpHero(_state(), const [], playedThisSession: false)!;
      expect(hero.state, 'resume');
      expect(hero.title, 'Andromeda');
      expect(hero.from, 'Titanic Rising');
      expect(hero.entity, 'album');
    });

    test('should_fallBackToTheNewestPlay_when_nothingIsQueued', () {
      final hero = selectJumpHero(NowPlayingState.idle, [_played('al-9', 'Charm')], playedThisSession: false)!;
      expect(hero.state, 'resume');
      expect(hero.title, 'Charm');
      expect(hero.from, isNull);
      expect(selectJumpHero(NowPlayingState.idle, const [], playedThisSession: false), isNull);
    });
  });

  group('Memories card', () {
    test('should_pickOneMemoryADay_andMoveOn_when_shuffled', () {
      expect(memoryCardIndex(count: 4, day: 20000, offset: 0), 0);
      expect(memoryCardIndex(count: 4, day: 20001, offset: 0), 1);
      expect(memoryCardIndex(count: 4, day: 20000, offset: 1), 1);
      expect(memoryCardIndex(count: 4, day: 20000, offset: -1), 3);
      expect(memoryCardIndex(count: 0, day: 20000, offset: 3), 0);
    });

    test('should_excerptWholeSentencesOnly', () {
      expect(memoryCardExcerpt('吉他像一层雾。人声在雾里说话。第三句很长很长很长很长很长很长很长很长很长很长很长很长。', maxChars: 20), '吉他像一层雾。人声在雾里说话。');
      expect(memoryCardExcerpt('It scored 8.5 overall. Second one.', maxChars: 25), 'It scored 8.5 overall.');
      expect(memoryCardExcerpt('One sentence that runs far too long for the card', maxChars: 20), isNull);
      expect(memoryCardExcerpt('  '), isNull);
      expect(memoryCardExcerpt('First line.\nSecond paragraph.'), 'First line.');
    });

    test('should_useTheAlbumsColours_lightAndDark', () {
      const p = MemoryPalette(
        base: Color(0xFF2B4974),
        accent: Color(0xFFB9C7DC),
        deep: Color(0xFF101C2D),
        soft: Color(0xFFD5DBE4),
      );
      final light = memoryCardTone(p, dark: false);
      final dark = memoryCardTone(p, dark: true);
      expect(light.bg, '#FFD5DBE4');
      expect(dark.ink, '#FFD5DBE4');
      expect(light.chip, '#FFB9C7DC');
      expect(light.bg, isNot(dark.bg));
    });
  });

  test('should_parseToggleAndNext_when_aKeyIsPressed', () {
    expect(CardAction.fromMap({'kind': 'toggle', 'entity': 'album', 'id': 'subsonic:al-1'}), isA<CardToggle>());
    expect(CardAction.fromMap({'kind': 'toggle'}), isA<CardToggle>());
    expect(CardAction.fromMap({'kind': 'next'}), isA<CardNext>());
  });
}
