import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/applemusic/yoin_token_service.dart';
import 'package:yoin/data/model/media_id.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/platform/applemusic/apple_music_auth.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/settings/settings_view_model.dart';

const _oldUrl = 'https://yoin-apple-music-token.p2o51willam.workers.dev/token';
const _newHost = 'token.gojyuplus.com';
const _oldHost = 'yoin-apple-music-token.p2o51willam.workers.dev';
const _storeKey = AppleMusicDeveloperTokenProvider.storeKey;

/// Both of Yoin's token addresses and Apple's API behind one client.
class _Servers {
  final hosts = <String>[];
  final appleTokens = <String?>[];
  Future<http.Response> Function() newAddress = () async => http.Response('', 503);
  Future<http.Response> Function() oldAddress = () async => http.Response('', 503);
  http.Response Function(http.Request request) apple = (_) => http.Response('', 500);

  late final http.Client client = MockClient((request) {
    hosts.add(request.url.host);
    switch (request.url.host) {
      case _newHost:
        return newAddress();
      case _oldHost:
        return oldAddress();
    }
    appleTokens.add(request.headers['Authorization']);
    return Future.value(apple(request));
  });
}

String _jwt({required int iat, int lifetime = 3600}) {
  String part(Object value) => base64Url.encode(utf8.encode(jsonEncode(value))).replaceAll('=', '');
  return '${part({'alg': 'ES256'})}.${part({'iat': iat, 'exp': iat + lifetime})}.test-signature';
}

http.Response _answer(String token) => http.Response(jsonEncode({'developerToken': token}), 200);

class _BrokenStore implements SecretStore {
  @override
  Future<String?> read(String key) async => throw PlatformException(code: 'asset');
  @override
  Future<void> write(String key, String? value) async => throw PlatformException(code: 'asset');
}

