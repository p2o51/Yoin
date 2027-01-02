/// The provider interface (data/source/MusicSource.kt), sliced by concern and
/// gated by [Capability] so the UI hides what a provider can't do. v1 carries
/// only what the Subsonic MVP needs; add methods here (and a Capability) when
/// a feature needs them, implementing them in every source.
library;

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import 'network_failure.dart';

export 'network_failure.dart' show NetworkFailureKind, networkFailureKindOf;

enum Capability {
  favorites,

  /// An album has a heart of its own (Android ALBUM_FAVORITE; [MusicAlbumFavorites]).
  albumFavorite,
  search,
  randomSongs,
  playlistsRead,
  lyrics,
  rating,
  playReporting,

  /// A new playlist, and songs appended to one ([MusicPlaylistWrites.createPlaylist],
  /// [MusicPlaylistWrites.addTracksToPlaylist]): Add to playlist and New playlist.
  /// Apple Music has this but not [playlistsWrite] (its API has no rename,
  /// delete or remove for library playlists; Android PLAYLIST_IMPORT).
  playlistAdd,

  /// Rename, delete, remove songs and reorder ([MusicPlaylistWrites]); implies [playlistAdd].
  playlistsWrite,

  /// Songs kept on the device for listening offline ([MusicDownloads]; Android
  /// OFFLINE_DOWNLOAD). Subsonic only: Apple Music doesn't let an app store its songs.
  offlineDownload,

  /// The player decodes the service's files itself and the server reports
  /// their ReplayGain (OpenSubsonic `replayGain`), so the account's page
  /// offers Volume leveling. Apple Music levels the volume itself.
  replayGain,

  /// Share makes a public link on request ([MusicLinks.createShareLink]):
  /// a Subsonic server's `createShare`, which anyone can open without an
  /// account. Services with public pages of their own (Apple Music) share
  /// those ([MusicLinks.webUrl]) and don't have this.
  shareLinks,
  /// The service's own catalogue can be searched besides the user's library
  /// (Android CATALOG_SEARCH): Library's search offers the two scopes, and
  /// [MusicLibraryCollection.searchLibrary] searches the library alone.
  catalogSearch,

  /// Search finds playlists too (Android SEARCH_PLAYLISTS; Subsonic's
  /// search3 has none): the search offers a Playlists filter.
  searchPlaylists,

  /// A catalogue song can be added to the user's library (Android
  /// LIBRARY_ADD; [MusicLibraryAdds]).
  libraryAdd,

  /// A whole album can be put in the user's library, which says later whether
  /// it has it (Android ALBUM_SAVE; [MusicAlbumSaves]). Apple Music, which has
  /// no way to take one out again (Android's ALBUM_REMOVE).
  albumSave,

  /// The library lists songs of its own (Android LIBRARY_SONGS;
  /// [MusicLibraryCollection.librarySongs]): Library has a Songs tab of them.
  librarySongs,
}

/// Thrown by a source when a call isn't supported by this provider.
final class UnsupportedSourceOperation implements Exception {
  const UnsupportedSourceOperation(this.operation);
  final String operation;
  @override
  String toString() => 'UnsupportedSourceOperation($operation)';
}

/// A source call failed in a way the UI can describe (server error, auth, network).
sealed class SourceException implements Exception {
  const SourceException(this.message, {this.cause});
  final String message;

  /// What the provider threw underneath, when it says more than [message]:
  /// Apple Music's `AppleMusicApiException` (which line the UI says, and the
  /// diagnostics), or the transport's exception. Never shown as text.
  final Object? cause;

  @override
  String toString() => '$runtimeType: $message';
}

/// Wrong user / password / token.
final class SourceAuthException extends SourceException {
  const SourceAuthException(super.message, {this.code, super.cause});

  /// The provider's own error code (Subsonic 40 / 41 / 50), when it sent one.
  final int? code;
}

/// The server answered with an error that isn't auth.
final class SourceServerException extends SourceException {
  const SourceServerException(super.message, {this.code, super.cause});
  final int? code;
}

/// Couldn't reach the server (DNS, TLS, timeout, connection refused).
final class SourceNetworkException extends SourceException {
  const SourceNetworkException(super.message, {this.kind = NetworkFailureKind.io, super.cause});

  /// Which line the UI says (Android UserMessage.kt): unreachable, timeout or TLS.
  final NetworkFailureKind kind;
}

abstract interface class MusicSource {
  /// Provider token, matches [MediaId.provider].
  String get provider;
  Set<Capability> get capabilities;

