/// What the listener copied in another app and brought back to an entry's
/// pictures (YOI-226, YOI-244; docs/copied-text.md; Android
/// data/inbox/image/CopiedIntoPictures.kt), as [CopiedTextReader] took it: the
/// songs of a text go on the list together and stay known as one thing (the
/// text is kept, and can be split again: [split]); a link to a song is a song;
/// every other link is kept beside the songs. One arrival is taken back in one step ([takeBack]).
library;

import 'dart:async';

import '../../openin/kotlin_text.dart';
import '../../openin/music_link.dart';
import '../../openin/music_link_metadata.dart';
import '../../openin/music_link_resolver.dart';
import '../copied_text.dart';
import '../inbox_repository.dart';
import '../text_song_list.dart';
import 'copied_things.dart';
import 'image_song.dart';
import 'inbox_images.dart';
import 'inbox_pictures.dart';

/// What came: the text [id] it is kept as (null: it was links alone), the
/// [songs] new on the list, the [links] new beside it, and what was [there]
/// already (songs, and by their row links and the text).
final class CopiedArrival {
  const CopiedArrival(this.entryId, this.id, this.songs, this.links, this.there);

  final String entryId;
  final String? id;
  final List<String> songs;
  final List<String> links;
  final List<String> there;

  bool get isNew => songs.isNotEmpty || links.isNotEmpty;
}

class CopiedIntoPictures {
  CopiedIntoPictures(this._repository, this._images, this._links, this._clock, this._newId);

  final InboxRepository _repository;
  final InboxImages _images;

  /// What a copied link names; null: nothing reads one.
  final MusicLinkLookup? _links;
  final int Function() _clock;
  final String Function() _newId;

  /// The songs read off the pictures that a text's songs took in, by that text, while its Undo is on offer.
  final _taken = <String, List<SongCopy>>{};

  /// The song a followed short link turned out to be, by the link's row: its Undo takes that.
  final _became = <String, String>{};

  void took(String from, List<SongCopy> copies) => (_taken[from] ??= []).addAll(copies);

  /// The keys the songs of [copied] will have on the list.
  static List<String> songKeys(CopiedReading copied) => {
    if (copied.kind == CopiedKind.songs)
      for (final s in copied.list.songs) ImageSong.copied(s.title, s.artist).key,
    for (final l in copied.links)
      if (l.isSong) ImageSong.linked(l.key, l.url).key,
  }.toList();

  /// Puts [copied], read from [text], with [entryId]'s pictures; its songs go
  /// with the picture [on] (null: the first). A text that is there already stays
  /// as the listener left it, lines left out or put right included: nothing comes.
  Future<CopiedArrival> bring(String entryId, CopiedReading copied, String text, {String? on}) async {
    await _repository.ready();
    final asSongs = copied.kind == CopiedKind.songs;
    if (asSongs) {
      final there = _textOf(entryId, text);
      if (there != null) return CopiedArrival(entryId, null, const [], const [], [there.id]);
    }
    final at = _clock();
    final rows = <InboxCopied>[];
    final fresh = <String>[];
    final there = <String>[];
    final id = asSongs ? _newId() : null;
    if (id != null) {
      final kept = CopiedText.of(text, copied.list, TextSongRule.auto);
      rows.add(InboxCopied(id: id, entryId: entryId, at: at, position: 0, content: kept));
      await _images.edit(entryId, (pictures) {
        final arrived = pictures.arrived(id, _songsOf(kept, id), at, on);
        fresh.addAll(arrived.fresh);
        there.addAll(arrived.there);
        took(id, arrived.took);
        return arrived.edits;
      });
    }
    for (final link in copied.links.where((l) => l.isSong)) {
      final added = await _images.add(
        entryId,
        ImageSong.linked(link.key, link.url),
        on: on == null ? null : {on: const []},
      );
      (added.isNew ? fresh : there).add(added.key);
    }
    final own = _linksOf(entryId);
    final beside = <InboxCopied>[];
    for (final link in copied.links.where((l) => !l.isSong)) {
      final known = own.where((c) => c.link!.key == link.key).firstOrNull;
      if (known != null) {
        there.add(known.id);
      } else {
        beside.add(
          InboxCopied(
            id: _newId(),
            entryId: entryId,
            at: at,
            position: beside.length + 1,
            content: CopiedLink.of(link),
          ),
        );
      }
    }
    await _repository.keepCopied(entryId, [if (fresh.isNotEmpty || beside.isNotEmpty) ...rows, ...beside]);
    return CopiedArrival(entryId, id, fresh, [for (final r in beside) r.id], there);
  }

