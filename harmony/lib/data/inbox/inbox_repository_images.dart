part of 'inbox_repository.dart';

/// Screenshots and photos in the Inbox (YOI-97, YOI-226), several to an entry,
/// and what was copied in another app and brought back to them: Android's
/// InboxRepository "Screenshots and photos" and its inbox_images / inbox_copied tables.
extension InboxRepositoryImages on InboxRepository {
  // ── reads (after [ready]) ─────────────────────────────────────────────────

  /// The picture [id].
  InboxImage? image(String id) => _images[id];

  /// [entryId]'s pictures; none when it has none.
  InboxPictures pictures(String entryId) => _pictures[entryId] ??= InboxPictures(
    _images.values.where((i) => i.entryId == entryId).toList()..sort((a, b) {
      final c = a.position.compareTo(b.position);
      return c != 0 ? c : a.id.compareTo(b.id);
    }),
  );

  /// The listed entries' pictures, by entry id.
  Map<String, InboxPictures> get listedPictures => {
    for (final id in {for (final i in _images.values) i.entryId})
      if (_entries[id]?.listed == true) id: pictures(id),
  };

  /// Every picture with its entry as it is now (null: the entry is gone), for the file sweep.
  List<(InboxImage, InboxEntry?)> get imagesWithEntries => [for (final i in _images.values) (i, _entries[i.entryId])];

  /// Pictures of listed entries whose text isn't read yet, or whose names
  /// haven't been looked for yet: the oldest entry's first, in their order.
  List<InboxImage> get imagesToWork => [
    for (final e in _entries.values.where((e) => e.listed).toList()..sort((a, b) => a.listedAt.compareTo(b.listedAt)))
      if (e.kind == InboxKind.image)
        for (final i in pictures(e.id).shown)
          if (i.textState == ImageTextState.pending ||
              i.textState == ImageTextState.read && i.songsState == ImageSongsState.pending)
            i,
  ];

  /// The texts and links brought back to [entryId]'s pictures, the oldest first.
  List<InboxCopied> copiedOf(String entryId) =>
      _copied.values.where((c) => c.entryId == entryId).toList()..sort((a, b) {
        final c = a.at.compareTo(b.at);
        if (c != 0) return c;
        final p = a.position.compareTo(b.position);
        return p != 0 ? p : a.id.compareTo(b.id);
      });

  InboxCopied? copied(String id) => _copied[id];

  Set<String> get entriesWithCopiedLinks => {
    for (final c in _copied.values)
      if (c.link != null) c.entryId,
  };

  // ── keeping pictures ──────────────────────────────────────────────────────

  /// Keeps [pictures], shared or picked together, as one image entry on top of
  /// the list, in their order, each of them once. The same ones again are the
  /// same entry brought to the top, and so are some of one that is listed: it
  /// holds them all already. When a copy is still there (its entry was listed,
  /// or left only lately) that copy and what was read off it stay and the new
  /// row isn't used. Otherwise it is a new entry, whatever others hold of them,
  /// and what they have read isn't read again ([InboxImage.readAs]). One whose copy has gone gets the new one. The cap applies as for any add.
  Future<InboxImageKept> keepImages(
    List<InboxNewPicture> pictures, {
    required InboxOrigin origin,
    required String? appName,
    required bool Function(InboxImage kept) copyExists,
  }) async {
    await ready();
    final now = _clock();
    final hashes = {for (final p in pictures) p.hash};
    final key = _imageKey(hashes);
    final existing = _byDedupeKey(key) ?? _listedWith(hashes);
    final id = existing?.id ?? _newId();
    _entries[id] = InboxEntry(
      id: id,
      kind: InboxKind.image,
      title: '',
      artist: '',
      origin: origin,
      originService: appName,
      dedupeKey: existing?.dedupeKey ?? key,
      state: InboxState.inbox,
      addedAt: existing?.addedAt ?? now,
      listedAt: now,
      updatedAt: now,
    );
    _putImages(id, pictures, copyExists);
    final kept = InboxImageKept(
      result: InboxAddResult(entryId: id, created: existing == null, previous: existing, evicted: _evictOverflow(now)),
      pictures: {for (final i in this.pictures(id).shown) i.contentHash: i},
    );
    _changed();
    return kept;
  }

  /// 添加图片: [pictures] after the ones [entryId] has; one it has already isn't there twice. Null when it isn't listed.
  Future<InboxImagesAdded?> addImages(
    String entryId,
    List<InboxNewPicture> pictures, {
    required bool Function(InboxImage kept) copyExists,
  }) async {
    await ready();
    if (_entries[entryId]?.listed != true) return null;
    final fresh = _putImages(entryId, pictures, copyExists);
    _rekeyImages(entryId);
    _changed();
    return InboxImagesAdded(pictures: {for (final i in this.pictures(entryId).shown) i.contentHash: i}, fresh: fresh);
  }

