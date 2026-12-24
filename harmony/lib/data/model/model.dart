/// Provider-neutral domain models (data/model/*.kt on Android). Every
/// provider maps into these; never let provider DTOs past the source layer.
library;

import 'package:flutter/foundation.dart';

import '../release/release_marks.dart';
import 'media_id.dart';
import 'release_date.dart';
import 'replay_gain.dart';

export '../release/release_marks.dart' show ContentRating;
export 'media_id.dart';
export 'release_date.dart';
export 'replay_gain.dart';

/// Where artwork comes from: a full URL, or an id the active source resolves
/// (MusicSource.resolveCoverUrl).
sealed class CoverRef {
  const CoverRef();

  /// Storage form: the URL, or the bare cover-art id.
  String get storageKey;

  static CoverRef? fromStorageKey(String? key) {
    if (key == null || key.trim().isEmpty) return null;
    final lower = key.toLowerCase();
    return lower.startsWith('http://') || lower.startsWith('https://') ? CoverUrl(key) : CoverSourceRelative(key);
  }
}

final class CoverUrl extends CoverRef {
  const CoverUrl(this.url);
  final String url;
  @override
  String get storageKey => url;
  @override
  bool operator ==(Object other) => other is CoverUrl && other.url == url;
  @override
  int get hashCode => url.hashCode;
}

final class CoverSourceRelative extends CoverRef {
  const CoverSourceRelative(this.coverArtId);
  final String coverArtId;
  @override
  String get storageKey => coverArtId;
  @override
  bool operator ==(Object other) => other is CoverSourceRelative && other.coverArtId == coverArtId;
  @override
  int get hashCode => coverArtId.hashCode;
}

/// Audio facts a source can report (data/model/AudioFormat.kt). A plain
/// Subsonic server sends only the suffix and the bit rate, OpenSubsonic adds
/// depth, rate and channels.
final class AudioFormat {
  const AudioFormat({this.suffix, this.contentType, this.bitRateKbps, this.sampleRateHz, this.bitDepth, this.channels});
  final String? suffix;
  final String? contentType;
  final int? bitRateKbps;
  final int? sampleRateHz;
  final int? bitDepth;
  final int? channels;

  /// E-AC-3 with joint object coding: Dolby Atmos.
  static const codecEac3Joc = 'eac3-joc';

  /// The lower-case codec ("flac", "mp3", "opus", "aac", "alac",
  /// "eac3-joc"): the suffix's, else the content type's; null when neither
  /// names one.
  String? get codec => codecForSuffix(suffix, bitDepth: bitDepth) ?? codecForMime(contentType);

  bool get isLossless => _losslessCodecs.contains(codec);

  /// Dolby Atmos in E-AC-3. Its channel count is the base layer's, not the
  /// content's layout, so it gets no channel tag.
  bool get isDolbyAtmos => codec == codecEac3Joc;

  static const _losslessCodecs = {'flac', 'alac', 'wav', 'aiff', 'ape', 'wavpack', 'dsd'};

  /// The codec a file's [suffix] holds; [bitDepth] tells an ALAC `.m4a` from
  /// an AAC one (only lossless files have a depth). Null for no suffix
  /// (AudioFormat.codecForSuffix).
  static String? codecForSuffix(String? suffix, {int? bitDepth}) {
    final s = suffix?.trim().toLowerCase();
    return switch (s) {
      null || '' => null,
      'flac' || 'fla' => 'flac',
      'mp3' => 'mp3',
      'opus' => 'opus',
      'ogg' || 'oga' => 'vorbis',
      'aac' || 'adts' => 'aac',
      'm4a' || 'mp4' || 'm4b' => (bitDepth ?? 0) > 0 ? 'alac' : 'aac',
      'alac' => 'alac',
      'wav' || 'wave' => 'wav',
      'aif' || 'aiff' || 'aifc' => 'aiff',
      'ape' => 'ape',
      'wv' => 'wavpack',
      'dsf' || 'dff' => 'dsd',
      'wma' => 'wma',
      final other => other,
    };
  }

