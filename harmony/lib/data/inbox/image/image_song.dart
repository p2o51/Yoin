/// A song of an Inbox picture's list and what each account has for it
/// (YOI-97, YOI-226; Android data/inbox/image/ImageSongs.kt and
/// ImageMatches.kt). The page plays the songs from the account the listener
/// chooses, and each account has its own answer: [ImageSong]'s own fields hold
/// one of them, the best (what the wall shows); the others wait in
/// [ImageSong.matches].
library;

import 'package:flutter/foundation.dart';

import '../../model/model.dart';
import '../../openin/kotlin_text.dart';
import '../../openin/music_link.dart';
import '../../openin/music_link_metadata.dart';
import '../../openin/open_in_routing.dart';
import '../../transfer/track_matcher.dart';
import 'image_text.dart';
import 'song_candidates.dart';

String? _string(Object? v) => v is String ? v : null;
int? _int(Object? v) => v is num ? v.toInt() : null;
List<int> _ints(Object? v) => [
  if (v is List)
    for (final x in v)
      if (x is num) x.toInt(),
];

/// One account's answer: [state] as [ImageSong.state], and the song it has. [saved], [fixed]: as there, for this one.
@immutable
final class ImageMatch {
  const ImageMatch(
    this.state, {
    this.provider,
    this.mediaId,
    this.title,
    this.artist,
    this.album,
    this.coverKey,
    this.durationSec,
    this.saved = false,
    this.fixed = false,
  });

  static const none = ImageMatch(ImageSong.notFound);

  ImageMatch.of(Track track, this.state, {this.saved = false, this.fixed = false, String? provider})
    : provider = provider ?? track.id.provider,
      mediaId = track.id.rawId,
      title = track.title,
      artist = track.artist,
      album = track.album,
      coverKey = track.coverArt?.storageKey,
      durationSec = track.durationSec;

  final String state;
  final String? provider;
  final String? mediaId;
  final String? title;
  final String? artist;
  final String? album;
  final String? coverKey;
  final int? durationSec;
  final bool saved;
  final bool fixed;

  bool get found => state == ImageSong.found && mediaId != null;

  ImageMatch copyWith({String? state, bool? saved, bool? fixed}) => ImageMatch(
    state ?? this.state,
    provider: provider,
    mediaId: mediaId,
    title: title,
    artist: artist,
    album: album,
    coverKey: coverKey,
    durationSec: durationSec,
    saved: saved ?? this.saved,
    fixed: fixed ?? this.fixed,
  );

  Map<String, Object?> toJson() => {
    'state': state,
    'provider': ?provider,
    'mediaId': ?mediaId,
    'title': ?title,
    'artist': ?artist,
    'album': ?album,
    'coverKey': ?coverKey,
    'durationSec': ?durationSec,
    if (saved) 'saved': true,
    if (fixed) 'fixed': true,
  };

  static ImageMatch? fromJson(Object? json) => json is Map && json['state'] is String
      ? ImageMatch(
          json['state'] as String,
          provider: _string(json['provider']),
          mediaId: _string(json['mediaId']),
          title: _string(json['title']),
          artist: _string(json['artist']),
          album: _string(json['album']),
          coverKey: _string(json['coverKey']),
          durationSec: _int(json['durationSec']),
          saved: json['saved'] == true,
          fixed: json['fixed'] == true,
        )
      : null;

  (Object?, Object?, Object?, Object?, Object?, Object?, Object?, Object?, bool, bool) get _all =>
      (state, provider, mediaId, title, artist, album, coverKey, durationSec, saved, fixed);

  @override
  bool operator ==(Object other) => other is ImageMatch && other._all == _all;

  @override
  int get hashCode => _all.hashCode;
}

/// Words of the picture a song was put together from: [start] until [end] in [line].
@immutable
final class ImageSpan {
  const ImageSpan(this.line, this.start, this.end);

