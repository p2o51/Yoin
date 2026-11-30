/// Per-account storage for album links (Android data/album/AlbumLinkStore.kt) and local
/// album-record option scanning for the scrapbook hint and the `Link to…` picker.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import '../../playback/local_ratings.dart';
import '../../platform/storage/stores.dart';
import '../memory/memory_store.dart';
import '../memory/track_album_links.dart';
import '../model/model.dart';
import '../release/album_duplicates.dart';
import '../sync/sync_contracts.dart';
import 'album_links.dart';

/// Raw stored row on disk. Keeps [stateWire] as stored so a newer client's unknown state is never
/// overwritten or lost when this build reads and writes other pairs.
@immutable
final class RawAlbumLinkRow {
  const RawAlbumLinkRow({
    required this.provider,
    required this.albumIdA,
    required this.albumIdB,
    required this.stateWire,
    required this.updatedAt,
  });

  factory RawAlbumLinkRow.of(AlbumLinkEdge edge) => RawAlbumLinkRow(
    provider: edge.provider,
    albumIdA: edge.albumIdA,
    albumIdB: edge.albumIdB,
    stateWire: edge.state.wire,
    updatedAt: edge.updatedAt,
  );

  final String provider;
  final String albumIdA;
  final String albumIdB;
  final String stateWire;
  final int updatedAt;

  String get pairKey => SyncFormat.compositeKey([provider, albumIdA, albumIdB]);

  /// Decoded edge when [stateWire] is known to this build; null for unknown future states.
  AlbumLinkEdge? toEdge() {
    final state = AlbumLinkState.fromWire(stateWire);
    if (state == null || albumIdA.compareTo(albumIdB) >= 0) return null;
    return AlbumLinkEdge(
      provider: provider,
      albumIdA: albumIdA,
      albumIdB: albumIdB,
      state: state,
      updatedAt: updatedAt,
    );
  }

  Map<String, Object?> toJson() => {
    'p': provider,
    'a': albumIdA,
    'b': albumIdB,
    's': stateWire,
    'u': updatedAt,
  };

  static RawAlbumLinkRow? fromJson(Object? json) {
    if (json is! Map) return null;
    final p = json['p'];
    final a = json['a'];
    final b = json['b'];
    final s = json['s'];
    final u = json['u'];
    if (p is! String || p.isEmpty || a is! String || a.isEmpty || b is! String || b.isEmpty) return null;
    if (a.compareTo(b) >= 0) return null;
    if (s is! String || s.isEmpty || u is! int) return null;
    return RawAlbumLinkRow(provider: p, albumIdA: a, albumIdB: b, stateWire: s, updatedAt: u);
  }
}

/// What the listener left on one album: notes (song notes, album notes, review), scores, plays.
@immutable
final class AlbumLinkCounts {
  const AlbumLinkCounts({this.notes = 0, this.ratings = 0, this.plays = 0});

  final int notes;
  final int ratings;
  final int plays;

  /// Ranking weight: every note and score, and plays as one.
  int get records => notes + ratings + (plays > 0 ? 1 : 0);
  bool get isEmpty => notes == 0 && ratings == 0 && plays == 0;
}

/// One album with records in the active account, as the hint and picker show it.
@immutable
final class AlbumLinkOption {
  const AlbumLinkOption({
    required this.id,
    required this.name,
    required this.artist,
    this.coverArt,
    this.year,
    required this.counts,
    required this.candidate,
  });

  final MediaId id;
  final String name;
  final String artist;
  final CoverRef? coverArt;
  final int? year;
  final AlbumLinkCounts counts;
  final AlbumLinkCandidate candidate;
}

/// Converts a loaded/cached [Album] into the [AlbumCopy] weighed by [AlbumLinks].
AlbumCopy albumToCopy(Album album) {
  final date = album.parsedReleaseDate;
  String? releaseDate;
  if (date != null) {
    final y = date.year.toString().padLeft(4, '0');
    final m = date.month?.toString().padLeft(2, '0');
    final d = date.day?.toString().padLeft(2, '0');
    releaseDate = m == null ? y : (d == null ? '$y-$m' : '$y-$m-$d');
  } else if (album.year != null && album.year! > 0) {
    releaseDate = '${album.year}';
  }
  final songCount = album.songCount;
  final trackLen = album.tracks.isNotEmpty ? album.tracks.length : null;
  final trackCount = songCount != null && trackLen != null
      ? math.max(songCount, trackLen)
      : (songCount ?? trackLen);
  int? durationSec = (album.durationSec ?? 0) > 0 ? album.durationSec : null;
  if (durationSec == null &&
      album.tracks.isNotEmpty &&
      album.tracks.every((t) => (t.durationSec ?? 0) > 0)) {
    durationSec = album.tracks.fold<int>(0, (sum, t) => sum + (t.durationSec ?? 0));
  }
  return AlbumCopy(
    name: album.name,
    artist: (album.artist?.trim().isNotEmpty ?? false) ? album.artist : null,
    releaseDate: releaseDate,
    trackCount: trackCount,
    durationSec: durationSec,
    rating: album.contentRating,
    kind: album.releaseType,
  );
}

