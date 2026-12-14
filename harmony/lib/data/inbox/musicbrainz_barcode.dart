/// An album by its EAN / UPC barcode, from MusicBrainz
/// (`GET /ws/2/release?query=barcode:…`; Android
/// data/remote/musicbrainz/MusicBrainzBarcodeClient.kt): free, no key, one
/// request a second, a User-Agent naming the app. The Inbox's "scan an album
/// barcode" asks it, then finds that album in each account by its title and artist.
library;

import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

/// The release an album barcode names: its title, credited artist, year, track count and front cover.
@immutable
final class BarcodeRelease {
  const BarcodeRelease({required this.title, required this.artist, this.year, this.trackCount, this.coverUrl});
  final String title;
  final String artist;
  final int? year;
  final int? trackCount;

  /// Cover Art Archive's front cover for the release (may 404 when MusicBrainz has none).
  final String? coverUrl;
}

class MusicBrainzBarcodeClient {
  MusicBrainzBarcodeClient(this._client, {this.baseUrl = 'https://musicbrainz.org', int Function()? clock})
    : _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  final http.Client _client;
  final String baseUrl;
  final int Function() _clock;
  int _lastRequestAt = 0;
  Future<void> _turn = Future.value();

  static const userAgent = 'Yoin/1 ( https://github.com/p2o51/Yoin )';
  static const _minGapMs = 1100;

  /// Digits only, as an EAN-13, UPC-A or EAN-8 has them; null for anything else.
  static String? normalize(String barcode) {
    final digits = barcode.replaceAll(RegExp(r'[^0-9]'), '');
    return digits.length >= 8 && digits.length <= 14 ? digits : null;
  }

  /// The release, or null when MusicBrainz doesn't know the code. Throws on a network or server failure.
  Future<BarcodeRelease?> release(String barcode) async {
    final code = normalize(barcode);
    if (code == null) return null;
    final previous = _turn;
    final done = Completer<void>();
    _turn = done.future;
    try {
      await previous;
      final wait = _lastRequestAt + _minGapMs - _clock();
      if (wait > 0) await Future<void>.delayed(Duration(milliseconds: wait));
      try {
        final response = await _client
            .get(
              Uri.parse(
                '$baseUrl/ws/2/release',
              ).replace(queryParameters: {'query': 'barcode:$code', 'fmt': 'json', 'limit': '5'}),
              headers: const {'User-Agent': userAgent, 'Accept': 'application/json'},
            )
            .timeout(const Duration(seconds: 15));
        if (response.statusCode == 404) return null;
        if (response.statusCode < 200 || response.statusCode > 299) {
          throw http.ClientException('MusicBrainz ${response.statusCode}');
        }
        return parse(utf8.decode(response.bodyBytes, allowMalformed: true));
      } finally {
        _lastRequestAt = _clock();
      }
    } finally {
      done.complete();
    }
  }

  @visibleForTesting
  static BarcodeRelease? parse(String body) {
    Object? root;
    try {
      root = jsonDecode(body);
    } catch (_) {
      return null;
    }
    if (root is! Map) return null;
    final releases = [
      for (final r in (root['releases'] as List?) ?? const [])
        if (r is Map) r,
    ];
    final release = releases.where((r) => r['title'] is String && (r['title'] as String).trim().isNotEmpty).firstOrNull;
    if (release == null) return null;
    final credits = [
      for (final c in (release['artist-credit'] as List?) ?? const [])
        if (c is Map) c,
    ];
    final artist = credits
        .map((c) => '${c['name'] is String ? c['name'] : ''}${c['joinphrase'] is String ? c['joinphrase'] : ''}')
        .join()
        .trim();
    final id = release['id'] is String ? release['id'] as String : null;
    final date = release['date'] is String ? release['date'] as String : null;
    final count = release['track-count'];
    return BarcodeRelease(
      title: (release['title'] as String).trim(),
      artist: artist,
      year: date == null ? null : int.tryParse(date.length >= 4 ? date.substring(0, 4) : date),
      trackCount: count is num ? count.toInt() : null,
      coverUrl: id == null ? null : 'https://coverartarchive.org/release/$id/front-500',
    );
  }
}