  final int line;
  final int start;
  final int end;

  List<int> toJson() => [line, start, end];

  static ImageSpan? fromJson(Object? json) {
    final v = _ints(json);
    return v.length == 3 ? ImageSpan(v[0], v[1], v[2]) : null;
  }

  @override
  bool operator ==(Object other) =>
      other is ImageSpan && other.line == line && other.start == start && other.end == end;

  @override
  int get hashCode => Object.hash(line, start, end);
}

List<ImageSpan> _spans(Object? json) => [
  if (json is List)
    for (final x in json) ?ImageSpan.fromJson(x),
];

/// Where the picture names a song: [title] by [artist] as read in [lines], or the words chosen there ([spans]).
@immutable
final class ImagePlace {
  const ImagePlace(this.title, this.artist, this.lines, this.spans);

  final String title;
  final String? artist;
  final List<int> lines;
  final List<ImageSpan> spans;

  Map<String, Object?> toJson() => {
    'title': title,
    'artist': ?artist,
    if (lines.isNotEmpty) 'lines': lines,
    if (spans.isNotEmpty) 'spans': [for (final s in spans) s.toJson()],
  };

  static ImagePlace? fromJson(Object? json) => json is Map && json['title'] is String
      ? ImagePlace(json['title'] as String, _string(json['artist']), _ints(json['lines']), _spans(json['spans']))
      : null;

  @override
  bool operator ==(Object other) =>
      other is ImagePlace &&
      other.title == title &&
      other.artist == artist &&
      listEquals(other.lines, lines) &&
      listEquals(other.spans, spans);

  @override
  int get hashCode => Object.hash(title, artist, Object.hashAll(lines), Object.hashAll(spans));
}

/// The link a song came by, and what its service says it is once that was [read].
@immutable
final class SongLink {
  const SongLink(
    this.url, {
    this.read = false,
    this.title,
    this.artist,
    this.album,
    this.coverUrl,
    this.durationSec,
    this.isrc,
  });

  SongLink.readAs(this.url, MusicLinkMetadata meta)
    : read = true,
      title = meta.title,
      artist = meta.artist,
      album = meta.album,
      coverUrl = meta.artworkUrl,
      durationSec = meta.durationSec,
      isrc = meta.isrc;

  final String url;
  final bool read;
  final String? title;
  final String? artist;
  final String? album;
  final String? coverUrl;
  final int? durationSec;
  final String? isrc;

  MusicLink? get music => MusicLinkParser.parse(url);

  String get host {
    final at = url.indexOf('://');
    final rest = (at < 0 ? url : url.substring(at + 3)).split('/').first.split('?').first;
    return rest.startsWith('www.') ? rest.substring(4) : rest;
  }

  MusicLinkMetadata get metadata => MusicLinkMetadata(
    kind: MusicLinkKind.track,
    title: title,
    artist: artist,
    album: album,
    isrc: isrc,
    durationSec: durationSec,
    artworkUrl: coverUrl,
  );

  /// An account on the link's own service has the very song.
  ImageMatch? answerOn(String provider) {
    final own = music;
    if (own == null || OpenInRouting.providerOf(own.service) != provider) return null;
    return ImageMatch(
      ImageSong.found,
      provider: provider,
      mediaId: own.id,
      title: title,
      artist: artist,
      album: album,
      coverKey: coverUrl,
      durationSec: durationSec,
    );
  }

  Map<String, Object?> toJson() => {
    'url': url,
    if (read) 'read': true,
    'title': ?title,
    'artist': ?artist,
    'album': ?album,
    'coverUrl': ?coverUrl,
    'durationSec': ?durationSec,
    'isrc': ?isrc,
  };

  static SongLink? fromJson(Object? json) => json is Map && json['url'] is String
      ? SongLink(
          json['url'] as String,
          read: json['read'] == true,
          title: _string(json['title']),
          artist: _string(json['artist']),
          album: _string(json['album']),
          coverUrl: _string(json['coverUrl']),
          durationSec: _int(json['durationSec']),
          isrc: _string(json['isrc']),
        )
      : null;

