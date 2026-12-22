import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/lyrics/lyrics_loader.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/lyrics_prefetch.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/player_snapshot.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/playback/playback_controller.dart';

import '../support/nowplaying_fakes.dart';

void main() {
  group('lyricsPrefetchCandidates', () {
    final tracks = nowPlayingTracks(4);
    List<String> ids(NowPlayingState s) => [for (final t in lyricsPrefetchCandidates(PlayerSnapshot.of(s))) t.id.rawId];

    test('should_takeTheNextTwo_when_theQueueRunsOn', () {
      expect(ids(playingState(tracks).copyWith(nextIndex: 1)), ['t1', 't2']);
    });

    test('should_followTheShuffledOrder_when_shuffled', () {
      expect(ids(playingState(tracks).copyWith(nextIndex: 3, upcoming: [3, 1, 2])), ['t3', 't1']);
    });

    test('should_wrapToTheFirst_when_theLastSongRepeatsAll', () {
      expect(ids(playingState(tracks, index: 3).copyWith(nextIndex: 0)), ['t0']);
    });

    test('should_takeNothing_when_nothingPlaysNext', () {
      expect(ids(playingState(tracks, index: 3)), isEmpty);
      expect(ids(playingState(tracks).copyWith(repeat: RepeatMode.one, nextIndex: 1)), isEmpty);
      expect(ids(NowPlayingState.idle), isEmpty);
    });

    test('should_skipTheSameSong_when_itIsQueuedTwice', () {
      final queue = [tracks[0], tracks[0], tracks[1], tracks[1], tracks[2]];
      expect(ids(playingState(queue).copyWith(nextIndex: 1)), ['t1', 't2']);
    });
  });

  group('one lookup per song', () {
    late NowPlayingFakeController controller;
    late NowPlayingFakeSource source;
    late ProviderContainer c;
    final tracks = nowPlayingTracks(4);

    Future<void> start({Map<String, Lyrics?>? lyrics, Future<void>? delay}) async {
      controller = NowPlayingFakeController(playingState(tracks).copyWith(nextIndex: 1));
      source = NowPlayingFakeSource(
        lyrics:
            lyrics ??
            {
              for (var i = 0; i < 4; i++) 't$i': SyncedLyrics([LyricLine(1000, 'song $i')]),
            },
        lyricsDelay: delay,
      );
      c = ProviderContainer(
        overrides: [
          ...nowPlayingOverrides(controller: controller, source: source),
          upNextPrefetchDelayProvider.overrideWithValue(Duration.zero),
        ],
      );
      addTearDown(c.dispose);
      await c.read(activeSourceProvider.future);
    }

    Future<void> settle() async {
      for (var i = 0; i < 3; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
    }

    test('should_fetchAhead_when_nowPlayingWasNeverOpened', () async {
      await start();
      c.listen(lyricsPrefetchProvider, (_, _) {});
      await settle();
      expect(source.lyricRequests, ['t1', 't2']);
      controller.emit(playingState(tracks, index: 1).copyWith(nextIndex: 2));
      await settle();
      expect(source.lyricRequests, ['t1', 't2', 't3']);
    });

    test('should_openOnItsLines_when_thePrefetchedSongStarts', () async {
      await start();
      final states = <NowPlayingUiState>[];
      c.listen(nowPlayingViewModelProvider, (_, s) => states.add(s));
      await settle();
      states.clear();
      controller.emit(playingState(tracks, index: 1).copyWith(nextIndex: 2));
      await settle();
      expect(states, isNotEmpty);
      for (final s in states.cast<NowPlayingContent>()) {
        expect(s.track.id.rawId, 't1');
        expect((s.lyrics as LyricsReady).sheet.rows.single.text, 'song 1', reason: 'no loading frame');
      }
      expect(states.cast<NowPlayingContent>().last.upNext?.title, 'Song 2');
      expect(source.lyricRequests..sort(), ['t0', 't1', 't2', 't3']);
    });

    test('should_joinThePrefetch_when_theSongStartsWhileItRuns', () async {
      final gate = Completer<void>();
      await start(delay: gate.future);
      c.listen(nowPlayingViewModelProvider, (_, _) {});
      await settle();
      expect(source.lyricRequests, ['t0', 't1']);
      controller.emit(playingState(tracks, index: 1).copyWith(nextIndex: 2));
      await settle();
      expect((c.read(nowPlayingViewModelProvider) as NowPlayingContent).lyrics, isA<LyricsLoading>());
      gate.complete();
      await settle();
      final s = c.read(nowPlayingViewModelProvider) as NowPlayingContent;
      expect((s.lyrics as LyricsReady).sheet.rows.single.text, 'song 1');
      expect(source.lyricRequests.where((id) => id == 't1'), hasLength(1));
    });

    test('should_stageNoNextSong_when_repeatingOne', () async {
      await start();
      c.listen(nowPlayingViewModelProvider, (_, _) {});
      await settle();
      expect((c.read(nowPlayingViewModelProvider) as NowPlayingContent).upNext, isNotNull);
      controller.emit(playingState(tracks).copyWith(nextIndex: 1, repeat: RepeatMode.one));
      await settle();
      expect((c.read(nowPlayingViewModelProvider) as NowPlayingContent).upNext, isNull);
    });

    test('should_showNoLyrics_when_neitherThePrefetchNorTheSongFindsAny', () async {
      await start(lyrics: const {});
      c.listen(nowPlayingViewModelProvider, (_, _) {});
      await settle();
      controller.emit(playingState(tracks, index: 1).copyWith(nextIndex: 2));
      await settle();
      final s = c.read(nowPlayingViewModelProvider) as NowPlayingContent;
      expect((s.lyrics as LyricsReady).sheet.isEmpty, isTrue);
      expect(source.lyricRequests.where((id) => id == 't1'), hasLength(2), reason: 'its own turn asks once more');
    });

    test('should_showAndShareThePick_when_theUserAppliesLyrics', () async {
      await start();
      c.listen(nowPlayingViewModelProvider, (_, _) {});
      await settle();
      expect(await c.read(nowPlayingViewModelProvider.notifier).applyLyrics('[00:01.00]mine'), isTrue);
      await settle();
      final s = c.read(nowPlayingViewModelProvider) as NowPlayingContent;
      expect((s.lyrics as LyricsReady).sheet.rows.single.text, 'mine');
      expect(c.read(lyricsLoaderProvider).peek(tracks[0].id)!.sheet.rows.single.text, 'mine');
      expect(c.read(playbackControllerProvider).current?.id, tracks[0].id);
    });
  });
}
