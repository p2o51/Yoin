/// The Apple Music developer token (Android data/remote/applemusic/AppleMusicDeveloperTokenProvider.kt).
///
/// Apple signs nothing for us: an HTTPS service the app operator runs holds
/// the MusicKit private key and hands out short-lived ES256 JWTs as
/// `{"developerToken": "..."}`. This client fetches one, checks its shape and
/// `exp`, and caches it until it runs short. It never sees a private key.
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:http/http.dart' as http;

import '../../platform/storage/stores.dart';
import '../source/network_failure.dart';
import 'apple_music_api.dart';
import 'yoin_token_service.dart';

/// A token with its times in epoch seconds on this device's clock.
final class _CachedToken {
  const _CachedToken(this.token, {required this.fetchedAt, required this.expiresAt});

  final String token;
  final int fetchedAt;
  final int expiresAt;

  static const _clockCorrectionS = 60;

  /// Whether it has more than [seconds] to run at [now]. A clock that now
  /// reads earlier than when the token was fetched was set back, so nothing
  /// says how old the token is: it doesn't count. Small corrections do pass.
  bool hasLeft(int seconds, int now) => now >= fetchedAt - _clockCorrectionS && expiresAt > now + seconds;

  String encode() => jsonEncode({'token': token, 'fetchedAt': fetchedAt, 'expiresAt': expiresAt});

  /// Null for anything [encode] didn't write.
  static _CachedToken? decode(String? raw) {
    if (raw == null) return null;
    try {
      return switch (jsonDecode(raw)) {
        {'token': final String token, 'fetchedAt': final int fetchedAt, 'expiresAt': final int expiresAt} =>
          _CachedToken(token, fetchedAt: fetchedAt, expiresAt: expiresAt),
        _ => null,
      };
    } on FormatException {
      return null;
    }
  }
}

/// Fetches and caches developer tokens from one token service.
///
/// Yoin's own service has two addresses ([appleMusicTokenAddresses]), asked in
/// order until one hands out a usable token: any failure of the first, no
/// connection, an HTTP error or an answer that is no token, goes on to the
/// second. A user's own service keeps its single address. With a store, the
/// token is kept on the device until it expires.
final class AppleMusicDeveloperTokenProvider {
  AppleMusicDeveloperTokenProvider(
    String endpoint, {
    required http.Client client,
    DateTime Function()? now,
    this.timeout = const Duration(seconds: 20),
    this.firstAddressTimeout = const Duration(seconds: 8),
    SecretStore? store,
  }) : _endpoints = [for (final address in appleMusicTokenAddresses(endpoint)) checkedEndpoint(address)],
       _client = client,
       _now = now ?? DateTime.now,
       _store = store;

  /// Where Yoin's token waits between starts, encrypted like the accounts' credentials.
  static const storeKey = 'apple_music.developer_token.v1';

  /// Connecting to a dead address is given up after this long, by the client
  /// Yoin's service is asked with (Android Timeouts.connectMillis).
  static const connectTimeout = Duration(seconds: 4);

  static const _storeReadTimeout = Duration(seconds: 2);

  /// A replacement Apple refuses as well within this long is kept ([reject]).
  static const _replaceAgainS = 60;

  final List<Uri> _endpoints;
  final http.Client _client;
  final DateTime Function() _now;
  final SecretStore? _store;

  /// Android's call timeout for the token service, over all its addresses.
  final Duration timeout;

  /// How long an address with another after it may take.
  final Duration firstAddressTimeout;

  _CachedToken? _cached;
  int? _replacedAt;
  Future<void>? _stored;
  Future<void> _storeWrites = Future.value();
  Future<String>? _inFlight;

  /// [endpoint] as a URI when it is HTTPS (or loopback, for a local service)
  /// and carries no user info; throws [ArgumentError] otherwise.
  static Uri checkedEndpoint(String endpoint) {
    final uri = Uri.tryParse(endpoint.trim());
    if (uri == null || uri.host.isEmpty || uri.userInfo.isNotEmpty) {
      throw ArgumentError.value('<redacted>', 'endpoint', 'Not a usable Apple Music token endpoint');
    }
    final loopback = const {'localhost', '127.0.0.1', '::1'}.contains(uri.host);
    if (!uri.isScheme('https') && !(loopback && uri.isScheme('http'))) {
      throw ArgumentError.value('<redacted>', 'endpoint', 'Apple Music token endpoint must use HTTPS');
    }
    return uri;
  }

  int get _nowSeconds => _now().millisecondsSinceEpoch ~/ 1000;

  /// The cached token while it has more than [minValiditySeconds] left, else a
  /// new one from the service. Concurrent callers share one request. Throws
  /// [AppleMusicApiException] ([AppleMusicFailure.developerTokenUnavailable] or
  /// [AppleMusicFailure.network]).
  Future<String> token({int minValiditySeconds = 60}) async {
    await (_stored ??= _readStore());
    final cached = _cached;
    if (cached != null && cached.hasLeft(minValiditySeconds, _nowSeconds)) return cached.token;
    return _inFlight ??= _fetch().whenComplete(() => _inFlight = null);
  }