  (String, bool, String?, String?, String?, String?, int?, String?) get _all =>
      (url, read, title, artist, album, coverUrl, durationSec, isrc);

  @override
  bool operator ==(Object other) => other is SongLink && other._all == _all;

  @override
  int get hashCode => _all.hashCode;
}

/// A name read off an Inbox picture (or put on its list by the listener) and
/// what Yoin's search made of it. Every one keeps a state the listener can
/// see: [found] (one confident match: a sticker on the wall), [review] (a
/// likely song, not sure enough) and [notFound]; [unlooked]: a name picked out
/// but not looked for yet, no account could be asked.
///
/// The song is the one in [profileId]'s account ([provider], [mediaId]);
/// [coverKey] is its cover there ([CoverRef.storageKey]). [saved]: put in that
/// library from here; [dismissed]: torn off (✕); [fixed]: picked by hand (改).
/// What the other accounts have is in [matches].
///
/// [added]: put on the list by the listener out of the picture's [words]
/// ([spans]: where they stand; [wordsPerLine]: how many of them each of its
/// lines gave), not a name the app read by itself: it outlives a new reading.
/// [addedAt]: when, the newest on top. [also]: where else on the picture it is
/// named. [from]: the text it came in with, copied in another app;
/// [swappable]: that text didn't say which of the two names is the title.
/// [link]: the link it came by.
@immutable
final class ImageSong {
  const ImageSong({
    required this.key,
    required this.candidateTitle,
    required this.state,
    this.candidateArtist,
    this.lines = const [],
    this.profileId,
    this.provider,
    this.mediaId,
    this.title,
    this.artist,
    this.album,
    this.coverKey,
    this.durationSec,
    this.saved = false,
    this.dismissed = false,
    this.fixed = false,
    this.matches = const {},
    this.added = false,
    this.words,
    this.spans = const [],
    this.wordsPerLine = const [],
    this.also = const [],
    this.addedAt,
    this.from,
    this.swappable = false,
    this.link,
  });

  // ImageVerdict's codes.
  static const found = 'found';
  static const review = 'review';
  static const notFound = 'not_found';

  /// A name picked out but not looked for yet: no account could be asked ([ImageSongsState.unreached]).
  static const unlooked = 'unlooked';

  /// The key of a song picked for words of the picture before there was [added].
  static const _byHand = 'hand:';
  static const _added = 'add:';
  static const _linked = 'link:';

  static final _spaces = RegExp(r'\s+');

  /// A song put together from [words]: all of them are its key, so one title by two artists is two songs.
  factory ImageSong.fromWords(String words, {List<int> wordsPerLine = const [], List<ImageSpan> spans = const []}) {
    final said = words.trim().replaceAll(_spaces, ' ');
    return ImageSong(
      key: _added + ImageNoise.fold(said),
      candidateTitle: said,
      state: unlooked,
      lines: _linesOf(spans),
      added: true,
      words: said,
      spans: spans,
      wordsPerLine: wordsPerLine,
    );
  }

  /// A song of a copied text: its title and artist are known apart, unless the text gave the title alone.
  factory ImageSong.copied(String title, String? artist, {bool swappable = false, String? from}) {
    final song = ImageSong.fromWords(artist == null ? title : '$title $artist');
    if (artist == null) return song.copyWith(from: from);
    return ImageSong(
      key: song.key,
      candidateTitle: title,
      candidateArtist: artist,
      state: unlooked,
      added: true,
      swappable: swappable,
      from: from,
    );
  }

  /// A song that came as a link: its service is asked what it is.
  factory ImageSong.linked(String key, String url) =>
      ImageSong(key: _linked + key, candidateTitle: '', state: unlooked, added: true, link: SongLink(url));