  MusicLibrary get library;
  MusicMetadata get metadata;
  MusicWriteActions get writeActions;
  MusicPlayback get playback;

  /// A loadable image URL for [ref], or null. [size] is the longest edge in px.
  String? resolveCoverUrl(CoverRef ref, {int? size});

  /// Release clients, sockets, timers. The source is unusable afterwards.
  void dispose();
}

/// Album list orderings (Subsonic getAlbumList2 `type`).
enum AlbumListType { newest, recent, frequent, random, alphabeticalByName, alphabeticalByArtist, starred }

abstract interface class MusicLibrary {
  /// True when the server answers and the credentials work.
  Future<bool> ping();
  Future<List<Album>> getAlbumList(AlbumListType type, {int size = 20, int offset = 0});

  /// With tracks; null when the id doesn't exist.
  Future<Album?> getAlbum(MediaId id);
  Future<List<ArtistIndex>> getArtists();
  Future<ArtistDetail?> getArtist(MediaId id);
  Future<List<Playlist>> getPlaylists();

  /// With tracks; null when the id doesn't exist.
  Future<Playlist?> getPlaylist(MediaId id);
  Future<Starred> getStarred();
  Future<List<Track>> getRandomSongs({int size = 20});
  Future<SearchResults> search(String query, {int trackCount = 20, int albumCount = 20, int artistCount = 20});
}

abstract interface class MusicMetadata {
  /// Lyrics for a track, or null when the server has none.
  Future<Lyrics?> getLyrics(Track track);

  /// [track]'s title and artist in English where the service shows them in
  /// another language (Android MusicMetadata.alternateNames): Apple Music's
  /// Japan storefront writes Kim Petras as キム・ペトラス. Lyrics sources index
  /// the names a song came out under, so a lookup that found nothing under the
  /// shown names tries these. Null when there are none.
  Future<TrackNames?> alternateNames(Track track);
}

/// A song's title and artist under one set of names; see [MusicMetadata.alternateNames].
@immutable
final class TrackNames {
  const TrackNames({required this.title, required this.artist});

  final String title;
  final String artist;

  @override
  bool operator ==(Object other) => other is TrackNames && other.title == title && other.artist == artist;

  @override
  int get hashCode => Object.hash(title, artist);
}

/// What a [MusicLinks.webUrl] points at; [path] is the URL segment Apple
/// Music uses (Android WebLinkKind).
enum WebLinkKind {
  album('album'),
  artist('artist'),
  playlist('playlist'),
  track('song');

  const WebLinkKind(this.path);
  final String path;
}

/// Public links to a page or a song, for Share and "Open in …" (Android
/// MusicMetadata.webUrl / createShareLink). A source's metadata implements it
/// when it has any; [MusicSourceLinks.links] finds it.
abstract interface class MusicLinks {
  /// A public web link to [id] (an album, artist, playlist or song); the
  /// provider's own app opens it where one is installed. Null where there is
  /// none: a self-hosted server, or an item only in the user's library.
  Future<String?> webUrl(WebLinkKind kind, MediaId id);

  /// A share link made on request, for Share where [webUrl] has none: a
  /// Subsonic server's `createShare` ([Capability.shareLinks]). Called only
  /// when the user taps Share, since each call makes a new link on the
  /// server. [description] shows on the share's page. Null where the service
  /// makes none; throws when the server refused.
  Future<String?> createShareLink(WebLinkKind kind, MediaId id, {String? description});
}

/// A source's links: null when its metadata has none (test fakes, a source
/// without metadata).
extension MusicSourceLinks on MusicSource {
  MusicLinks? get links {
    try {
      return switch (metadata) {
        final MusicLinks l => l,
        _ => null,
      };
    } on UnsupportedSourceOperation {
      return null;
    }
  }
}

abstract interface class MusicWriteActions {
  /// Star / unstar a track, album or artist by id.
  Future<void> setFavorite(MediaId id, bool favorite);

  /// 0 clears, 1–5 sets.
  Future<void> setRating(MediaId trackId, int rating);
}

/// Playlist writes (Android MusicWriteActions' playlist half), gated by
/// [Capability.playlistAdd] / [Capability.playlistsWrite]. A call the
/// provider can't do throws [UnsupportedSourceOperation]; callers also check
/// [Playlist.canWrite] (a followed playlist can't be changed).
abstract interface class MusicPlaylistWrites {
  /// A new playlist owned by the account, holding [tracks] in order, with
  /// [description] where given (a restored backup's; Android createPlaylist's
  /// description). A failure after the playlist was made throws
  /// [PartialPlaylistCreate].
  Future<Playlist> createPlaylist(String name, {List<MediaId> tracks = const [], String? description});

