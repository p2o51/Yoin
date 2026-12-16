/// Finds the album's own pages for the "别人怎么说" page's split button
/// (Android ElsewhereLinksResolver.kt): MusicBrainz's release group for the
/// album and artist (a search, then its links: RYM, AOTY, Discogs master,
/// AllMusic, Wikidata), then Wikidata's Wikipedia articles. Three requests at most,
/// MusicBrainz's two at its pace ([MusicBrainzPace]); asked only when the page
/// opens. Until it answers, and wherever it finds nothing, the button opens
/// searches.
///
/// Answers are kept per album for the app's life, a "MusicBrainz doesn't know
/// it" too. A failed request isn't kept, so the next visit asks again.
library;

import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'neodb_voices.dart';

/// MusicBrainz's one request a second, kept across the callers that share it:
/// the page asks for its reference score and for its links elsewhere at the
/// same time (Android MusicBrainzPace). Each call takes the next free second
/// before it waits, so callers that arrive together queue up.
class MusicBrainzPace {
  MusicBrainzPace({this.minGap = const Duration(milliseconds: 1100)});

  static final shared = MusicBrainzPace();

  final Duration minGap;
  final _clock = Stopwatch()..start();
  Duration _nextFree = Duration.zero;

  Future<void> turn() async {
    final now = _clock.elapsed;
    final slot = now > _nextFree ? now : _nextFree;
    _nextFree = slot + minGap;
    if (slot > now) await Future<void>.delayed(slot - now);
  }
}

class ElsewhereLinksResolver {
  ElsewhereLinksResolver({required http.Client client, MusicBrainzPace? pace, Uri? musicBrainzBase, Uri? wikidataBase})
    : _client = client,
      _pace = pace ?? MusicBrainzPace.shared,
      _musicBrainzBase = musicBrainzBase ?? Uri.parse('https://musicbrainz.org/'),
      _wikidataBase = wikidataBase ?? Uri.parse('https://www.wikidata.org/');

  /// MusicBrainz and Wikimedia both ask callers to name themselves (Android's string).
  static const userAgent = 'Yoin/1 ( https://github.com/p2o51/Yoin )';
  static const _kept = 64;
  static const _searchLimit = 5;

  final http.Client _client;
  final MusicBrainzPace _pace;
  final Uri _musicBrainzBase;
  final Uri _wikidataBase;
  final _found = <String, ElsewhereLinks>{};

  /// What an earlier visit found for the album, or null when it hasn't been looked up yet.
  ElsewhereLinks? cached(String albumName, String? artist) => _found[_key(albumName, artist)];

  /// The pages found, [ElsewhereLinks.none] when none or when MusicBrainz failed. Never throws.
  Future<ElsewhereLinks> resolve(String albumName, String? artist) async {
    final key = _key(albumName, artist);
    final known = _found[key];
    if (known != null) return known;
    try {
      final (links, complete) = await _lookUp(albumName, artist);
      if (complete) _keep(key, links);
      return links;
    } catch (e) {
      debugPrint('NeoDbVoices: links elsewhere not found: ${e.runtimeType}');
      return ElsewhereLinks.none;
    }
  }

  void _keep(String key, ElsewhereLinks links) {
    _found.remove(key);
    _found[key] = links;
    while (_found.length > _kept) {
      _found.remove(_found.keys.first);
    }
  }

  /// The links, and whether every request answered (only then are they kept).
  Future<(ElsewhereLinks, bool)> _lookUp(String albumName, String? artist) async {
    final query = ElsewhereLinksParsing.musicBrainzQuery(albumName, artist);
    if (query == null) return (ElsewhereLinks.none, true);
    await _pace.turn();
    final search = await _get(
      _musicBrainzBase
          .resolve('ws/2/release-group')
          .replace(queryParameters: {'query': query, 'limit': '$_searchLimit', 'fmt': 'json'}),
    );
    final groupId = ElsewhereLinksParsing.pickReleaseGroup(search, albumName, artist);
    if (groupId == null) return (ElsewhereLinks.none, true);
    await _pace.turn();
    final lookup = await _get(
      _musicBrainzBase
          .resolve('ws/2/release-group/$groupId')
          .replace(queryParameters: {'inc': 'url-rels', 'fmt': 'json'}),
    );
    final relations = ElsewhereLinksParsing.releaseGroupRelations(lookup);
    if (relations == null) return (ElsewhereLinks.none, true);
    var wikipedia = relations.wikipedia;
    var complete = true;
    final id = relations.wikidataId;
    // Wikidata only for a language MusicBrainz didn't link an article in itself.
    if (id != null && ElsewhereLinksParsing.wikis.any((w) => !relations.wikipedia.containsKey(w))) {
      try {
        final body = await _get(
          _wikidataBase
              .resolve('w/api.php')
              .replace(
                queryParameters: {
                  'action': 'wbgetentities',
                  'ids': id,
                  'props': 'sitelinks/urls',
                  'sitefilter': ElsewhereLinksParsing.wikis.map((w) => '${w}wiki').join('|'),
                  'format': 'json',
                },
              ),
        );
        // MusicBrainz's own article wins over Wikidata's in the same language.
        wikipedia = {...ElsewhereLinksParsing.wikipediaSitelinks(body, id), ...relations.wikipedia};
      } catch (e) {
        debugPrint('NeoDbVoices: wikipedia articles not found: ${e.runtimeType}');
        complete = false;
      }
    }
    return (
      ElsewhereLinks(
        rym: relations.rym,
        aoty: relations.aoty,
        discogs: relations.discogs,
        allMusic: relations.allMusic,
        wikipedia: wikipedia,
      ),
      complete,
    );
  }

  Future<String> _get(Uri uri) async {
    final response = await _client
        .get(uri, headers: {'User-Agent': userAgent, 'Accept': 'application/json'})
        .timeout(const Duration(seconds: 15));
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw StateError('HTTP ${response.statusCode} from ${uri.host}');
    }
    return utf8.decode(response.bodyBytes);
  }

  static String _key(String albumName, String? artist) =>
      '${NeoDbVoicesParsing.normalizeTitle(albumName)}\u0000${(artist ?? '').trim().toLowerCase()}';
}