  /// [candidate] as a name not looked for yet.
  factory ImageSong.unlookedFor(SongCandidate candidate) => ImageSong(
    key: candidate.key,
    candidateTitle: candidate.title,
    candidateArtist: candidate.artist,
    state: unlooked,
    lines: candidate.lines,
  );

  final String key;
  final String candidateTitle;
  final String? candidateArtist;
  final String state;
  final List<int> lines;
  final String? profileId;
  final String? provider;
  final String? mediaId;
  final String? title;
  final String? artist;
  final String? album;
  final String? coverKey;
  final int? durationSec;
  final bool saved;
  final bool dismissed;
  final bool fixed;
  final Map<String, ImageMatch> matches;
  final bool added;
  final String? words;
  final List<ImageSpan> spans;
  final List<int> wordsPerLine;
  final List<ImagePlace> also;
  final int? addedAt;
  final String? from;
  final bool swappable;
  final SongLink? link;

  bool get isFound => state == found && mediaId != null;

  /// What to search for it again (换一首): the words read.
  String get query => words ?? [candidateTitle, ?candidateArtist].join(' ');

  bool get _namedApart => added && words == null;

  /// What it is called before an account has it: its title and artist where they are known apart, else its words.
  String get calledTitle => !_namedApart
      ? query
      : candidateTitle.isNotEmpty
      ? candidateTitle
      : link?.host ?? '';

  String? get calledArtist => _namedApart ? candidateArtist : null;

  /// Not a name the app read off the picture: the listener put it there.
  bool get byHand => added || key.startsWith(_byHand);

  /// What 改 opens searching for: the song a search turned up for it, else the words read.
  String get fixQuery => title != null && mediaId != null ? [title!, ?artist].join(' ') : query;

  /// The provider's own id of the song, once there is one.
  MediaId? get id => provider != null && mediaId != null ? MediaId(provider!, mediaId!) : null;

  /// As the player takes it; null when no song was found for it.
  Track? toTrack() => id == null
      ? null
      : Track(
          id: id!,
          title: title ?? candidateTitle,
          artist: artist,
          album: album,
          coverArt: CoverRef.fromStorageKey(coverKey),
          durationSec: durationSec,
        );

  ImageSong copyWith({
    String? key,
    String? candidateTitle,
    String? candidateArtist,
    List<int>? lines,
    bool? dismissed,
    Map<String, ImageMatch>? matches,
    List<ImageSpan>? spans,
    List<ImagePlace>? also,
    int? addedAt,
    String? from,
    SongLink? link,
  }) => _copy(
    match: _match,
    profileId: profileId,
    key: key,
    candidateTitle: candidateTitle,
    candidateArtist: candidateArtist,
    lines: lines,
    dismissed: dismissed,
    matches: matches,
    spans: spans,
    also: also,
    addedAt: addedAt,
    from: from,
    link: link,
  );

  ImageSong _copy({
    required ImageMatch match,
    required String? profileId,
    String? key,
    String? candidateTitle,
    String? candidateArtist,
    List<int>? lines,
    bool? dismissed,
    Map<String, ImageMatch>? matches,
    List<ImageSpan>? spans,
    List<ImagePlace>? also,
    int? addedAt,
    String? from,
    SongLink? link,
  }) => ImageSong(
    key: key ?? this.key,
    candidateTitle: candidateTitle ?? this.candidateTitle,
    candidateArtist: candidateArtist ?? this.candidateArtist,
    state: match.state,
    lines: lines ?? this.lines,
    profileId: profileId,
    provider: match.provider,
    mediaId: match.mediaId,
    title: match.title,
    artist: match.artist,
    album: match.album,
    coverKey: match.coverKey,
    durationSec: match.durationSec,
    saved: match.saved,
    fixed: match.fixed,
    dismissed: dismissed ?? this.dismissed,
    matches: matches ?? this.matches,
    added: added,
    words: words,
    spans: spans ?? this.spans,
    wordsPerLine: wordsPerLine,
    also: also ?? this.also,
    addedAt: addedAt ?? this.addedAt,
    from: from ?? this.from,
    swappable: swappable,
    link: link ?? this.link,
  );