  /// The codec a MIME type names, e.g. "audio/flac" → "flac"
  /// (AudioFormat.codecForMime).
  static String? codecForMime(String? mime) => switch (mime?.trim().toLowerCase()) {
    'audio/flac' || 'audio/x-flac' => 'flac',
    'audio/mpeg' || 'audio/mpeg-l2' || 'audio/mpeg-l1' => 'mp3',
    'audio/opus' => 'opus',
    'audio/vorbis' || 'audio/ogg' => 'vorbis',
    'audio/mp4a-latm' || 'audio/aac' => 'aac',
    'audio/alac' => 'alac',
    'audio/raw' || 'audio/wav' || 'audio/x-wav' => 'wav',
    'audio/ac3' => 'ac3',
    'audio/eac3' => 'eac3',
    'audio/eac3-joc' => codecEac3Joc,
    // AC-4 may carry Atmos too, but the MIME type doesn't say: plain AC-4.
    'audio/ac4' => 'ac4',
    _ => null,
  };
}

/// One credited artist of a [Track] or an [Album] and, when the service names
/// it, that artist's page (Android ArtistCredit).
final class ArtistCredit {
  const ArtistCredit(this.name, this.id);

  final String name;
  final MediaId? id;

  @override
  bool operator ==(Object other) => other is ArtistCredit && other.name == name && other.id == id;

  @override
  int get hashCode => Object.hash(name, id);

  @override
  String toString() => 'ArtistCredit($name, $id)';
}

final class Track {
  const Track({
    required this.id,
    this.title,
    this.artist,
    this.artistId,
    this.album,
    this.albumId,
    this.coverArt,
    this.durationSec,
    this.trackNumber,
    this.discNumber,
    this.year,
    this.genre,
    this.userRating,
    this.isStarred = false,
    this.starredAt,
    this.addedAt,
    this.audioFormat,
    this.replayGain,
    this.artists = const [],
    this.sizeBytes,
    this.playCount,
    this.bpm,
    this.composer,
    this.comment,
    this.path,
    this.contentRating,
  });

  final MediaId id;
  final String? title;
  final String? artist;
  final MediaId? artistId;
  final String? album;
  final MediaId? albumId;
  final CoverRef? coverArt;
  final int? durationSec;
  final int? trackNumber;
  final int? discNumber;
  final int? year;
  final String? genre;

  /// 1–5 stars where the source supports rating, else null.
  final int? userRating;
  final bool isStarred;

  /// When the user starred it (Subsonic `starred`, ISO-8601); null when not
  /// starred or unknown. Recently Added sorts by it (Android addedAt).
  final String? starredAt;

  /// When it came onto the server (Subsonic `created`).
  final String? addedAt;
  final AudioFormat? audioFormat;

  /// The song's ReplayGain (Subsonic only); null when the server says nothing.
  final ReplayGain? replayGain;

  /// Every credited artist one by one, where the service names more than the
  /// one in [artist] (OpenSubsonic `artists`; Android EXTRA_ARTISTS /
  /// EXTRA_ARTIST_IDS); empty otherwise. Read [artistCredits].
  final List<ArtistCredit> artists;

  // What the server says about the file itself, for About's receipt (Android
  // Track.extras EXTRA_SIZE / EXTRA_PLAY_COUNT / EXTRA_BPM / EXTRA_COMPOSER /
  // EXTRA_COMMENT / EXTRA_PATH). Null when the service doesn't say.

  /// The file's size in bytes (Subsonic `size`).
  final int? sizeBytes;

  /// The server's own play count, positive only (Subsonic `playCount`).
  final int? playCount;

  /// Beats per minute, positive only (OpenSubsonic `bpm`).
  final int? bpm;

  /// The composer the service names (OpenSubsonic `displayComposer`, Apple
  /// Music `composerName`): About's composer when the lyrics name none.
  final String? composer;

