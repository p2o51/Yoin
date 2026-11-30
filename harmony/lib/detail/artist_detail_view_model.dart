import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../data/activity/activity.dart';
import '../data/albumlink/album_link_store.dart';
import '../data/memory/memory_store.dart';
import '../data/model/model.dart';
import '../data/release/explicit_twins.dart';
import '../data/release/release_marks.dart';
import '../playback/local_ratings.dart';
import '../ui/component/error_diagnostics.dart';
import 'detail_cache.dart';

/// Artist page state (Android ArtistDetailUiState).
sealed class ArtistDetailState {
  const ArtistDetailState();
}

final class ArtistDetailLoading extends ArtistDetailState {
  const ArtistDetailLoading();
}

final class ArtistDetailError extends ArtistDetailState {
  const ArtistDetailError({required this.notFound, this.cause, this.diagnostics});

  /// The server has no such artist (vs. a failed read).
  final bool notFound;

  /// What the failed read threw: the page says its line (`userMessageText`).
  final Object? cause;

  /// The scrubbed report Copy details copies ([diagnosticReport]), taken when it failed.
  final String? diagnostics;
}

final class ArtistDetailContent extends ArtistDetailState {
  const ArtistDetailContent({
    required this.artist,
    required this.releases,
    List<Album>? allReleases,
    this.filter = ReleaseKindFilter.all,
    this.showAll = false,
  }) : _allReleases = allReleases;

  final ArtistDetail artist;

  /// What the discography lists: newest first, undated last, one per explicit / clean pair
  /// ([explicitTwinsKept]).
  final List<Album> releases;

  final List<Album>? _allReleases;

  /// Every release the service listed, both editions of a twin included (the listening's albums).
  List<Album> get allReleases => _allReleases ?? releases;

  /// The discography filter chip (the shared ReleaseKindFilter, as Android's artist page and Library's
  /// Albums: a release of unknown kind is only under All).
  final ReleaseKindFilter filter;

  /// "Show all" pressed.
  final bool showAll;

  List<Album> get filteredReleases => filter == ReleaseKindFilter.all
      ? releases
      : [
          for (final r in releases)
            if (filter.accepts(r.releaseType)) r,
        ];

  ArtistDetailContent copyWith({List<Album>? releases, ReleaseKindFilter? filter, bool? showAll}) =>
      ArtistDetailContent(
        artist: artist,
        releases: releases ?? this.releases,
        allReleases: _allReleases,
        filter: filter ?? this.filter,
        showAll: showAll ?? this.showAll,
      );

  /// The portrait: the artist's own image, else the first release's cover.
  CoverRef? get heroCover => artist.coverArt ?? releases.firstOrNull?.coverArt;

  /// "2016 – 2025", a single year, or null.
  String? get activeSpan => artistActiveSpan(releases);

  /// The filter chips worth showing: none unless the releases hold two or more kinds.
  List<ReleaseKindFilter> get filters => ReleaseKindFilter.offeredFor([for (final r in releases) r.releaseType]);
}

/// Releases newest first (Android newestReleasesFirst): a list that came
/// oldest-first (Navidrome) is reversed, then a stable sort by year
/// descending puts undated releases last. Inside a year, a release with a
/// month (and day) sorts by them, newest first, before the ones known only by
/// the year: the explicit / clean twins collapse keeps each row in its place,
/// so the list has to be in date order (tablet 2026-11-30).
List<Album> newestReleasesFirst(List<Album> albums) {
  final dated = albums.where((a) => a.year != null).toList();
  var list = albums;
  if (dated.length >= 2 && dated.first.year! < dated.last.year!) list = albums.reversed.toList();
  (int, int) monthDay(Album a) {
    final d = a.parsedReleaseDate;
    if (d == null || d.year != a.year) return (0, 0);
    return (d.month ?? 0, d.day ?? 0);
  }

  final indexed = list.indexed.toList()
    ..sort((a, b) {
      final ya = a.$2.year, yb = b.$2.year;
      if (ya == null || yb == null) {
        if (ya != yb) return ya == null ? 1 : -1;
        return a.$1.compareTo(b.$1);
      }
      final byYear = yb.compareTo(ya);
      if (byYear != 0) return byYear;
      final (ma, da) = monthDay(a.$2);
      final (mb, db) = monthDay(b.$2);
      final byMonth = mb.compareTo(ma);
      if (byMonth != 0) return byMonth;
      final byDay = db.compareTo(da);
      return byDay != 0 ? byDay : a.$1.compareTo(b.$1);
    });
  return [for (final (_, a) in indexed) a];
}

/// Yoin has no explicit-content setting: the explicit edition of a pair is kept when the user played or
/// rated neither (Android ARTIST_PREFERS_CLEAN).
const artistPrefersClean = false;

/// What the user did with one release in Yoin (Android AlbumEngagement): plays of its songs, and whether
/// one of them is rated.
typedef AlbumEngagement = ({int plays, bool rated});

