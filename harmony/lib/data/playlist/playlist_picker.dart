// The rules of "Add to playlist" (Spotify's "Saved in" sheet, YOI-49). Dart
// port of :shared `playlist/PlaylistPicker.kt`, field for field, so Android's
// PlaylistPickerSheet, the Mac's PlaylistPopover, iOS and HarmonyOS stage the
// same toggles, order the same rows and say the same thing when the sheet
// closes. :shared has no golden JSON for it: harmony/test/data/playlist/
// playlist_picker_test.dart replays PlaylistPickerTest.kt case for case.
//
// Nothing here talks to a service. A playlist is known by its id string; the
// app keeps the id → row mapping.
import 'package:flutter/foundation.dart';

import '../search/search_match.dart';
import '../search/search_row_match.dart';

/// The sheet's two orders. [recent] is the default (owner 2026-12-07, YOI-49).
enum PlaylistPickerSort { recent, alphabetical }

/// One playlist as the picker orders it.
///
/// [updatedAtMs] is when it last changed, where the service can tell (Subsonic
/// `changed`, Apple Music `lastModifiedDate`); null when unknown.
/// [libraryIndex] is its place in the service's own list, the tie-break and
/// the fallback.
@immutable
class PickerPlaylist {
  const PickerPlaylist(this.id, this.name, this.updatedAtMs, this.libraryIndex);

  final String id;
  final String name;
  final int? updatedAtMs;
  final int libraryIndex;

  @override
  bool operator ==(Object other) =>
      other is PickerPlaylist &&
      other.id == id &&
      other.name == name &&
      other.updatedAtMs == updatedAtMs &&
      other.libraryIndex == libraryIndex;

  @override
  int get hashCode => Object.hash(id, name, updatedAtMs, libraryIndex);

  @override
  String toString() => 'PickerPlaylist($id, $name, $updatedAtMs, $libraryIndex)';
}

abstract final class PlaylistPickerOrder {
  /// [PlaylistPickerSort.recent]: newest change first; playlists with no known
  /// time after them, in library order. [PlaylistPickerSort.alphabetical]: by
  /// name, case-blind, ties in library order. Stable, as Kotlin's sortedWith.
  static List<PickerPlaylist> sort(List<PickerPlaylist> playlists, PlaylistPickerSort sort) {
    final indexed = [for (final (i, p) in playlists.indexed) (i, p)];
    int compare((int, PickerPlaylist) a, (int, PickerPlaylist) b) {
      final x = a.$2;
      final y = b.$2;
      int c;
      switch (sort) {
        case PlaylistPickerSort.recent:
          c = (x.updatedAtMs == null ? 1 : 0).compareTo(y.updatedAtMs == null ? 1 : 0);
          if (c == 0 && x.updatedAtMs != null && y.updatedAtMs != null) c = y.updatedAtMs!.compareTo(x.updatedAtMs!);
          if (c == 0) c = x.libraryIndex.compareTo(y.libraryIndex);
        case PlaylistPickerSort.alphabetical:
          c = x.name.trim().toLowerCase().compareTo(y.name.trim().toLowerCase());
          if (c == 0) c = x.libraryIndex.compareTo(y.libraryIndex);
      }
      return c != 0 ? c : a.$1.compareTo(b.$1);
    }

    indexed.sort(compare);
    return [for (final (_, p) in indexed) p];
  }

  /// Whether Recent can mean anything: some playlist has a time. Otherwise it is library order.
  static bool hasTimes(List<PickerPlaylist> playlists) => playlists.any((p) => p.updatedAtMs != null);

  /// Whether [name] holds every word of [query], as Library search reads a row. A blank query matches everything.
  static bool matches(String name, String query) => holds(name, SearchQuery(query));

  static bool holds(String name, SearchQuery typed) => typed.isBlank || typed.holds([name]);
}

/// The rows the sheet shows, in order: [savedIn] (the playlists that held the
/// song when the sheet opened — fixed for the sheet's life, so a toggle never
/// moves a row) and [others]. While a query is in, everything that matches is
/// in [others] and [savedIn] is empty, as on the Mac.
@immutable
class PickerSections {
  const PickerSections(this.savedIn, this.others);

