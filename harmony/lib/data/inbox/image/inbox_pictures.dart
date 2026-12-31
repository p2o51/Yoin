/// The pictures of one Inbox entry and the one list their songs make (YOI-226:
/// several screenshots of one thing are one entry; Android
/// data/inbox/image/InboxPictures.kt and ItemEdits.kt). Each picture is read by
/// itself and keeps what was found on it ([InboxImage.songs]); the list is made
/// out of those, never kept, so a picture that comes or goes takes nothing
/// apart. What the listener does to a song of the list is done to every copy of
/// it ([ItemSong.copies]).
library;

import 'inbox_image_models.dart';

/// An entry's pictures in their order: the [shown] ones, and in [rows] also
/// those just taken out, till their Undo is over.
final class InboxPictures {
  InboxPictures(this.rows)
    : shown = [
        for (final r in rows)
          if (r.shown) r,
      ];

  final List<InboxImage> rows;
  final List<InboxImage> shown;

  /// The songs of all of them, each once.
  late final List<ItemSong> songs = itemSongs(rows);

  /// The song known as [key].
  ItemSong? song(String key) => songs.where((s) => s.isKnownAs(key)).firstOrNull;

  /// What the pictures [song] is named on say.
  String textOf(ItemSong song) => [
    for (final r in shown)
      if (r.text != null && song.copies.any((c) => c.picture == r.id)) r.text!,
  ].join('\n');
}

/// [song] as the picture [picture] keeps it. [shown]: that picture is there; one just taken out names nothing any more.
final class SongCopy {
  const SongCopy(this.picture, this.song, {this.shown = true});

  final String picture;
  final ImageSong song;
  final bool shown;
}

/// One song of an entry's list, and its [copies]: a picture that names it, or that it was put on the list from, has one.
final class ItemSong {
  const ItemSong(this.song, this.copies);

  final ImageSong song;
  final List<SongCopy> copies;

  String get key => song.key;

  bool isKnownAs(String key) => this.key == key || copies.any((c) => c.song.key == key);

  /// Where the picture [id] names it.
  List<ImagePlace> placesOn(String id) => [
    for (final c in copies)
      if (c.shown && c.picture == id) ...[
        ImagePlace(c.song.candidateTitle, c.song.candidateArtist, c.song.lines, c.song.spans),
        ...c.song.also,
      ],
  ];
}

/// The songs of the pictures [rows]: first the ones the listener put there,
/// the newest on top; then the ones read, in the order of the pictures and of
/// the lines in them. The same song on two pictures is one row, where it is
/// named first. A picture just taken out has none left but the listener's own.
List<ItemSong> itemSongs(List<InboxImage> rows) {
  final copies = [
    for (final row in rows)
      for (final s in row.songList)
        if (!s.dismissed && (row.shown || s.byHand)) SongCopy(row.id, s, shown: row.shown),
  ];
  final order = {for (final (i, c) in copies.indexed) c: i};
  final groups = <List<SongCopy>>[];
  // The listener's own first, then the found ones, so that a likely one finds its row wherever it stands.
  int turn(SongCopy c) => c.song.added
      ? 0
      : c.song.isFound
      ? 1
      : 2;
  for (final copy in [...copies]..sort((a, b) => _byAll([turn(a), order[a]!], [turn(b), order[b]!]))) {
    final row = groups
        .where((own) => own.every((c) => c.picture != copy.picture) && own.any((c) => _isOneWith(c.song, copy.song)))
        .firstOrNull;
    if (row != null) {
      row.add(copy);
    } else {
      groups.add([copy]);
    }
  }
  final taken = <String>{};
  for (final own in groups) {
    List<int> rank(SongCopy c) => [c.song.added ? 0 : 1, c.shown ? 0 : 1, order[c]!];
    own.sort((a, b) => _byAll(rank(a), rank(b)));
  }
  List<int> place(List<SongCopy> own) {
    final first = own.first.song;
    return [
      first.added ? 0 : 1,
      first.added ? -(first.addedAt ?? 0) : 0,
      own.map((c) => order[c]!).reduce((a, b) => a < b ? a : b),
    ];
  }

  groups.sort((a, b) => _byAll(place(a), place(b)));
  return [
    for (final own in groups)
      () {
        final song = _asOne([for (final c in own) c.song]);
        // Two songs read by the same words: each has a name of its own in the list.
        var key = song.key;
        if (!taken.add(key)) taken.add(key = '${song.key}@${own.first.picture}');
        return ItemSong(key == song.key ? song : song.copyWith(key: key), own);
      }(),
  ];
}

int _byAll(List<int> a, List<int> b) {
  for (var i = 0; i < a.length; i++) {
    if (a[i] != b[i]) return a[i].compareTo(b[i]);
  }
  return 0;
}

