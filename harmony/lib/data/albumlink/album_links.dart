/// Album links pure rules (Dart port of :shared `com.gpo.yoin.shared.albumlink.AlbumLinks`).
///
/// Every rule is pinned by `shared/src/commonTest/resources/golden/album-link.json` and replayed
/// in `harmony/test/data/albumlink/album_link_golden_test.dart`.
library;

import 'dart:collection';

import 'package:flutter/foundation.dart';

import '../release/album_duplicates.dart';
import '../search/search_match.dart';
import '../search/search_row_match.dart';

/// One album in one account's provider.
@immutable
final class AlbumRef implements Comparable<AlbumRef> {
  const AlbumRef(this.provider, this.albumId);

  final String provider;
  final String albumId;

  @override
  int compareTo(AlbumRef other) {
    final p = provider.compareTo(other.provider);
    return p != 0 ? p : albumId.compareTo(other.albumId);
  }

  @override
  bool operator ==(Object other) => other is AlbumRef && other.provider == provider && other.albumId == albumId;

  @override
  int get hashCode => Object.hash(provider, albumId);

  @override
  String toString() => 'AlbumRef($provider:$albumId)';
}

/// A pair's state. [wire] is stored and synced; never rename it.
enum AlbumLinkState {
  linked('linked'),
  removed('removed'),
  dismissed('dismissed');

  const AlbumLinkState(this.wire);
  final String wire;

  static AlbumLinkState? fromWire(String? wire) {
    if (wire == null) return null;
    for (final s in values) {
      if (s.wire == wire) return s;
    }
    return null;
  }
}

/// One stored album-link pair ([albumIdA] < [albumIdB] in plain string order).
@immutable
final class AlbumLinkEdge {
  const AlbumLinkEdge({
    required this.provider,
    required this.albumIdA,
    required this.albumIdB,
    required this.state,
    required this.updatedAt,
  });

  final String provider;
  final String albumIdA;
  final String albumIdB;
  final AlbumLinkState state;
  final int updatedAt;

  AlbumRef get a => AlbumRef(provider, albumIdA);
  AlbumRef get b => AlbumRef(provider, albumIdB);

  bool touches(AlbumRef album) => album == a || album == b;

  AlbumRef? other(AlbumRef album) {
    if (album == a) return b;
    if (album == b) return a;
    return null;
  }

  AlbumLinkEdge copyWith({AlbumLinkState? state, int? updatedAt}) => AlbumLinkEdge(
    provider: provider,
    albumIdA: albumIdA,
    albumIdB: albumIdB,
    state: state ?? this.state,
    updatedAt: updatedAt ?? this.updatedAt,
  );

  @override
  bool operator ==(Object other) =>
      other is AlbumLinkEdge &&
      other.provider == provider &&
      other.albumIdA == albumIdA &&
      other.albumIdB == albumIdB &&
      other.state == state &&
      other.updatedAt == updatedAt;

  @override
  int get hashCode => Object.hash(provider, albumIdA, albumIdB, state, updatedAt);

  @override
  String toString() => 'AlbumLinkEdge($provider:$albumIdA-$albumIdB ${state.wire}@$updatedAt)';
}

/// An album the listener left records on, weighed by the hint and picker.
@immutable
final class AlbumLinkCandidate {
  const AlbumLinkCandidate({
    required this.ref,
    required this.copy,
    this.trackTitles = const [],
    this.records = 0,
  });

  final AlbumRef ref;
  final AlbumCopy copy;
  final List<String> trackTitles;
  final int records;
}

/// How a candidate relates to the album being viewed, best first.
enum AlbumLinkMatch {
  likelySame('LikelySame'),
  sameName('SameName'),
  sameSongs('SameSongs'),
  other('Other');

  const AlbumLinkMatch(this.wire);
  final String wire;
}

/// One row of the Link-to picker or a hint suggestion.
@immutable
final class AlbumLinkPick {
  const AlbumLinkPick(this.candidate, this.match);

  final AlbumLinkCandidate candidate;
  final AlbumLinkMatch match;
}

/// A track as album links map scores and notes across linked copies.
@immutable
final class AlbumLinkTrack {
  const AlbumLinkTrack({required this.id, required this.title, this.number, this.disc});

  final String id;
  final String title;
  final int? number;
  final int? disc;
}

abstract final class AlbumLinks {
  static const int sameSongsMin = 2;
  static const double sameSongsShare = 0.8;

  // ── pairs ──────────────────────────────────────────────────────────────────────────────────────

  static AlbumLinkEdge edge(String provider, String x, String y, AlbumLinkState state, int updatedAt) {
    if (x == y) throw ArgumentError('an album is not linked to itself');
    final (a, b) = x.compareTo(y) <= 0 ? (x, y) : (y, x);
    return AlbumLinkEdge(provider: provider, albumIdA: a, albumIdB: b, state: state, updatedAt: updatedAt);
  }