  /// The file's comment tag (Subsonic `comment`), trimmed.
  final String? comment;

  /// The file's path on the server (Subsonic `path`).
  final String? path;

  /// Explicit / clean as the service marks the song (Apple Music `contentRating`, OpenSubsonic
  /// `explicitStatus`); null when it doesn't say (Android Track.contentRating).
  final ContentRating? contentRating;

  /// The song wears the "E" after its title (only explicit is ever shown).
  bool get isExplicit => contentRating == ContentRating.explicit;

  /// Every credited artist with the page each one opens: [artists] where the
  /// service named several, else the one [artist] with [artistId] (Android
  /// Track.artistCredits). An artist the service gives no id has a null id.
  List<ArtistCredit> get artistCredits {
    if (artists.length > 1) return artists;
    final name = artist?.trim();
    return name == null || name.isEmpty ? const [] : [ArtistCredit(name, artistId)];
  }

  /// The credited artists' names (Android Track.creditedArtists): empty unless
  /// the service named more than the one in [artist]. A playlist backup keeps them.
  List<String> get creditedArtists => [for (final a in artists) a.name];

  /// [clearUserRating] drops the rating (a null [userRating] keeps it).
  /// [albumId] / [artistId] fill links the song came without (a null keeps its own).
  Track copyWith({
    bool? isStarred,
    int? userRating,
    bool clearUserRating = false,
    MediaId? albumId,
    MediaId? artistId,
    CoverRef? coverArt,
  }) => Track(
        id: id,
        title: title,
        artist: artist,
        artistId: artistId ?? this.artistId,
        album: album,
        albumId: albumId ?? this.albumId,
        coverArt: coverArt ?? this.coverArt,
        durationSec: durationSec,
        trackNumber: trackNumber,
        discNumber: discNumber,
        year: year,
        genre: genre,
        userRating: clearUserRating ? null : (userRating ?? this.userRating),
        isStarred: isStarred ?? this.isStarred,
        starredAt: starredAt,
        addedAt: addedAt,
        audioFormat: audioFormat,
        replayGain: replayGain,
        artists: artists,
        sizeBytes: sizeBytes,
        playCount: playCount,
        bpm: bpm,
        composer: composer,
        comment: comment,
        path: path,
        contentRating: contentRating,
      );
}

enum ReleaseType { album, ep, single, compilation }

final class Album {
  const Album({
    required this.id,
    required this.name,
    this.artist,
    this.artistId,
    this.coverArt,
    this.songCount,
    this.durationSec,
    this.year,
    this.genre,
    this.isStarred = false,
    this.tracks = const [],
    this.starredAt,
    this.addedAt,
    this.releaseType,
    this.version,
    this.releaseDate,
    this.recordLabels = const [],
    this.originalReleaseDate,
    this.contentRating,
    this.artistCredits = const [],
  });

  final MediaId id;
  final String name;
  final String? artist;
  final MediaId? artistId;
  final CoverRef? coverArt;
  final int? songCount;
  final int? durationSec;
  final int? year;
  final String? genre;
  final bool isStarred;

  /// Filled by getAlbum; list calls leave it empty.
  final List<Track> tracks;

  /// When the user starred it (Subsonic `starred`); null when not starred.
  final String? starredAt;

  /// When it came onto the server (Subsonic `created`).
  final String? addedAt;
  final ReleaseType? releaseType;
  final String? version;

  /// This release's date, ISO at the precision the service gives ("2023-10-27", "2023-10", "2023";
  /// OpenSubsonic `releaseDate`, Apple Music `releaseDate`). Null when the service gives no date.
  final String? releaseDate;

  /// [releaseDate] read back at its precision; null when it doesn't read as a date.
  ReleaseDate? get parsedReleaseDate => ReleaseDate.parseIso(releaseDate);

  /// The record label(s) as the service names them (OpenSubsonic `recordLabels`, Apple Music
  /// `recordLabel`): the scrapbook's credits line shows them before asking any AI. Empty when unknown.
  final List<String> recordLabels;

