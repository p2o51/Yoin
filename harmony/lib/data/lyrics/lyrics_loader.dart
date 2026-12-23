import 'dart:async';
import 'dart:collection';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../app/providers.dart';
import '../model/model.dart';
import '../source/music_source.dart';
import 'lyrics_repository.dart';

/// How many upcoming songs are fetched ahead (LyricsLoadCoordinator.MAX_PREFETCH).
const int lyricsMaxPrefetch = 2;

/// Songs whose lyrics stay in memory: the playing one, a few behind, the prefetched ones (MEMORY_KEPT).
const int lyricsMemoryKept = 8;

/// A prefetch that came back empty isn't asked again for this long: no lyrics is often final (MISS_RETRY_MS).
const Duration lyricsMissRetry = Duration(minutes: 10);

/// Retries after a prefetch's lookup throws (network trouble), each waiting this much longer (PREFETCH_RETRY_MS).
const int lyricsPrefetchRetries = 2;
const Duration lyricsPrefetchRetry = Duration(seconds: 15);

/// How long a new plan waits before it fetches, so skipping through a queue fetches nothing
/// (PREFETCH_SETTLE_MS; tests override it with zero).
final upNextPrefetchDelayProvider = Provider<Duration>((ref) => const Duration(seconds: 2));

/// The one place a song's lyrics are loaded (Android LyricsLoadCoordinator, YOI-48), shared by Now Playing and
/// Focus, the desktop player, the system's lyrics and the scrapbook's line picker, so a song is looked up once:
///
///  - **memory**: the last [lyricsMemoryKept] songs' lyrics, read synchronously at a song change ([peek]), so a
///    prefetched song opens on its lines. The repository's cache on disk stays underneath;
///  - **one lookup per song at a time**: a song that starts while its prefetch runs joins it;
///  - **prefetch**: the next [lyricsMaxPrefetch] songs, one after another, after a pause ([settle]).
///
/// It notifies (just after) when what memory holds changed. Unlike Android's, a lookup nobody wants any more can't be
/// stopped half way: it runs out, and what it found is kept.
class LyricsLoader extends ChangeNotifier {
  LyricsLoader({
    required Future<LoadedLyrics?> Function(Track track, MusicSource source) fetch,
    this.settle = const Duration(seconds: 2),
    DateTime Function()? clock,
  }) : _fetch = fetch,
       _clock = clock ?? DateTime.now;

  final Future<LoadedLyrics?> Function(Track track, MusicSource source) _fetch;
  final DateTime Function() _clock;
  final Duration settle;

  /// Song key (`MediaId.toString()`) → lyrics, the longest unused first.
  final LinkedHashMap<String, LoadedLyrics> _memory = LinkedHashMap();
  final Map<String, _Flight> _flights = {};
  final Map<String, DateTime> _misses = {};

  /// The playing song and the ones wanted next: never pushed out of memory.
  Set<String> _pinned = const {};
  MusicSource? _source;
  Timer? _wait;
  int _plan = 0;
  bool _disposed = false;
  bool _tellQueued = false;

  /// The song's lyrics if they are in memory; never looks anything up.
  LoadedLyrics? peek(MediaId id) => _memory[id.toString()];

  /// The song's lyrics: memory, else the lookup already running for it, else a new one. Null: none found.
  /// Throws what the lookup threw.
  Future<LoadedLyrics?> load(Track track, MusicSource source) {
    useSource(source);
    final key = track.id.toString();
    final held = _memory.remove(key);
    if (held != null) {
      _memory[key] = held;
      return Future.value(held);
    }
    return _lookUp(track, source);
  }

  /// Wants [next] (in play order) in memory before they play. Replaces the previous wish.
  void prefetch(List<Track> next, {required MediaId? current, required MusicSource? source}) {
    _wait?.cancel();
    final plan = ++_plan;
    if (source != null) useSource(source);
    final wanted = <String, Track>{};
    for (final track in next) {
      if (wanted.length == lyricsMaxPrefetch) break;
      if (track.id != current) wanted.putIfAbsent(track.id.toString(), () => track);
    }
    _pinned = {?current?.toString(), ...wanted.keys};
    if (source == null || wanted.keys.every(_memory.containsKey)) return;
    _wait = Timer(settle, () => unawaited(_runPlan(plan, wanted.values.toList(), source)));
  }