/// Yoin's token service has two addresses, the first one reachable in mainland
/// China, and its token is kept on the device until it expires (YOI-165).
/// Order: the kept token, the new address, the old one.
void main() {
  late DateTime now;
  late InMemoryStore secrets;
  late _Servers servers;

  int nowS() => now.millisecondsSinceEpoch ~/ 1000;

  setUp(() {
    now = DateTime.utc(2026, 12, 26, 12);
    secrets = InMemoryStore();
    servers = _Servers();
  });

  AppleMusicDeveloperTokenProvider provider({
    String endpoint = yoinAppleMusicTokenServiceUrl,
    Duration firstAddressTimeout = const Duration(seconds: 8),
    SecretStore? store,
  }) => AppleMusicDeveloperTokenProvider(
    endpoint,
    client: servers.client,
    now: () => now,
    firstAddressTimeout: firstAddressTimeout,
    store: store ?? secrets,
  );

  AppleMusicApi api(AppleMusicDeveloperTokenProvider tokens) => AppleMusicApi(
    developerToken: tokens.token,
    musicUserToken: () => 'mut',
    client: servers.client,
    onDeveloperTokenRejected: tokens.reject,
  );

  http.Response storefront(http.Request _) => http.Response('{"data":[{"id":"cn"}]}', 200);

  group('addresses', () {
    test('should_askOnlyTheNewAddress_when_itAnswers', () async {
      final token = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(token);
      expect(await provider().token(), token);
      expect(servers.hosts, [_newHost]);
    });

    test('should_askTheOldAddress_when_theNewOneGivesNoUsableToken', () async {
      final token = _jwt(iat: nowS());
      servers.oldAddress = () async => _answer(token);
      final failures = <Future<http.Response> Function()>[
        () async => http.Response('', 429),
        () async => http.Response('', 503),
        () async => http.Response('', 302, headers: {'location': 'https://elsewhere.example/'}),
        () async => http.Response('<html>sign in to this Wi-Fi</html>', 200),
        () async => http.Response('{}', 200),
        () async => _answer('not-a-jwt'),
        () async => _answer(_jwt(iat: nowS() - 7200)),
        () async => throw const SocketException('refused'),
        () async => throw const HandshakeException('reset'),
        () async => throw http.ClientException('gone'),
      ];
      for (final failure in failures) {
        servers.hosts.clear();
        servers.newAddress = failure;
        expect(await provider(store: InMemoryStore()).token(), token);
        expect(servers.hosts, [_newHost, _oldHost]);
      }
    });

    test('should_askTheOldAddress_when_theNewOneNeverAnswers', () async {
      final token = _jwt(iat: nowS());
      servers.newAddress = () => Completer<http.Response>().future;
      servers.oldAddress = () async => _answer(token);
      expect(await provider(firstAddressTimeout: const Duration(milliseconds: 20)).token(), token);
    });

    test('should_failAndKeepNothing_when_bothAddressesFail', () async {
      await expectLater(
        provider().token(),
        throwsA(isA<AppleMusicApiException>().having((e) => e.failure, 'failure', AppleMusicFailure.developerTokenUnavailable)),
      );
      expect(servers.hosts, [_newHost, _oldHost]);
      expect(secrets.values, isEmpty);
    });

    test('should_startWithTheNewAddress_when_theAccountKeptTheOldOne', () async {
      final token = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(token);
      expect(await provider(endpoint: _oldUrl).token(), token);
      expect(servers.hosts, [_newHost]);
      expect(currentAppleMusicTokenEndpoint(_oldUrl), yoinAppleMusicTokenServiceUrl);
    });

    test('should_askOnlyItsAddressAndSendOnce_when_theServiceIsTheUsers', () async {
      const mine = 'https://tokens.example.com/token';
      expect(appleMusicTokenAddresses(mine), [mine]);
      expect(currentAppleMusicTokenEndpoint(mine), mine);

      servers.apple = (request) =>
          request.url.host == 'tokens.example.com' ? _answer(_jwt(iat: nowS())) : http.Response('', 401);
      final tokens = AppleMusicDeveloperTokenProvider(mine, client: servers.client, now: () => now);
      await expectLater(api(tokens).storefrontDetails(), throwsA(isA<AppleMusicApiException>()));
      expect(servers.hosts, ['tokens.example.com', 'api.music.apple.com']);
      // Dropped, as before: the next request asks the service again.
      await tokens.token();
      expect(servers.hosts.last, 'tokens.example.com');
    });
  });

  group('kept on the device', () {
    test('should_askNoAddress_when_theLastStartsTokenIsStillValid', () async {
      final token = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(token);
      await provider().token();
      await pumpEventQueue();
      now = now.add(const Duration(minutes: 30));
      expect(await provider().token(), token);
      expect(servers.hosts, hasLength(1));
    });

    test('should_shareOneRequest_when_callersAskTogetherOnAColdStart', () async {
      servers.newAddress = () async => _answer(_jwt(iat: nowS()));
      final tokens = provider();
      await Future.wait([tokens.token(), tokens.token(), tokens.token()]);
      expect(servers.hosts, hasLength(1));
    });

    test('should_fetchAndKeepANewOne_when_theKeptTokenIsWithinItsLastMinute', () async {
      servers.newAddress = () async => _answer(_jwt(iat: nowS()));
      await provider().token();
      await pumpEventQueue();
      now = now.add(const Duration(minutes: 59));
      final next = _jwt(iat: nowS());
      expect(await provider().token(), next);
      await pumpEventQueue();
      expect(secrets.values[_storeKey], contains(next));
    });

    test('should_fetchANewOne_when_theClockWasSetBack', () async {
      servers.newAddress = () async => _answer(_jwt(iat: nowS()));
      final running = provider();
      await running.token();
      await pumpEventQueue();
      now = now.subtract(const Duration(days: 1)); // by the clock, good for another day
      expect(await running.token(), _jwt(iat: nowS()));
      now = now.subtract(const Duration(days: 1));
      expect(await provider().token(), _jwt(iat: nowS()));
      expect(servers.hosts, hasLength(3));
    });

    test('should_keepNoLongerThanItsLifetime_when_theClockRunsADayBehind', () async {
      servers.newAddress = () async => _answer(_jwt(iat: nowS() + 86400));
      final tokens = provider();
      await tokens.token();
      now = now.add(const Duration(hours: 1));
      await tokens.token();
      expect(servers.hosts, hasLength(2));
    });

    test('should_fetchANewOne_when_theStoreIsDamagedOrRefuses', () async {
      final token = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(token);
      for (final raw in ['', 'garbage', '[]', '{"token":1}']) {
        secrets.values[_storeKey] = raw;
        expect(await provider().token(), token);
      }
      expect(await provider(store: _BrokenStore()).token(), token);
      expect(servers.hosts, hasLength(5));
    });

    test('should_forgetTheToken_when_anAccountIsRemoved', () async {
      servers.newAddress = () async => _answer(_jwt(iat: nowS()));
      final tokens = provider();
      final container = ProviderContainer(
        overrides: [
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
          secretStoreProvider.overrideWithValue(secrets),
          yoinAppleMusicTokensProvider.overrideWithValue(tokens),
          musicSourceFactoryProvider.overrideWithValue((_) => throw UnimplementedError()),
        ],
      );
      addTearDown(container.dispose);
      Future<String> add(String name) async => (await container.read(profileRepositoryProvider).add(
        provider: MediaId.providerAppleMusic,
        displayName: name,
        credentials: const AppleMusicCredentials(endpoint: _oldUrl, musicUserToken: 'mut'),
      )).id;
      final removed = await add('first');
      await add('second');
      await tokens.token();
      await pumpEventQueue();
      expect(secrets.values, contains(_storeKey));

      await container.read(settingsViewModelProvider.notifier).remove(removed);
      await pumpEventQueue();

      expect(secrets.values, isNot(contains(_storeKey)));
      expect(secrets.values, isNot(contains(ProfileRepository.credentialsKey(removed))));
      await tokens.token();
      expect(servers.hosts, hasLength(2));
    });

    test('should_forgetTheTokenBeingFetched_when_cleared', () async {
      final answer = Completer<http.Response>();
      servers.newAddress = () => answer.future;
      final tokens = provider();
      final fetching = tokens.token();
      await pumpEventQueue();
      final clearing = tokens.clear();
      answer.complete(_answer(_jwt(iat: nowS())));
      await fetching;
      await clearing;
      expect(secrets.values, isEmpty);
    });
  });

  group('Apple answers 401', () {
    test('should_replaceTheKeptTokenAndSendAgain_when_appleRejectsIt', () async {
      final kept = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(kept);
      await provider().token();
      await pumpEventQueue();
      now = now.add(const Duration(minutes: 1));
      final next = _jwt(iat: nowS());
      servers.newAddress = () async => _answer(next);
      servers.apple = (r) => r.headers['Authorization'] == 'Bearer $kept' ? http.Response('', 401) : storefront(r);

      expect((await api(provider()).storefrontDetails()).id, 'cn');

      expect(servers.appleTokens, ['Bearer $kept', 'Bearer $next']);
      await pumpEventQueue();
      expect(secrets.values[_storeKey], contains(next));
    });

    test('should_stopAfterOneMoreTry_when_appleRejectsEveryToken', () async {
      var issued = nowS();
      servers.newAddress = () async => _answer(_jwt(iat: ++issued));
      servers.apple = (_) => http.Response('', 401);
      final client = api(provider());
      Future<void> refused() => expectLater(
        client.storefrontDetails(),
        throwsA(isA<AppleMusicApiException>().having((e) => e.failure, 'failure', AppleMusicFailure.developerTokenRejected)),
      );

      await refused();
      expect(servers.appleTokens, hasLength(2));
      expect(servers.hosts.where((h) => h == _newHost), hasLength(2));

      // The next requests don't ask the service again each time either, until a minute has passed.
      await refused();
      await refused();
      expect(servers.appleTokens, hasLength(4));
      expect(servers.hosts.where((h) => h == _newHost), hasLength(2));
      now = now.add(const Duration(minutes: 1));
      await refused();
      expect(servers.hosts.where((h) => h == _newHost), hasLength(3));
    });

    test('should_fetchOneReplacement_when_parallelRequestsAreAllRejected', () async {
      final dead = _jwt(iat: nowS() - 60);
      final next = _jwt(iat: nowS());
      final tokens = provider();
      servers.newAddress = () async => _answer(dead);
      await tokens.token();
      servers.newAddress = () async => _answer(next);
      servers.apple = (r) => r.headers['Authorization'] == 'Bearer $dead' ? http.Response('', 401) : storefront(r);
      final client = api(tokens);

      await Future.wait([for (var i = 0; i < 6; i++) client.storefrontDetails()]);

      expect(servers.hosts.where((h) => h == _newHost), hasLength(2));
    });
  });

  group('sign-in channel', () {
    TestWidgetsFlutterBinding.ensureInitialized();
    const channel = MethodChannel('yoin/applemusic_auth');
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    tearDown(() => messenger.setMockMethodCallHandler(channel, null));

    test('should_passTheSecondAddress_when_theServiceIsYoins', () async {
      final arguments = <Object?>[];
      messenger.setMockMethodCallHandler(channel, (call) async {
        arguments.add(call.arguments);
        return {'musicUserToken': 'mut', 'storefront': 'cn'};
      });
      const auth = ChannelAppleMusicAuth();
      await auth.authorize(yoinAppleMusicTokenServiceUrl);
      await auth.authorize('https://tokens.example.com/token');
      expect(arguments, [
        {'endpoint': yoinAppleMusicTokenServiceUrl, 'fallbackEndpoint': _oldUrl},
        {'endpoint': 'https://tokens.example.com/token'},
      ]);
    });
  });
}
