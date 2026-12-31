import 'package:yoin/data/inbox/inbox_matcher.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/source/music_source.dart';

/// One account's source for Inbox tests: [results] answers every search (or
/// [byQuery] a given one), favourites are recorded in [favorited].
class InboxFakeSource implements MusicSource, MusicLibrary, MusicWriteActions {
  InboxFakeSource({
    this.provider = MediaId.providerSubsonic,
    this.results = const SearchResults(),
    this.byQuery = const {},
    this.capabilities = const {Capability.favorites, Capability.search},
  });

  @override
  final String provider;
  @override
  final Set<Capability> capabilities;
  SearchResults results;
  Map<String, SearchResults> byQuery;
  final searches = <String>[];
  final favorited = <MediaId>[];
  Object? failSearch;

  /// Answers every search instead, when there.
  Future<SearchResults> Function(String query)? onSearch;
  Object? failFavorite;
  bool disposed = false;

  @override
  MusicLibrary get library => this;
  @override
  MusicMetadata get metadata => throw const UnsupportedSourceOperation('metadata');
  @override
  MusicWriteActions get writeActions => this;
  @override
  MusicPlayback get playback => throw const UnsupportedSourceOperation('playback');
  @override
  String? resolveCoverUrl(CoverRef ref, {int? size}) =>
      ref is CoverUrl ? ref.url : 'https://covers.test/${ref.storageKey}';
  @override
  void dispose() => disposed = true;

  @override
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20}) async {
    searches.add(query);
    if (failSearch != null) throw failSearch!;
    if (onSearch case final answer?) return answer(query);
    return byQuery[query] ?? results;
  }

  @override
  Future<void> setFavorite(MediaId id, bool favorite) async {
    if (failFavorite != null) throw failFavorite!;
    favorited.add(id);
  }

  @override
  Future<void> setRating(MediaId trackId, int rating) async {}
  @override
  Future<bool> ping() async => true;
  @override
  Future<List<Album>> getAlbumList(AlbumListType type, {int size = 20, int offset = 0}) async => const [];
  @override
  Future<Album?> getAlbum(MediaId id) async => null;
  @override
  Future<List<ArtistIndex>> getArtists() async => const [];
  @override
  Future<ArtistDetail?> getArtist(MediaId id) async => null;
  @override
  Future<List<Playlist>> getPlaylists() async => const [];
  @override
  Future<Playlist?> getPlaylist(MediaId id) async => null;
  @override
  Future<Starred> getStarred() async => const Starred();
  @override
  Future<List<Track>> getRandomSongs({int size = 20}) async => const [];
}

/// Accounts held in memory, each with its source.
class FakeInboxAccounts implements InboxAccounts {
  FakeInboxAccounts(this.sources, {String? active}) : active = active ?? sources.keys.firstOrNull;

  final Map<String, InboxFakeSource> sources;
  String? active;

  @override
  Future<List<Profile>> profiles() async => [
    for (final id in [?active, ...sources.keys.where((k) => k != active)])
      Profile(id: id, provider: sources[id]!.provider, displayName: id),
  ];

  @override
  Future<String?> activeProfileId() async => active;

  @override
  Future<T?> withSource<T>(String profileId, Future<T> Function(MusicSource source) block) async {
    final source = sources[profileId];
    return source == null ? null : block(source);
  }
}

/// Link reads from tables: [followed] for short links, [metadataByKey] by [MusicLink.key].
class FakeLinkLookup implements MusicLinkLookup {
  FakeLinkLookup({this.followed = const {}, this.metadataByKey = const {}});

  final Map<String, MusicLink?> followed;
  final Map<String, MusicLinkMetadata> metadataByKey;
  final reads = <String>[];
  bool offline = false;

  @override
  Future<MusicLink?> resolve(MusicLink link) async {
    if (!link.needsRedirectResolution) return link;
    if (offline) return null;
    return followed[link.url];
  }

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async {
    reads.add(link.key);
    if (offline) return null;
    return metadataByKey[link.key];
  }
}

Track song(String id, String title, String artist, {String? album, int? durationSec, bool starred = false}) => Track(
  id: MediaId.subsonic(id),
  title: title,
  artist: artist,
  album: album,
  durationSec: durationSec,
  isStarred: starred,
  coverArt: CoverUrl('https://covers.test/$id'),
);