  /// The hashes of the ones that weren't there.
  Set<String> _putImages(String entryId, List<InboxNewPicture> pictures, bool Function(InboxImage kept) copyExists) {
    final before = this.pictures(entryId).rows;
    var end = before.isEmpty ? -1 : before.last.position;
    final fresh = <String>{};
    final seen = <String>{};
    for (final p in pictures) {
      if (!seen.add(p.hash)) continue;
      final there = before.where((i) => i.contentHash == p.hash).firstOrNull;
      if (there == null) {
        final read = _images.values.where((i) => i.shown && i.contentHash == p.hash && i.readAt != null).firstOrNull;
        final id = _images.containsKey(entryId) ? '$entryId+${_newId()}' : entryId;
        _putImage(p.row(id, entryId).at(++end).readAs(read));
        fresh.add(p.hash);
      } else if (!copyExists(there)) {
        // Everything known of it holds for the new copy.
        _putImage(there.withFileOf(p.row(there.id, entryId)));
        if (!there.shown) fresh.add(p.hash);
      } else if (!there.shown) {
        _putImage(there.takenOut(null));
        fresh.add(p.hash);
      }
    }
    return fresh;
  }

  void _putImage(InboxImage image) {
    _images[image.id] = image;
    _pictures.remove(image.entryId);
  }

  void _dropImage(String id) {
    final gone = _images.remove(id);
    if (gone == null) return;
    _pictures.remove(gone.entryId);
    if (!_images.values.any((i) => i.entryId == gone.entryId)) _copied.removeWhere((_, c) => c.entryId == gone.entryId);
  }

  void _dropImagesOf(String entryId) {
    _images.removeWhere((_, i) => i.entryId == entryId);
    _copied.removeWhere((_, c) => c.entryId == entryId);
    _pictures.remove(entryId);
  }

  /// The listed entry that holds every one of [hashes], the newest of several.
  InboxEntry? _listedWith(Set<String> hashes) {
    InboxEntry? newest;
    for (final e in _entries.values) {
      if (!e.listed || e.kind != InboxKind.image) continue;
      final own = {for (final i in pictures(e.id).shown) i.contentHash};
      if (own.isNotEmpty && own.containsAll(hashes) && (newest == null || e.listedAt > newest.listedAt)) newest = e;
    }
    return newest;
  }

  /// What the same pictures are found by, in whatever order they come.
  static String _imageKey(Iterable<String> hashes) => '${InboxKind.image.token}|${(hashes.toList()..sort()).join('+')}';

  /// The entry's pictures are others now: it is found by these. Another entry with just the same ones keeps its key.
  void _rekeyImages(String entryId) {
    final row = _entries[entryId];
    final shown = pictures(entryId).shown;
    if (row == null || shown.isEmpty) return;
    final key = _imageKey([for (final i in shown) i.contentHash]);
    final other = _byDedupeKey(key);
    _entries[entryId] = row.copyWith(
      dedupeKey: other != null && other.id != entryId ? '$key|$entryId' : key,
      updatedAt: _clock(),
    );
  }

  /// The picture [id] taken out of its entry, or [back] in its place. Until its
  /// row goes ([deleteImage]) nothing of it is lost: only it doesn't show, and
  /// neither do its songs, but for those put on the list by hand.
  Future<bool> takeOutImage(String id, {bool back = false}) async {
    await ready();
    final i = _images[id];
    if (i == null || i.shown == back) return false;
    _putImage(i.takenOut(back ? null : _clock()));
    _rekeyImages(i.entryId);
    _changed();
    return true;
  }

  Future<void> deleteImage(String id) async {
    await ready();
    if (!_images.containsKey(id)) return;
    _dropImage(id);
    _changed();
  }

  // ── what was read off them ────────────────────────────────────────────────

  Future<bool> _eachImage(InboxImage? Function(InboxImage image) change, {String? id, String? entryId}) async {
    await ready();
    var changed = false;
    for (final i in _images.values.toList()) {
      if (id != null && i.id != id || entryId != null && i.entryId != entryId) continue;
      final now = change(i);
      if (now == null) continue;
      _putImage(now);
      changed = true;
    }
    if (changed) _changed();
    return changed;
  }

  static InboxImage? _readAgain(InboxImage i) =>
      i.textState == ImageTextState.failed || i.textState == ImageTextState.waiting
      ? i.withStates(text: ImageTextState.pending)
      : null;

  static InboxImage? _askAgain(InboxImage i) =>
      i.songsState == ImageSongsState.unreached ? i.withStates(songs: ImageSongsState.pending) : null;

  /// Reads that failed (or waited) are tried again; true when there was one.
  Future<bool> retryFailedImages() => _eachImage(InboxRepositoryImages._readAgain);