  // ── what each account has ─────────────────────────────────────────────────

  ImageMatch get _match => ImageMatch(
    state,
    provider: provider,
    mediaId: mediaId,
    title: title,
    artist: artist,
    album: album,
    coverKey: coverKey,
    durationSec: durationSec,
    saved: saved,
    fixed: fixed,
  );

  /// Every account's answer, by its id; an account that isn't here wasn't asked, or didn't answer.
  Map<String, ImageMatch> get answers => profileId == null ? matches : {...matches, profileId!: _match};

  /// This song as [profileId]'s account has it; [unlooked] when that account hasn't answered.
  ImageSong inAccount(String profileId) => this.profileId == profileId
      ? this
      : _copy(
          match: matches[profileId] ?? const ImageMatch(unlooked),
          profileId: profileId,
          matches: {...answers}..remove(profileId),
        );

  /// With [answers] taken in: the song's own fields are the best of all there are (the one they were, among equals).
  ImageSong withAnswers(Map<String, ImageMatch> answers) {
    final all = {...this.answers, ...answers};
    if (all.isEmpty) return this;
    (int, int) rank(MapEntry<String, ImageMatch> e) => (
      e.value.found
          ? 0
          : e.value.mediaId != null
          ? 1
          : 2,
      e.key == profileId ? 0 : 1,
    );
    var best = all.entries.first;
    for (final e in all.entries.skip(1)) {
      final (a, b) = (rank(e), rank(best));
      if (a.$1 < b.$1 || a.$1 == b.$1 && a.$2 < b.$2) best = e;
    }
    // Nowhere: no account's in particular.
    if (best.value.mediaId == null) return _copy(match: ImageMatch(best.value.state), profileId: null, matches: all);
    return _copy(match: best.value, profileId: best.key, matches: {...all}..remove(best.key));
  }

  ImageSong withAnswer(String profileId, ImageMatch match) => withAnswers({profileId: match});

  ImageSong _unanswered(Map<String, ImageMatch> matches) =>
      _copy(match: const ImageMatch(unlooked), profileId: null, matches: matches);

  /// [track] is the song, in [profileId]'s account (the listener picked it).
  /// What the other accounts found by themselves was for the name as it was
  /// read, so they are asked again, for this song; what was picked or kept
  /// there stays. Another song than before isn't in the library because the old one was.
  ImageSong corrected(String profileId, Track track) {
    final before = answers[profileId];
    final same = before != null && before.mediaId == track.id.rawId && before.provider == track.id.provider;
    final others = same
        ? answers
        : {
            for (final e in answers.entries)
              if (e.key == profileId || e.value.fixed || e.value.saved) e.key: e.value,
          };
    final match = ImageMatch.of(track, found, saved: same && before.saved, fixed: true);
    return _unanswered(others).copyWith(dismissed: false).withAnswer(profileId, match);
  }

  /// The account's answer changed ([change]); as it was when that account has none.
  ImageSong changedIn(String profileId, ImageMatch Function(ImageMatch match) change) {
    final now = answers[profileId];
    return now == null ? this : withAnswer(profileId, change(now));
  }

  /// Without the accounts that hadn't it for sure: they are asked again, by what it is called now.
  ImageSong foundOnly() {
    final all = answers;
    final sure = {
      for (final e in all.entries)
        if (e.value.found) e.key: e.value,
    };
    return sure.length == all.length ? this : _unanswered(const {}).withAnswers(sure);
  }

  /// The listener had a hand in it: kept, picked or put right in some account.
  bool get touched => answers.values.any((m) => m.saved || m.fixed);

