/// Finds an Inbox entry in one account, and puts it in that account's
/// library (Android data/inbox/InboxMatcher.kt).
library;

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import '../openin/music_link.dart';
import '../openin/music_link_metadata.dart';
import '../openin/open_in_matcher.dart';
import '../profile/profile.dart';
import '../source/music_source.dart';
import 'inbox_models.dart';

/// The listener's accounts as the Inbox reaches them (the profile repository in the app, fakes in tests).
abstract interface class InboxAccounts {
  /// Every configured account, the one in use first.
  Future<List<Profile>> profiles();

  Future<String?> activeProfileId();

  /// Runs [block] against [profileId]'s source (the live one, or one built for the call); null without one.
  Future<T?> withSource<T>(String profileId, Future<T> Function(MusicSource source) block);
}

/// What a search in one account found: the match, and a public cover the entry can borrow if it has none.
@immutable
final class InboxFound {
  const InboxFound(this.match, {this.artworkUrl});
  final InboxMatch match;
  final String? artworkUrl;
}

/// Finds an Inbox entry in one account with the app's own search and
/// ranking: an ISRC lookup first where the service has one, then the
/// service's search for the link-cleaned keywords ([OpenInMatcher], the
/// ranking Open in Yoin's searches use), taking the best hit only when the
/// ranking counts it as the same song or album. Then asks that library,
/// where the service can tell, whether it already holds it.
class InboxMatcher {
  const InboxMatcher();

  /// Throws when the service can't be reached (the caller keeps no answer then).
  Future<InboxFound> find(InboxEntry entry, MusicSource source) => switch (entry.kind) {
    InboxKind.song => _findSong(entry, source),
    InboxKind.album => _findAlbum(entry, source),
    // Never looked for per account: it opens from its link instead.
    InboxKind.playlist || InboxKind.artist || InboxKind.image => Future.value(InboxFound(InboxMatch.notFound(source.provider))),
  };

  Future<InboxFound> _findSong(InboxEntry entry, MusicSource source) async {
    final hit = await findTrack(metadataOf(entry), source);
    if (hit == null) return InboxFound(InboxMatch.notFound(source.provider));
    return InboxFound(
      InboxMatch.found(
        provider: source.provider,
        mediaId: hit.id.rawId,
        title: hit.title ?? entry.title,
        detail: hit.album,
        year: hit.year,
        inLibrary: await _trackInLibrary(hit, source),
      ),
      artworkUrl: _url(hit.coverArt),
    );
  }

  /// The song [meta] names in [source]: by ISRC where the service can look
  /// one up, else the service's search for the cleaned keywords (then the
  /// title alone), taking the best hit only when the ranking counts it as the
  /// same song. Null when nothing does; throws when the service can't be reached.
  Future<Track?> findTrack(MusicLinkMetadata meta, MusicSource source) async {
    final isrc = meta.isrc;
    final codes = source.trackCodes;
    if (isrc != null && codes != null) {
      final byIsrc = await _quietly(() async => (await codes.tracksByIsrc([isrc]))[isrc]?.firstOrNull);
      if (byIsrc != null) return byIsrc;
    }
    final keyword = OpenInMatcher.searchKeyword(meta);
    final found = await _searchTrack(meta, source, keyword);
    if (found != null) return found;
    final title = OpenInMatcher.titleKeyword(meta);
    if (title == null || title == keyword) return null;
    return _searchTrack(meta, source, title);
  }

  Future<Track?> _searchTrack(MusicLinkMetadata meta, MusicSource source, String? query) async {
    if (query == null || query.trim().isEmpty) return null;
    final ranked = OpenInMatcher.rankResults(
      meta,
      await source.library.search(query),
      isrcOf: source.trackCodes == null ? null : (t) => source.trackCodes!.isrcOf(t.id),
    );
    for (final t in ranked.results.tracks) {
      if (ranked.relevantKeys.contains('song:${t.id.provider}:${t.id.rawId}')) return t;
    }
    return null;
  }

