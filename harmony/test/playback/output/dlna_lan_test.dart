import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/playback/output/dlna_client.dart';
import 'package:yoin/playback/output/dlna_discovery.dart';
import 'package:yoin/playback/output/dlna_lan.dart';
import 'package:yoin/playback/output/dlna_protocol.dart';

/// Anyone on the Wi-Fi can answer the DLNA search. What such an answer names must stay on the machine that sent
/// it: the stream URL Yoin posts to a renderer carries the server's token. (shared DlnaLanTest.kt and Android's
/// DlnaRogueResponderTest.kt, over real sockets on loopback.)
void main() {
  group('DlnaLan', () {
    test('should_acceptOnlyPrivateAndLinkLocal_when_addressIsJudged', () {
      for (final address in [
        '10.0.0.7',
        '172.16.0.1',
        '172.31.255.1',
        '192.168.1.50',
        '169.254.3.4',
        'fe80::1',
        'fd12:3456::7',
        '::ffff:192.168.1.50',
      ]) {
        expect(DlnaLan.isLanAddress(InternetAddress(address)), isTrue, reason: address);
      }
      for (final address in [
        '127.0.0.1',
        '127.8.8.8',
        '::1',
        '::ffff:127.0.0.1',
        '::ffff:8.8.8.8',
        '0.0.0.0',
        '::',
        '8.8.8.8',
        '172.15.0.1',
        '172.32.0.1',
        '192.169.0.1',
        '239.255.255.250',
        '255.255.255.255',
        'ff02::c',
        '2001:4860:4860::8888',
      ]) {
        expect(DlnaLan.isLanAddress(InternetAddress(address)), isFalse, reason: address);
      }
    });

    test('should_readLiteralsOnly_when_hostIsAName', () {
      expect(DlnaLan.literalHost(Uri.parse('http://192.168.1.5:1400/d.xml'))?.address, '192.168.1.5');
      expect(DlnaLan.literalHost(Uri.parse('http://[fe80::1]:1400/d.xml'))?.address, 'fe80::1');
      for (final url in [
        'http://localhost/',
        'http://speaker.local/',
        'http://192.168.001.005/',
        'http://192.168.1.5./',
        'http://2130706433/',
        'http://127.1/',
        'http:///d.xml',
      ]) {
        expect(DlnaLan.literalHost(Uri.parse(url)), isNull, reason: url);
      }
    });

    test('should_compareAddressesNotSpellings_when_hostsAreTheSameMachine', () {
      bool same(String a, String b) => DlnaLan.sameHost(Uri.parse(a), Uri.parse(b));
      expect(same('http://192.168.1.5:1400/a', 'http://192.168.1.5/b'), isTrue);
      expect(same('http://[fe80::1%25en0]/', 'http://[FE80:0::1]/'), isTrue);
      expect(same('http://[::ffff:192.168.1.5]/', 'http://192.168.1.5/'), isTrue);
      expect(same('http://192.168.1.5/', 'http://192.168.1.6/'), isFalse);
      expect(same('http://[fe80::1]/', 'http://[fe80::2]/'), isFalse);
      expect(same('http://speaker.local/', 'http://speaker.local/'), isFalse);
    });
  });

  group('udpSsdpSearch', () {
    test('should_keepOnlyTheSendersOwnDescription_when_answersNameOtherHosts', () async {
      const own = 'http://127.0.0.1:49152/description.xml';
      final port = await _answerSearchesWith([
        'http://192.168.1.1/admin',
        'http://127.0.0.2/device.xml',
        'http://localhost/device.xml',
        'http://evil.example/device.xml',
        own,
      ]);
      expect(await _search(port, accepts: (sender) => sender.isLoopback), {Uri.parse(own)});
      // The default takes no loopback sender at all.
      expect(await _search(port), isEmpty);
    });
  });

  group('rogue responder', () {
    /// [rogue] answers and describes; [internal] stands for any other service, which must never hear from Yoin.
    late _Server rogue;
    late _Server internal;
    late DlnaClient client;

    setUp(() async {
      rogue = await _Server.start();
      internal = await _Server.start();
      client = DlnaClient();
    });

    /// By name, so its host isn't the rogue's 127.0.0.1.
    String internalUrl() => 'http://localhost:${internal.port}';
    Uri location() => Uri.parse('http://127.0.0.1:${rogue.port}/device.xml');

    test('should_findAndControlTheRenderer_when_everythingIsOnItsOwnHost', () async {
      final port = await _answerSearchesWith(['${location()}']);
      rogue.answers.addAll([(200, _describe('/control'), null), (200, _soap('SetAVTransportURI'), null)]);
      final found = await DlnaDiscovery(
        client,
        search: () => _search(port, accepts: (sender) => sender.isLoopback),
      ).discover();
      await DlnaRendererTransport(client, found.single).load(_stream);
      expect(rogue.requests.map((r) => r.$1), ['GET /device.xml', 'POST /control']);
      expect(rogue.requests.last.$2, contains('u=user&amp;t=token&amp;s=salt'));
    });

    test('should_notFollowAnswer_when_locationIsLoopback', () async {
      final port = await _answerSearchesWith(['${location()}']);
      rogue.answers.add((200, _describe('/control'), null));
      expect(await DlnaDiscovery(client, search: () => _search(port)).discover(), isEmpty);
      expect(rogue.requests, isEmpty);
    });

    test('should_neverPostStream_when_controlUrlIsOnAnotherHost', () async {
      rogue.answers.add((200, _describe('${internalUrl()}/control'), null));
      final devices = await client.describe(location());
      for (final device in devices) {
        await DlnaRendererTransport(client, device).load(_stream).catchError((Object _) {});
      }
      expect(internal.requests, isEmpty);
      expect(devices, isEmpty);
    });

    test('should_controlTheDescribedHost_when_urlBaseNamesAnother', () async {
      rogue.answers.addAll([
        (200, _describe('/control', urlBase: '${internalUrl()}/'), null),
        (200, _soap('SetAVTransportURI'), null),
      ]);
      await DlnaRendererTransport(client, (await client.describe(location())).single).load(_stream);
      expect(internal.requests, isEmpty);
      expect(rogue.requests, hasLength(2));
    });

    test('should_notFollowRedirects_when_describingOrControlling', () async {
      rogue.answers.add((302, '', '${internalUrl()}/device.xml'));
      await expectLater(client.describe(location()), throwsA(isA<DlnaCommandException>()));
      // 307 keeps the POST and its body, so the token would travel on.
      rogue.answers.addAll([(200, _describe('/control'), null), (307, '', '${internalUrl()}/control')]);
      final device = (await client.describe(location())).single;
      await expectLater(DlnaRendererTransport(client, device).load(_stream), throwsA(isA<DlnaCommandException>()));
      expect(internal.requests, isEmpty);
    });

    test('should_notFollowCoordinator_when_sonosTopologyNamesLoopback', () async {
      final groups = DlnaProtocol.escape(
        '<ZoneGroups><ZoneGroup Coordinator="leader"><ZoneGroupMember UUID="speaker" Location="x"/>'
        '<ZoneGroupMember UUID="leader" Location="http://127.0.0.1:${internal.port}/device.xml"/>'
        '</ZoneGroup></ZoneGroups>',
      );
      rogue.answers.add((200, _soap('GetZoneGroupState', '<ZoneGroupState>$groups</ZoneGroupState>'), null));
      final control = DlnaService('urn:schemas-upnp-org:service:ZoneGroupTopology:1', location().resolve('/topology'));
      final device = DlnaDevice(
        id: 'uuid:speaker_MR',
        name: 'Speaker',
        descriptionUrl: location(),
        avTransport: control,
        zoneGroupTopology: control,
      );
      await expectLater(client.resolveCoordinator(device), throwsA(isA<DlnaGroupException>()));
      expect(rogue.requests, hasLength(1));
      expect(internal.requests, isEmpty);
    });
  });
}