/// One account's album-link pairs on [KeyValueStore].
class AlbumLinkStore {
  AlbumLinkStore(this._kv, this.profileId, {int Function()? clock})
    : _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  static const keyPrefix = 'album_links.v1.';
  static const maxOptions = 600;

  static String keyFor(String profileId) => '$keyPrefix$profileId';

  static final Expando<Map<String, AlbumLinkStore>> _shared = Expando<Map<String, AlbumLinkStore>>();

  static AlbumLinkStore shared(KeyValueStore kv, String profileId) =>
      (_shared[kv] ??= {})[profileId] ??= AlbumLinkStore(kv, profileId);

  final KeyValueStore _kv;
  final String profileId;
  final int Function() _clock;
  final StreamController<void> _changes = StreamController<void>.broadcast();
  Future<void> _queue = Future<void>.value();

  Stream<void> get changes => _changes.stream;

  String get _storageKey => keyFor(profileId);

  Future<Map<String, RawAlbumLinkRow>> _readMap() async {
    final raw = await _kv.read(_storageKey);
    if (raw == null || raw.isEmpty) return {};
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return {};
      final map = <String, RawAlbumLinkRow>{};
      for (final item in decoded) {
        final row = RawAlbumLinkRow.fromJson(item);
        if (row != null) map[row.pairKey] = row;
      }
      return map;
    } catch (_) {
      return {};
    }
  }

  Future<void> _writeMap(Map<String, RawAlbumLinkRow> map) async {
    final list = map.values.map((r) => r.toJson()).toList();
    await _kv.write(_storageKey, jsonEncode(list));
    if (!_changes.isClosed) _changes.add(null);
  }

  Future<T> _serialized<T>(Future<T> Function() run) {
    final completer = Completer<T>();
    _queue = _queue.then((_) async {
      try {
        completer.complete(await run());
      } catch (e, st) {
        completer.completeError(e, st);
      }
    });
    return completer.future;
  }

  /// All known-state edges for this account, optionally restricted to [provider].
  Future<List<AlbumLinkEdge>> edges({String? provider}) async {
    final map = await _readMap();
    return [
      for (final row in map.values)
        if (provider == null || row.provider == provider) ?row.toEdge(),
    ];
  }

  /// All raw stored rows (including unknown states) for sync / diagnostics.
  Future<Map<String, RawAlbumLinkRow>> rawRows() => _readMap();

  /// Link [album] and [other] in the same provider.
  Future<void> link(MediaId album, MediaId other, {int? nowMs}) {
    if (album.provider != other.provider || album.rawId == other.rawId) return Future<void>.value();
    return _serialized(() async {
      final map = await _readMap();
      final edge = AlbumLinks.link(album.provider, album.rawId, other.rawId, nowMs ?? _clock());
      final row = RawAlbumLinkRow.of(edge);
      map[row.pairKey] = row;
      await _writeMap(map);
    });
  }

  /// Unlink [album] from its group (live links touching it become `removed` tombstones).
  Future<void> unlink(MediaId album, {int? nowMs}) => _serialized(() async {
    final map = await _readMap();
    final current = [
      for (final row in map.values)
        if (row.provider == album.provider) ?row.toEdge(),
    ];
    final writes = AlbumLinks.unlink(current, AlbumRef(album.provider, album.rawId), nowMs ?? _clock());
    if (writes.isEmpty) return;
    for (final edge in writes) {
      final row = RawAlbumLinkRow.of(edge);
      map[row.pairKey] = row;
    }
    await _writeMap(map);
  });

  /// Remember "Not the same" for [album] and [other] so the hint never asks again.
  Future<void> dismiss(MediaId album, MediaId other, {int? nowMs}) {
    if (album.provider != other.provider || album.rawId == other.rawId) return Future<void>.value();
    return _serialized(() async {
      final map = await _readMap();
      final edge = AlbumLinks.dismiss(album.provider, album.rawId, other.rawId, nowMs ?? _clock());
      final row = RawAlbumLinkRow.of(edge);
      map[row.pairKey] = row;
      await _writeMap(map);
    });
  }

  /// Atomic read-modify-write used by [AlbumLinkSyncAdapter].
  Future<R> syncEdit<R>(R Function(Map<String, RawAlbumLinkRow> rows) edit) => _serialized(() async {
    final map = await _readMap();
    final before = jsonEncode([for (final r in map.values) r.toJson()]);
    final result = edit(map);
    final after = jsonEncode([for (final r in map.values) r.toJson()]);
    if (after != before) await _writeMap(map);
    return result;
  });
}