/// Whether [other], on another picture, is this song: by the same words, unless they turned out to be two; or by what was found.
bool _isOneWith(ImageSong it, ImageSong other) {
  if (it.key == other.key) {
    final theirs = other.answers;
    return !it.answers.entries.any(
      (e) => e.value.found && theirs[e.key]?.found == true && theirs[e.key]!.mediaId != e.value.mediaId,
    );
  }
  if (it.added) {
    return it.alsoNamed(other.candidateTitle, other.candidateArtist) ||
        it.reads(other.query) ||
        it.oneSongAs(other) && other.isFound;
  }
  return !other.added && it.isFound && it.isReadAs(other);
}

/// The first of these copies, with the best there is from every one of them.
ImageSong _asOne(List<ImageSong> copies) {
  final first = copies.first;
  if (copies.length == 1) return first;
  final lead = copies.where((own) => own.answers.values.any((m) => m.fixed)).firstOrNull ?? first;
  final known = lead.answers;
  final told = <String, ImageMatch>{};
  for (final own in copies) {
    if (identical(own, lead) || !lead.isStill(own)) continue;
    for (final MapEntry(key: id, value: answer) in own.answers.entries) {
      final before = told[id] ?? known[id];
      if (before == null || _rank(answer) < _rank(before)) told[id] = answer;
    }
  }
  return first.like(lead.withAnswers(told));
}

int _rank(ImageMatch m) => m.fixed
    ? 0
    : m.saved
    ? 1
    : m.found
    ? 2
    : m.mediaId != null
    ? 3
    : 4;

/// What is done to an entry's list, as it is written to its pictures: the
/// songs of the pictures that change, by picture. A song on several pictures changes on all of them.
typedef SongEdits = Map<String, List<ImageSong>>;

/// A song torn off, as it was: what brings it back.
final class TornOff {
  const TornOff(this.copies);
  final List<SongCopy> copies;
}

/// What a text's songs did to the list: the [edits], the songs [fresh] on it,
/// those [there] already, and the ones read that they [took] in.
final class ArrivedSongs {
  const ArrivedSongs(this.edits, this.fresh, this.there, this.took);

  final SongEdits edits;
  final List<String> fresh;
  final List<String> there;
  final List<SongCopy> took;
}

extension InboxPicturesEdits on InboxPictures {
  SongEdits _edited(Iterable<String> on, List<ImageSong> Function(InboxImage picture, List<ImageSong> songs) change) {
    final ids = on.toSet();
    return {
      for (final r in rows)
        if (ids.contains(r.id)) r.id: change(r, r.songList),
    };
  }

  /// [row] as [now]: every copy of it, its own words and places kept.
  SongEdits changed(ItemSong row, ImageSong now) {
    final keys = {for (final c in row.copies) c.picture: c.song.key};
    return _edited(keys.keys, (picture, songs) => [for (final s in songs) s.key == keys[picture.id] ? s.like(now) : s]);
  }

  /// [song] on top of the list, from the words on each picture of [on] (typed
  /// ones stand on none: any picture will do). The same words thrown out before are wanted after all.
  SongEdits put(ImageSong song, Map<String, List<ImageSpan>> on) => _edited(on.keys, (picture, songs) {
    final spans = on[picture.id]!;
    return [
      song.copyWith(spans: spans, lines: {for (final s in spans) s.line}.toList()),
      for (final s in songs)
        if (s.key != song.key) s,
    ];
  });

  /// [torn] brought back. A picture may have been read again since, or its
  /// reading cleared, and what was torn off isn't kept then: a song the
  /// listener had a hand in comes back all the same, in the lines as they are now.
  SongEdits putBack(TornOff torn) {
    final was = {for (final c in torn.copies) c.picture: c.song};
    return _edited(was.keys, (picture, songs) {
      final song = was[picture.id]!;
      return (songs.any((s) => s.key == song.key)
              ? [for (final s in songs) s.key == song.key ? s.copyWith(dismissed: false) : s]
              : song.added
              ? [song.readAgain(picture.lines), ...songs]
              : song.byHand || song.touched
              ? [...songs, song.copyWith(also: const [])]
              : songs)
          .takenIn();
    });
  }

  /// [row], put on the list just now, is [there], which is on it: that one is
  /// left alone, named also where [row]'s words stand.
  SongEdits joined(ItemSong row, ItemSong there) => _edited(row.copies.map((c) => c.picture), (picture, songs) {
    final own = row.copies.firstWhere((c) => c.picture == picture.id).song;
    final twin = there.copies.where((c) => c.picture == picture.id).firstOrNull?.song.key;
    final rest = [
      for (final s in songs)
        if (s.key != own.key) s,
    ];
    if (twin != null) return [for (final s in rest) s.key == twin ? s.alsoAt(own) : s];
    if (own.lines.isEmpty) return rest;
    return [...rest, there.copies.first.song.copyWith(lines: own.lines, spans: own.spans, also: const [])];
  });

