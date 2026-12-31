/// What was copied in another app and came back to an entry's pictures
/// (YOI-226, YOI-244), as it is kept (Android data/inbox/image/CopiedThings.kt
/// and data/local/InboxCopiedRow.kt): a text with how its lines were read
/// ([CopiedText]), and a link to something that is no song ([CopiedLink]). The
/// link a song came by is the song's own ([ImageSong.link]).
library;

import 'package:flutter/foundation.dart';

import '../../openin/kotlin_text.dart';
import '../../openin/music_link.dart';
import '../copied_text.dart';
import '../text_song_list.dart';
import 'image_song.dart';

/// One thing brought back to an entry's pictures. [at]: when; [position]: which one of those that came together.
@immutable
final class InboxCopied {
  const InboxCopied({
    required this.id,
    required this.entryId,
    required this.at,
    required this.position,
    required this.content,
  });

  final String id;
  final String entryId;
  final int at;
  final int position;
  final CopiedContent content;

  CopiedText? get text => switch (content) {
    final CopiedText t => t,
    CopiedLink() => null,
  };

  CopiedLink? get link => switch (content) {
    final CopiedLink l => l,
    CopiedText() => null,
  };

  InboxCopied withContent(CopiedContent content) =>
      InboxCopied(id: id, entryId: entryId, at: at, position: position, content: content);

  InboxCopied forEntry(String entryId) =>
      InboxCopied(id: id, entryId: entryId, at: at, position: position, content: content);

  Map<String, Object?> toJson() => {
    'id': id,
    'entryId': entryId,
    'at': at,
    'position': position,
    switch (content) {
      CopiedText() => 'text',
      CopiedLink() => 'link',
    }: content
        .toJson(),
  };

  static InboxCopied? fromJson(Object? json) {
    if (json is! Map || json['id'] is! String || json['entryId'] is! String) return null;
    final content = CopiedText.fromJson(json['text']) ?? CopiedLink.fromJson(json['link']);
    if (content == null) return null;
    int n(String k) => json[k] is num ? (json[k] as num).toInt() : 0;
    return InboxCopied(
      id: json['id'] as String,
      entryId: json['entryId'] as String,
      at: n('at'),
      position: n('position'),
      content: content,
    );
  }
}

sealed class CopiedContent {
  const CopiedContent();

  Map<String, Object?> toJson();
}

/// A text as it was copied, and its lines as they are read now: by [rule], or put right by hand.
@immutable
final class CopiedText extends CopiedContent {
  const CopiedText(this.text, this.rule, this.lines);

  factory CopiedText.of(String text, TextSongList list, TextSongRule rule) =>
      CopiedText(text, rule, [for (final l in list.lines) CopiedLine.of(l.text, l.song)]);

  final String text;
  final TextSongRule rule;
  final List<CopiedLine> lines;

  /// How many songs it gives.
  int get picked => lines.where((l) => l.isSong).length;

  /// The whole text read again by [rule]: what was put right by hand goes.
  CopiedText by(TextSongRule rule) => CopiedText.of(text, CopiedTextReader.split(text, rule), rule);

  /// Line [at] left out, or taken: one Yoin found no song in is its title then.
  CopiedText toggled(int at) => _changed(at, (line) {
    if (line.title != null) return line.withPicked(!line.picked);
    return CopiedLine.of(
      line.text,
      CopiedTextReader.line(line.text, rule) ??
          CopiedTextReader.line(line.text, TextSongRule.wholeLine) ??
          TextSong(title: line.text.trim(), artist: null, line: line.text, ambiguous: false),
    );
  });

  /// Title and artist of line [at] turned round.
  CopiedText swappedAt(int at) => _changed(at, (line) => line.swapped());

  /// The same for every line that has both.
  CopiedText swapped() => _with([for (final l in lines) l.swapped()]);

  /// Line [at] and the one after it are one song.
  CopiedText joined(int at) {
    if (at < 0 || at + 1 >= lines.length) return this;
    final (first, second) = (lines[at], lines[at + 1]);
    final one = CopiedLine.of('${first.text}\n${second.text}', CopiedTextReader.join(first.text, second.text, rule));
    return _with([...lines.take(at), one, ...lines.skip(at + 2)]);
  }

  /// Line [at] is two, the second from [from] on.
  CopiedText cut(int at, int from) {
    if (at < 0 || at >= lines.length) return this;
    final text = lines[at].text;
    if (from <= 0 || from >= text.length) return this;
    // What stood between the two belongs to neither.
    final parts = [
      text.substring(0, from).replaceFirst(_endsBetween, '').trim(),
      text.substring(from).replaceFirst(_startsBetween, '').trim(),
    ];
    if (parts.any((p) => p.isEmpty)) return this;
    return _with([
      ...lines.take(at),
      for (final p in parts) CopiedLine.of(p, CopiedTextReader.line(p, rule)),
      ...lines.skip(at + 1),
    ]);
  }