  /// Appends [tracks] to [playlistId], in order.
  Future<void> addTracksToPlaylist(MediaId playlistId, List<MediaId> tracks);
  Future<void> renamePlaylist(MediaId playlistId, String name);
  Future<void> deletePlaylist(MediaId playlistId);

  /// Removes the songs at [positions] (0-based, in the playlist's current order).
  Future<void> removeFromPlaylist(MediaId playlistId, List<int> positions);

  /// Replaces the playlist's songs with [tracks] in this order (a reorder).
  Future<void> setPlaylistTracks(MediaId playlistId, List<MediaId> tracks);

  /// Whether [playlist] takes new songs (Add to playlist lists it). Can be
  /// true where [Playlist.canWrite] is false: an Apple Music library
  /// playlist takes songs but can't be renamed or deleted.
  bool acceptsTracks(Playlist playlist);
}

/// A source's playlist writes: null when it has none (test fakes, providers
/// without [Capability.playlistAdd]). Gate the UI on the capability too.
extension MusicSourcePlaylists on MusicSource {
  MusicPlaylistWrites? get playlistWrites {
    if (!capabilities.contains(Capability.playlistAdd)) return null;
    return switch (writeActions) {
      final MusicPlaylistWrites w => w,
      _ => null,
    };
  }
}

/// A new playlist made, but not every song went in (Android
/// PartialPlaylistImportException): [playlist] exists on the service and
/// holds the first [added] songs; [cause] stopped the rest.
final class PartialPlaylistCreate implements Exception {
  const PartialPlaylistCreate(this.playlist, this.added, this.cause);
  final Playlist playlist;
  final int added;
  final Object cause;

  @override
  String toString() => 'PartialPlaylistCreate(${playlist.id}, $added added: $cause)';
}

/// A song's ISRC, and the catalogue's songs for ISRCs (Android
/// Track.EXTRA_ISRC and MusicLibrary.tracksByIsrc): what a playlist backup
/// keeps and what a restore matches first. Only where the service knows ISRCs
/// (Apple Music); a source without it is matched by title search alone.
abstract interface class MusicTrackCodes {
  /// [trackId]'s ISRC (upper case), for a row this source handed out; null when unknown.
  String? isrcOf(MediaId trackId);

  /// The catalogue's songs for each of [isrcs] that it has, by ISRC.
  Future<Map<String, List<Track>>> tracksByIsrc(List<String> isrcs);
}

/// A source's ISRCs: null when it has none.
extension MusicSourceTrackCodes on MusicSource {
  MusicTrackCodes? get trackCodes => switch (library) {
    final MusicTrackCodes c => c,
    _ => null,
  };
}

/// One song by id (Android MusicLibrary.getTrack): what Continue On reads a
/// handed-off queue back with when it didn't come from an album, a playlist
/// or Liked songs. Not a UI affordance, so no [Capability]: a source without
/// it just can't rebuild such a queue.
abstract interface class MusicTrackLookup {
  /// The song, or null when the id doesn't exist.
  Future<Track?> getTrack(MediaId id);
}

/// A source's single-song lookup: null when it has none (test fakes).
extension MusicSourceTrackLookup on MusicSource {
  MusicTrackLookup? get trackLookup => switch (library) {
    final MusicTrackLookup l => l,
    _ => null,
  };
}

/// The user's library apart from the service's catalogue (Android
/// MusicLibrary.searchLibrary / getLibrarySongs), for a service that has both:
/// gated by [Capability.catalogSearch] and [Capability.librarySongs].
abstract interface class MusicLibraryCollection {
  /// Search the saved library only; [MusicLibrary.search] searches the catalogue.
  Future<SearchResults> searchLibrary(String query);

  /// The library's songs, [size] of them from [offset], in the service's order.
  Future<List<Track>> librarySongs({int size = 100, int offset = 0});
}

/// The types a search lists one at a time.
enum SearchMoreType { songs, albums, artists, playlists }

/// One further page of a search: rows of the type asked for alone, and where the page after it starts (null: the last).
typedef SearchMorePage = ({SearchResults results, int? next});