  /// Whether [words] name this song: the same ones it was added with or read by, or what was found for them.
  bool reads(String words) {
    final asked = ImageNoise.letters(words);
    if (asked.isEmpty) return false;
    final names = <(String?, String?)>[
      (this.words, null),
      (candidateTitle, candidateArtist),
      for (final p in also) (p.title, p.artist),
      for (final m in answers.values) (m.title, m.artist),
    ];
    return names.any((name) {
      final t = ImageNoise.letters(name.$1 ?? '');
      final a = ImageNoise.letters(name.$2 ?? '');
      return t.isNotEmpty && (asked == t || asked == t + a || asked == a + t);
    });
  }

  /// Added by hand, its words looked for again in [lines]: the picture was read anew, and its lines are others now.
  ImageSong readAgain(List<OcrLine> lines) {
    final names = [words ?? candidateTitle, ?title, ?artist].map(ImageNoise.letters).toList();
    final own = [
      for (final (i, l) in lines.indexed)
        if (ImageNoise.letters(l.text) case final line
            when line.length > 1 && names.any((n) => n.length > 1 && (n.contains(line) || line.contains(n))))
          i,
    ];
    return copyWith(lines: own, spans: const [], also: const []);
  }

  /// What an account is asked for it: the words, or the song the listener said it is.
  List<Object?> get asked => [
    query,
    ...{
      for (final m in answers.values)
        if (m.fixed) (m.title, m.artist),
    },
  ];

  // ── one song, one row: a picture may name it twice, and the listener put it there before it was read ──────

  /// The picture names it where [other] is, too.
  ImageSong alsoAt(ImageSong other) => copyWith(
    also: {
      ...also,
      ImagePlace(other.candidateTitle, other.candidateArtist, other.lines, other.spans),
      ...other.also,
    }.toList(),
  );

  /// Whether [title] by [artist] is what it is called at another of its places.
  bool alsoNamed(String title, String? artist) => also.any(
    (p) =>
        ImageNoise.fold(p.title) == ImageNoise.fold(title) &&
        ImageNoise.fold(p.artist ?? '') == ImageNoise.fold(artist ?? ''),
  );

  /// Whether [read], looked up by its name, is still the song the listener settled on.
  bool isStill(ImageSong read) {
    final picked = {
      for (final e in answers.entries)
        if (e.value.fixed) e.key: e.value,
    };
    final theirs = read.answers;
    return picked.isEmpty ||
        picked.entries.any(
          (e) => theirs[e.key]?.mediaId == e.value.mediaId && theirs[e.key]?.provider == e.value.provider,
        );
  }

  static const _sameTitle = .85;
  static const _sameArtist = .6;

  /// Two releases of a song: an artist as good as written the same.
  static const _oneArtist = .9;

  static String _digits(String text) => String.fromCharCodes(text.codeUnits.where(isDigitUnit));

  /// Whether [other], another name of the picture, is this found song.
  bool isReadAs(ImageSong other) {
    if (!oneSongAs(other)) return false;
    final by = candidateArtist;
    final otherBy = other.candidateArtist;
    // The same title by two artists, one of whom the account doesn't have: two songs.
    if (by != null && otherBy != null && TrackMatcher.artistSimilarity(by, otherBy) < _sameArtist) return false;
    if (_digits(candidateTitle) != _digits(other.candidateTitle)) return false;
    return other.isFound || TrackMatcher.titleSimilarity(candidateTitle, other.candidateTitle) >= _sameTitle;
  }

  /// Both are one song in some account, and two in none. Another version of it (live, remastered) is another song.
  bool oneSongAs(ImageSong other) {
    final theirs = other.answers;
    final pairs = [
      for (final e in answers.entries)
        if (theirs[e.key] case final o? when e.value.found && o.mediaId != null) (e.value, o),
    ];
    if (!pairs.any((p) => p.$1.mediaId == p.$2.mediaId)) return false;
    if (pairs.any((p) => p.$2.found && p.$1.mediaId != p.$2.mediaId)) return false;
    return setEquals(
      TrackMatcher.versionTags(words ?? candidateTitle),
      TrackMatcher.versionTags(other.words ?? other.candidateTitle),
    );
  }