  Future<InboxFound> _findAlbum(InboxEntry entry, MusicSource source) async {
    final meta = metadataOf(entry);
    final query = OpenInMatcher.searchKeyword(meta) ?? entry.title;
    final ranked = OpenInMatcher.rankResults(meta, await source.library.search(query));
    Album? hit;
    for (final a in ranked.results.albums) {
      if (ranked.relevantKeys.contains('album:${a.id.provider}:${a.id.rawId}')) {
        hit = a;
        break;
      }
    }
    if (hit == null) return InboxFound(InboxMatch.notFound(source.provider));
    return InboxFound(
      InboxMatch.found(
        provider: source.provider,
        mediaId: hit.id.rawId,
        title: hit.name,
        detail: hit.artist,
        year: hit.year,
        trackCount: hit.songCount,
        inLibrary: hit.isStarred,
      ),
      artworkUrl: _url(hit.coverArt),
    );
  }

  Future<bool> _trackInLibrary(Track track, MusicSource source) async {
    if (track.isStarred) return true;
    final adds = source.libraryAdds;
    if (adds == null) return false;
    return await _quietly(() => adds.libraryMembership(track.id)) == LibraryMembership.added;
  }

  static String? _url(CoverRef? cover) => cover is CoverUrl ? cover.url : null;

  static MusicLinkMetadata metadataOf(InboxEntry entry) => MusicLinkMetadata(
    kind: entry.kind == InboxKind.album ? MusicLinkKind.album : MusicLinkKind.track,
    title: entry.title,
    artist: entry.artist,
    album: entry.album,
    isrc: entry.isrc,
    durationSec: entry.durationSec,
  );

  /// A read that may fail without failing the match (a library check, an ISRC lookup).
  static Future<T?> _quietly<T>(Future<T?> Function() block) async {
    try {
      return await block();
    } catch (_) {
      return null;
    }
  }
}

/// How 加入资料库 lands in one service (owner 2026-12-04: a song is
/// favorited, an album is saved), by what the service can do: a song is
/// favorited ([favorite]: Subsonic's star) or, on a service whose songs go
/// into a library instead, added ([addToLibrary]: Apple Music); an album is
/// starred ([favorite]) or, where only songs can be added, has its songs
/// added ([addAlbumTracks]: Apple Music). HarmonyOS has no Spotify account,
/// so Android's SaveAlbum has no case here.
enum InboxLibraryRoute { favorite, addToLibrary, addAlbumTracks, unsupported }

InboxLibraryRoute inboxLibraryRoute(InboxKind kind, Set<Capability> capabilities) => switch (kind) {
  InboxKind.song when capabilities.contains(Capability.favorites) => InboxLibraryRoute.favorite,
  InboxKind.song when capabilities.contains(Capability.libraryAdd) => InboxLibraryRoute.addToLibrary,
  InboxKind.album when capabilities.contains(Capability.favorites) => InboxLibraryRoute.favorite,
  InboxKind.album when capabilities.contains(Capability.libraryAdd) => InboxLibraryRoute.addAlbumTracks,
  _ => InboxLibraryRoute.unsupported,
};

/// Puts a found entry into [source]'s library (see [inboxLibraryRoute]). Throws when it didn't land.
Future<void> addInboxEntryTo(MusicSource source, InboxKind kind, MediaId id) async {
  switch (inboxLibraryRoute(kind, source.capabilities)) {
    case InboxLibraryRoute.favorite:
      await source.writeActions.setFavorite(id, true);
    case InboxLibraryRoute.addToLibrary:
      _landed(await source.libraryAdds!.addToLibrary(id));
    case InboxLibraryRoute.addAlbumTracks:
      final tracks = (await source.library.getAlbum(id))?.tracks ?? const <Track>[];
      if (tracks.isEmpty) throw StateError('The album has no songs to add');
      // One by one, stopping at the first that fails: an expired login doesn't send the rest.
      for (final t in tracks) {
        _landed(await source.libraryAdds!.addToLibrary(t.id));
      }
    case InboxLibraryRoute.unsupported:
      throw const UnsupportedSourceOperation('addToLibrary');
  }
}

/// In the library, or on its way there (Apple Music confirms later), is done; anything else is a failure.
void _landed(LibraryMembership membership) {
  if (membership != LibraryMembership.added && membership != LibraryMembership.pending) {
    throw StateError("The service didn't add it ($membership)");
  }
}