/// The indices of [releases] the artist page lists, in order: one row per explicit / clean pair (owner
/// 2026-11-27, SZA's "SOS Deluxe: LANA" twice on Apple Music), the edition the user rated a song of, else
/// played more ([engagement]), else the explicit one. The rule is :shared's ([ExplicitTwins], golden
/// release-twins.json; Android explicitTwinsKept).
List<int> explicitTwinsKept(
  List<Album> releases, {
  Map<MediaId, AlbumEngagement> engagement = const {},
  bool preferClean = artistPrefersClean,
}) => ExplicitTwins.collapse([
  for (final r in releases)
    TwinCandidate(copy: albumToCopy(r), plays: engagement[r.id]?.plays ?? 0, rated: engagement[r.id]?.rated ?? false),
], preferClean: preferClean);

/// Plays and rated songs per album (Android getAlbumEngagement), from the account's [plays] in Yoin: a
/// rating belongs to the album the play recorded.
Map<MediaId, AlbumEngagement> albumEngagement(Iterable<TrackPlays> plays, bool Function(MediaId track) rated) {
  final out = <MediaId, AlbumEngagement>{};
  for (final p in plays) {
    final album = p.albumId;
    if (album == null) continue;
    final e = out[album] ?? (plays: 0, rated: false);
    out[album] = (plays: e.plays + p.playCount, rated: e.rated || rated(p.trackId));
  }
  return out;
}

/// "min – max" (en dash, spaces) or one year; null without years.
String? artistActiveSpan(List<Album> releases) {
  final years = releases.map((r) => r.year).whereType<int>().toList();
  if (years.isEmpty) return null;
  final min = years.reduce((a, b) => a < b ? a : b);
  final max = years.reduce((a, b) => a > b ? a : b);
  return min == max ? '$min' : '$min – $max';
}

/// Loads the artist and prefetches its first six releases.
class ArtistDetailNotifier extends Notifier<ArtistDetailState> {
  ArtistDetailNotifier(this.artistId);

  final MediaId artistId;
  int _generation = 0;

  static const prefetchReleases = 6;

  @override
  ArtistDetailState build() {
    _load(ref.watch(detailCacheProvider));
    return const ArtistDetailLoading();
  }

  /// A filter chip: the one on (All shows every release).
  void setFilter(ReleaseKindFilter filter) {
    final s = state;
    if (s is ArtistDetailContent) state = s.copyWith(filter: filter);
  }

  void toggleShowAll() {
    final s = state;
    if (s is ArtistDetailContent) state = s.copyWith(showAll: !s.showAll);
  }

  Future<void> retry() async {
    state = const ArtistDetailLoading();
    await _load(ref.read(detailCacheProvider));
  }

  Future<void> _load(DetailCache cache) async {
    final gen = ++_generation;
    try {
      final artist = await cache.artist(artistId);
      if (!ref.mounted || gen != _generation) return;
      if (artist == null) {
        state = const ArtistDetailError(notFound: true);
        return;
      }
      final releases = newestReleasesFirst(artist.albums);
      // One row per explicit / clean pair; which one is weighed again once the user's own plays and
      // ratings are read (_reweighTwins).
      final kept = explicitTwinsKept(releases);
      final shown = [for (final i in kept) releases[i]];
      state = ArtistDetailContent(artist: artist, releases: shown, allReleases: releases);
      for (final r in shown.take(prefetchReleases)) {
        cache.prefetchAlbum(r.id);
      }
      _recordVisit(artist);
      if (kept.length != releases.length) unawaited(_reweighTwins(gen, releases, kept));
    } catch (e) {
      if (!ref.mounted || gen != _generation) return;
      state = ArtistDetailError(notFound: false, cause: e, diagnostics: diagnosticReport(e));
    }
  }

  /// Of each explicit / clean pair, the edition the user rated a song of or played more: best-effort, the
  /// page stays as it painted when the read fails.
  Future<void> _reweighTwins(int gen, List<Album> releases, List<int> shownKept) async {
    try {
      final store = await ref.read(memoryStoreProvider.future);
      if (store == null) return;
      final plays = await store.trackPlays();
      final ratings = ref.read(localRatingsProvider);
      final kept = explicitTwinsKept(
        releases,
        engagement: albumEngagement(plays, (track) => ratings[track]?.rating != null),
      );
      if (!ref.mounted || gen != _generation || listEquals(kept, shownKept)) return;
      final s = state;
      if (s is ArtistDetailContent) state = s.copyWith(releases: [for (final i in kept) releases[i]]);
    } catch (_) {
      // Best-effort.
    }
  }

  /// ARTIST / VISITED (home spec item 18).
  void _recordVisit(ArtistDetail artist) {
    unawaited(() async {
      try {
        final log = await ref.read(activityLogProvider.future);
        await log?.record(
          ActivityEvent(
            entityType: ActivityEntityType.artist,
            actionType: ActivityActionType.visited,
            entityId: artist.id.rawId,
            title: artist.name,
            subtitle: 'Artist',
            coverArtKey: artist.coverArt?.storageKey,
            artistId: artist.id.rawId,
            timestampMs: DateTime.now().millisecondsSinceEpoch,
          ),
        );
      } catch (_) {
        // Logging never affects the page.
      }
    }());
  }
}

final artistDetailProvider = NotifierProvider.autoDispose.family<ArtistDetailNotifier, ArtistDetailState, MediaId>(
  ArtistDetailNotifier.new,
);