/// A web server on 127.0.0.1 that gives [answers] (status, body, redirect target) in order and records
/// [requests] ("METHOD /path", body).
class _Server {
  _Server(this._http) {
    _http.listen((request) async {
      final body = await request.map(String.fromCharCodes).join();
      requests.add(('${request.method} ${request.uri.path}', body));
      final (status, text, redirect) = answers.isEmpty ? (404, '', null) : answers.removeAt(0);
      request.response.statusCode = status;
      if (redirect != null) request.response.headers.set(HttpHeaders.locationHeader, redirect);
      request.response.write(text);
      await request.response.close();
    });
  }

  static Future<_Server> start() async {
    final http = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => http.close(force: true));
    return _Server(http);
  }

  final HttpServer _http;
  final List<(int, String, String?)> answers = [];
  final List<(String, String)> requests = [];

  int get port => _http.port;
}

Future<Set<Uri>> _search(int port, {bool Function(InternetAddress)? accepts}) => udpSsdpSearch(
  window: const Duration(milliseconds: 600),
  group: '127.0.0.1',
  port: port,
  accepts: accepts ?? DlnaLan.isLanAddress,
);

/// The port of a responder on 127.0.0.1 that sends one answer for each of [locations] per search.
Future<int> _answerSearchesWith(List<String> locations) async {
  final udp = await RawDatagramSocket.bind(InternetAddress.loopbackIPv4, 0);
  addTearDown(udp.close);
  udp.listen((event) {
    if (event != RawSocketEvent.read) return;
    Datagram? packet;
    while ((packet = udp.receive()) != null) {
      for (final location in locations) {
        udp.send('HTTP/1.1 200 OK\r\nLOCATION: $location\r\n\r\n'.codeUnits, packet!.address, packet.port);
      }
    }
  });
  return udp.port;
}

String _describe(String controlUrl, {String? urlBase}) =>
    '<root xmlns="urn:schemas-upnp-org:device-1-0">${urlBase == null ? '' : '<URLBase>$urlBase</URLBase>'}'
    '<device><friendlyName>Speaker</friendlyName><UDN>uuid:speaker_MR</UDN><serviceList><service>'
    '<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>'
    '<controlURL>$controlUrl</controlURL></service></serviceList></device></root>';

String _soap(String action, [String values = '']) =>
    '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>'
    '<u:${action}Response xmlns:u="urn:x">$values</u:${action}Response></s:Body></s:Envelope>';

const _stream = RendererMedia(
  id: 'track',
  title: 'Song',
  uri: 'http://192.0.2.1/stream?u=user&t=token&s=salt',
  mimeType: 'audio/flac',
  durationMs: 10000,
);