  /// [entryId]'s pictures read again if their last read failed or waited; true when one will be.
  Future<bool> retryImages(String entryId) => _eachImage(InboxRepositoryImages._readAgain, entryId: entryId);

  /// The look-ups no account answered (every entry's, or [entryId]'s) tried again; true when there was one.
  Future<bool> retryUnreachedImages([String? entryId]) => _eachImage(InboxRepositoryImages._askAgain, entryId: entryId);

  /// 再找一次: the names on [entryId]'s pictures looked for again; true when the words of one are read.
  Future<bool> lookAgainImages(String entryId) => _eachImage(
    (i) => i.textState == ImageTextState.read ? i.withStates(songs: ImageSongsState.pending) : null,
    entryId: entryId,
  );

  /// What reading the picture [id] came to; its names are looked for after. [songs]: those that outlive a new reading.
  Future<void> setImageText(String id, String state, String? text, List<OcrLine> lines, [List<ImageSong>? songs]) =>
      _eachImage((i) => i.withText(state, text, lines, _clock(), songs), id: id);

  /// The songs the names of the picture [id] came to; [reached] false: no account could be asked for all of them.
  Future<void> setImageSongs(String id, List<ImageSong> songs, {bool reached = true}) => _eachImage(
    (i) => i.withSongs(reached ? ImageSongsState.checked : ImageSongsState.unreached, songs, _clock()),
    id: id,
  );

  /// The songs of the pictures changed one by one: a look-up of all of them still to come stays to come.
  Future<void> setImageSongsOnly(Map<String, List<ImageSong>> songs) =>
      _eachImage((i) => songs.containsKey(i.id) ? i.withSongsOnly(songs[i.id]!) : null);

  /// The names picked out of the text and who did ([NamesBy.code]).
  Future<void> setImageNames(String id, String? namesBy, List<SongCandidate> names) =>
      _eachImage((i) => i.withNames(namesBy, names), id: id);

  /// 清除识别结果: what was read and found goes but for [songs]; it is read again only when asked ([rereadImage]).
  Future<void> clearImageReading(String id, [List<ImageSong>? songs]) =>
      _eachImage((i) => i.cleared(ImageTextState.cleared, songs), id: id);

  /// Read again from the start (重新识别, or a read that failed); [songs] stay meanwhile.
  Future<void> rereadImage(String id, [List<ImageSong>? songs]) =>
      _eachImage((i) => i.cleared(ImageTextState.pending, songs), id: id);

  // ── what was copied in another app and brought back to them (YOI-244) ──────

  /// Nothing when the entry's pictures have gone meanwhile.
  Future<void> keepCopied(String entryId, List<InboxCopied> rows) async {
    await ready();
    if (rows.isEmpty || pictures(entryId).rows.isEmpty) return;
    for (final r in rows) {
      _copied[r.id] = r;
    }
    _changed();
  }

  Future<void> setCopiedContent(String id, CopiedContent content) async {
    await ready();
    final row = _copied[id];
    if (row == null || row.content == content) return;
    _copied[id] = row.withContent(content);
    _changed();
  }

  Future<void> deleteCopied(Iterable<String> ids) async {
    await ready();
    final gone = ids.toSet();
    final before = _copied.length;
    _copied.removeWhere((id, _) => gone.contains(id));
    if (_copied.length != before) _changed();
  }

  // ── how they are kept ─────────────────────────────────────────────────────

  /// The pictures' own file (`inbox/pictures.json`): every row in full, what
  /// was copied, and which picture of an entry stands in the book, as what
  /// ([_bookRows]). A Yoin from before an entry could have several pictures
  /// knows the book alone, with one row an entry; what it changes there is
  /// taken in when this one opens again ([_loadImages]), and what it can't know is still here.
  String? _encodeImages() {
    if (_images.isEmpty && _copied.isEmpty && !_picturesKept) return null;
    _picturesKept = true;
    return jsonEncode({
      'version': 1,
      'images': [for (final i in _images.values) i.toJson()],
      if (_copied.isNotEmpty) 'copied': [for (final c in _copied.values) c.toJson()],
      'book': {
        for (final i in _bookRows) i.entryId: {'id': i.id, 'row': InboxRepositoryImages._stampOf(i)},
      },
    });
  }

  /// The one picture of each entry the book holds: the first that shows.
  Iterable<InboxImage> get _bookRows sync* {
    for (final id in {for (final i in _images.values) i.entryId}) {
      final own = pictures(id);
      yield own.shown.firstOrNull ?? own.rows.first;
    }
  }

  static String _stampOf(InboxImage image) => sha1.convert(utf8.encode(jsonEncode(image.toBookJson()))).toString();