  final List<String> savedIn;
  final List<String> others;

  @override
  bool operator ==(Object other) =>
      other is PickerSections && listEquals(other.savedIn, savedIn) && listEquals(other.others, others);

  @override
  int get hashCode => Object.hash(Object.hashAll(savedIn), Object.hashAll(others));

  @override
  String toString() => 'PickerSections($savedIn, $others)';
}

/// What the user has staged, nothing written yet. [holding] is what the
/// service holds (a playlist missing from it is not known to hold the song);
/// [staged] the rows the user flipped; [creates] new playlists to make when
/// the sheet closes, newest first, each pre-selected; [likedInitial] the heart
/// when the sheet opened (null: no Liked row — several songs, or a service
/// without favourites).
@immutable
class PlaylistPicks {
  const PlaylistPicks({
    this.holding = const {},
    this.staged = const {},
    this.creates = const [],
    this.likedInitial,
    this.likedStaged,
  });

  final Map<String, bool> holding;
  final Map<String, bool> staged;
  final List<String> creates;
  final bool? likedInitial;
  final bool? likedStaged;

  /// Kotlin's data-class copy; [likedInitial] / [likedStaged] take a thunk so
  /// null can be passed on purpose.
  PlaylistPicks copyWith({
    Map<String, bool>? holding,
    Map<String, bool>? staged,
    List<String>? creates,
    bool? Function()? likedInitial,
    bool? Function()? likedStaged,
  }) => PlaylistPicks(
    holding: holding ?? this.holding,
    staged: staged ?? this.staged,
    creates: creates ?? this.creates,
    likedInitial: likedInitial == null ? this.likedInitial : likedInitial(),
    likedStaged: likedStaged == null ? this.likedStaged : likedStaged(),
  );

  bool isOn(String id) => staged[id] ?? holding[id] ?? false;

  bool isPending(String id) {
    final s = staged[id];
    return s != null && s != (holding[id] ?? false);
  }

  bool get likedOn => likedStaged ?? likedInitial ?? false;

  bool get likedPending => likedStaged != null && likedStaged != likedInitial;

  int get changeCount => staged.keys.where(isPending).length + creates.length + (likedPending ? 1 : 0);

  PlaylistPicks toggle(String id) {
    final next = !isOn(id);
    final held = holding[id] ?? false;
    return copyWith(staged: next == held ? ({...staged}..remove(id)) : {...staged, id: next});
  }

  PlaylistPicks toggleLiked() {
    final initial = likedInitial;
    if (initial == null) return this;
    final next = !likedOn;
    return copyWith(likedStaged: () => next == initial ? null : next);
  }

  /// A new playlist named [name] (trimmed), pre-selected; a blank name or one
  /// already staged (case-blind) changes nothing.
  PlaylistPicks stageCreate(String name) {
    final t = name.trim();
    if (t.isEmpty || creates.any((c) => c.toLowerCase() == t.toLowerCase())) return this;
    return copyWith(creates: [t, ...creates]);
  }

  /// Kotlin's `creates - name`: every copy of [name] goes.
  PlaylistPicks unstageCreate(String name) => copyWith(creates: [for (final c in creates) if (c != name) c]);

  /// Answers from the Saved in scan. A staged flip that now matches what the
  /// service holds stops being a change (the user ticked a row the scan then
  /// found already ticked).
  PlaylistPicks withHolding(Map<String, bool> answers) {
    final merged = {...holding, ...answers};
    return copyWith(
      holding: merged,
      staged: {
        for (final e in staged.entries)
          if (e.value != (merged[e.key] ?? false)) e.key: e.value,
      },
    );
  }

  /// What closing the sheet writes. Order: creates (oldest first), then the
  /// flipped playlists in [order] (default: the order they were staged).
  PlaylistEditPlan plan({List<String>? order}) {
    final ids = order ?? staged.keys.toList();
    final pending = [
      ...ids.where(isPending),
      ...staged.keys.where((id) => !ids.contains(id) && isPending(id)),
    ];
    return PlaylistEditPlan(
      adds: [for (final id in pending) if (staged[id] == true) id],
      removes: [for (final id in pending) if (staged[id] == false) id],
      creates: creates.reversed.toList(),
      like: likedPending ? likedStaged : null,
    );
  }

