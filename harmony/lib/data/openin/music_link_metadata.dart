/// What a music link names, read without the user's login
/// (docs/open-in-yoin.md; Android MusicLinkMetadata): the card's cover and
/// lines, and what a found link searches for. [artist] is a playlist's
/// curator. Any field may be missing.
library;

import 'kotlin_text.dart';
import 'music_link.dart';
import 'service_page_meta.dart';

final class MusicLinkMetadata {
  const MusicLinkMetadata({
    required this.kind,
    this.title,
    this.artist,
    this.album,
    this.isrc,
    this.durationSec,
    this.artworkUrl,
  });

  final MusicLinkKind kind;
  final String? title;
  final String? artist;
  final String? album;
  final String? isrc;
  final int? durationSec;
  final String? artworkUrl;

  bool get isEmpty => !ktIsNotBlank(title);

  /// A service page's meta; a playlist's owner stands in for its artist.
  factory MusicLinkMetadata.fromServicePage(MusicLinkKind kind, ServicePageMeta page) => MusicLinkMetadata(
    kind: kind,
    title: page.title,
    artist: kind == MusicLinkKind.playlist ? (page.owner ?? page.artist) : page.artist,
    album: page.album,
    durationSec: page.durationSec,
    artworkUrl: page.imageUrl,
  );

  /// An Apple Music catalog resource (`GET /v1/catalog/{storefront}/{type}/{id}`'s `data[0]`), read with the
  /// developer token alone.
  static MusicLinkMetadata? fromAppleMusicResource(MusicLinkKind kind, Map<String, dynamic> resource) {
    final attributes = resource['attributes'];
    if (attributes is! Map) return null;
    String? text(Object? v) => v is String && ktIsNotBlank(v) ? v : null;
    final artwork = attributes['artwork'];
    final artworkUrl = artwork is Map
        ? text(artwork['url'])?.replaceAll('{w}', _artworkSize).replaceAll('{h}', _artworkSize).replaceAll('{f}', 'jpg')
        : null;
    if (kind == MusicLinkKind.track && resource['type'] == 'songs') {
      final title = text(attributes['name']);
      if (title == null) return null;
      final ms = attributes['durationInMillis'];
      return MusicLinkMetadata(
        kind: kind,
        title: title,
        artist: text(attributes['artistName']),
        album: text(attributes['albumName']),
        isrc: text(attributes['isrc']),
        durationSec: ms is num ? ms.toInt() ~/ 1000 : null,
        artworkUrl: artworkUrl,
      );
    }
    return MusicLinkMetadata(
      kind: kind,
      title: text(attributes['name']),
      artist: text(attributes['artistName']) ?? text(attributes['curatorName']),
      artworkUrl: artworkUrl,
    );
  }

  static const _artworkSize = '600';

  @override
  bool operator ==(Object other) =>
      other is MusicLinkMetadata &&
      other.kind == kind &&
      other.title == title &&
      other.artist == artist &&
      other.album == album &&
      other.isrc == isrc &&
      other.durationSec == durationSec &&
      other.artworkUrl == artworkUrl;

  @override
  int get hashCode => Object.hash(kind, title, artist, album, isrc, durationSec, artworkUrl);

  @override
  String toString() => 'MusicLinkMetadata(${kind.wire}, $title, $artist)';
}