  static AlbumLinkEdge link(String provider, String x, String y, int at) =>
      edge(provider, x, y, AlbumLinkState.linked, at);

  static AlbumLinkEdge dismiss(String provider, String x, String y, int at) =>
      edge(provider, x, y, AlbumLinkState.dismissed, at);

  static List<AlbumLinkEdge> unlink(List<AlbumLinkEdge> edges, AlbumRef album, int at) {
    final writes = [
      for (final e in edges)
        if (e.state == AlbumLinkState.linked && e.touches(album))
          e.copyWith(state: AlbumLinkState.removed, updatedAt: at),
    ];
    writes.sort((x, y) {
      var c = x.provider.compareTo(y.provider);
      if (c != 0) return c;
      c = x.albumIdA.compareTo(y.albumIdA);
      return c != 0 ? c : x.albumIdB.compareTo(y.albumIdB);
    });
    return writes;
  }

  // ── groups ─────────────────────────────────────────────────────────────────────────────────────

  static List<List<AlbumRef>> groups(List<AlbumLinkEdge> edges) {
    final parent = <AlbumRef, AlbumRef>{};
    AlbumRef find(AlbumRef x) {
      var root = x;
      while (true) {
        final up = parent[root];
        if (up == null || up == root) return root;
        root = up;
      }
    }

    for (final e in edges) {
      if (e.state != AlbumLinkState.linked) continue;
      final ra = find(e.a);
      parent.putIfAbsent(ra, () => ra);
      final rb = find(e.b);
      parent.putIfAbsent(rb, () => rb);
      if (ra != rb) {
        if (ra.compareTo(rb) < 0) {
          parent[rb] = ra;
        } else {
          parent[ra] = rb;
        }
      }
    }

    final grouped = <AlbumRef, List<AlbumRef>>{};
    for (final node in parent.keys) {
      (grouped[find(node)] ??= []).add(node);
    }
    final result = <List<AlbumRef>>[];
    for (final members in grouped.values) {
      if (members.length < 2) continue;
      members.sort();
      result.add(members);
    }
    result.sort((x, y) => x.first.compareTo(y.first));
    return result;
  }

  static List<AlbumRef> linkedTo(List<AlbumLinkEdge> edges, AlbumRef album) {
    for (final g in groups(edges)) {
      if (g.contains(album)) {
        return [
          for (final member in g)
            if (member != album) member,
        ];
      }
    }
    return const [];
  }

  static AlbumRef canonical(List<AlbumLinkEdge> edges, AlbumRef album) {
    for (final g in groups(edges)) {
      if (g.contains(album)) return g.first;
    }
    return album;
  }

  static Map<AlbumRef, AlbumRef> canonicalMap(List<AlbumLinkEdge> edges) => {
    for (final g in groups(edges))
      for (final member in g) member: g.first,
  };

  static bool decided(List<AlbumLinkEdge> edges, AlbumRef x, AlbumRef y) {
    if (x == y) return true;
    for (final e in edges) {
      if (e.touches(x) && e.other(x) == y) return true;
    }
    return linkedTo(edges, x).contains(y);
  }

  static List<T> distinctByGroup<T>(List<T> items, List<AlbumLinkEdge> edges, AlbumRef Function(T) ref) {
    final canon = canonicalMap(edges);
    final seen = <AlbumRef>{};
    return [
      for (final item in items)
        if (seen.add(canon[ref(item)] ?? ref(item))) item,
    ];
  }

  static int countDistinct(Iterable<AlbumRef> refs, List<AlbumLinkEdge> edges) {
    final canon = canonicalMap(edges);
    return {for (final r in refs) canon[r] ?? r}.length;
  }

  // ── matching ───────────────────────────────────────────────────────────────────────────────────

  static AlbumLinkMatch match(AlbumCopy current, List<String> currentTitles, AlbumLinkCandidate candidate) {
    final other = candidate.copy;
    if (AlbumDuplicates.likelySameRelease(current, other)) return AlbumLinkMatch.likelySame;
    final currentArtist = _nonEmptyNormalized(current.artist);
    final otherArtist = _nonEmptyNormalized(other.artist);
    final sameArtist = currentArtist != null && currentArtist == otherArtist;
    final name = AlbumDuplicates.normalizedName(current.name);
    if (sameArtist && name.isNotEmpty && name == AlbumDuplicates.normalizedName(other.name)) {
      return AlbumLinkMatch.sameName;
    }
    if (sameArtist && _sameSongs(currentTitles, candidate.trackTitles)) return AlbumLinkMatch.sameSongs;
    return AlbumLinkMatch.other;
  }

  static String? _nonEmptyNormalized(String? value) {
    if (value == null) return null;
    final n = AlbumDuplicates.normalizedName(value);
    return n.isEmpty ? null : n;
  }

