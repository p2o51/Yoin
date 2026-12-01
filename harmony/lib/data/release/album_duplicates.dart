/// Duplicate-release detection (port of :shared `com.gpo.yoin.shared.release.AlbumDuplicates`).
///
/// Pure rules pinned by `shared/src/commonTest/resources/golden/album-link.json`.
library;

import 'package:flutter/foundation.dart';

import '../model/model.dart';

/// One copy of a release as a service lists it, for [AlbumDuplicates]. Every field but [name] may
/// be null: a field only tells two copies apart when both of them know it.
@immutable
final class AlbumCopy {
  const AlbumCopy({
    required this.name,
    this.artist,
    this.releaseDate,
    this.trackCount,
    this.durationSec,
    this.rating,
    this.kind,
  });

  final String name;
  final String? artist;
  final String? releaseDate;
  final int? trackCount;
  final int? durationSec;
  final ContentRating? rating;
  final ReleaseType? kind;

  AlbumCopy copyWith({
    String? name,
    String? artist,
    String? releaseDate,
    int? trackCount,
    int? durationSec,
    ContentRating? rating,
    ReleaseType? kind,
  }) => AlbumCopy(
    name: name ?? this.name,
    artist: artist ?? this.artist,
    releaseDate: releaseDate ?? this.releaseDate,
    trackCount: trackCount ?? this.trackCount,
    durationSec: durationSec ?? this.durationSec,
    rating: rating ?? this.rating,
    kind: kind ?? this.kind,
  );

  @override
  bool operator ==(Object other) =>
      other is AlbumCopy &&
      other.name == name &&
      other.artist == artist &&
      other.releaseDate == releaseDate &&
      other.trackCount == trackCount &&
      other.durationSec == durationSec &&
      other.rating == rating &&
      other.kind == kind;

  @override
  int get hashCode => Object.hash(name, artist, releaseDate, trackCount, durationSec, rating, kind);
}

abstract final class AlbumDuplicates {
  static const int durationSlackPerTrackSec = 2;
  static const int durationSlackMinSec = 2;

  static bool likelySameRelease(AlbumCopy a, AlbumCopy b) {
    final name = normalizedName(a.name);
    if (name.isEmpty || name != normalizedName(b.name)) return false;
    final aArtist = nonEmptyNormalized(a.artist);
    final bArtist = nonEmptyNormalized(b.artist);
    if (aArtist != null && bArtist != null && aArtist != bArtist) return false;
    if (!sameDate(a.releaseDate, b.releaseDate)) return false;
    if (a.kind != null && b.kind != null && a.kind != b.kind) return false;
    if (a.trackCount != null && b.trackCount != null && a.trackCount != b.trackCount) return false;
    if (a.rating != null && b.rating != null && a.rating != b.rating) return false;
    final aLength = a.durationSec;
    final bLength = b.durationSec;
    if (aLength != null && bLength != null && aLength > 0 && bLength > 0) {
      final tracks = a.trackCount ?? b.trackCount ?? 1;
      final slack = durationSlackPerTrackSec * tracks > durationSlackMinSec
          ? durationSlackPerTrackSec * tracks
          : durationSlackMinSec;
      if ((aLength - bLength).abs() > slack) return false;
    }
    return true;
  }

  /// Normalizes [name] for release comparison: lower case, full-width ASCII and ideographic/NBSP
  /// spaces mapped to plain ASCII, curly quotes/primes to straight ones, dashes/minus to `-`,
  /// collapsed whitespace, trimmed. Nothing is removed.
  static String normalizedName(String name) {
    final out = StringBuffer();
    var space = false;
    for (final unit in name.codeUnits) {
      final int mapped;
      if (unit >= 0xFF01 && unit <= 0xFF5E) {
        mapped = unit - 0xFEE0;
      } else if (unit == 0x3000 || unit == 0x00A0) {
        mapped = 0x20;
      } else if (unit == 0x2018 ||
          unit == 0x2019 ||
          unit == 0x201B ||
          unit == 0x2032 ||
          unit == 0x00B4 ||
          unit == 0x0060) {
        mapped = 0x27; // '
      } else if (unit == 0x201C || unit == 0x201D || unit == 0x201F || unit == 0x2033) {
        mapped = 0x22; // "
      } else if (unit == 0x2010 ||
          unit == 0x2011 ||
          unit == 0x2012 ||
          unit == 0x2013 ||
          unit == 0x2014 ||
          unit == 0x2015 ||
          unit == 0x2212) {
        mapped = 0x2D; // -
      } else {
        mapped = unit;
      }
      if (_isWhitespace(mapped)) {
        space = out.isNotEmpty;
        continue;
      }
      if (space) out.writeCharCode(0x20);
      space = false;
      out.write(String.fromCharCode(mapped).toLowerCase());
    }
    return out.toString();
  }

  /// [normalizedName] of [value], null when absent or blank after normalizing.
  static String? nonEmptyNormalized(String? value) {
    if (value == null) return null;
    final n = normalizedName(value);
    return n.isEmpty ? null : n;
  }

  static bool _isWhitespace(int codeUnit) =>
      codeUnit == 0x20 ||
      codeUnit == 0x09 ||
      codeUnit == 0x0A ||
      codeUnit == 0x0D ||
      codeUnit == 0x0B ||
      codeUnit == 0x0C ||
      codeUnit == 0x0085 ||
      codeUnit == 0x1680 ||
      (codeUnit >= 0x2000 && codeUnit <= 0x200A) ||
      codeUnit == 0x2028 ||
      codeUnit == 0x2029 ||
      codeUnit == 0x202F ||
      codeUnit == 0x205F;

  /// Dates down to the precision both give; neither dated matches, one dated does not.
  static bool sameDate(String? a, String? b) {
    final x = _dateParts(a);
    final y = _dateParts(b);
    if (x == null || y == null) return x == null && y == null;
    final count = x.length < y.length ? x.length : y.length;
    for (var i = 0; i < count; i++) {
      if (x[i] != y[i]) return false;
    }
    return true;
  }

  static List<int>? _dateParts(String? date) {
    final trimmed = date?.trim();
    if (trimmed == null || trimmed.isEmpty) return null;
    final parts = trimmed.split('-');
    final take = parts.length < 3 ? parts.length : 3;
    final numbers = <int>[];
    for (var i = 0; i < take; i++) {
      final parsed = int.tryParse(parts[i]);
      if (parsed == null) return null;
      numbers.add(parsed);
    }
    if (numbers.isEmpty || numbers.first <= 0) return null;
    return numbers;
  }
}