  /// The first release's date when the service gives it apart from this release's (OpenSubsonic
  /// `originalReleaseDate`), ISO like [releaseDate]: a reissue's 首版 on the credits line.
  final String? originalReleaseDate;

  /// Explicit / clean as the service marks the release (Apple Music `contentRating`, OpenSubsonic
  /// `explicitStatus`); null when it doesn't say (Android Album.contentRating).
  final ContentRating? contentRating;

  /// The release wears the "E" (only explicit is ever shown).
  bool get isExplicit => contentRating == ContentRating.explicit;

  /// Every artist the service credits the release to, each with the page it opens when the service
  /// names one (Apple Music's `artists` relationship, OpenSubsonic `artists`), in the service's order;
  /// [artist] / [artistId] are the first. Empty where the service names only [artist]. The album
  /// header's artist link offers each (albumArtistLinks in album_artist_links.dart; Android Album.artistCredits).
  final List<ArtistCredit> artistCredits;

  /// The same album with another cover (the @ picker's results from another account carry URLs).
  Album copyWith({CoverRef? coverArt}) => Album(
    id: id,
    name: name,
    artist: artist,
    artistId: artistId,
    coverArt: coverArt ?? this.coverArt,
    songCount: songCount,
    durationSec: durationSec,
    year: year,
    genre: genre,
    isStarred: isStarred,
    tracks: tracks,
    starredAt: starredAt,
    addedAt: addedAt,
    releaseType: releaseType,
    version: version,
    releaseDate: releaseDate,
    recordLabels: recordLabels,
    originalReleaseDate: originalReleaseDate,
    contentRating: contentRating,
    artistCredits: artistCredits,
  );
}

final class Artist {
  const Artist({required this.id, required this.name, this.albumCount, this.coverArt, this.isStarred = false});
  final MediaId id;
  final String name;
  final int? albumCount;
  final CoverRef? coverArt;
  final bool isStarred;

  /// The same artist with another picture.
  Artist copyWith({CoverRef? coverArt}) =>
      Artist(id: id, name: name, albumCount: albumCount, coverArt: coverArt ?? this.coverArt, isStarred: isStarred);
}

final class ArtistDetail {
  const ArtistDetail({
    required this.id,
    required this.name,
    this.albumCount,
    this.coverArt,
    this.isStarred = false,
    this.albums = const [],
  });
  final MediaId id;
  final String name;
  final int? albumCount;
  final CoverRef? coverArt;
  final bool isStarred;
  final List<Album> albums;
}

/// One letter group of the artist index.
final class ArtistIndex {
  const ArtistIndex({required this.name, this.artists = const []});
  final String name;
  final List<Artist> artists;
}

final class Playlist {
  const Playlist({
    required this.id,
    required this.name,
    this.owner,
    this.coverArt,
    this.songCount,
    this.durationSec,
    this.tracks = const [],
    this.canWrite = false,
    this.comment,
    this.ownedByMe,
    this.libraryAddedAt,
    this.updatedAt,
  });
  final MediaId id;
  final String name;
  final String? owner;
  final CoverRef? coverArt;
  final int? songCount;
  final int? durationSec;
  final List<Track> tracks;
  final bool canWrite;
  final String? comment;

  /// Whether the account's user made this playlist, for Library's By You
  /// (Android Playlist.ownedByMe); null when the service doesn't say. Kept
  /// apart from [canWrite], which gates edits. Subsonic: `owner` against the
  /// login name, ignoring case; no owner is null. Apple Music: a library
  /// playlist's `canEdit`; catalogue playlists stay null.
  final bool? ownedByMe;

  /// The service's own date for the playlist, ISO-8601 (Subsonic `created`,
  /// Apple Music `dateAdded`; Android Playlist.libraryAddedAt): a playlist
  /// backup shows it as "Playlist created".
  final String? libraryAddedAt;

