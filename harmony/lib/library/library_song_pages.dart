import 'dart:async';
import 'dart:collection';

import '../data/cache/detail_cache_store.dart';
import '../data/model/model.dart';

/// Stops a [readSongPages] (Library's Songs left: another view, Library off screen, the account changed).
///
/// Dart can't abort a request already sent, so cancelling here means: no page that hasn't started is
/// asked for, whatever the reads still out bring (or fail with) is dropped, and the read answers null at
/// once instead of waiting for them (Android cancels the coroutines of those reads).
final class SongPagesCancel {
  bool _cancelled = false;
  final _listeners = <void Function()>[];

  bool get cancelled => _cancelled;

  void cancel() {
    if (_cancelled) return;
    _cancelled = true;
    final listeners = [..._listeners];
    _listeners.clear();
    for (final listener in listeners) {
      listener();
    }
  }

  void _onCancel(void Function() listener) => _cancelled ? listener() : _listeners.add(listener);
}

/// Reads [total] songs as pages of [pageSize], at most [parallelism] at once (Android
/// LibraryTabDataLoader.readSongPages), handing [onArrived] the songs read so far, in page order and each
/// once, as each page lands (not while none are). [prepare] runs on a page before it counts as landed (Library looks up its
/// names' pinyin there), within the page's turn.
///
/// A short page is the library's end: the pages past it that are still out are dropped, whatever they
/// bring or fail with. Any other failed page fails the read (with the first such page's error) once the
/// pages before the end have settled; [onArrived] has had the ones that landed. Null when [cancel] stops it.
Future<List<Track>?> readSongPages({
  required int total,
  required int pageSize,
  required Future<List<Track>> Function(int offset, int size) readPage,
  int parallelism = 4,
  Future<void> Function(List<Track> page)? prepare,
  void Function(List<Track> soFar)? onArrived,
  SongPagesCancel? cancel,
}) {
  assert(pageSize > 0 && parallelism > 0, 'pageSize and parallelism must be positive');
  if (total <= 0) return Future.value(const <Track>[]);
  final pageCount = (total + pageSize - 1) ~/ pageSize;
  final done = Completer<List<Track>?>();
  final landed = SplayTreeMap<int, List<Track>>();
  final failures = SplayTreeMap<int, (Object, StackTrace)>();
  final settled = <int>{};
  var lastPage = pageCount - 1;
  var nextPage = 0;

  List<Track> soFar() {
    final seen = <MediaId>{};
    return [
      for (final MapEntry(key: index, value: page) in landed.entries)
        if (index <= lastPage)
          for (final track in page)
            if (seen.add(track.id)) track,
    ];
  }

  void finishIfSettled() {
    if (done.isCompleted) return;
    for (var i = 0; i <= lastPage; i++) {
      if (!settled.contains(i)) return;
    }
    final failure = failures.entries.where((e) => e.key <= lastPage).firstOrNull;
    if (failure == null) {
      done.complete(soFar());
    } else {
      done.completeError(failure.value.$1, failure.value.$2);
    }
  }

  cancel?._onCancel(() {
    if (!done.isCompleted) done.complete(null);
  });

  Future<void> worker() async {
    while (!done.isCompleted && nextPage <= lastPage) {
      final index = nextPage++;
      final offset = index * pageSize;
      final size = total - offset < pageSize ? total - offset : pageSize;
      try {
        final page = await readPage(offset, size);
        await prepare?.call(page);
        if (done.isCompleted || index > lastPage) continue;
        landed[index] = page;
        settled.add(index);
        if (page.length < size) lastPage = index;
        // Nothing yet (an empty end page ahead of the first): no empty list while pages are still out.
        final shown = soFar();
        if (shown.isNotEmpty) onArrived?.call(shown);
      } catch (error, stack) {
        if (done.isCompleted || index > lastPage) continue;
        failures[index] = (error, stack);
        settled.add(index);
      }
      finishIfSettled();
    }
  }

  for (var w = 0; w < parallelism && w < pageCount; w++) {
    unawaited(worker());
  }
  return done.future;
}

/// Library's Songs as last read in full for one account (Android YoinRepository.readKeptLibrarySongs /
/// keepLibrarySongs), kept in the detail cache (kind [DetailCacheStore.kindLibrarySongs], keyed by the
/// provider) so Songs opens with them while the service is read again.
final class KeptLibrarySongs {
  const KeptLibrarySongs(this._store, {required this.profileId, required this.provider});

  final DetailCacheStore _store;
  final String profileId;
  final String provider;

  /// The kept list, or null (none, empty, unreadable or from an older format).
  Future<List<Track>?> read() async {
    try {
      final songs = await (await _store.readLibrarySongs(profileId, provider))?.value();
      return songs == null || songs.isEmpty ? null : songs;
    } catch (_) {
      return null;
    }
  }

  /// Keeps [songs] off the caller's path; skipped when [stillCurrent] says no by the time the write runs
  /// (another account took over meanwhile).
  void keep(List<Track> songs, {required bool Function() stillCurrent}) => unawaited(
    _store.writeLibrarySongs(profileId, provider, songs, stillCurrent: stillCurrent).catchError((Object _) {}),
  );
}