/// A service whose search goes on past its first rows.
abstract interface class MusicSearchPages {
  /// [query]'s rows of [type] from [offset]; [savedLibrary]: as [MusicLibraryCollection.searchLibrary] finds them.
  Future<SearchMorePage> searchMore(
    String query,
    SearchMoreType type, {
    required int offset,
    bool savedLibrary = false,
  });
}

/// A catalogue song's place in the user's library (Android LibraryMembership).
enum LibraryMembership {
  unknown,
  notAdded,

  /// The service took the addition but hasn't shown it in the library yet.
  pending,
  added,
}

/// Adding a song to the library (Android MusicWriteActions.addToLibrary),
/// gated by [Capability.libraryAdd]. Not a favourite: a service whose
/// favourites are its library (Spotify) uses those.
abstract interface class MusicLibraryAdds {
  /// Whether [trackId] is in the library now.
  Future<LibraryMembership> libraryMembership(MediaId trackId);

  /// Adds [trackId]. [LibraryMembership.added] only once membership has been
  /// confirmed; [LibraryMembership.pending] when the service took it but
  /// hasn't shown it yet.
  Future<LibraryMembership> addToLibrary(MediaId trackId);
}

/// What the library has of an album (Android AlbumInLibrary):
/// [LibraryMembership.added] only for all of it. [songs]: those of it that are
/// there, by the ids the album's page lists them under.
@immutable
final class AlbumInLibrary {
  const AlbumInLibrary(this.membership, [this.songs = const {}]);
  final LibraryMembership membership;
  final Set<MediaId> songs;
}

/// Whole albums into the library (Android MusicWriteActions.saveAlbum), gated
/// by [Capability.albumSave].
abstract interface class MusicAlbumSaves {
  /// What the library has of [albumId] now.
  Future<AlbumInLibrary> albumInLibrary(MediaId albumId);

  /// Puts the whole of [albumId] in, one that is partly there too.
  /// [LibraryMembership.added] only once the library shows all of it;
  /// [LibraryMembership.pending] when the service took it and the library
  /// can't be asked just now. Throws [LibraryAddUnconfirmed] when it took it
  /// and the library never had it, [AlbumNotSavable] when it won't take it.
  Future<AlbumInLibrary> saveAlbum(MediaId albumId);
}

/// Albums with a heart of their own (Android MusicWriteActions.setAlbumFavorite), gated by
/// [Capability.albumFavorite].
abstract interface class MusicAlbumFavorites {
  Future<void> setAlbumFavorite(MediaId albumId, bool favorite);
}

/// The service accepted an addition, and the library didn't show it.
final class LibraryAddUnconfirmed implements Exception {
  const LibraryAddUnconfirmed();
  @override
  String toString() => 'LibraryAddUnconfirmed';
}

/// The service doesn't put this album in a library.
final class AlbumNotSavable implements Exception {
  const AlbumNotSavable([this.cause]);
  final Object? cause;
  @override
  String toString() => 'AlbumNotSavable';
}

/// A source's library collection: null when it has none. Gate the UI on the capability too.
extension MusicSourceLibraryCollection on MusicSource {
  MusicLibraryCollection? get libraryCollection => switch (library) {
    final MusicLibraryCollection c => c,
    _ => null,
  };

  MusicLibraryAdds? get libraryAdds {
    if (!capabilities.contains(Capability.libraryAdd)) return null;
    return switch (writeActions) {
      final MusicLibraryAdds a => a,
      _ => null,
    };
  }

  MusicAlbumSaves? get albumSaves {
    if (!capabilities.contains(Capability.albumSave)) return null;
    return switch (writeActions) {
      final MusicAlbumSaves a => a,
      _ => null,
    };
  }

  MusicAlbumFavorites? get albumFavorites {
    if (!capabilities.contains(Capability.albumFavorite)) return null;
    return switch (writeActions) {
      final MusicAlbumFavorites a => a,
      _ => null,
    };
  }

  /// How the library's server names itself after a ping; null when it can't say.
  MusicServerIdentity? get serverIdentity => switch (library) {
    final MusicServerIdentity i => i,
    _ => null,
  };

  /// The playlists the service makes for the account (Home's Made For You); null when it makes none.
  MusicMadeForYou? get madeForYou => switch (library) {
    final MusicMadeForYou m => m,
    _ => null,
  };
}

