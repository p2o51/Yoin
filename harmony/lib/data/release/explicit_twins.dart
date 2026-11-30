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
/// [twinName], the release date down to the precision both give, and the artist, kind and track count when
/// both know them. The length is not compared. [collapse] keeps the rated one, else the more played, else
/// the one the content preference asks for (explicit unless the user wants clean).
abstract final class ExplicitTwins {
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
    if (!AlbumDuplicates.sameDate(a.releaseDate, b.releaseDate)) return false;
    if (a.kind != null && b.kind != null && a.kind != b.kind) return false;
    if (a.trackCount != null && b.trackCount != null && a.trackCount != b.trackCount) return false;
    return true;
  }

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

  /// The indices of [releases] to show, in list order, one per twin pair; the kept one takes the earlier
  /// copy's place.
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
      } else if (p > i) {
        kept.add(prefers(releases[i], releases[p], preferClean: preferClean) ? i : p);
      }
    }
    return kept;
  }
}
