import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/lyrics/lyrics_loader.dart';
import 'package:yoin/data/lyrics/lyrics_repository.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';

import '../../support/nowplaying_fakes.dart';

/// The shared lyrics loader: prefetch of the next queue songs, one lookup per song, memory. The cases of
/// Android's LyricsLoadCoordinatorTest (less what needs cancelling a running lookup: a Dart future can't be).

const _settle = Duration(seconds: 2);

/// A fake lookup: records calls, and holds a song while a gate is armed for it.
class _Fetch {
  final List<String> calls = [];
  final Map<String, Completer<LoadedLyrics?>> gates = {};
  FutureOr<LoadedLyrics?> Function(String id) answer = _loaded;

  Future<LoadedLyrics?> call(Track track, MusicSource source) async {
    final id = track.id.rawId;
    calls.add(id);
    return gates[id]?.future ?? answer(id);
  }

  int of(String id) => calls.where((c) => c == id).length;
}

LoadedLyrics _loaded(String id) =>
    LoadedLyrics(sheet: LyricSheet([LyricRow('$id line', startMs: 1000)]), providerName: 'qq', providerSongId: id);

Track _track(String id) => Track(id: MediaId.subsonic(id), title: 'Song $id', artist: 'Artist');

final a = _track('a');
final b = _track('b');
final c = _track('c');
final d = _track('d');

