// The "别人怎么说" page's split button links (Android ElsewhereLinksTest): the
// searches they start as, MusicBrainz's and Wikidata's answers as the resolver
// reads them (payloads shaped like musicbrainz.org's and wikidata.org's,
// checked 2026-12-16), and the resolver over a MockClient (no network).
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/neodb/elsewhere_links_resolver.dart';
import 'package:yoin/data/neodb/neodb_voices.dart';

const _okComputer = 'b1392450-e666-3926-a536-22c65f834433';
const _enArticle = 'https://en.wikipedia.org/wiki/OK_Computer';
const _zhArticle = 'https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91';

const _search =
    '''
{"created":"2026-12-15T15:10:00.209Z","count":2,"offset":0,"release-groups":[
  {"id":"$_okComputer","score":100,"title":"OK Computer","primary-type":"Album",
   "artist-credit":[{"name":"Radiohead","artist":{"id":"a74b1b7f","name":"Radiohead",
     "aliases":[{"name":"电台司令","locale":"zh","type":"Artist name"},
                {"name":"レディオヘッド","locale":"ja","type":"Artist name"}]}}]},
  {"id":"other","score":61,"title":"OK Computer","primary-type":"Album",
   "artist-credit":[{"name":"Easy Star All-Stars","artist":{"id":"e","name":"Easy Star All-Stars"}}]}
]}''';

const _releaseGroup =
    '''
{"id":"$_okComputer","title":"OK Computer","primary-type":"Album","relations":[
  {"type":"allmusic","target-type":"url","ended":false,
   "url":{"resource":"https://www.allmusic.com/album/mw0000024289","id":"1"}},
  {"type":"discography entry","target-type":"url","ended":false,
   "url":{"resource":"https://www.last.fm/music/Radiohead/OK+Computer","id":"2"}},
  {"type":"discogs","target-type":"url","ended":false,
   "url":{"resource":"https://www.discogs.com/master/21491","id":"3"}},
  {"type":"wikipedia","target-type":"url","ended":false,
   "url":{"resource":"http://de.wikipedia.org/wiki/OK_Computer","id":"4"}},
  {"type":"wikipedia","target-type":"url","ended":true,
   "url":{"resource":"https://fr.wikipedia.org/wiki/OK_Computer","id":"5"}},
  {"type":"wikidata","target-type":"url","ended":false,
   "url":{"resource":"https://www.wikidata.org/wiki/Q202996","id":"6"}},
  {"type":"other databases","target-type":"url","ended":false,
   "url":{"resource":"http://rateyourmusic.com/release/album/radiohead/ok_computer/","id":"7"}},
  {"type":"other databases","target-type":"url","ended":true,
   "url":{"resource":"https://www.albumoftheyear.org/album/1-radiohead-ok-computer.php","id":"8"}}
]}''';

const _sitelinks = '''
{"entities":{"Q202996":{"type":"item","id":"Q202996","sitelinks":{
  "enwiki":{"site":"enwiki","title":"OK Computer","badges":["Q17437796"],
            "url":"https://en.wikipedia.org/wiki/OK_Computer"},
  "zhwiki":{"site":"zhwiki","title":"OK电脑","badges":[],
            "url":"https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91"}}}},"success":1}''';