  /// Whether [read], read off the picture by itself, was found as the song a
  /// copied text names here: another release of it will do, as long as neither was written with a version.
  bool isFoundAs(ImageSong read) =>
      from != null &&
      candidateArtist != null &&
      read.answers.values.any((m) => m.found && sameSong(read, m, candidateTitle, candidateArtist));

  /// Whether [title] by [artist], what this song of a text is called or was found as, is what [read] was [as] found.
  bool sameSong(ImageSong read, ImageMatch as, String? title, String? artist) {
    final own = TrackMatcher.normalizeTitle(title ?? '');
    return own.isNotEmpty &&
        own == TrackMatcher.normalizeTitle(as.title ?? '') &&
        ktIsNotBlank(artist) &&
        ktIsNotBlank(as.artist) &&
        TrackMatcher.artistSimilarity(artist, as.artist) >= _oneArtist &&
        setEquals(TrackMatcher.versionTags(query), TrackMatcher.versionTags(read.query));
  }

  /// This copy with what [other] is in every account; its words and where they stand are its own.
  ImageSong like(ImageSong other) =>
      _copy(match: other._match, profileId: other.profileId, matches: other.matches, dismissed: other.dismissed);

  /// A song just read off a picture, as the entry has it on its other pictures
  /// ([others]): put right or kept there, it is that here too, and torn off there it stays away.
  ImageSong asOn(List<ImageSong> others) {
    if (touched || dismissed) return this;
    final same = others.where((o) => o.key == key || o.isFound && o.isReadAs(this)).toList();
    if (same.isEmpty) return this;
    if (same.every((o) => o.dismissed)) return copyWith(dismissed: true);
    final settled = same.where((o) => !o.dismissed && o.key == key && o.touched).firstOrNull;
    return settled == null ? this : like(settled);
  }

  // ── kept ──────────────────────────────────────────────────────────────────

  Map<String, Object?> toJson() => {
    ...toBookJson(),
    if (matches.isNotEmpty) 'matches': {for (final e in matches.entries) e.key: e.value.toJson()},
    if (added) 'added': true,
    'words': ?words,
    if (spans.isNotEmpty) 'spans': [for (final s in spans) s.toJson()],
    if (wordsPerLine.isNotEmpty) 'wordsPerLine': wordsPerLine,
    if (also.isNotEmpty) 'also': [for (final p in also) p.toJson()],
    'addedAt': ?addedAt,
    'from': ?from,
    if (swappable) 'swappable': true,
    if (link != null) 'link': link!.toJson(),
  };

  /// As a Yoin from before several accounts and pictures reads and writes it ([InboxImage.toBookJson]).
  Map<String, Object?> toBookJson() => {
    'key': key,
    'candidateTitle': candidateTitle,
    'candidateArtist': ?candidateArtist,
    'state': state,
    'lines': lines,
    'profileId': ?profileId,
    'provider': ?provider,
    'mediaId': ?mediaId,
    'title': ?title,
    'artist': ?artist,
    'album': ?album,
    'coverKey': ?coverKey,
    'durationSec': ?durationSec,
    if (saved) 'saved': true,
    if (dismissed) 'dismissed': true,
    if (fixed) 'fixed': true,
  };

