// HarmonyOS service cards matching the shipped Android widgets (0.6.4): the resume point
// (WidgetResume.kt), the Memories daily order with a per-card Shuffle offset (MemoryWidgetPick.kt, Kotlin's
// seeded shuffle), whole-sentence excerpts that fit each size (MemoryCard.excerptFor), Apple Music album names
// without " - Single" / " - EP" (albumDisplayName), and the card redrawing on pause.

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/cards/memory_card.dart';
import 'package:yoin/cards/play_card.dart';
import 'package:yoin/cards/widget_resume.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/platform/cards/cards_channel.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/playback_context.dart';
import 'package:yoin/playback/playback_controller.dart';

import '../support/fake_music_source.dart';

Track _t(String id, {int? seconds, String album = 'Titanic Rising', String provider = 'subsonic'}) => Track(
  id: MediaId(provider, id),
  title: 'Song $id',
  artist: 'Weyes Blood',
  album: album,
  albumId: MediaId(provider, 'al-1'),
  durationSec: seconds,
);

({String trackId, int trackIndex, int positionMs, int durationMs}) _point(
  String id, {
  int index = 0,
  int positionMs = 0,
  int durationMs = 0,
}) => (trackId: MediaId('subsonic', id).toString(), trackIndex: index, positionMs: positionMs, durationMs: durationMs);

SongNote _note(String text, {int at = 1000, String title = 'Song'}) => SongNote(
  id: 'n$at',
  trackId: MediaId.subsonic('t$at'),
  albumId: MediaId.subsonic('al-1'),
  content: text,
  createdAt: at,
  updatedAt: at,
  title: title,
  artist: 'A',
);