  /// Apple answered 401 to [rejected]: drops it, here and in the store. True
  /// when [token] may now give another one, so the request is worth sending
  /// once more. A replacement refused as well within a minute is kept: the
  /// fault isn't that one token's, and every request would ask the service
  /// again. A user's own service: dropped, and the request is not repeated.
  Future<bool> reject(String rejected) async {
    if (_endpoints.length == 1) {
      _forget();
      return false;
    }
    if (_cached?.token != rejected) return true; // a parallel request already dropped it
    final now = _nowSeconds;
    final since = switch (_replacedAt) { final at? => now - at, null => null };
    if (since != null && since >= 0 && since < _replaceAgainS) return false;
    _replacedAt = now;
    _forget();
    return true;
  }

  /// Forgets the token, here and in the store, once a fetch in flight is over.
  Future<void> clear() async {
    await _stored;
    try {
      await _inFlight;
    } catch (_) {
      // Nothing was fetched.
    }
    _forget();
    await _storeWrites;
  }

  void _forget() {
    _cached = null;
    _stored = Future.value();
    _writeStore(null);
  }

  Future<void> _readStore() async {
    try {
      _cached = _CachedToken.decode(await _store?.read(storeKey).timeout(_storeReadTimeout));
    } catch (_) {
      // Unreadable: another fetch replaces it.
    }
  }

  /// One write after another, so a dropped token can't land after its replacement.
  void _writeStore(String? value) {
    final store = _store;
    if (store == null) return;
    _storeWrites = _storeWrites.then((_) => store.write(storeKey, value)).catchError((Object _) {});
  }

  Future<String> _fetch() async {
    final spent = Stopwatch()..start();
    for (final endpoint in _endpoints.take(_endpoints.length - 1)) {
      try {
        return await _fetchFrom(endpoint, firstAddressTimeout);
      } on AppleMusicApiException {
        // The next address.
      }
    }
    return _fetchFrom(_endpoints.last, timeout - spent.elapsed);
  }

  Future<String> _fetchFrom(Uri endpoint, Duration limit) async {
    final http.Response response;
    try {
      final request = http.Request('GET', endpoint)
        ..followRedirects = false
        ..headers['Accept'] = 'application/json';
      response = await _client.send(request).then(http.Response.fromStream).timeout(limit);
    } on TimeoutException {
      throw const AppleMusicApiException(
        AppleMusicFailure.network,
        detail: 'Developer token service timed out',
        networkKind: NetworkFailureKind.timeout,
      );
    } on IOException catch (e) {
      throw AppleMusicApiException(
        AppleMusicFailure.network,
        detail: 'Developer token service unreachable',
        networkKind: networkFailureKindOf(e),
      );
    } on http.ClientException catch (e) {
      throw AppleMusicApiException(
        AppleMusicFailure.network,
        detail: 'Developer token service unreachable',
        networkKind: networkFailureKindOf(e),
      );
    }
    if (response.statusCode != 200) {
      throw AppleMusicApiException(
        AppleMusicFailure.developerTokenUnavailable,
        detail: 'Developer token service unavailable (${response.statusCode})',
      );
    }
    final String? token;
    try {
      final body = jsonDecode(utf8.decode(response.bodyBytes));
      token = body is Map && body['developerToken'] is String ? body['developerToken'] as String : null;
    } on FormatException {
      // Parser messages can quote the body; keep it out.
      throw const AppleMusicApiException(
        AppleMusicFailure.developerTokenUnavailable,
        detail: 'Developer token service returned an invalid response',
      );
    }
    if (token == null || token.isEmpty) {
      throw const AppleMusicApiException(
        AppleMusicFailure.developerTokenUnavailable,
        detail: 'Developer token service returned no token',
      );
    }
    final claims = _developerTokenClaims(token);
    if (claims == null) {
      throw const AppleMusicApiException(
        AppleMusicFailure.developerTokenUnavailable,
        detail: 'Developer token service returned an invalid token',
      );
    }
    final now = _nowSeconds;
    // On a clock that runs behind, `exp` alone would keep the token past its
    // end: no longer than its lifetime.
    final issuedAt = claims.issuedAt;
    final expiresAt = issuedAt == null ? claims.expiresAt : min(claims.expiresAt, now + claims.expiresAt - issuedAt);
    if (expiresAt <= now + 60) {
      throw const AppleMusicApiException(
        AppleMusicFailure.developerTokenUnavailable,
        detail: 'Developer token is expired or expires too soon',
      );
    }
    final cached = _CachedToken(token, fetchedAt: now, expiresAt: expiresAt);
    _cached = cached;
    _writeStore(cached.encode());
    return token;
  }
}

/// The `exp` (epoch seconds) of an ES256 developer JWT, or null for anything
/// else. A shape and freshness check only: Apple verifies the signature.
int? developerTokenExpiry(String token) => _developerTokenClaims(token)?.expiresAt;

({int? issuedAt, int expiresAt})? _developerTokenClaims(String token) {
  final parts = token.split('.');
  if (parts.length != 3 || parts.any((p) => p.trim().isEmpty)) return null;
  try {
    final header = jsonDecode(utf8.decode(base64Url.decode(base64Url.normalize(parts[0]))));
    if (header is! Map || header['alg'] != 'ES256') return null;
    final payload = jsonDecode(utf8.decode(base64Url.decode(base64Url.normalize(parts[1]))));
    if (payload is! Map) return null;
    final expiresAt = _wholeSeconds(payload['exp']);
    return expiresAt == null ? null : (issuedAt: _wholeSeconds(payload['iat']), expiresAt: expiresAt);
  } on FormatException {
    return null;
  }
}

int? _wholeSeconds(Object? value) => switch (value) {
  final int i => i,
  final num n when n == n.truncate() => n.toInt(),
  _ => null,
};