  static String _plain(String text) => text.split('\n').map((l) => ktTrim(l)).where((l) => l.isNotEmpty).join('\n');

  /// The text of [entryId] that is [text] as it was copied; blanks at the ends of its lines don't tell two apart.
  InboxCopied? _textOf(String entryId, String text) {
    final said = _plain(text);
    return _repository.copiedOf(entryId).where((c) => c.text != null && _plain(c.text!.text) == said).firstOrNull;
  }

  List<InboxCopied> _linksOf(String entryId) => [
    for (final c in _repository.copiedOf(entryId))
      if (c.link != null) c,
  ];

  /// All of [arrival] gone again: its songs and links; what was there before is as it was.
  Future<void> takeBack(CopiedArrival arrival) async {
    final id = arrival.id;
    await _images.edit(arrival.entryId, (pictures) {
      final songs = {...arrival.songs, for (final l in arrival.links) ?_became.remove(l)};
      final edits = id == null
          ? {for (final r in pictures.rows) r.id: r.songList}
          : pictures.withoutText(id, _taken.remove(id) ?? const []);
      // The ones that came as links belong to no text.
      return {
        for (final e in edits.entries)
          e.key: [
            for (final s in e.value)
              if (s.link == null || !songs.contains(s.key)) s,
          ],
      };
    });
    await _repository.deleteCopied([...arrival.links, ?id]);
  }

  /// The text [id] is split as [now] has it: only the songs that are new by it
  /// come on the list (they are returned, to be looked for), the ones it no
  /// longer has go, the others stay as they are.
  Future<List<String>> split(String id, CopiedText now) async {
    final row = _repository.copied(id);
    if (row == null) return const [];
    var fresh = const <String>[];
    await _images.edit(row.entryId, (pictures) {
      // Taken away meanwhile.
      if (_repository.copied(id) == null) return const {};
      final arrived = pictures.arrived(id, _songsOf(now, id), row.at, null);
      fresh = arrived.fresh;
      return arrived.edits;
    });
    await _repository.setCopiedContent(id, now);
    return fresh;
  }

  static List<ImageSong> _songsOf(CopiedText text, String from) => [
    for (final l in text.lines)
      if (l.isSong) ImageSong.copied(l.title!, l.artist, swappable: l.ambiguous, from: from),
  ];

  /// The song [key] of the text [id] was taken off the list by itself, or is back [on] it: its line says so.
  Future<void> tick(String id, String key, {required bool on}) async {
    final text = _repository.copied(id)?.text;
    if (text != null) await _repository.setCopiedContent(id, text.ticked(key, on: on));
  }

  /// The text [id] gone, and the songs it gave; what brings it back (its songs are looked for again: they are returned).
  Future<Future<List<String>> Function()?> removeText(String id) async {
    final row = _repository.copied(id);
    final text = row?.text;
    if (row == null || text == null) return null;
    await takeBack(CopiedArrival(row.entryId, id, const [], const [], const []));
    return () async {
      await _repository.keepCopied(row.entryId, [row]);
      return split(id, text);
    };
  }

  /// The link [id] taken from beside the songs; what brings it back.
  Future<Future<void> Function()?> removeLink(String id) async {
    final row = _repository.copied(id);
    if (row == null) return null;
    await _repository.deleteCopied([id]);
    return () => _repository.keepCopied(row.entryId, [row]);
  }

  // ── what the links name ───────────────────────────────────────────────────

  static const _readsAtOnce = 3;
  int _reading = 0;
  final _waiting = <Completer<void>>[];