void main() {
  group('widgetResumeStart (Android WidgetResume.kt)', () {
    final tracks = [_t('a', seconds: 200), _t('b', seconds: 180), _t('c', seconds: 240)];

    test('should_resumeTheSongAtItsSecond_when_foundById', () {
      expect(widgetResumeStart(_point('b', index: 0, positionMs: 61000), tracks), (index: 1, positionMs: 61000));
    });

    test('should_startTheNextSong_when_stoppedWithinFiveSecondsOfTheEnd', () {
      expect(widgetResumeStart(_point('b', index: 1, positionMs: 176000), tracks), (index: 2, positionMs: 0));
      expect(widgetResumeStart(_point('b', index: 1, positionMs: 174000), tracks), (index: 1, positionMs: 174000));
    });

    test('should_startTheLastSongFromItsTop_when_itHadEnded', () {
      expect(widgetResumeStart(_point('c', index: 2, positionMs: 239000), tracks), (index: 2, positionMs: 0));
    });

    test('should_fallBackToTheSavedPlaceFromTheTop_when_theSongIsGone', () {
      expect(widgetResumeStart(_point('gone', index: 1, positionMs: 50000), tracks), (index: 1, positionMs: 0));
      expect(widgetResumeStart(_point('gone', index: 9, positionMs: 50000), tracks), (index: 2, positionMs: 0));
    });

    test('should_useTheSavedDuration_when_theSongHasNone', () {
      final noLength = [_t('a'), _t('b')];
      expect(widgetResumeStart(_point('a', positionMs: 98000, durationMs: 100000), noLength), (index: 1, positionMs: 0));
      expect(widgetResumeStart(_point('a', positionMs: 98000), noLength), (index: 0, positionMs: 98000));
    });

    test('should_returnNull_when_thereIsNothingToPlay', () {
      expect(widgetResumeStart(_point('a'), const []), isNull);
    });
  });

  group('WidgetResumePoint', () {
    final albumId = MediaId.subsonic('al-1');
    final state = NowPlayingState(
      queue: [_t('a', seconds: 200), _t('b', seconds: 180)],
      index: 1,
      positionMs: 42000,
      context: AlbumPlaybackContext(albumId: albumId, name: 'Titanic Rising', artist: 'Weyes Blood'),
    );

    test('should_keepTheSongPlaceSecondAndContext_andRoundTrip', () {
      final p = WidgetResumePoint.of(state, 5)!;
      expect(p.trackId, 'subsonic:b');
      expect(p.trackIndex, 1);
      expect(p.positionMs, 42000);
      expect(p.durationMs, 180000);
      expect(p.target?.entity, 'album');
      expect(p.target?.id, albumId.toString());
      final back = WidgetResumePoint.fromJson(p.toJson())!;
      expect(back.toJson(), p.toJson());
      expect(widgetResumeStartOf(back, state.queue), (index: 1, positionMs: 42000));
    });

    test('should_resumeTheSongsAlbum_when_itPlayedFromStarredSongs', () {
      final p = WidgetResumePoint.of(
        NowPlayingState(queue: [_t('a')], index: 0, context: const FavoritesPlaybackContext()),
        0,
      )!;
      expect(p.target?.entity, 'album');
      expect(p.target?.id, 'subsonic:al-1');
    });

    test('should_nameAppleMusicAlbumsWithoutTheirKindSuffix', () {
      final single = NowPlayingState(
        queue: [_t('1', album: 'Saturn - Single', provider: 'applemusic')],
        index: 0,
        context: AlbumPlaybackContext(albumId: MediaId('applemusic', '9'), name: 'Saturn - Single'),
      );
      expect(WidgetResumePoint.of(single, 0)!.displayTitle, 'Saturn');
      expect(cardAlbumName('Shirt - EP', 'applemusic'), 'Shirt');
      expect(cardAlbumName('Shirt - EP', 'subsonic'), 'Shirt - EP');
    });
  });

  group('Continue playing hero', () {
    test('should_resumeAtTheSavedSong_when_theQueueIsGone', () {
      final point = WidgetResumePoint(
        provider: 'applemusic',
        context: 'album',
        contextId: 'applemusic:9',
        contextName: 'Saturn - Single',
        trackId: 'applemusic:1',
        trackTitle: 'Saturn',
        albumName: 'Saturn - Single',
        positionMs: 30000,
      );
      final hero = selectJumpHero(NowPlayingState.idle, const [], playedThisSession: false, resume: point)!;
      expect(hero.state, 'resume');
      expect(hero.title, 'Saturn');
      expect(hero.from, 'Saturn');
      expect(hero.id, 'applemusic:9');
    });

    test('should_dropTheSingleSuffix_inThePlayingAlbumLine', () {
      final s = NowPlayingState(
        queue: [_t('1', album: 'girl, get up. - Single', provider: 'applemusic')],
        index: 0,
        playWhenReady: true,
        isPlaying: true,
      );
      expect(selectJumpHero(s, const [], playedThisSession: true)!.subtitle, 'girl, get up. · Weyes Blood');
    });
  });

  group('startCardPlay with a resume point', () {
    test('should_playTheSavedSongAtItsSecond_when_theCardResumes', () async {
      final album = Album(id: MediaId.subsonic('al-1'), name: 'A', tracks: [_t('a', seconds: 200), _t('b', seconds: 180)]);
      final source = _AlbumSource(album);
      final point = WidgetResumePoint(
        provider: 'subsonic',
        context: 'album',
        contextId: 'subsonic:al-1',
        trackId: 'subsonic:b',
        trackIndex: 1,
        positionMs: 61000,
      );
      final at = <(int, int)>[];
      final started = await startCardPlay(
        entity: 'album',
        id: MediaId.subsonic('al-1'),
        activeSource: () async => source,
        play: (_, _) async => fail('should resume at the saved song'),
        resume: point,
        playAt: (tracks, context, index, positionMs) async => at.add((index, positionMs)),
        awaitState: (test, _) async => NowPlayingState(
          queue: album.tracks,
          index: 1,
          isPlaying: true,
          context: AlbumPlaybackContext(albumId: album.id, name: 'A'),
        ),
        sourceTimeout: const Duration(milliseconds: 50),
      );
      expect(started, isTrue);
      expect(at, [(1, 61000)]);
    });
  });

  group('Memories daily order (Android MemoryWidgetPick)', () {
    test('should_matchKotlinsSeededShuffle', () {
      List<int> order(int n) => kotlinShuffled([for (var i = 0; i < n; i++) i], memoryOrderSeed);
      expect(order(1), [0]);
      expect(order(2), [0, 1]);
      expect(order(3), [2, 1, 0]);
      expect(order(5), [3, 1, 0, 2, 4]);
      expect(order(8), [6, 0, 7, 4, 2, 3, 1, 5]);
      expect(order(13), [11, 9, 5, 0, 7, 1, 4, 10, 3, 2, 8, 6, 12]);
      expect(order(48), [
        7, 30, 34, 46, 6, 45, 22, 39, 11, 33, 13, 32, 4, 2, 8, 27, 40, 38, 20, 16, 43, 42, 37, 35, //
        41, 26, 31, 19, 23, 9, 47, 3, 10, 15, 1, 44, 24, 18, 21, 28, 14, 25, 17, 5, 12, 29, 36, 0,
      ]);
    });

    test('should_orderByKeyFirst_soAPlayDoesntMoveTheDaysMemory', () {
      final a = memoryDailyOrder(['c', 'a', 'b'], (s) => s);
      final b = memoryDailyOrder(['b', 'c', 'a'], (s) => s);
      expect(a, b);
      expect(a, ['c', 'b', 'a']); // sorted a, b, c then Kotlin's order for 3: 2, 1, 0
    });

    test('should_moveOnADay_andShuffleOnlyThisCardsOffset', () {
      expect(memoryCardIndex(count: 5, day: 20000, offset: 0), 0);
      expect(memoryCardIndex(count: 5, day: 20001, offset: 0), 1);
      expect(memoryCardIndex(count: 5, day: 20000, offset: 1), 1);
      final offset = memoryCardOffsetFor(target: 3, count: 5, day: 20000);
      expect(memoryCardIndex(count: 5, day: 20000, offset: offset), 3);
      expect(memoryCardOffsetFor(target: 1, count: 0, day: 20000), 0);
    });
  });

  group('excerpts (whole sentences, never an ellipsis)', () {
    test('should_offerTwoSentencesThenOne_fromTheReview', () {
      final c = memoryExcerptCandidates(
        review: '吉他像一层雾。人声在雾里说话。第三句。\n第二段。',
        notes: const [],
        nowMs: 0,
      );
      expect(c.first, '吉他像一层雾。人声在雾里说话。');
      expect(c, contains('吉他像一层雾。'));
      expect(c.every((e) => !e.contains('…') && !e.contains('...')), isTrue);
    });

    test('should_fallBackToNotes_when_thereIsNoReview', () {
      final c = memoryExcerptCandidates(notes: [_note('The bridge at 2:10.', at: 2), _note('Ok.', at: 1)], nowMs: 0);
      expect(c, ['Ok.']); // the first in album order (oldest), which is also the shortest
      expect(memoryExcerptCandidates(notes: const [], nowMs: 0), isEmpty);
    });

    test('should_leaveTheTwoByFourFewerLines_when_theTitleWraps', () {
      expect(memorySingleExcerptLines('Low Tide'), 3);
      expect(memorySingleExcerptLines('周日下午，窗帘拉开一半'), 1);
      expect(memoryExcerptFor(const ['整张都像白天的泰坦尼克号。'], widthVp: 158, fontFp: 13, lines: 1), isNull);
    });

    test('should_pickTheFirstThatFits_elseNothing', () {
      const long = 'This record sounds like a whole city of fog moving in over the harbour at night.';
      const short = 'Fog.';
      expect(memoryExcerptFor(const [long, short], widthVp: 160, fontFp: 13, lines: 2), short);
      expect(memoryExcerptFor(const [long], widthVp: 160, fontFp: 13, lines: 2), isNull);
      expect(memoryExcerptFor(const [long], widthVp: 296, fontFp: 14, lines: 3), long);
      // Han counts one em: 20 of them don't fit 160 vp at 13 fp on two lines (budget ≈ 20.9 × 0.85).
      expect(memoryExcerptFor(const ['一二三四五六七八九十一二三四五六七八九十。'], widthVp: 160, fontFp: 13, lines: 2), isNull);
    });
  });

  group('the card redraws on pause (Android WidgetReload)', () {
    test('should_publishPausedThenPlaying_when_theKeyTogglesPlayback', () async {
      final host = _RecordingHost();
      final controller = _FakeController();
      final container = ProviderContainer(
        overrides: [
          cardsHostProvider.overrideWithValue(host),
          activeSourceProvider.overrideWith((ref) async => FakeMusicSource()),
          activityLogProvider.overrideWith((ref) async => null),
          memoryCardPublisherProvider.overrideWith((ref) => MemoryCardPublisher(ref, host)),
          playbackControllerProvider.overrideWith(() => controller),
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
      expect(host.states.last, 'playing');

      host.handler!(const CardToggle('album', 'subsonic:al-1'));
      await Future<void>.delayed(const Duration(milliseconds: 100));
      expect(host.states.last, 'paused', reason: 'a key redraws the card at once');

      // A pause from the system's media controls or the app reaches the card too.
      controller.setPlaying(true);
      await Future<void>.delayed(const Duration(milliseconds: 400));
      expect(host.states.last, 'playing');
      controller.setPlaying(false);
      await Future<void>.delayed(const Duration(milliseconds: 400));
      expect(host.states.last, 'paused');
    });
  });
}

final class _AlbumSource extends FakeMusicSource {
  _AlbumSource(this.album);
  final Album album;

  @override
  Future<Album?> getAlbum(MediaId id) async => album.id == id ? album : null;
}

final class _RecordingHost implements CardsHost {
  void Function(CardAction action)? handler;
  final List<String> states = [];

  @override
  Future<void> listen(void Function(CardAction action) handler) async => this.handler = handler;

  @override
  Future<void> openDetail(String entity, String id) async {}

  @override
  Future<void> publishMemory(List<MemoryCardItem> items) async {}

  @override
  Future<void> publishPlay(List<PlayCardItem> items, {PlayCardHero? hero, required Map<String, Uint8List> glyphs}) async {
    if (hero != null) states.add(hero.state);
  }
}

/// A player holding one song, playing; pause / play flip it as the real controller does.
final class _FakeController extends PlaybackController {
  @override
  NowPlayingState build() => NowPlayingState(
    queue: [_t('a', seconds: 200)],
    index: 0,
    playWhenReady: true,
    isPlaying: true,
    context: AlbumPlaybackContext(albumId: MediaId.subsonic('al-1'), name: 'Titanic Rising'),
  );

  void setPlaying(bool playing) => state = state.copyWith(playWhenReady: playing, isPlaying: playing);

  @override
  Future<void> pause() async => setPlaying(false);

  @override
  Future<void> play() async => setPlaying(true);
}