void main() {
  late _Fetch fetch;
  late LyricsLoader loader;
  late NowPlayingFakeSource source;

  late WidgetTester clock;

  void check(String name, Future<void> Function() body) => testWidgets(name, (tester) async {
    clock = tester;
    fetch = _Fetch();
    source = NowPlayingFakeSource();
    final start = tester.binding.clock.now();
    loader = LyricsLoader(
      fetch: fetch.call,
      clock: () => DateTime(2026).add(tester.binding.clock.now().difference(start)),
    );
    await body();
    loader.dispose();
  });

  /// [future]'s answer once the microtasks have run.
  Future<T?> answerOf<T>(Future<T> future) async {
    T? got;
    unawaited(future.then((v) => got = v));
    await clock.pump();
    return got;
  }

  check('should_prefetchTheNextItemsOneAfterAnother_when_aSongStarts', () async {
    fetch.gates['b'] = Completer();
    loader.prefetch([b, c, d], current: a.id, source: source);
    await clock.pump(_settle - const Duration(milliseconds: 1));
    expect(fetch.calls, isEmpty, reason: 'nothing before the settle pause');
    await clock.pump(const Duration(milliseconds: 1));
    expect(fetch.calls, ['b'], reason: 'one lookup at a time');
    fetch.gates['b']!.complete(_loaded('b'));
    await clock.pump();
    expect(fetch.calls, ['b', 'c'], reason: 'only the next two, in play order');
    expect(loader.peek(b.id), isNotNull);
    expect(loader.peek(c.id), isNotNull);
    expect(loader.peek(d.id), isNull);
  });

  check('should_loadFromMemoryWithoutALookup_when_theSongWasPrefetched', () async {
    loader.prefetch([b], current: a.id, source: source);
    await clock.pump(_settle);
    expect((await answerOf(loader.load(b, source)))!.providerSongId, 'b');
    expect(fetch.of('b'), 1);
  });

  check('should_joinTheRunningPrefetch_when_theSongStartsBeforeItFinishes', () async {
    fetch.gates['b'] = Completer();
    loader.prefetch([b], current: a.id, source: source);
    await clock.pump(_settle);
    // b starts playing: the queue ahead moves on.
    loader.prefetch([c], current: b.id, source: source);
    LoadedLyrics? shown;
    loader.load(b, source).then((v) => shown = v);
    fetch.gates['b']!.complete(_loaded('b'));
    await clock.pump(_settle);
    expect(shown!.providerSongId, 'b');
    expect(fetch.of('b'), 1);
    expect(fetch.of('c'), 1);
  });

  check('should_shareOneLookup_when_twoPlacesLoadTheSameSong', () async {
    fetch.gates['a'] = Completer();
    final got = <LoadedLyrics?>[];
    loader.load(a, source).then(got.add);
    loader.load(a, source).then(got.add);
    fetch.gates['a']!.complete(_loaded('a'));
    await clock.pump();
    expect(got, hasLength(2));
    expect(fetch.of('a'), 1);
  });

  check('should_fetchNothingMoreOfTheOldPlan_when_theQueueChanges', () async {
    fetch.gates['b'] = Completer();
    loader.prefetch([b, c], current: a.id, source: source);
    await clock.pump(_settle);
    loader.prefetch([d], current: a.id, source: source);
    fetch.gates['b']!.complete(_loaded('b'));
    await clock.pump(_settle);
    expect(fetch.calls, ['b', 'd'], reason: 'c is no longer wanted');
  });

  check('should_fetchNothing_when_theQueueChangesDuringTheSettlePause', () async {
    loader.prefetch([b], current: a.id, source: source);
    await clock.pump(_settle ~/ 2);
    loader.prefetch([c], current: a.id, source: source);
    await clock.pump(_settle);
    expect(fetch.calls, ['c']);
  });

  check('should_notAskAgain_when_aRecentPrefetchFoundNothing', () async {
    fetch.answer = (_) => null;
    Future<void> plan() async {
      loader.prefetch([b], current: a.id, source: source);
      await clock.pump(_settle);
    }

    await plan();
    await plan();
    expect(fetch.of('b'), 1);
    await clock.pump(lyricsMissRetry);
    await plan();
    expect(fetch.of('b'), 2);
    // Its own turn asks whatever the prefetch found.
    await answerOf(loader.load(b, source));
    expect(fetch.of('b'), 3);
  });

  check('should_retryThePrefetchWithBackoff_when_theLookupThrows', () async {
    var failures = 2;
    fetch.answer = (id) => failures-- > 0 ? throw StateError('offline') : _loaded(id);
    loader.prefetch([b, c], current: a.id, source: source);
    await clock.pump(_settle);
    expect(fetch.calls, ['b']);
    await clock.pump(lyricsPrefetchRetry);
    expect(fetch.calls, ['b', 'b']);
    await clock.pump(lyricsPrefetchRetry);
    expect(fetch.calls, ['b', 'b'], reason: 'the second wait is longer');
    await clock.pump(lyricsPrefetchRetry);
    expect(fetch.calls, ['b', 'b', 'b', 'c']);
    expect(loader.peek(b.id), isNotNull);
  });

  check('should_giveUpRetrying_when_theQueueMovesOn', () async {
    fetch.answer = (id) => id == 'b' ? throw StateError('offline') : _loaded(id);
    loader.prefetch([b], current: a.id, source: source);
    await clock.pump(_settle);
    loader.prefetch([c], current: a.id, source: source);
    await clock.pump(const Duration(minutes: 5));
    expect(fetch.calls, ['b', 'c']);
  });

  check('should_notRememberTheOldAnswer_when_theLyricsAreReplacedWhileItRuns', () async {
    fetch.gates['a'] = Completer();
    LoadedLyrics? shown;
    loader.load(a, source).then((v) => shown = v);
    loader.forget(a.id.toString());
    fetch.gates['a']!.complete(_loaded('a'));
    await clock.pump();
    expect(shown, isNotNull, reason: 'who waited still gets it');
    expect(loader.peek(a.id), isNull);
  });

  check('should_keepThePick_when_itReplacesARunningLookup', () async {
    fetch.gates['a'] = Completer();
    unawaited(loader.load(a, source));
    loader.replace(a.id, _loaded('picked'));
    fetch.gates['a']!.complete(_loaded('a'));
    await clock.pump();
    expect(loader.peek(a.id)!.providerSongId, 'picked');
  });

  check('should_clearMemory_when_theAccountChanges', () async {
    loader.prefetch([b], current: a.id, source: source);
    await clock.pump(_settle);
    fetch.gates['c'] = Completer();
    unawaited(loader.load(c, source));
    loader.useSource(NowPlayingFakeSource());
    expect(loader.peek(b.id), isNull);
    fetch.gates['c']!.complete(_loaded('c'));
    await clock.pump();
    expect(loader.peek(c.id), isNull, reason: 'the old account\'s answer');
  });

  check('should_skipTheCurrentSongAndDuplicates_when_planningThePrefetch', () async {
    loader.prefetch([a, b, b, c], current: a.id, source: source);
    await clock.pump(_settle);
    expect(fetch.calls, ['b', 'c']);
  });

  check('should_keepTheLastEightAndThePlayingOnes_when_memoryIsFull', () async {
    loader.prefetch([b, c], current: a.id, source: source);
    await answerOf(loader.load(a, source));
    await clock.pump(_settle);
    // An album's songs read one after another in the scrapbook.
    final album = [for (var i = 0; i < 10; i++) _track('s$i')];
    for (final track in album) {
      await answerOf(loader.load(track, source));
    }
    for (final track in [a, b, c]) {
      expect(loader.peek(track.id), isNotNull, reason: '${track.id} plays now or next');
    }
    expect(album.where((t) => loader.peek(t.id) != null).map((t) => t.id.rawId), ['s5', 's6', 's7', 's8', 's9']);
  });

  check('should_tellOnce_when_severalSongsLandTogether', () async {
    var told = 0;
    loader.addListener(() => told++);
    loader.replace(a.id, _loaded('a'));
    loader.replace(b.id, _loaded('b'));
    expect(told, 0, reason: 'never while someone builds');
    await clock.pump();
    expect(told, 1);
  });
}
