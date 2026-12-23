import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/lyrics/lyrics_loader.dart';
import '../data/model/model.dart';
import '../playback/now_playing_state.dart';
import 'player_snapshot.dart';

/// The queue's songs whose lyrics are worth fetching before they play, in play order (shuffle aware): the next
/// one, which wraps round under repeat-all, then what follows it. None under repeat-one
/// (NowPlayingLyricsMappers.kt lyricsPrefetchCandidates).
List<Track> lyricsPrefetchCandidates(PlayerSnapshot s, {int limit = lyricsMaxPrefetch}) {
  final current = s.track;
  if (current == null || s.playMode.repeat == RepeatMode.one) return const [];
  final found = <MediaId, Track>{};
  for (final i in [s.nextIndex, ...s.upcoming]) {
    if (found.length == limit) break;
    if (i < 0 || i >= s.queue.length) continue;
    final track = s.queue[i];
    if (track.id != current.id) found.putIfAbsent(track.id, () => track);
  }
  return found.values.toList();
}

/// What the loader is asked for; equal while the songs are, so nothing else about the player re-plans it.
@immutable
final class _LyricsPlan {
  const _LyricsPlan(this.current, this.next);

  final MediaId? current;
  final List<Track> next;

  @override
  bool operator ==(Object other) =>
      other is _LyricsPlan &&
      other.current == current &&
      listEquals([for (final t in other.next) t.id], [for (final t in next) t.id]);

  @override
  int get hashCode => Object.hash(current, Object.hashAll([for (final t in next) t.id]));
}

/// Keeps the next songs' lyrics fetched ahead for as long as someone listens: the app does (main.dart), so the
/// lock screen's lyrics have them too with Now Playing never opened; so does Now Playing's view model.
final lyricsPrefetchProvider = Provider<void>((ref) {
  final loader = ref.watch(lyricsLoaderProvider);
  final source = ref.watch(activeSourceProvider).value;
  final plan = ref.watch(playerSnapshotProvider.select((s) => _LyricsPlan(s.track?.id, lyricsPrefetchCandidates(s))));
  loader.prefetch(plan.next, current: plan.current, source: source);
});