void main() {
  group('links', () {
    test('should_searchEachPlace_when_noPageIsKnown', () {
      final t = ElsewhereLinksParsing.targets(
        ElsewhereLinks.none,
        albumName: 'OK Computer (Remastered)',
        artist: 'Radiohead',
        wikiLanguage: 'en',
      );
      expect(t.rym, 'https://rateyourmusic.com/search?searchtype=l&searchterm=OK+Computer+%28Remastered%29+Radiohead');
      expect(t.aoty, 'https://www.albumoftheyear.org/search/albums/?q=OK+Computer+%28Remastered%29+Radiohead');
      expect(t.discogs, 'https://www.discogs.com/search/?q=OK+Computer+Radiohead&type=master');
      expect(t.allMusic, 'https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead');
      expect(t.wikipedia, 'https://en.wikipedia.org/w/index.php?search=OK+Computer+Radiohead');
    });

    test('should_searchChineseWikipedia_when_theUiIsChinese', () {
      expect(ElsewhereLinksParsing.wikiLanguage('zh'), 'zh');
      expect(ElsewhereLinksParsing.wikiLanguage('en'), 'en');
      expect(ElsewhereLinksParsing.wikiLanguage(null), 'en');
      final t = ElsewhereLinksParsing.targets(ElsewhereLinks.none, albumName: '范特西', artist: '周杰伦', wikiLanguage: 'zh');
      expect(
        t.wikipedia,
        'https://zh.wikipedia.org/w/index.php?search=%E8%8C%83%E7%89%B9%E8%A5%BF+%E5%91%A8%E6%9D%B0%E4%BC%A6',
      );
    });

    test('should_openThePages_when_theyAreKnown', () {
      const links = ElsewhereLinks(
        rym: 'https://rateyourmusic.com/release/album/radiohead/ok_computer/',
        aoty: 'https://www.albumoftheyear.org/album/1-radiohead-ok-computer.php',
        discogs: 'https://www.discogs.com/master/21491',
        allMusic: 'https://www.allmusic.com/album/mw0000024289',
        wikipedia: {'en': _enArticle, 'zh': _zhArticle},
      );
      final zh = ElsewhereLinksParsing.targets(
        links,
        albumName: 'OK Computer',
        artist: 'Radiohead',
        wikiLanguage: 'zh',
      );
      expect(zh.rym, 'https://rateyourmusic.com/release/album/radiohead/ok_computer/');
      expect(zh.aoty, 'https://www.albumoftheyear.org/album/1-radiohead-ok-computer.php');
      expect(zh.discogs, 'https://www.discogs.com/master/21491');
      expect(zh.allMusic, 'https://www.allmusic.com/album/mw0000024289');
      expect(zh.wikipedia, _zhArticle);
      // Only an English article: a Chinese reader gets it rather than a search.
      const enOnly = ElsewhereLinks(wikipedia: {'en': _enArticle});
      expect(
        ElsewhereLinksParsing.targets(
          enOnly,
          albumName: 'OK Computer',
          artist: 'Radiohead',
          wikiLanguage: 'zh',
        ).wikipedia,
        _enArticle,
      );
    });

    test('should_leadEachSiteToItsTarget_when_askedBySite', () {
      final t = ElsewhereLinksParsing.targets(
        const ElsewhereLinks(discogs: 'https://www.discogs.com/master/21491'),
        albumName: 'OK Computer',
        artist: 'Radiohead',
        wikiLanguage: 'en',
      );
      expect(ElsewhereSite.values.map((s) => s.key), ['rym', 'aoty', 'discogs', 'allmusic', 'wikipedia']);
      expect(ElsewhereSite.values.map((s) => s.label), ['RYM', 'AOTY', 'Discogs', 'AllMusic', 'Wikipedia']);
      expect(t.url(ElsewhereSite.rym), t.rym);
      expect(t.url(ElsewhereSite.aoty), t.aoty);
      expect(t.url(ElsewhereSite.discogs), 'https://www.discogs.com/master/21491');
      expect(t.url(ElsewhereSite.allMusic), t.allMusic);
      expect(t.url(ElsewhereSite.wikipedia), t.wikipedia);
    });

    test('should_leadWithRym_when_theStoredSiteIsMissingOrUnknown', () {
      expect(ElsewhereSite.lead, ElsewhereSite.rym);
      expect(ElsewhereSite.fromKey(null), ElsewhereSite.rym);
      expect(ElsewhereSite.fromKey('douban'), ElsewhereSite.rym);
      expect(ElsewhereSite.fromKey(''), ElsewhereSite.rym);
      for (final site in ElsewhereSite.values) {
        expect(ElsewhereSite.fromKey(site.key), site);
      }
    });

    test('should_takeNeoDbsDiscogsPage_when_musicBrainzHasNone', () {
      const neoDb = 'https://www.discogs.com/release/123-Radiohead-OK-Computer';
      expect(
        ElsewhereLinksParsing.targets(
          ElsewhereLinks.none,
          neoDbDiscogs: neoDb,
          albumName: 'OK Computer',
          artist: 'Radiohead',
          wikiLanguage: 'en',
        ).discogs,
        neoDb,
      );
      expect(
        ElsewhereLinksParsing.targets(
          ElsewhereLinks.none,
          neoDbDiscogs: 'https://example.com/x',
          albumName: 'OK Computer',
          artist: 'Radiohead',
          wikiLanguage: 'en',
        ).discogs,
        startsWith('https://www.discogs.com/search/'),
      );
    });
  });

  group('MusicBrainz and Wikidata', () {
    test('should_askForTheTitleAndFirstArtist_when_searchingMusicBrainz', () {
      expect(
        ElsewhereLinksParsing.musicBrainzQuery('OK Computer [2011 Remaster]', 'Radiohead'),
        'releasegroup:"OK Computer" AND artist:"Radiohead"',
      );
      expect(
        ElsewhereLinksParsing.musicBrainzQuery('Say "Hi"', 'A, B & C'),
        r'releasegroup:"Say \"Hi\"" AND artist:"A"',
      );
      expect(ElsewhereLinksParsing.musicBrainzQuery('Museum', null), isNull);
    });

    test('should_pickTheReleaseGroup_when_titleAndArtistAgree', () {
      expect(ElsewhereLinksParsing.pickReleaseGroup(_search, 'OK Computer', 'Radiohead'), _okComputer);
      expect(ElsewhereLinksParsing.pickReleaseGroup(_search, 'OK Computer', '电台司令'), _okComputer);
    });

    test('should_pickNothing_when_onlyAnotherArtistsAlbumSharesTheTitle', () {
      expect(ElsewhereLinksParsing.pickReleaseGroup(_search, 'OK Computer', 'OWIS'), isNull);
      expect(ElsewhereLinksParsing.pickReleaseGroup(_search, 'Kid A', 'Radiohead'), isNull);
      expect(ElsewhereLinksParsing.pickReleaseGroup('{"error":"busy"}', 'OK Computer', 'Radiohead'), isNull);
      expect(ElsewhereLinksParsing.pickReleaseGroup('not json', 'OK Computer', 'Radiohead'), isNull);
    });

    test('should_readRymDiscogsAllMusicAndWikidata_when_theReleaseGroupLinksThem', () {
      final r = ElsewhereLinksParsing.releaseGroupRelations(_releaseGroup)!;
      expect(r.discogs, 'https://www.discogs.com/master/21491');
      expect(r.allMusic, 'https://www.allmusic.com/album/mw0000024289');
      expect(r.wikidataId, 'Q202996');
      // RYM under "other databases", over https; an ended AOTY link is no longer the album's.
      expect(r.rym, 'https://rateyourmusic.com/release/album/radiohead/ok_computer/');
      expect(r.aoty, isNull);
      // An ended link is no longer the album's, and an http article is opened over https.
      expect(r.wikipedia, {'de': 'https://de.wikipedia.org/wiki/OK_Computer'});
    });

    test('should_readAoty_when_theReleaseGroupLinksIt', () {
      final r = ElsewhereLinksParsing.releaseGroupRelations('''
{"relations":[
  {"type":"other databases","ended":false,"url":{"resource":"https://www.albumoftheyear.org/album/1-radiohead-ok-computer.php"}},
  {"type":"other databases","ended":false,"url":{"resource":"https://rateyourmusic.com/artist/radiohead"}}
]}''')!;
      expect(r.aoty, 'https://www.albumoftheyear.org/album/1-radiohead-ok-computer.php');
      // An artist's page on RYM is not the album's.
      expect(r.rym, isNull);
    });

    test('should_readTheArticlesByLanguage_when_wikidataHasThem', () {
      expect(ElsewhereLinksParsing.wikipediaSitelinks(_sitelinks, 'Q202996'), {'zh': _zhArticle, 'en': _enArticle});
      expect(ElsewhereLinksParsing.wikipediaSitelinks(_sitelinks, 'Q1'), isEmpty);
    });
  });

  group('resolver', () {
    late List<Uri> requests;
    late List<String?> agents;

    // The answers carry Han and kana: UTF-8, as the services send them.
    http.Response ok(String body) =>
        http.Response(body, 200, headers: {'content-type': 'application/json; charset=utf-8'});

    http.Response answer(http.Request request) => switch (request.url.path) {
      '/ws/2/release-group' => ok(_search),
      '/ws/2/release-group/$_okComputer' => ok(_releaseGroup),
      '/w/api.php' => ok(_sitelinks),
      _ => http.Response('{}', 503),
    };

    ElsewhereLinksResolver resolver([http.Response Function(http.Request)? respond]) => ElsewhereLinksResolver(
      client: MockClient((request) async {
        requests.add(request.url);
        agents.add(request.headers['User-Agent']);
        return (respond ?? answer)(request);
      }),
      pace: MusicBrainzPace(minGap: Duration.zero),
      musicBrainzBase: Uri.parse('https://musicbrainz.test/'),
      wikidataBase: Uri.parse('https://wikidata.test/'),
    );

    setUp(() {
      requests = [];
      agents = [];
    });

    test('should_findEveryPage_when_musicBrainzAndWikidataKnowTheAlbum', () async {
      final links = await resolver().resolve('OK Computer', 'Radiohead');
      expect(
        links,
        const ElsewhereLinks(
          rym: 'https://rateyourmusic.com/release/album/radiohead/ok_computer/',
          discogs: 'https://www.discogs.com/master/21491',
          allMusic: 'https://www.allmusic.com/album/mw0000024289',
          wikipedia: {'zh': _zhArticle, 'en': _enArticle, 'de': 'https://de.wikipedia.org/wiki/OK_Computer'},
        ),
      );
      expect(requests.map((u) => u.path), ['/ws/2/release-group', '/ws/2/release-group/$_okComputer', '/w/api.php']);
      expect(requests[0].queryParameters['query'], 'releasegroup:"OK Computer" AND artist:"Radiohead"');
      expect(requests[2].queryParameters['sitefilter'], 'zhwiki|enwiki');
      expect(agents, everyElement(ElsewhereLinksResolver.userAgent));
    });

    test('should_askOnce_when_theAlbumWasFoundBefore', () async {
      final r = resolver();
      final first = await r.resolve('OK Computer', 'Radiohead');
      requests.clear();
      expect(await r.resolve('OK Computer', 'Radiohead'), first);
      expect(r.cached('OK Computer', 'Radiohead'), first);
      expect(requests, isEmpty);
    });

    test('should_keepTheSearches_when_musicBrainzIsBusy', () async {
      final r = resolver((_) => http.Response('{}', 503));
      expect(await r.resolve('OK Computer', 'Radiohead'), ElsewhereLinks.none);
      // A failure isn't kept: the next visit asks again.
      expect(r.cached('OK Computer', 'Radiohead'), isNull);
    });

    test('should_keepMusicBrainzsPages_when_wikidataFails', () async {
      final r = resolver((request) => request.url.path == '/w/api.php' ? http.Response('{}', 503) : answer(request));
      final links = await r.resolve('OK Computer', 'Radiohead');
      expect(links.discogs, 'https://www.discogs.com/master/21491');
      expect(links.wikipedia, {'de': 'https://de.wikipedia.org/wiki/OK_Computer'});
      expect(r.cached('OK Computer', 'Radiohead'), isNull);
    });

    test('should_askNothing_when_theArtistIsUnknown', () async {
      expect(await resolver().resolve('Museum', null), ElsewhereLinks.none);
      expect(requests, isEmpty);
    });
  });
}