/// A service that lists the playlists it makes for the user, for Home's Made
/// For You (Android MadeForYouSource, owner 2026-11-15): Apple Music answers
/// it from its recommendations. (Android's Spotify reads its hub over App
/// Remote instead; HarmonyOS has no App Remote.)
abstract interface class MusicMadeForYou {
  /// The playlists made for the user, in the service's order; empty when it has none.
  Future<List<MadeForYouPlaylist>> madeForYou();
}

/// One Made For You playlist as the service lists it (Android
/// MadeForYouPlaylist): opened by [id] as any playlist is.
@immutable
final class MadeForYouPlaylist {
  const MadeForYouPlaylist({required this.id, required this.title, this.subtitle = '', this.cover});

  final MediaId id;
  final String title;

  /// The service's own line for it (a mix's short description); the card says whose it is instead.
  final String subtitle;
  final CoverRef? cover;

  Map<String, Object?> toJson() => {
    'id': id.rawId,
    'provider': id.provider,
    'title': title,
    'subtitle': subtitle,
    'image': cover?.storageKey ?? '',
  };

  /// A saved card; null when it lacks its id or name.
  static MadeForYouPlaylist? fromJson(Object? json) {
    if (json is! Map) return null;
    final id = json['id'];
    final provider = json['provider'];
    final title = json['title'];
    if (id is! String || id.isEmpty || provider is! String || provider.isEmpty || title is! String || title.isEmpty) {
      return null;
    }
    final subtitle = json['subtitle'];
    return MadeForYouPlaylist(
      id: MediaId(provider, id),
      title: title,
      subtitle: subtitle is String ? subtitle : '',
      cover: CoverRef.fromStorageKey(json['image'] is String ? json['image']! as String : null),
    );
  }

  @override
  bool operator ==(Object other) =>
      other is MadeForYouPlaylist &&
      other.id == id &&
      other.title == title &&
      other.subtitle == subtitle &&
      other.cover == cover;

  @override
  int get hashCode => Object.hash(id, title, subtitle, cover);
}

/// A server that names itself when pinged (Android SubsonicMusicSource
/// .pingServerName): the account page's Test shows it under its status.
abstract interface class MusicServerIdentity {
  /// One ping, answered with what the server calls itself ("Navidrome 0.64.2");
  /// null from a server that sends no name. Fails as [MusicLibrary.ping] does
  /// when the server isn't reached or refuses the sign-in.
  Future<String?> pingServerName();
}

/// Where a song is fetched from to keep it on the device (Android
/// OfflineDownloads.resolveDownload), gated by [Capability.offlineDownload].
/// The address is signed for the account now, so it is made as the download
/// opens and never stored.
abstract interface class MusicDownloads {
  /// The song's file ([maxBitRateKbps] null), or a [format] transcode capped
  /// at [maxBitRateKbps]; null when the address can't be made.
  Uri? downloadUri(MediaId trackId, {int? maxBitRateKbps, String? format});
}

/// A source's downloads: null when it has none. Gate the UI on the capability too.
extension MusicSourceDownloads on MusicSource {
  MusicDownloads? get downloads {
    if (!capabilities.contains(Capability.offlineDownload)) return null;
    return switch (playback) {
      final MusicDownloads d => d,
      _ => null,
    };
  }
}

abstract interface class MusicPlayback {
  Future<PlaybackHandle> handleFor(Track track);

  /// Tell the server what started playing (Subsonic scrobble submission=false).
  Future<void> reportNowPlaying(MediaId trackId);

  /// Record a finished play (Subsonic scrobble submission=true).
  Future<void> submitPlay(MediaId trackId, DateTime playedAt);
}

/// OpenSubsonic `reportPlayback` states (Android PlaybackReportState).
enum PlaybackReportState {
  starting('starting'),
  playing('playing'),
  paused('paused'),
  stopped('stopped');

  const PlaybackReportState(this.wire);

  /// What the server is sent.
  final String wire;
}

/// Live player state for the service's now-playing view (Android
/// MusicPlayback.supportsPlaybackStateReport / reportPlaybackState): a
/// source's playback implements it when the service can take it, under
/// [Capability.playReporting].
abstract interface class MusicPlaybackStateReports {
  /// Whether [reportPlaybackState] reaches the service (OpenSubsonic
  /// `playbackReport`). Throws when the service couldn't be asked (offline):
  /// it is asked again next time.
  Future<bool> supportsPlaybackStateReport();

  /// [state] of [trackId] at [positionMs]. Never counts a play: plays go
  /// through [MusicPlayback.submitPlay] only.
  Future<void> reportPlaybackState(MediaId trackId, PlaybackReportState state, int positionMs);
}