  /// Drops what is known of the song: its lyrics were just changed by hand. A lookup still running for it
  /// answers those who wait for it, but isn't remembered.
  void forget(String songKey) {
    _flights.remove(songKey);
    _misses.remove(songKey);
    if (_memory.remove(songKey) != null) _changed();
  }

  /// The song's lyrics are [loaded] now: the user's pick, or the same lines with their translation.
  void replace(MediaId id, LoadedLyrics loaded) {
    final key = id.toString();
    _flights.remove(key);
    if (loaded.sheet.isEmpty) return forget(key);
    _remember(key, loaded);
  }

  /// Memory is per account: two servers can share a raw song id.
  void useSource(MusicSource source) {
    if (identical(source, _source)) return;
    final switched = _source != null;
    _source = source;
    if (!switched) return;
    _wait?.cancel();
    _plan++;
    _flights.clear();
    _misses.clear();
    if (_memory.isEmpty) return;
    _memory.clear();
    _changed();
  }

  Future<LoadedLyrics?> _lookUp(Track track, MusicSource source) {
    final key = track.id.toString();
    final running = _flights[key];
    if (running != null) return running.answer;
    final flight = _flights[key] = _Flight();
    return flight.answer = () async {
      try {
        final loaded = await _fetch(track, source);
        // Forgotten or replaced meanwhile, or another account's: the answer may be stale.
        if (loaded != null && !loaded.sheet.isEmpty && identical(_flights[key], flight)) _remember(key, loaded);
        return loaded;
      } finally {
        if (identical(_flights[key], flight)) _flights.remove(key);
      }
    }();
  }

  Future<void> _runPlan(int plan, List<Track> wanted, MusicSource source) async {
    for (final track in wanted) {
      await _prefetchOne(plan, track, source);
      if (plan != _plan) return;
    }
  }

  Future<void> _prefetchOne(int plan, Track track, MusicSource source) async {
    final key = track.id.toString();
    if (_memory.containsKey(key)) return;
    final missed = _misses[key];
    if (missed != null && _clock().difference(missed) < lyricsMissRetry) return;
    for (var attempt = 0; ; attempt++) {
      try {
        final loaded = await _lookUp(track, source);
        if ((loaded == null || loaded.sheet.isEmpty) && identical(source, _source)) _misses[key] = _clock();
        return;
      } catch (e) {
        debugPrint('YoinLyrics: prefetch failed: ${e.runtimeType}');
        if (plan != _plan || attempt == lyricsPrefetchRetries) return;
        // A new plan cancels the timer: this one is then never resumed.
        final retry = Completer<void>();
        _wait = Timer(lyricsPrefetchRetry * (attempt + 1), retry.complete);
        await retry.future;
      }
    }
  }

  void _remember(String key, LoadedLyrics loaded) {
    _misses.remove(key);
    _memory.remove(key);
    _memory[key] = loaded;
    for (final old in _memory.keys.toList()) {
      if (_memory.length <= lyricsMemoryKept) break;
      if (old != key && !_pinned.contains(old)) _memory.remove(old);
    }
    _changed();
  }

  /// In a microtask: a plan is made while providers build, where listeners may not set state.
  void _changed() {
    if (_tellQueued) return;
    _tellQueued = true;
    scheduleMicrotask(() {
      _tellQueued = false;
      if (!_disposed) notifyListeners();
    });
  }

  @override
  void dispose() {
    _disposed = true;
    _wait?.cancel();
    _plan++;
    super.dispose();
  }
}

/// A running lookup; [LyricsLoader._flights] holds the one whose answer counts.
class _Flight {
  late final Future<LoadedLyrics?> answer;
}

final lyricsLoaderProvider = Provider<LyricsLoader>((ref) {
  final repository = ref.watch(lyricsRepositoryProvider);
  final loader = LyricsLoader(fetch: repository.getLoadedLyrics, settle: ref.watch(upNextPrefetchDelayProvider));
  repository.addReplacedListener(loader.forget);
  ref.listen(activeSourceProvider, (_, next) {
    final source = next.value;
    if (source != null) loader.useSource(source);
  });
  ref.onDispose(() {
    repository.removeReplacedListener(loader.forget);
    loader.dispose();
  });
  return loader;
});