  static ImageSong? fromJson(Object? json) {
    if (json is! Map) return null;
    final key = _string(json['key']);
    final candidate = _string(json['candidateTitle']);
    final state = _string(json['state']);
    if (key == null || candidate == null || state == null) return null;
    final matches = json['matches'];
    final also = json['also'];
    return ImageSong(
      key: key,
      candidateTitle: candidate,
      candidateArtist: _string(json['candidateArtist']),
      state: state,
      lines: _ints(json['lines']),
      profileId: _string(json['profileId']),
      provider: _string(json['provider']),
      mediaId: _string(json['mediaId']),
      title: _string(json['title']),
      artist: _string(json['artist']),
      album: _string(json['album']),
      coverKey: _string(json['coverKey']),
      durationSec: _int(json['durationSec']),
      saved: json['saved'] == true,
      dismissed: json['dismissed'] == true,
      fixed: json['fixed'] == true,
      matches: {
        if (matches is Map)
          for (final e in matches.entries) e.key as String: ?ImageMatch.fromJson(e.value),
      },
      added: json['added'] == true,
      words: _string(json['words']),
      spans: _spans(json['spans']),
      wordsPerLine: _ints(json['wordsPerLine']),
      also: [
        if (also is List)
          for (final p in also) ?ImagePlace.fromJson(p),
      ],
      addedAt: _int(json['addedAt']),
      from: _string(json['from']),
      swappable: json['swappable'] == true,
      link: SongLink.fromJson(json['link']),
    );
  }

  @override
  bool operator ==(Object other) =>
      other is ImageSong &&
      other.key == key &&
      other.candidateTitle == candidateTitle &&
      other.candidateArtist == candidateArtist &&
      other.profileId == profileId &&
      other._match == _match &&
      other.dismissed == dismissed &&
      other.added == added &&
      other.words == words &&
      other.addedAt == addedAt &&
      other.from == from &&
      other.swappable == swappable &&
      other.link == link &&
      listEquals(other.lines, lines) &&
      mapEquals(other.matches, matches) &&
      listEquals(other.spans, spans) &&
      listEquals(other.wordsPerLine, wordsPerLine) &&
      listEquals(other.also, also);

  @override
  int get hashCode => Object.hash(key, candidateTitle, candidateArtist, profileId, _match, dismissed, addedAt);
}

List<int> _linesOf(List<ImageSpan> spans) => {for (final s in spans) s.line}.toList();

/// A picture's songs as one list.
extension ImageSongs on List<ImageSong> {
  /// The names read, with one row for a song named twice: a found one takes in the others that are it.
  List<ImageSong> oneRowEach() {
    final rows = <ImageSong>[];
    // The found ones first, so a likely one finds its row wherever it stands; then the picture's order again.
    for (final song in [...where((s) => s.isFound), ...where((s) => !s.isFound)]) {
      final at = rows.indexWhere((r) => r.isFound && r.isReadAs(song));
      if (at < 0) {
        rows.add(song);
      } else {
        rows[at] = rows[at].alsoAt(song);
      }
    }
    return stableSortedBy<ImageSong>(rows, (row) => indexWhere((s) => s.key == row.key));
  }

  /// What the listener put on the list takes in the same song read off the picture by itself; it is never the one to go.
  List<ImageSong> takenIn() {
    final own = where((s) => s.added).toList();
    if (own.isEmpty) return this;
    final rest = <ImageSong>[];
    for (final read in this) {
      if (read.added) continue;
      if (read.byHand || read.touched || read.dismissed) {
        rest.add(read);
        continue;
      }
      final at = own.indexWhere(
        (it) =>
            it.alsoNamed(read.candidateTitle, read.candidateArtist) ||
            !it.dismissed && (it.reads(read.query) || it.oneSongAs(read) && read.isFound || it.isFoundAs(read)),
      );
      if (at < 0) {
        rest.add(read);
        continue;
      }
      final mine = own[at].alsoAt(read);
      final known = mine.answers;
      own[at] = mine.isStill(read)
          ? mine.withAnswers({
              for (final e in read.answers.entries)
                if (!known.containsKey(e.key)) e.key: e.value,
            })
          : mine;
    }
    return [...own, ...rest];
  }
}