  /// When the playlist last changed, ISO-8601, where the service says
  /// (Subsonic `changed`, Apple Music `lastModifiedDate`; Android
  /// Playlist.updatedAt): Add to playlist's Recent order and the version its
  /// Saved in answer is cached under.
  final String? updatedAt;

  /// This playlist under another [name] (renamed on its page).
  Playlist withName(String name) => Playlist(
    id: id,
    name: name,
    owner: owner,
    coverArt: coverArt,
    songCount: songCount,
    durationSec: durationSec,
    tracks: tracks,
    canWrite: canWrite,
    comment: comment,
    ownedByMe: ownedByMe,
    libraryAddedAt: libraryAddedAt,
    updatedAt: updatedAt,
  );
}

enum SearchResultType { tracks, albums, artists, playlists }

final class SearchResults {
  const SearchResults({
    this.tracks = const [],
    this.albums = const [],
    this.artists = const [],
    this.playlists = const [],
    this.next = const SearchNext(),
  });
  final List<Track> tracks;
  final List<Album> albums;
  final List<Artist> artists;
  final List<Playlist> playlists;

  /// Where the service goes on with each type: its own count, not the rows here (repeats are taken out of them).
  final SearchNext next;
  bool get isEmpty => tracks.isEmpty && albums.isEmpty && artists.isEmpty && playlists.isEmpty;
}

/// The offset of each type's next page of a search; null: that was all of it.
final class SearchNext {
  const SearchNext({this.songs, this.albums, this.artists, this.playlists});
  final int? songs;
  final int? albums;
  final int? artists;
  final int? playlists;
}

final class Starred {
  const Starred({this.tracks = const [], this.albums = const [], this.artists = const []});
  final List<Track> tracks;
  final List<Album> albums;
  final List<Artist> artists;
}

/// Lyrics: plain text, or timed lines (data/model/Lyrics.kt). The credits the
/// source wrote into them are taken out where every lyric enters Now Playing
/// (`lyricSheetOf`) and travel with the sheet as [LyricCredits].
sealed class Lyrics {
  const Lyrics({this.language});
  final String? language;
}

final class UnsyncedLyrics extends Lyrics {
  const UnsyncedLyrics(this.text, {super.language});
  final String text;
}

final class SyncedLyrics extends Lyrics {
  const SyncedLyrics(this.lines, {super.language});
  final List<LyricLine> lines;
}

final class LyricLine {
  const LyricLine(this.startMs, this.text);
  final int startMs;
  final String text;
}

/// Credits found at the start and end of a song's lyrics, in file order
/// (data/model/Lyrics.kt LyricCredits). [roles] are "role : names" lines (plus
/// a few free-form English lines such as "Recorded at …", whose
/// [LyricCredit.role] is empty); [notices] are copyright and licensing lines,
/// shown small at the foot of About.
@immutable
final class LyricCredits {
  const LyricCredits(this.roles, {this.notices = const []});

  final List<LyricCredit> roles;
  final List<String> notices;

  /// Names for one of the four headline roles, merged across lines; null when absent.
  String? namesFor(LyricCreditRole role) {
    final names = <String>[];
    for (final r in roles) {
      if (r.headline == role && r.names.trim().isNotEmpty && !names.contains(r.names)) names.add(r.names);
    }
    return names.isEmpty ? null : names.join(' / ');
  }

  /// Every credit that isn't one of the four headline roles.
  List<LyricCredit> get others => [
    for (final r in roles)
      if (r.headline == null) r,
  ];

  bool get isEmpty => roles.isEmpty && notices.isEmpty;

  @override
  bool operator ==(Object other) =>
      other is LyricCredits && listEquals(other.roles, roles) && listEquals(other.notices, notices);

  @override
  int get hashCode => Object.hash(Object.hashAll(roles), Object.hashAll(notices));

  @override
  String toString() => 'LyricCredits($roles, notices: $notices)';
}

/// One credit line (LyricCredit).
@immutable
final class LyricCredit {
  const LyricCredit(this.role, this.names, {this.headline});