  /// The pictures, from their own file and the rows of the [book]. [bookRead]
  /// false: the book is gone or can't be read, and the pictures bring back the entries they are of.
  Future<void> _loadImages(Object? book, {required bool bookRead}) async {
    final here = <String, InboxImage>{
      for (final i in book is List ? book : const []) ?InboxImage.fromJson(i)?.entryId: InboxImage.fromJson(i)!,
    };
    Object? stands;
    final copied = <InboxCopied>[];
    _picturesSaved = await _open(_storage.readPictures, _storage.setPicturesAside, () => _picturesHeld = true, (root) {
      stands = root['book'];
      for (final json in (root['images'] as List?) ?? const []) {
        final image = InboxImage.fromJson(json);
        if (image == null) continue;
        if (bookRead) {
          final entry = _entries[image.entryId];
          if (entry == null) continue;
          // An older Yoin let the entry's picture go once it had left the list.
          if (!here.containsKey(entry.id) && !entry.listed && entry.state != InboxState.archived) continue;
        }
        _images[image.id] = image;
      }
      copied.addAll([for (final json in (root['copied'] as List?) ?? const []) ?InboxCopied.fromJson(json)]);
    });
    _picturesKept = _picturesSaved != null;
    for (final row in here.values) {
      _takeBookRow(row, stands is Map ? (stands as Map)[row.entryId] : null);
    }
    if (!bookRead) _entriesFromPictures();
    for (final row in copied) {
      if (_images.values.any((i) => i.entryId == row.entryId)) _copied[row.id] = row;
    }
  }

  /// The [row] an entry has in the book, which is written first: [at] is what
  /// stood there when the pictures' own file was written. It may be another of
  /// the entry's pictures by now (Yoin was stopped between the two): what it is goes by its bytes.
  void _takeBookRow(InboxImage row, Object? at) {
    final own = _images.values.where((i) => i.entryId == row.entryId).toList();
    final was = own.where((i) => i.contentHash == row.contentHash).firstOrNull;
    if (was == null) {
      // From before, kept by an older Yoin meanwhile, or new when Yoin was stopped.
      final id = _images.containsKey(row.id) ? '${row.entryId}+${_newId()}' : row.id;
      final last = own.fold(-1, (last, i) => max(last, i.position));
      _images[id] = row.at(last + 1, id: id);
    } else if (at is! Map || at['id'] != was.id) {
      // The book has the first that shows: it does.
      _images[was.id] = InboxRepositoryImages._changedInTheBook(was, row).takenOut(null);
    } else if (at['row'] != InboxRepositoryImages._stampOf(row)) {
      _images[was.id] = InboxRepositoryImages._changedInTheBook(was, row);
    }
  }

  /// An entry on the list for the pictures that have none.
  void _entriesFromPictures() {
    for (final id in {for (final i in _images.values) i.entryId}) {
      if (_entries.containsKey(id)) continue;
      final own = pictures(id);
      final shown = own.shown.isEmpty ? own.rows : own.shown;
      final key = _imageKey([for (final i in shown) i.contentHash]);
      final at = shown.map((i) => i.readAt).nonNulls.fold(_clock(), min);
      _entries[id] = InboxEntry(
        id: id,
        kind: InboxKind.image,
        title: '',
        artist: '',
        origin: InboxOrigin.shared,
        originService: shown.first.appName,
        dedupeKey: _byDedupeKey(key) == null ? key : '$key|$id',
        state: InboxState.inbox,
        addedAt: at,
        listedAt: at,
        updatedAt: at,
      );
    }
  }

  /// [was], as this Yoin kept it, with what an older one made of its row in the book ([now]).
  static InboxImage _changedInTheBook(InboxImage was, InboxImage now) {
    final reread = now.readAt != was.readAt || now.textState != was.textState;
    final theirs = {for (final s in now.songList) s.key: s};
    final songs = <ImageSong>[
      for (final s in was.songList)
        if (theirs.remove(s.key) case final it?)
          _songChanged(s, it)
        else if (!reread)
          s
        else if (s.byHand)
          s.added ? s.readAgain(now.lines) : s.copyWith(also: const []),
      ...theirs.values,
    ];
    return now
        .inPlaceOf(was)
        .takenOut(was.takenOutAt)
        .withNamesKept(reread ? null : was.names)
        .withSongsOnly(songs, none: now.songs == null && songs.isEmpty);
  }

  static ImageSong _songChanged(ImageSong was, ImageSong now) {
    final account = now.profileId;
    final track = now.toTrack();
    var song = was;
    if (account != null && track != null) {
      final picked = now.fixed && was.answers[account]?.mediaId != now.mediaId;
      song = (picked ? was.corrected(account, track) : was).withAnswer(account, now.answers[account]!);
    }
    return song.copyWith(dismissed: now.dismissed);
  }
}