/// Scans this account's local records in [provider] (disk/cache only, never network) into
/// [AlbumLinkOption] rows for [AlbumLinks.suggest] and [AlbumLinks.pickerRows].
Future<List<AlbumLinkOption>> readAlbumLinkOptions({
  required String provider,
  required MemoryStore memory,
  required Map<MediaId, LocalRating> trackRatings,
  required Map<MediaId, MediaId> trackAlbums,
  required Album? Function(MediaId id) cachedAlbum,
}) async {
  final acc = <String, _OptionAcc>{};
  _OptionAcc? accFor(MediaId? id) {
    if (id == null || id.provider != provider || id.rawId.isEmpty) return null;
    return acc.putIfAbsent(id.rawId, () => _OptionAcc(id.rawId));
  }

  final plays = await memory.albumPlays();
  for (final p in plays) {
    final a = accFor(p.albumId);
    if (a == null) continue;
    a.plays += p.playCount;
    if (a.name == null && p.albumName.trim().isNotEmpty) a.name = p.albumName;
    if (a.artist == null && p.artistName.trim().isNotEmpty) a.artist = p.artistName;
    a.coverArt ??= CoverRef.fromStorageKey(p.coverArtKey);
  }

  final albumNotes = await memory.allAlbumNotes();
  for (final n in albumNotes) {
    if (n.isBlank) continue;
    final a = accFor(n.albumId);
    if (a == null) continue;
    a.notes += 1;
    if (a.name == null && n.albumName.trim().isNotEmpty) a.name = n.albumName;
    if (a.artist == null && n.artist.trim().isNotEmpty) a.artist = n.artist;
  }

  final albumRatings = await memory.albumRatings();
  for (final r in albumRatings.values) {
    final a = accFor(r.albumId);
    if (a == null) continue;
    if (r.hasScore) a.ratings += 1;
    if (r.hasReview) a.notes += 1;
  }

  final songNotes = await memory.songNotes();
  for (final n in songNotes) {
    if (n.isBlank) continue;
    final a = accFor(n.albumId ?? trackAlbums[n.trackId]);
    if (a == null) continue;
    a.notes += 1;
    if (n.title.trim().isNotEmpty) a.titles.add(n.title);
  }

  for (final r in trackRatings.values) {
    if (r.rating == null) continue;
    final a = accFor(trackAlbums[r.trackId]);
    if (a == null) continue;
    a.ratings += 1;
    final cached = cachedAlbum(MediaId(provider, a.rawId));
    if (cached != null) {
      for (final t in cached.tracks) {
        if (t.id == r.trackId && (t.title?.trim().isNotEmpty ?? false)) {
          a.titles.add(t.title!);
          break;
        }
      }
    }
  }

  final options = <AlbumLinkOption>[];
  for (final a in acc.values.take(AlbumLinkStore.maxOptions)) {
    final id = MediaId(provider, a.rawId);
    final cached = cachedAlbum(id);
    final name = a.name ?? ((cached?.name.trim().isNotEmpty ?? false) ? cached!.name : null);
    if (name == null) continue;
    final artist = a.artist ?? cached?.artist ?? '';
    final counts = AlbumLinkCounts(notes: a.notes, ratings: a.ratings, plays: a.plays);
    if (counts.isEmpty) continue;
    final copy = cached != null
        ? albumToCopy(cached).copyWith(name: name, artist: artist.trim().isEmpty ? null : artist)
        : AlbumCopy(name: name, artist: artist.trim().isEmpty ? null : artist);
    final titles = <String>{...a.titles};
    if (cached != null) {
      for (final t in cached.tracks) {
        final title = t.title?.trim();
        if (title != null && title.isNotEmpty) titles.add(title);
      }
    }
    options.add(
      AlbumLinkOption(
        id: id,
        name: name,
        artist: artist,
        coverArt: a.coverArt ?? cached?.coverArt,
        year: cached?.year ?? cached?.parsedReleaseDate?.year,
        counts: counts,
        candidate: AlbumLinkCandidate(
          ref: AlbumRef(provider, a.rawId),
          copy: copy,
          trackTitles: titles.toList(),
          records: counts.records,
        ),
      ),
    );
  }
  return options;
}

class _OptionAcc {
  _OptionAcc(this.rawId);

  final String rawId;
  String? name;
  String? artist;
  CoverRef? coverArt;
  int notes = 0;
  int ratings = 0;
  int plays = 0;
  final List<String> titles = [];
}

/// Convenience helper: builds [TrackAlbumLinkStore] + play-history track→album map for a profile.
Future<Map<MediaId, MediaId>> readTrackAlbumMap(KeyValueStore kv, MemoryStore memory) =>
    loadTrackAlbums(memory, TrackAlbumLinkStore.shared(kv, memory.profileId));
