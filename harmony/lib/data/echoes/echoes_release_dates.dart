// Every account's library albums with a day-precise release date (Android
// Room `library_album_dates`, iOS EchoesReleaseDates): what 回响's
// anniversaries are read from without the network. Written from the account
// in use's album list (read at most once a day by Home's Echoes); kept per
// account on the key-value store under `echoes.release_dates.v1.<profileId>`.
import 'dart:convert';

import 'package:flutter/foundation.dart';

import '../../platform/storage/stores.dart';
import '../model/model.dart';
import 'echoes_inputs.dart';
import 'echoes_models.dart';

/// One album's release day.
@immutable
final class EchoReleaseRow {
  const EchoReleaseRow({
    required this.albumId,
    required this.name,
    required this.artist,
    this.coverKey,
    required this.year,
    required this.month,
    required this.day,
  });

  final String albumId;
  final String name;
  final String artist;
  final String? coverKey;
  final int year;
  final int month;
  final int day;

  /// [album] as its row; null without a day-precise date.
  static EchoReleaseRow? of(Album album) {
    final date = album.parsedReleaseDate;
    final month = date?.month;
    final day = date?.day;
    if (date == null || month == null || day == null) return null;
    return EchoReleaseRow(
      albumId: album.id.rawId,
      name: album.name,
      artist: album.artist ?? '',
      coverKey: album.coverArt?.storageKey,
      year: date.year,
      month: month,
      day: day,
    );
  }

  Map<String, Object?> toJson() => {
    'i': albumId,
    'n': name,
    'a': artist,
    if (coverKey != null) 'c': coverKey,
    'y': year,
    'm': month,
    'd': day,
  };

  static EchoReleaseRow? fromJson(Object? json) {
    if (json is! Map) return null;
    final id = json['i'];
    final y = json['y'];
    final m = json['m'];
    final d = json['d'];
    if (id is! String || id.isEmpty || y is! int || m is! int || d is! int) return null;
    return EchoReleaseRow(
      albumId: id,
      name: json['n'] is String ? json['n'] as String : '',
      artist: json['a'] is String ? json['a'] as String : '',
      coverKey: json['c'] is String ? json['c'] as String : null,
      year: y,
      month: m,
      day: d,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is EchoReleaseRow &&
      other.albumId == albumId &&
      other.name == name &&
      other.artist == artist &&
      other.coverKey == coverKey &&
      other.year == year &&
      other.month == month &&
      other.day == day;

  @override
  int get hashCode => Object.hash(albumId, name, artist, coverKey, year, month, day);
}

/// One account's kept rows: its provider, when its list was last read, the rows.
@immutable
final class EchoReleaseAccount {
  const EchoReleaseAccount({required this.provider, required this.updatedAt, required this.rows});

  final String provider;
  final int updatedAt;
  final List<EchoReleaseRow> rows;

  /// [profileId]'s releases, only those on [monthDays] (`month * 100 + day`) or, null, all of them.
  List<EchoRelease> releases(String profileId, {Set<int>? monthDays}) => [
    for (final r in rows)
      if (monthDays == null || monthDays.contains(r.month * 100 + r.day))
        EchoRelease(
          albumKey: echoKey(profileId, MediaId(provider, r.albumId)),
          albumName: r.name,
          artist: r.artist,
          coverKey: r.coverKey,
          released: EchoDate(r.year, r.month, r.day),
        ),
  ];
}

final class EchoesReleaseDates {
  EchoesReleaseDates(this._store);

  final KeyValueStore _store;

  static String keyFor(String profileId) => 'echoes.release_dates.v1.$profileId';

  /// [albums] (a list as the service gave it) as rows: day-precise dates only, each album once.
  static List<EchoReleaseRow> rowsOf(Iterable<Album> albums) {
    final seen = <String>{};
    final rows = <EchoReleaseRow>[];
    for (final a in albums) {
      final row = EchoReleaseRow.of(a);
      if (row != null && seen.add(row.albumId)) rows.add(row);
    }
    return rows;
  }

  Future<EchoReleaseAccount?> read(String profileId) async {
    try {
      final raw = await _store.read(keyFor(profileId));
      if (raw == null) return null;
      final json = jsonDecode(raw);
      if (json is! Map || json['p'] is! String || json['u'] is! int || json['r'] is! List) return null;
      return EchoReleaseAccount(
        provider: json['p'] as String,
        updatedAt: json['u'] as int,
        rows: [for (final r in json['r'] as List) ?EchoReleaseRow.fromJson(r)],
      );
    } catch (_) {
      return null;
    }
  }

  /// [profileId]'s whole list read again ([albums], the list as it is now), at [nowMs].
  Future<void> record(String profileId, String provider, Iterable<Album> albums, {required int nowMs}) async {
    final rows = rowsOf(albums);
    try {
      await _store.write(
        keyFor(profileId),
        jsonEncode({
          'p': provider,
          'u': nowMs,
          'r': [for (final r in rows) r.toJson()],
        }),
      );
    } catch (_) {
      // Best effort: the next day's read tries again.
    }
  }

  /// The releases of [profileOrder]'s accounts (the account in use first: its copy of an album saved twice
  /// wins), only those on [monthDays] or, null, all of them.
  Future<List<EchoRelease>> releases(List<String> profileOrder, {Set<int>? monthDays}) async => [
    for (final id in profileOrder) ...?(await read(id))?.releases(id, monthDays: monthDays),
  ];

  /// Accounts removed since: their dates go too.
  Future<void> forget(String profileId) async {
    try {
      await _store.write(keyFor(profileId), null);
    } catch (_) {}
  }
}