  /// The listener's own songs of [gone], a picture that goes for good, on one
  /// that stays: they stand on no words any more. One torn off there before is wanted after all.
  SongEdits handedOn(InboxImage gone) {
    final heir = shown.where((r) => r.id != gone.id).firstOrNull;
    if (heir == null) return const {};
    final staying = {
      for (final r in rows)
        if (r.id != gone.id)
          for (final s in r.songList)
            if (!s.dismissed) s.key,
    };
    final own = [
      for (final s in gone.songList)
        if (s.byHand && !s.dismissed && !staying.contains(s.key))
          s.copyWith(lines: const [], spans: const [], also: const []),
    ];
    if (own.isEmpty) return const {};
    final keys = {for (final s in own) s.key};
    return _edited(
      [heir.id],
      (_, songs) => [
        ...own.where((s) => s.added),
        ...songs.where((s) => !keys.contains(s.key)),
        ...own.where((s) => !s.added),
      ],
    );
  }

  /// The [songs] of the text [from] on the list, together and in their order:
  /// the ones of it that are there stay as they are, the ones it doesn't name
  /// any more go. One the listener put there or had a hand in before isn't
  /// doubled; one Yoin read off a picture by itself is taken in, so the text's
  /// songs stand together. [on]: the picture they go with.
  ArrivedSongs arrived(String from, List<ImageSong> songs, int at, String? on) {
    final home =
        rows.where((r) => r.songList.any((s) => s.from == from)).firstOrNull ??
        shown.where((r) => r.id == on).firstOrNull ??
        shown.firstOrNull;
    if (home == null) return const ArrivedSongs({}, [], [], []);
    final own = {
      for (final s in home.songList)
        if (s.from == from) s.key: s,
    };
    final others = this.songs.where((s) => s.song.from != from).toList();
    final fresh = <String>[];
    final there = <String>[];
    final now = <ImageSong>[];
    final said = <String>{};
    for (final song in songs) {
      if (!said.add(song.key)) continue;
      final mine = own[song.key];
      if (mine != null) {
        now.add(mine.copyWith(dismissed: false));
        continue;
      }
      final before = others.where((s) => s.isKnownAs(song.key) || s.song.reads(song.query)).firstOrNull;
      if (before != null && (before.song.byHand || before.song.touched)) {
        there.add(before.key);
      } else {
        fresh.add(song.key);
        now.add(song.copyWith(from: from, addedAt: at));
      }
    }
    final keys = {for (final s in now) s.key};
    final rest = [
      for (final s in home.songList)
        if (s.from != from && !keys.contains(s.key)) s,
    ];
    final list = [
      for (final s in [...now, ...rest].takenIn()) fresh.contains(s.key) ? s.foundOnly() : s,
    ];
    final left = {for (final s in list) s.key};
    final took = [
      for (final s in rest)
        if (!left.contains(s.key)) SongCopy(home.id, s),
    ];
    final elsewhere = _edited(
      [
        for (final r in rows)
          if (r.id != home.id && r.songList.any((s) => s.from == from)) r.id,
      ],
      (_, all) => [
        for (final s in all)
          if (s.from != from || keys.contains(s.key)) s,
      ],
    );
    return ArrivedSongs({...elsewhere, home.id: list}, fresh, there, took);
  }

  /// The songs of the text [from] gone again, and the ones they [took] in back.
  SongEdits withoutText(String from, List<SongCopy> took) => _edited(rows.map((r) => r.id), (picture, songs) {
    final stay = [
      for (final s in songs)
        if (s.from != from) s,
    ];
    final keys = {for (final s in stay) s.key};
    return [
      ...stay,
      for (final c in took)
        if (c.picture == picture.id && keys.add(c.song.key)) c.song,
    ];
  });

  /// [row], of a text that came just now, turned out to be [read], a song Yoin read by itself: it is [now], and takes that in.
  SongEdits tookIn(ItemSong row, ItemSong read, ImageSong now) {
    final twins = {for (final c in read.copies) c.picture: c.song};
    return _edited(row.copies.map((c) => c.picture), (picture, songs) {
      final own = row.copies.firstWhere((c) => c.picture == picture.id).song.key;
      final twin = twins[picture.id];
      return [
        for (final s in songs)
          if (s.key == own) twin == null ? s.like(now) : s.like(now).alsoAt(twin) else if (s.key != twin?.key) s,
      ];
    });
  }
}
