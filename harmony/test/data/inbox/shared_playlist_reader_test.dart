import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/inbox/musicbrainz_barcode.dart';
import 'package:yoin/data/inbox/shared_playlist_reader.dart';
import 'package:yoin/data/openin/music_link.dart';

void main() {
  test('should_readEveryNetEaseSong_when_v6CarriesOnlyTheFirstAndTheRestComeByIdInBatches', () async {
    final calls = <String>[];
    final client = MockClient((request) async {
      calls.add(request.url.path);
      if (request.url.path == '/api/v6/playlist/detail') {
        return http.Response.bytes(
          utf8.encode(
            jsonEncode({
              'code': 200,
              'playlist': {
                'name': '夜跑',
                'coverImgUrl': 'http://p1.music.126.net/c.jpg',
                'creator': {'nickname': 'friend'},
                'trackCount': 3,
                'tracks': [
                  {
                    'id': 1,
                    'name': '晴天',
                    'ar': [
                      {'name': '周杰伦'},
                    ],
                    'al': {'name': '叶惠美'},
                    'dt': 269000,
                  },
                ],
                'trackIds': [
                  {'id': 1},
                  {'id': 2},
                  {'id': 3},
                ],
              },
            }),
          ),
          200,
        );
      }
      if (request.url.path == '/api/v3/song/detail') {
        expect(request.headers['Referer'], 'https://music.163.com/');
        expect(request.headers.containsKey('Cookie'), isFalse);
        return http.Response.bytes(
          utf8.encode(
            jsonEncode({
              'code': 200,
              'songs': [
                {
                  'id': 3,
                  'name': '红豆',
                  'ar': [
                    {'name': '王菲'},
                  ],
                },
                // Song 2 is gone from the service: left out.
              ],
            }),
          ),
          200,
        );
      }
      return http.Response('', 404);
    });
    final reader = SharedPlaylistReader(client: client);
    final link = MusicLinkParser.parse('https://music.163.com/#/playlist?id=3778678')!;
    final playlist = await reader.read(link);
    expect(playlist!.title, '夜跑');
    expect(playlist.owner, 'friend');
    expect(playlist.artworkUrl, 'https://p1.music.126.net/c.jpg');
    expect(playlist.totalTracks, 3);
    expect(playlist.tracks.map((t) => '${t.title}/${t.artist}'), ['晴天/周杰伦', '红豆/王菲']);
    expect(playlist.tracks.first.durationSec, 269);
    expect(calls, ['/api/v6/playlist/detail', '/api/v3/song/detail']);
  });

  test('should_readARadioProgramsSongs_asAPlaylist', () async {
    final client = MockClient((request) async {
      expect(request.url.path, '/api/dj/program/detail');
      expect(request.url.queryParameters['id'], '2061034798');
      return http.Response.bytes(
        utf8.encode(
          jsonEncode({
            'code': 200,
            'program': {
              'name': '第 12 期',
              'radio': {'name': '深夜电台'},
              'songs': [
                {
                  'name': 'Song',
                  'artists': [
                    {'name': 'X'},
                  ],
                  'duration': 1000,
                },
              ],
            },
          }),
        ),
        200,
      );
    });
    final playlist = await SharedPlaylistReader(
      client: client,
    ).read(MusicLinkParser.parse('https://music.163.com/program?id=2061034798')!);
    expect(playlist!.episode, isTrue);
    expect(playlist.owner, '深夜电台');
    expect(playlist.tracks.single.durationSec, 1);
  });

  test('should_fallBackToTheNextQqRoute_andReadEscapedText', () async {
    final hosts = <String>[];
    final client = MockClient((request) async {
      hosts.add(request.url.host);
      if (request.url.host == 'u.y.qq.com') return http.Response('', 503);
      return http.Response.bytes(
        utf8.encode(
          jsonEncode({
            'code': 0,
            'req': {
              'code': 0,
              'data': {
                'dirinfo': {
                  'title': 'Tom &amp; Jerry&#39;s',
                  'creator': {'nick': 'qq&#x2B50;'},
                  'picurl': 'http://y.gtimg.cn/x.jpg',
                },
                'total_song_num': 1,
                'songlist': [
                  {
                    'name': 'A&lt;B',
                    'singer': [
                      {'name': 'S'},
                    ],
                    'album': {'name': 'Al'},
                    'interval': 200,
                  },
                ],
              },
            },
          }),
        ),
        200,
      );
    });
    final reader = SharedPlaylistReader(client: client);
    final playlist = await reader.read(MusicLinkParser.parse('https://y.qq.com/n/ryqq/playlist/7326220501')!);
    expect(hosts, ['u.y.qq.com', 'u6.y.qq.com']);
    expect(playlist!.title, "Tom & Jerry's");
    expect(playlist.owner, 'qq⭐');
    expect(playlist.tracks.single.title, 'A<B');
    expect(playlist.tracks.single.durationSec, 200);
  });

  test('should_readNothing_when_theLinkIsNoNetEaseOrQqPlaylist', () async {
    final reader = SharedPlaylistReader(client: MockClient((_) async => http.Response('', 500)));
    expect(
      await reader.read(MusicLinkParser.parse('https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M')!),
      isNull,
    );
    expect(await reader.read(MusicLinkParser.parse('https://music.163.com/#/playlist?id=1')!), isNull);
  });

  test('should_readTheFirstTitledRelease_whenMusicBrainzKnowsTheBarcode', () {
    final release = MusicBrainzBarcodeClient.parse(
      jsonEncode({
        'releases': [
          {'title': ' '},
          {
            'id': 'r1',
            'title': 'OK Computer',
            'date': '1997-05-21',
            'track-count': 12,
            'artist-credit': [
              {'name': 'Radiohead', 'joinphrase': ''},
            ],
          },
        ],
      }),
    );
    expect(release!.title, 'OK Computer');
    expect(release.artist, 'Radiohead');
    expect(release.year, 1997);
    expect(release.trackCount, 12);
    expect(release.coverUrl, 'https://coverartarchive.org/release/r1/front-500');
    expect(MusicBrainzBarcodeClient.normalize(' 0 724385 522925 '), '0724385522925');
    expect(MusicBrainzBarcodeClient.normalize('123'), isNull);
  });
}