  /// The sheet's rows for [sorted] (already in the chosen order) and [query].
  PickerSections sections(List<PickerPlaylist> sorted, String query) {
    if (query.trim().isNotEmpty) {
      final typed = SearchQuery(query);
      return PickerSections(const [], [
        for (final p in sorted)
          if (PlaylistPickerOrder.holds(p.name, typed)) p.id,
      ]);
    }
    return PickerSections(
      [for (final p in sorted) if (holding[p.id] == true) p.id],
      [for (final p in sorted) if (holding[p.id] != true) p.id],
    );
  }

  @override
  bool operator ==(Object other) =>
      other is PlaylistPicks &&
      mapEquals(other.holding, holding) &&
      mapEquals(other.staged, staged) &&
      listEquals(other.creates, creates) &&
      other.likedInitial == likedInitial &&
      other.likedStaged == likedStaged;

  @override
  int get hashCode => Object.hash(
    Object.hashAllUnordered(holding.entries.map((e) => Object.hash(e.key, e.value))),
    Object.hashAllUnordered(staged.entries.map((e) => Object.hash(e.key, e.value))),
    Object.hashAll(creates),
    likedInitial,
    likedStaged,
  );
}

/// The writes closing the sheet makes: playlist ids to add the songs to / take
/// them out of, names to create, the heart.
@immutable
class PlaylistEditPlan {
  const PlaylistEditPlan({this.adds = const [], this.removes = const [], this.creates = const [], this.like});

  final List<String> adds;
  final List<String> removes;
  final List<String> creates;
  final bool? like;

  bool get isEmpty => adds.isEmpty && removes.isEmpty && creates.isEmpty && like == null;

  @override
  bool operator ==(Object other) =>
      other is PlaylistEditPlan &&
      listEquals(other.adds, adds) &&
      listEquals(other.removes, removes) &&
      listEquals(other.creates, creates) &&
      other.like == like;

  @override
  int get hashCode => Object.hash(Object.hashAll(adds), Object.hashAll(removes), Object.hashAll(creates), like);
}

/// The one line after the sheet closes (the Mac's `commitPlaylistEdits`):
/// "Added to X", "Added to X and N more", "Removed from X", "Removed from X
/// and N more", or "Updated N playlists" for a mix. Favorites counts as a
/// playlist here.
@immutable
sealed class PlaylistEditSummary {
  const PlaylistEditSummary();

  static PlaylistEditSummary? of(List<String> added, List<String> removed) {
    if (added.isEmpty && removed.isEmpty) return null;
    if (removed.isEmpty) return PlaylistEditSummaryAdded(added.first, added.length - 1);
    if (added.isEmpty) return PlaylistEditSummaryRemoved(removed.first, removed.length - 1);
    return PlaylistEditSummaryUpdated(added.length + removed.length);
  }
}

final class PlaylistEditSummaryAdded extends PlaylistEditSummary {
  const PlaylistEditSummaryAdded(this.first, this.more);
  final String first;
  final int more;

  @override
  bool operator ==(Object other) => other is PlaylistEditSummaryAdded && other.first == first && other.more == more;
  @override
  int get hashCode => Object.hash('added', first, more);
}

final class PlaylistEditSummaryRemoved extends PlaylistEditSummary {
  const PlaylistEditSummaryRemoved(this.first, this.more);
  final String first;
  final int more;

  @override
  bool operator ==(Object other) => other is PlaylistEditSummaryRemoved && other.first == first && other.more == more;
  @override
  int get hashCode => Object.hash('removed', first, more);
}

final class PlaylistEditSummaryUpdated extends PlaylistEditSummary {
  const PlaylistEditSummaryUpdated(this.count);
  final int count;

  @override
  bool operator ==(Object other) => other is PlaylistEditSummaryUpdated && other.count == count;
  @override
  int get hashCode => Object.hash('updated', count);
}
