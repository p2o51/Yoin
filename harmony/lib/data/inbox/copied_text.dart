/// What a text copied in another app is (YOI-226, YOI-244): the listener goes
/// from a picture in the Inbox to another app, copies anything, comes back,
/// and Yoin knows by itself what it holds (docs/copied-text.md). The Dart port
/// of :shared's YoinCopiedTextReader
/// (shared/src/commonMain/kotlin/com/gpo/yoin/shared/openin/YoinCopiedText.kt);
/// test/data/inbox/copied_text_golden_test.dart replays the Kotlin's answers
/// (golden/copied-text.json).
library;

import 'package:flutter/foundation.dart';

import '../openin/kotlin_text.dart';
import '../openin/music_link.dart';
import 'text_song_list.dart';

/// What [CopiedTextReader] takes a text for.
enum CopiedKind {
  /// Songs ([CopiedReading.list]), and the links to something else that stood with them.
  songs,

  /// Links, nothing else ([CopiedReading.links]).
  links,

  /// One name ([CopiedReading.name]).
  name,

  /// Nothing Yoin could look for.
  nothing,
}

/// One link of the text. [music] null: an address Yoin doesn't know, which stands with its [host] as the name.
@immutable
final class CopiedAddress {
  const CopiedAddress(this.url, this.host, this.music);

  final String url;
  final String host;
  final MusicLink? music;

  /// What de-duplication keys on.
  String get key => music?.key ?? url;

  /// A link to one song is a song; everything else is a link to something else.
  bool get isSong => music?.kind == MusicLinkKind.track;
}

@immutable
final class CopiedReading {
  const CopiedReading(
    this.kind, {
    this.list = const TextSongList(title: null, songs: []),
    this.links = const [],
    this.name = const [],
  });

  final CopiedKind kind;
  final TextSongList list;
  final List<CopiedAddress> links;

  /// One name's lines as they were copied, without what was said around it.
  final List<String> name;
}

abstract final class CopiedTextReader {
  /// Longer than this is no name.
  static const _maxName = 80;

  /// A list without numbers and artists: this many short lines.
  static const _bareLines = 3;
  static const _bareLength = 48;

  /// The text of 500 songs; what is longer isn't read further.
  static const maxText = 60000;

  static String _shown(String text) => text.length > maxText ? text.substring(0, maxText) : text;

  /// - A list of songs is its songs. A link to an album, an artist or a
  ///   playlist in it stands beside them; the links of its songs don't count.
  /// - Else a link counts, whatever stands around it.
  /// - Else one or two short lines are one name, and three or more short lines a list.
  static CopiedReading read(String text) {
    final shown = _shown(text);
    final links = [for (final l in MusicLinkParser.findAll(shown)) CopiedAddress(l.url, _hostOf(l.url), l)];
    final list = split(shown, TextSongRule.auto);
    final songs = list.songs;
    final certain = list.isList && !songs.any((s) => s.title.length > _maxName);
    if (links.isNotEmpty) {
      return certain && songs.length > (links.length > 2 ? 2 : links.length)
          ? CopiedReading(CopiedKind.songs, list: list, links: links.where((l) => !l.isSong).toList())
          : CopiedReading(CopiedKind.links, links: links);
    }
    if (certain) return CopiedReading(CopiedKind.songs, list: list);
    final address = _address(shown);
    if (address != null) return CopiedReading(CopiedKind.links, links: [address]);
    if (songs.length >= _bareLines &&
        songs.where((s) => s.title.length <= _bareLength).length * 10 >= songs.length * 8) {
      return CopiedReading(CopiedKind.songs, list: list);
    }
    final name = [for (final s in songs) TextSongListParser.clean(s.line) ?? s.title];
    if (name.isNotEmpty && name.length <= 2 && name.fold(0, (n, s) => n + s.length) <= _maxName) {
      return CopiedReading(CopiedKind.name, name: name);
    }
    return const CopiedReading(CopiedKind.nothing);
  }

  /// [text] split into songs by [rule], line by line: what "split again" shows.
  static TextSongList split(String text, TextSongRule rule) {
    final list = TextSongListParser.parse(_shown(text), rule);
    return TextSongList(
      title: list.title,
      songs: [for (final s in list.songs) _tidy(s)],
      markedLines: list.markedLines,
      lines: [for (final l in list.lines) TextLine(l.text, l.song == null ? null : _tidy(l.song!))],
    );
  }

  /// One line read on its own; null when it holds no song.
  static TextSong? line(String line, TextSongRule rule) {
    final song = TextSongListParser.parseLine(line, rule);
    return song == null ? null : _tidy(song);
  }

  /// Two lines read as one song: their own separator when they have one, else
  /// the first is the title and the second the artist.
  static TextSong? join(String first, String second, TextSongRule rule) {
    final whole = '${ktTrim(first)}\n${ktTrim(second)}';
    final read = line(whole.replaceAll('\n', ' '), rule);
    if (read?.artist != null || rule == TextSongRule.wholeLine) return read?.ofLine(whole);
    final title = TextSongListParser.clean(first);
    final artist = TextSongListParser.clean(second);
    if (title == null || artist == null) return read?.ofLine(whole);
    final song = TextSong(title: title, artist: artist, line: whole, ambiguous: true);
    return rule == TextSongRule.artistFirst ? song.swapped() : song;
  }

  /// A quotation mark left alone at an end (`Glass Harbour"`).
  static TextSong _tidy(TextSong song) =>
      song.named(_unquoted(song.title), song.artist == null ? null : _unquoted(song.artist!));

  static String _unquoted(String s) {
    if (s.isEmpty) return s;
    final one = '"'.allMatches(s).length == 1;
    final cut = s.endsWith('"') && one || s.endsWith('”') && !s.contains('“')
        ? s.substring(0, s.length - 1)
        : s.startsWith('"') && one || s.startsWith('“') && !s.contains('”')
        ? s.substring(1)
        : s;
    final t = ktTrim(cut);
    return t.isEmpty ? s : t;
  }

  static final _addressRe = ktRegExp(r'(?i)^(?:https?://)?((?:[a-z0-9-]+\.)+[a-z]{2,})(?::\d+)?(?:[/?#]\S*)?$');

  /// A text that is one address and nothing else.
  static CopiedAddress? _address(String text) {
    final url = ktTrim(text);
    if (url.codeUnits.any(ktIsWhitespace)) return null;
    final host = _addressRe.firstMatch(url)?[1];
    if (host == null) return null;
    final whole = ktStartsWithIgnoreCase(url, 'http');
    if (!whole && !url.contains('/')) return null;
    return CopiedAddress(whole ? url : 'https://$url', ktRemovePrefix(host.toLowerCase(), 'www.'), null);
  }

  static String _hostOf(String url) {
    var host = ktSubstringAfter(url, '://');
    for (final end in ['/', '?', ':']) {
      host = ktSubstringBefore(host, end);
    }
    return ktRemovePrefix(host.toLowerCase(), 'www.');
  }
}