  static bool _sameSongs(List<String> currentTitles, List<String> recorded) {
    final here = <String>{
      for (final t in currentTitles)
        if (AlbumDuplicates.normalizedName(t) case final n when n.isNotEmpty) n,
    };
    final theirs = <String>{
      for (final t in recorded)
        if (AlbumDuplicates.normalizedName(t) case final n when n.isNotEmpty) n,
    };
    if (theirs.length < sameSongsMin) return false;
    var found = 0;
    for (final t in theirs) {
      if (here.contains(t)) found++;
    }
    return found >= sameSongsMin && found >= theirs.length * sameSongsShare;
  }

  static AlbumLinkPick? suggest({
    required AlbumRef current,
    required AlbumCopy currentCopy,
    required List<String> currentTitles,
    required List<AlbumLinkCandidate> candidates,
    required List<AlbumLinkEdge> edges,
  }) {
    final picks = <AlbumLinkPick>[];
    for (final c in candidates) {
      if (c.ref == current || c.ref.provider != current.provider || c.records <= 0) continue;
      if (decided(edges, current, c.ref)) continue;
      final m = match(currentCopy, currentTitles, c);
      if (m == AlbumLinkMatch.other) continue;
      picks.add(AlbumLinkPick(c, m));
    }
    picks.sort(_comparePicks);
    return picks.firstOrNull;
  }

  static List<AlbumLinkPick> pickerRows({
    required AlbumRef current,
    required AlbumCopy currentCopy,
    required List<String> currentTitles,
    required List<AlbumLinkCandidate> candidates,
    required List<AlbumLinkEdge> edges,
    required String query,
  }) {
    final linked = linkedTo(edges, current).toSet();
    final words = [
      for (final w in AlbumDuplicates.normalizedName(query).split(' '))
        if (w.isNotEmpty) w,
    ];
    // As Library search meets an album: accents, traditional and simplified, name and artist together.
    final typed = SearchQuery(query);
    final seen = <AlbumRef>{};
    final picks = <AlbumLinkPick>[];
    for (final c in candidates) {
      if (c.ref == current || c.ref.provider != current.provider || linked.contains(c.ref) || c.records <= 0) continue;
      final hay = '${AlbumDuplicates.normalizedName(c.copy.name)} ${AlbumDuplicates.normalizedName(c.copy.artist ?? '')}';
      if (!words.every(hay.contains) && !typed.holds([c.copy.name, c.copy.artist])) continue;
      if (!seen.add(c.ref)) continue;
      picks.add(AlbumLinkPick(c, match(currentCopy, currentTitles, c)));
    }
    picks.sort(_comparePicks);
    return picks;
  }

  static int _comparePicks(AlbumLinkPick a, AlbumLinkPick b) {
    var c = a.match.index.compareTo(b.match.index);
    if (c != 0) return c;
    c = b.candidate.records.compareTo(a.candidate.records);
    if (c != 0) return c;
    c = AlbumDuplicates.normalizedName(a.candidate.copy.name).compareTo(
      AlbumDuplicates.normalizedName(b.candidate.copy.name),
    );
    return c != 0 ? c : a.candidate.ref.compareTo(b.candidate.ref);
  }

  // ── tracks ─────────────────────────────────────────────────────────────────────────────────────

  static Map<String, String> mapTracks(List<AlbumLinkTrack> current, List<AlbumLinkTrack> other) {
    final out = <String, String>{};
    final taken = <String>{};
    final byName = <String, Queue<AlbumLinkTrack>>{};
    for (final t in current) {
      final key = AlbumDuplicates.normalizedName(t.title);
      if (key.isNotEmpty) (byName[key] ??= Queue()).addLast(t);
    }
    final unmatched = <AlbumLinkTrack>[];
    for (final t in other) {
      final queue = byName[AlbumDuplicates.normalizedName(t.title)];
      AlbumLinkTrack? hit;
      if (queue != null) {
        for (final candidate in queue) {
          if (!taken.contains(candidate.id)) {
            hit = candidate;
            break;
          }
        }
      }
      if (hit != null) {
        queue!.remove(hit);
        out[t.id] = hit.id;
        taken.add(hit.id);
      } else {
        unmatched.add(t);
      }
    }
    if (current.length == other.length) {
      final byPlace = <(int, int?), AlbumLinkTrack>{
        for (final t in current) (t.disc ?? 1, t.number): t,
      };
      for (final t in unmatched) {
        final number = t.number;
        if (number == null) continue;
        final hit = byPlace[(t.disc ?? 1, number)];
        if (hit != null && !taken.contains(hit.id)) {
          out[t.id] = hit.id;
          taken.add(hit.id);
        }
      }
    }
    return out;
  }
}