  /// The role as the source wrote it ("混音", "Bass Guitar"); empty for a free-form line.
  final String role;
  final String names;
  final LyricCreditRole? headline;

  LyricCredit withNames(String names) => LyricCredit(role, names, headline: headline);

  @override
  bool operator ==(Object other) =>
      other is LyricCredit && other.role == role && other.names == names && other.headline == headline;

  @override
  int get hashCode => Object.hash(role, names, headline);

  @override
  String toString() => 'LyricCredit($role: $names${headline == null ? '' : ', $headline'})';
}

/// The roles About shows up front, in this order (LyricCreditRole).
enum LyricCreditRole { lyricist, composer, arranger, producer }

/// How a track plays (data/model/PlaybackHandle.kt).
sealed class PlaybackHandle {
  const PlaybackHandle();
}

/// A URL the HarmonyOS AVPlayer can stream directly (Subsonic).
final class DirectStream extends PlaybackHandle {
  const DirectStream(this.uri, {this.headers = const {}, this.delivery = StreamDelivery.original, this.timeSeek});
  final String uri;
  final Map<String, String> headers;

  /// What [uri] sends: the file, or the transcode Streaming quality asked for
  /// (Now Playing's format tags show what arrives).
  final StreamDelivery delivery;

  /// How a far seek in [uri] reaches the server when it is a transcode that
  /// has no byte ranges; null when bytes are all it takes (the file).
  final StreamTimeSeek? timeSeek;
}

/// A constant-bit-rate transcode the server can start mid-song (Android
/// SubsonicStreamResolver: OpenSubsonic `transcodeOffset`, `timeOffset`). A
/// transcode has no byte ranges, but at a constant [kbps] a byte position is
/// a time: a read from byte N asks for the stream starting at the second N
/// falls in, and its bytes stand in for the ones from N on.
@immutable
final class StreamTimeSeek {
  const StreamTimeSeek({required this.kbps, required this.uriAt});

  /// The bit rate the server encodes at.
  final int kbps;

  /// The stream starting [seconds] in; null when the server can't start
  /// there (it lacks `transcodeOffset`, or didn't say).
  final Future<Uri?> Function(int seconds) uriAt;

  /// The whole second a byte [position] falls in (Android timeOffsetSeconds).
  int secondsAt(int position) => timeOffsetSeconds(position, kbps);

  static int timeOffsetSeconds(int position, int kbps) {
    if (position <= 0 || kbps <= 0) return 0;
    return position ~/ (kbps * 1000 ~/ 8);
  }
}

/// What the player asks the server for one song (Android StreamDelivery):
/// the file as it is ([maxBitRateKbps] null), or a transcode in [format]
/// at no more than [maxBitRateKbps].
final class StreamDelivery {
  const StreamDelivery({this.maxBitRateKbps, this.format});

  /// The file as it is.
  static const original = StreamDelivery();

  final int? maxBitRateKbps;
  final String? format;

  bool get transcoded => maxBitRateKbps != null;

  Map<String, Object?> toMap() => {'maxBitRateKbps': maxBitRateKbps, 'format': format};

  /// Null for anything but a map (not sent: unknown).
  static StreamDelivery? fromMap(Object? value) {
    if (value is! Map) return null;
    final kbps = value['maxBitRateKbps'];
    final format = value['format'];
    return StreamDelivery(
      maxBitRateKbps: kbps is num && kbps > 0 ? kbps.round() : null,
      format: format is String && format.isNotEmpty ? format : null,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is StreamDelivery && other.maxBitRateKbps == maxBitRateKbps && other.format == format;

  @override
  int get hashCode => Object.hash(maxBitRateKbps, format);

  @override
  String toString() => 'StreamDelivery($maxBitRateKbps, $format)';
}

/// Playback delegated to another controller (Spotify Connect later).
final class ExternalController extends PlaybackHandle {
  const ExternalController(this.type);
  final ExternalControllerType type;
}

enum ExternalControllerType { spotifyConnect }