  /// The line of the song [key] says whether it is [on] the list.
  CopiedText ticked(String key, {required bool on}) =>
      _with([for (final l in lines) l.songKey == key ? l.withPicked(on) : l]);

  static const _between = r'[\s/／|｜\-–—~·・,，、:：]+';
  static final _endsBetween = RegExp('$_between\$');
  static final _startsBetween = RegExp('^$_between');

  CopiedText _with(List<CopiedLine> lines) => CopiedText(text, rule, lines);

  CopiedText _changed(int at, CopiedLine Function(CopiedLine line) change) =>
      _with([for (final (i, l) in lines.indexed) i == at ? change(l) : l]);

  @override
  Map<String, Object?> toJson() => {
    'text': text,
    'rule': rule.name,
    'lines': [for (final l in lines) l.toJson()],
  };

  static CopiedText? fromJson(Object? json) {
    if (json is! Map || json['text'] is! String) return null;
    final lines = json['lines'];
    return CopiedText(
      json['text'] as String,
      TextSongRule.values.where((r) => r.name == json['rule']).firstOrNull ?? TextSongRule.auto,
      [
        if (lines is List)
          for (final l in lines) ?CopiedLine.fromJson(l),
      ],
    );
  }

  @override
  bool operator ==(Object other) =>
      other is CopiedText && other.text == text && other.rule == rule && listEquals(other.lines, lines);

  @override
  int get hashCode => Object.hash(text, rule, Object.hashAll(lines));
}

/// One line of the text. [title] null: Yoin found no song in it. [picked]: its
/// song is on the list. [ambiguous]: nothing said which of the two is the title, both ways are looked for.
@immutable
final class CopiedLine {
  const CopiedLine(this.text, {this.title, this.artist, bool? picked, this.ambiguous = false})
    : picked = picked ?? title != null;

  CopiedLine.of(String text, TextSong? song)
    : this(text, title: song?.title, artist: song?.artist, ambiguous: song?.ambiguous ?? false);

  final String text;
  final String? title;
  final String? artist;
  final bool picked;
  final bool ambiguous;

  bool get isSong => picked && title != null;

  CopiedLine withPicked(bool picked) =>
      CopiedLine(text, title: title, artist: artist, picked: picked, ambiguous: ambiguous);

  CopiedLine swapped() =>
      title == null || artist == null ? this : CopiedLine(text, title: artist, artist: title, picked: picked);

  /// The key its song has on the list ([ImageSong.key]); null: none.
  String? get songKey => title == null ? null : ImageSong.copied(title!, artist).key;

  Map<String, Object?> toJson() => {
    'text': text,
    'title': ?title,
    'artist': ?artist,
    'picked': picked,
    if (ambiguous) 'ambiguous': true,
  };

  static CopiedLine? fromJson(Object? json) => json is Map && json['text'] is String
      ? CopiedLine(
          json['text'] as String,
          title: json['title'] is String ? json['title'] as String : null,
          artist: json['artist'] is String ? json['artist'] as String : null,
          picked: json['picked'] is bool ? json['picked'] as bool : null,
          ambiguous: json['ambiguous'] == true,
        )
      : null;

  @override
  bool operator ==(Object other) =>
      other is CopiedLine &&
      other.text == text &&
      other.title == title &&
      other.artist == artist &&
      other.picked == picked &&
      other.ambiguous == ambiguous;

  @override
  int get hashCode => Object.hash(text, title, artist, picked, ambiguous);
}

/// A link to an album, an artist, a playlist, or a page Yoin doesn't know. What
/// it names is [read] from its service; until then, or when it can't be, it goes by its [host].
@immutable
final class CopiedLink extends CopiedContent {
  const CopiedLink(this.url, this.host, {this.title, this.artist, this.coverUrl, this.read = false});

  CopiedLink.of(CopiedAddress link) : this(link.url, link.host, read: link.music == null);

  final String url;
  final String host;
  final String? title;
  final String? artist;
  final String? coverUrl;
  final bool read;

  /// Null: no link of a music service.
  MusicLink? get music => MusicLinkParser.parse(url);

  String get key => music?.key ?? url;

  /// What it shows as.
  String get name => ktIsNotBlank(title) ? title! : host;

  @override
  Map<String, Object?> toJson() => {
    'url': url,
    'host': host,
    'title': ?title,
    'artist': ?artist,
    'coverUrl': ?coverUrl,
    if (read) 'read': true,
  };

  static CopiedLink? fromJson(Object? json) {
    if (json is! Map || json['url'] is! String || json['host'] is! String) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    return CopiedLink(
      s('url')!,
      s('host')!,
      title: s('title'),
      artist: s('artist'),
      coverUrl: s('coverUrl'),
      read: json['read'] == true,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is CopiedLink &&
      other.url == url &&
      other.host == host &&
      other.title == title &&
      other.artist == artist &&
      other.coverUrl == coverUrl &&
      other.read == read;

  @override
  int get hashCode => Object.hash(url, host, title, artist, coverUrl, read);
}