  Future<T?> _asked<T>(Future<T?> Function(MusicLinkLookup links) ask) async {
    final links = _links;
    if (links == null) return null;
    if (_reading >= _readsAtOnce) {
      final turn = Completer<void>();
      _waiting.add(turn);
      await turn.future;
    } else {
      _reading++;
    }
    try {
      return await ask(links);
    } catch (_) {
      return null;
    } finally {
      if (_waiting.isEmpty) {
        _reading--;
      } else {
        _waiting.removeAt(0).complete();
      }
    }
  }

  /// One reading of a link at a time each: the page and a look-up may both want it.
  final _reads = <String, Future<bool>>{};

  Future<bool> _once(String key, Future<bool> Function() read) {
    final now = _reads[key];
    if (now != null) return now;
    final started = read();
    _reads[key] = started;
    return started.whenComplete(() {
      _reads.remove(key);
    });
  }

  /// Every link of [entryId] not read yet, the songs' too; those that can't be are left for later.
  Future<void> read(String entryId) async {
    await _repository.ready();
    final songs = [
      for (final s in _repository.pictures(entryId).songs)
        if (s.song.link?.read == false) s.key,
    ];
    await Future.wait([
      for (final key in songs) readSong(entryId, key),
      for (final row in _linksOf(entryId))
        if (!row.link!.read) _once(row.id, () => _readLink(row.id)),
    ]);
  }

  /// The links left unread, of every entry: the network is back.
  Future<void> readAll() async {
    for (final id in _repository.entriesWithCopiedLinks) {
      await read(id);
    }
  }

  /// Asks its service what the song [key] of [entryId] is; false: it couldn't be.
  Future<bool> readSong(String entryId, String key) => _once('$entryId $key', () async {
    final link = _repository.pictures(entryId).song(key)?.song.link;
    if (link == null || link.read) return true;
    final music = link.music;
    final meta = music == null ? null : await _metadata(music);
    if (meta == null) return false;
    await _images.edit(
      entryId,
      (pictures) => {
        for (final row in pictures.rows)
          row.id: [for (final s in row.songList) s.key == key && s.link?.read == false ? _known(s, meta) : s],
      },
    );
    return true;
  });

  static ImageSong _known(ImageSong song, MusicLinkMetadata meta) => song.copyWith(
    candidateTitle: meta.title ?? '',
    candidateArtist: meta.artist,
    link: SongLink.readAs(song.link!.url, meta),
  );

  Future<bool> _readLink(String id) async {
    final row = _repository.copied(id);
    final link = row?.link;
    final found = link?.music;
    if (row == null || link == null || link.read || found == null) return true;
    final item = found.needsRedirectResolution ? await _asked((l) => l.resolve(found)) : found;
    if (item == null) return false;
    // Taken back while it was followed.
    if (_repository.copied(id) == null) return true;
    if (item.kind == MusicLinkKind.track) {
      // A short link that leads to a song: it is one.
      final song = ImageSong.linked(item.key, item.canonicalUrl);
      final isNew = _repository.pictures(row.entryId).song(song.key) == null;
      if (isNew) _became[id] = song.key;
      await _images.add(row.entryId, song);
      if (isNew && !_became.containsKey(id)) {
        // Taken back at that very moment.
        await _images.edit(
          row.entryId,
          (pictures) => {
            for (final r in pictures.rows)
              r.id: [
                for (final s in r.songList)
                  if (s.key != song.key) s,
              ],
          },
        );
        return true;
      }
      await _repository.deleteCopied([id]);
      return readSong(row.entryId, song.key);
    }
    final meta = await _metadata(item);
    // Followed, it needn't be again.
    await _repository.setCopiedContent(
      id,
      CopiedLink(
        identical(item, found) ? link.url : item.canonicalUrl,
        link.host,
        title: meta?.title,
        artist: meta?.artist,
        coverUrl: meta?.artworkUrl,
        read: meta != null,
      ),
    );
    return meta != null;
  }

  Future<MusicLinkMetadata?> _metadata(MusicLink link) async {
    final meta = await _asked((l) => l.metadata(link));
    return meta == null || meta.isEmpty ? null : meta;
  }
}
