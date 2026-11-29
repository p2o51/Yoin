/// One album's score as every surface shows it (Android ScoreEmblem's spec /
/// AlbumMemoryFacts): the album score when the user gave one, else the
/// average of the rated tracks, and which tracks are rated (the emblem's
/// rings). Live: a score, a review or a track rating written anywhere shows
/// at once.
library;

import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/albumlink/album_link_store.dart';
import '../data/albumlink/album_links.dart';
import '../data/memory/memory_store.dart';
import '../data/model/model.dart';
import '../detail/album_scrapbook.dart' show mapLinkedTracks;
import '../detail/detail_cache.dart';
import '../playback/local_ratings.dart';
import 'memories_view_model.dart';

@immutable
final class AlbumScore {
  const AlbumScore({this.albumRating, this.review, this.reviewUpdatedAt, this.average, this.ratedTracks = const []});

  /// The user's album score (> 0), or null.
  final double? albumRating;
  final String? review;

  /// When the review's words were last written; null without a review.
  final int? reviewUpdatedAt;

  /// Average of the rated tracks, or null.
  final double? average;

  /// Album order: whether each track is rated.
  final List<bool> ratedTracks;

  int get ratedCount => ratedTracks.where((r) => r).length;
  int get trackCount => ratedTracks.length;

  /// The score the emblem shows.
  double? get shown => albumRating ?? average;
}

class AlbumScoreNotifier extends Notifier<AlbumScore> {
  AlbumScoreNotifier(this.albumId);

  final MediaId albumId;
  StreamSubscription<MemoryStoreChange>? _changes;
  StreamSubscription<void>? _albumLinkChanges;
  int _generation = 0;

  @override
  AlbumScore build() {
    final ratings = ref.watch(localRatingsProvider);
    final store = ref.watch(memoryStoreProvider).value;
    _changes?.cancel();
    _changes = store?.changes.listen((c) {
      if (c == MemoryStoreChange.albumRatings) _load(store, ref.read(localRatingsProvider));
    });
    _albumLinkChanges?.cancel();
    if (store != null) {
      try {
        _albumLinkChanges = AlbumLinkStore.shared(
          ref.read(keyValueStoreProvider),
          store.profileId,
        ).changes.listen((_) => _load(store, ref.read(localRatingsProvider)));
      } catch (_) {
        _albumLinkChanges = null;
      }
    }
    ref.onDispose(() {
      _changes?.cancel();
      _albumLinkChanges?.cancel();
    });
    final previous = stateOrNull;
    scheduleMicrotask(() => _load(store, ratings));
    return previous ?? const AlbumScore();
  }

  Future<void> _load(MemoryStore? store, Map<MediaId, LocalRating> ratings) async {
    final generation = ++_generation;
    final row = await store?.albumRating(albumId);
    final cache = ref.read(detailCacheProvider);
    final album = cache.cachedAlbum(albumId);
    if (!ref.mounted || generation != _generation) return;

    double? albumRating = (row?.hasScore ?? false) ? row!.rating : null;
    String? review = (row?.hasReview ?? false) ? row!.review : null;
    int? reviewUpdatedAt = (row?.hasReview ?? false) ? row!.reviewUpdatedAt : null;

    final tracks = album?.tracks ?? const <Track>[];
    final trackScore = <MediaId, double>{
      for (final t in tracks) t.id: ?ratings[t.id]?.rating,
    };

    if (store != null) {
      try {
        final linkStore = AlbumLinkStore.shared(ref.read(keyValueStoreProvider), store.profileId);
        final edges = await linkStore.edges(provider: albumId.provider);
        final linkedRefs = AlbumLinks.linkedTo(edges, AlbumRef(albumId.provider, albumId.rawId));
        for (final linkedRef in linkedRefs) {
          final otherId = MediaId(linkedRef.provider, linkedRef.albumId);
          final otherRow = await store.albumRating(otherId);
          if (albumRating == null && (otherRow?.hasScore ?? false)) {
            albumRating = otherRow!.rating;
          }
          if (review == null && (otherRow?.hasReview ?? false)) {
            review = otherRow!.review;
            reviewUpdatedAt = otherRow.reviewUpdatedAt;
          }
          if (tracks.isNotEmpty) {
            final otherAlbum = cache.cachedAlbum(otherId);
            if (otherAlbum != null) {
              final map = mapLinkedTracks(tracks, otherAlbum.tracks);
              for (final e in map.entries) {
                final score = ratings[e.key]?.rating;
                if (score != null) trackScore.putIfAbsent(e.value, () => score);
              }
            }
          }
        }
      } catch (_) {
        // Best-effort: linked copies don't break own score.
      }
    }
    if (!ref.mounted || generation != _generation) return;

    final rated = [for (final t in tracks) trackScore[t.id]];
    final scores = rated.whereType<double>().toList();
    state = AlbumScore(
      albumRating: albumRating,
      review: review ?? row?.review,
      reviewUpdatedAt: reviewUpdatedAt,
      average: scores.isEmpty ? null : scores.reduce((a, b) => a + b) / scores.length,
      ratedTracks: [for (final r in rated) r != null],
    );
  }

  /// The album score, 0.0–10.0; 0 clears it (an album's 0 is its clear).
  Future<void> setRating(double rating) async {
    final store = await ref.read(memoryStoreProvider.future);
    await store?.setAlbumRating(albumId, rating <= 0 ? null : rating, nowMs: ref.read(memoriesClockProvider)());
  }

  Future<void> setReview(String review) async {
    final store = await ref.read(memoryStoreProvider.future);
    await store?.setAlbumReview(albumId, review, nowMs: ref.read(memoriesClockProvider)());
  }
}

final albumScoreProvider = NotifierProvider.autoDispose.family<AlbumScoreNotifier, AlbumScore, MediaId>(
  AlbumScoreNotifier.new,
);
