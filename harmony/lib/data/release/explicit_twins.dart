/// Explicit / clean twins (port of :shared `com.gpo.yoin.shared.release.ExplicitTwins`).
///
/// Pure rules pinned by `shared/src/commonTest/resources/golden/release-twins.json`: a service lists a
/// release's explicit and clean editions as two albums, and the artist page shows one row for the pair
/// (owner 2026-11-27, SZA's "SOS Deluxe: LANA" twice on Apple Music).
library;

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import 'album_duplicates.dart';

/// One release on an artist's list, for [ExplicitTwins.collapse]: what it shows ([copy]) and what the user
/// has done with it in Yoin: [plays] of its songs and whether one of them is [rated].
@immutable
final class TwinCandidate {
  const TwinCandidate({required this.copy, this.plays = 0, this.rated = false});

  final AlbumCopy copy;
  final int plays;
  final bool rated;
}

/// Two copies are twins when one is rated explicit and the other clean (both must say), they share
/// [twinName], and the artist and kind when both know them. With both track counts known, equal counts pair
/// whatever the dates and different counts never do; with a count missing, the dates decide ([twinDates]:
/// within [dateSlackDays] days when both give a full day). The length is not compared. [collapse] keeps the
/// rated one, else the more played, else the one the content preference asks for (explicit unless the user
/// wants clean).
abstract final class ExplicitTwins {
  /// How many days apart two full release dates of one release's editions may be (Apple delivers the clean
  /// edition a day or two either side of the explicit one; see the Kotlin rule for the survey behind it).
  static const dateSlackDays = 2;

  static const _editionWords = ['clean', 'explicit', 'edited'];

  static bool areTwins(AlbumCopy a, AlbumCopy b) => _areTwins(a, b, twinName(a.name), twinName(b.name));

  static bool _areTwins(AlbumCopy a, AlbumCopy b, String aName, String bName) {
    final pair = {a.rating, b.rating};
    if (pair.length != 2 || !pair.contains(ContentRating.explicit) || !pair.contains(ContentRating.clean)) {
      return false;
    }
    if (aName.isEmpty || aName != bName) return false;
    final aArtist = AlbumDuplicates.nonEmptyNormalized(a.artist);
    final bArtist = AlbumDuplicates.nonEmptyNormalized(b.artist);
    if (aArtist != null && bArtist != null && aArtist != bArtist) return false;
    if (a.kind != null && b.kind != null && a.kind != b.kind) return false;
    final aTracks = a.trackCount;
    final bTracks = b.trackCount;
    // Both counts known: equal counts pair whatever the dates (a clean copy is often delivered weeks later).
    if (aTracks != null && bTracks != null) return aTracks == bTracks;
    return twinDates(a.releaseDate, b.releaseDate);
  }

  /// Whether two editions' release dates match: within [dateSlackDays] days when both give a full, valid day
  /// ("yyyy-mm-dd"), else [AlbumDuplicates.sameDate].
  static bool twinDates(String? a, String? b) {
    final x = _epochDay(a);
    final y = _epochDay(b);
    if (x != null && y != null) return (x - y).abs() <= dateSlackDays;
    return AlbumDuplicates.sameDate(a, b);
  }

  /// Days since 1970-01-01 of a full "yyyy-mm-dd" date (a real day, year 1 or later); null otherwise.
  static int? _epochDay(String? date) {
    if (date == null) return null;
    final parts = date.trim().split('-');
    if (parts.length != 3) return null;
    final n = <int>[];
    for (final p in parts) {
      final v = int.tryParse(p);
      if (v == null) return null;
      n.add(v);
    }
    final (y, m, d) = (n[0], n[1], n[2]);
    if (y < 1 || m < 1 || m > 12 || d < 1 || d > _daysIn(y, m)) return null;
    // Howard Hinnant's days_from_civil, for years 1 and later.
    final yy = m <= 2 ? y - 1 : y;
    final era = yy ~/ 400;
    final yoe = yy - era * 400;
    final doy = (153 * (m > 2 ? m - 3 : m + 9) + 2) ~/ 5 + d - 1;
    final doe = yoe * 365 + yoe ~/ 4 - yoe ~/ 100 + doy;
    return era * 146097 + doe - 719468;
  }

  static int _daysIn(int year, int month) => switch (month) {
    2 => (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) ? 29 : 28,
    4 || 6 || 9 || 11 => 30,
    _ => 31,
  };

  /// [name] as two editions are compared: [AlbumDuplicates.normalizedName], then without a closing
  /// " - single" / " - ep", then without a closing "(clean)", "[explicit]", "(edited version)" … Each is
  /// removed once, and never when nothing would be left.
  static String twinName(String name) {
    var n = AlbumDuplicates.normalizedName(name);
    for (final suffix in const [' - single', ' - ep']) {
      if (n.endsWith(suffix) && n.length > suffix.length) {
        n = n.substring(0, n.length - suffix.length);
        break;
      }
    }
    outer:
    for (final word in _editionWords) {
      for (final version in const ['', ' version']) {
        for (final (open, close) in const [('(', ')'), ('[', ']')]) {
          final suffix = ' $open$word$version$close';
          if (n.endsWith(suffix) && n.length > suffix.length) {
            n = n.substring(0, n.length - suffix.length);
            break outer;
          }
        }
      }
    }
    return n;
  }

  /// Whether [a] is kept over its twin [b]: rated, else more played, else rated as the user prefers.
  static bool prefers(TwinCandidate a, TwinCandidate b, {required bool preferClean}) {
    if (a.rated != b.rated) return a.rated;
    if (a.plays != b.plays) return a.plays > b.plays;
    final wanted = preferClean ? ContentRating.clean : ContentRating.explicit;
    return a.copy.rating == wanted;
  }

  /// The indices of [releases] to show, in list order (ascending), one per twin pair; the kept one stays in its
  /// own place, so a list sorted by date stays sorted.
  static List<int> collapse(List<TwinCandidate> releases, {required bool preferClean}) {
    final names = [for (final r in releases) twinName(r.copy.name)];
    final partner = List<int>.filled(releases.length, -1);
    for (var i = 0; i < releases.length; i++) {
      if (partner[i] != -1 || releases[i].copy.rating == null) continue;
      for (var j = i + 1; j < releases.length; j++) {
        if (partner[j] != -1) continue;
        if (_areTwins(releases[i].copy, releases[j].copy, names[i], names[j])) {
          partner[i] = j;
          partner[j] = i;
          break;
        }
      }
    }
    final kept = <int>[];
    for (var i = 0; i < releases.length; i++) {
      final p = partner[i];
      if (p == -1) {
        kept.add(i);
        continue;
      }
      final first = i < p ? i : p;
      final second = i < p ? p : i;
      if (i == (prefers(releases[first], releases[second], preferClean: preferClean) ? first : second)) kept.add(i);
    }
    return kept;
  }
}
