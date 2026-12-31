/// Screenshots and photos in the Inbox (YOI-97, the Inbox as a junk drawer;
/// Android data/inbox/image/InboxImages.kt). Each one shared in or picked is
/// copied into the app's own Inbox image folder by the platform
/// (`<filesDir>/inbox/images`, private, never backed up; ArkTS
/// InboxImageIntake.ets makes it no larger than it needs to be and turns it
/// the right way up) and kept as an image entry on top of the list at once
/// ([keepTogether]). Then, in the background and one at a time: its text is
/// read on the device ([InboxTextReader]: Core Vision Kit), the names in it
/// picked out ([ImageNameReader]: the AI service set up in Settings, else the
/// rules) and looked for in the listener's accounts ([ImageSongFinder]). Both
/// answers are kept with the picture, so neither is worked out twice. The
/// picture never leaves the device; its text does only when the AI service in
/// Settings is asked for the names.
///
/// Several of one thing are one entry (YOI-226): each picture is read by
/// itself, and their songs are one list ([InboxPictures.songs]). The copies
/// live as long as the entry is listed or archived ([sweep]).
library;

import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../../../platform/inbox/inbox_host.dart';
import '../../model/model.dart';
import '../../openin/music_link_resolver.dart';
import '../inbox_models.dart';
import '../inbox_repository.dart';
import 'account_asking.dart';
import 'copied_into_pictures.dart';
import 'image_song_finder.dart';
import 'image_text.dart';
import 'inbox_image_models.dart';
import 'inbox_pictures.dart';
import 'song_candidates.dart';
import 'song_name_models.dart';

/// A picture the platform copied in (InboxImageIntake.ets's map).
@immutable
final class ImageIntake {
  const ImageIntake({
    required this.status,
    this.name,
    this.path,
    this.hash,
    this.mimeType,
    this.width = 0,
    this.height = 0,
    this.sizeBytes = 0,
  });

  static const kept = 'kept';
  static const notImage = 'not_image';
  static const tooLarge = 'too_large';
  static const failed = 'failed';

  final String status;
  final String? name;
  final String? path;
  final String? hash;
  final String? mimeType;
  final int width;
  final int height;
  final int sizeBytes;

  static ImageIntake fromMap(Map<Object?, Object?> map) {
    String? s(String k) => map[k] is String && (map[k] as String).isNotEmpty ? map[k] as String : null;
    int n(String k) => map[k] is num ? (map[k] as num).toInt() : 0;
    final path = s('path');
    final hash = s('hash');
    final status = s('status') ?? (path != null && hash != null ? kept : failed);
    return ImageIntake(
      status: status == kept && (path == null || hash == null) ? failed : status,
      name: s('name'),
      path: path,
      hash: hash,
      mimeType: s('mime'),
      width: n('width'),
      height: n('height'),
      sizeBytes: n('size'),
    );
  }
}

/// What keeping a picture came to.
sealed class ImageImported {
  const ImageImported();
}

final class ImageKept extends ImageImported {
  const ImageKept({
    required this.entryId,
    required this.wasListed,
    required this.filePath,
    required this.screenshot,
    required this.picture,
    this.isNew = true,
  });
  final String entryId;
  final bool wasListed;
  final String filePath;
  final bool screenshot;

  /// Its id among the entry's pictures. [isNew]: it wasn't among them before.
  final String picture;
  final bool isNew;
}

/// Not a picture the device can open.
final class ImageNotImage extends ImageImported {
  const ImageNotImage();
}

/// Larger than the platform takes in (40 MB).
final class ImageTooLarge extends ImageImported {
  const ImageTooLarge();
}

/// It couldn't be read (the app took its grant back, the disk is full).
final class ImageNotKept extends ImageImported {
  const ImageNotKept();
}

/// Reads a kept picture's text on the device.
abstract interface class InboxTextReader {
  /// The lines read, in reading order. Throws when it couldn't read.
  Future<OcrText> read(String path);
}

/// Core Vision Kit through [InboxHost.readText]: one pass reads Chinese,
/// English, Japanese and Korean together (Android merged a reading per
/// script; here the lines only need putting in reading order).
final class HostTextReader implements InboxTextReader {
  const HostTextReader(this._host);

  final InboxHost _host;

  @override
  Future<OcrText> read(String path) async {
    final lines = [for (final m in await _host.readText(path)) ?OcrLine.fromPlatform(m)];
    return OcrText(
      OcrMerge.readingOrder([
        for (final l in lines)
          if (l.text.trim().isNotEmpty) l,
      ]),
    );
  }
}

/// One song asked of one account.
typedef ImageLookUp = ({String entryId, String key, String profileId});

/// The song [key]; [isNew]: it wasn't on the list before.
typedef ImageSongAdded = ({String key, bool isNew});

class InboxImages {
  InboxImages({
    required InboxRepository repository,
    required InboxTextReader reader,
    required ImageSongFinder finder,
    required Future<Directory?> Function() directory,
    ImageNameReader? names,
    MusicLinkLookup? links,
    int Function()? clock,
    this.retryDelays = defaultRetryDelays,
    this.lookupTimeout = const Duration(seconds: 90),
  }) : _repository = repository,
       _reader = reader,
       _finder = finder,
       _directory = directory,
       _names = names ?? ImageNameReader.rulesOnly(),
       _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch) {
    copied = CopiedIntoPictures(repository, this, links, _clock, repository.newId);
  }

  final InboxRepository _repository;
  final InboxTextReader _reader;
  final ImageSongFinder _finder;
  final Future<Directory?> Function() _directory;
  final ImageNameReader _names;
  final int Function() _clock;
  final List<Duration> retryDelays;

  /// How long the names of one picture are looked for before the look-up counts as not reached.
  final Duration lookupTimeout;

  /// What was copied in another app and brought back to an entry's pictures.
  late final CopiedIntoPictures copied;

  /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time.
  static const graceMs = 30000;

  /// How long a file no picture has is left alone: the platform copies a share
  /// of many in one by one, and only then hands them over.
  static const strayMs = 600000;

  /// How long after a failed round the worker tries again: once after each,
  /// until one goes through or the network or the accounts change.
  static const defaultRetryDelays = [
    Duration(seconds: 15),
    Duration(seconds: 30),
    Duration(seconds: 60),
    Duration(seconds: 120),
    Duration(seconds: 240),
  ];

  /// Most pictures taken in at a time (a share of many): they are one thing in the Inbox, and each is read by itself.
  static const maxPerShare = 30;

  /// How many songs 换一首 offers.
  static const choicesShown = 8;

  /// Where the copies lie, in the folder the platform copies to: a Yoin from
  /// before an entry could have several pictures sweeps that folder of every
  /// file it knows no row for, but not the ones in it.
  static const keptFolder = 'kept';

  static const _screenshotNames = [
    'screenshot',
    'screen_shot',
    'screen shot',
    '截屏',
    '截图',
    'スクリーンショット',
    'スクショ',
    'capture',
  ];

  /// By its name ("Screenshot_2026…", "截屏_2026…"), else by its kind and shape (a tall PNG).
  static bool looksLikeScreenshot(String? name, String? mime, int width, int height) {
    final n = (name ?? '').toLowerCase();
    if (_screenshotNames.any(n.contains)) return true;
    return (mime == 'image/png' || mime == 'image/webp') && height >= width * 1.6;
  }

  /// Keeps a picture the platform copied in ([keepTogether]).
  Future<ImageImported> keep(ImageIntake intake, {required InboxOrigin origin, String? appName}) async =>
      (await keepTogether([intake], origin: origin, appName: appName)).single;

  /// Keeps the pictures the platform copied in ([intakes]) as one entry, in
  /// their order (shared or picked together, they are of one thing), or adds
  /// them to the entry [into]; [appName] is the app they came from as it names
  /// itself. What became of each: one that can't be kept keeps none of the others out.
  Future<List<ImageImported>> keepTogether(
    List<ImageIntake> intakes, {
    required InboxOrigin origin,
    String? appName,
    String? into,
  }) async {
    final coming = {
      for (final i in intakes)
        if (i.status == ImageIntake.kept) _nameOf(i.path!),
    };
    _coming.addAll(coming);
    try {
      return await _keepTogether(intakes, origin: origin, appName: appName, into: into);
    } finally {
      _coming.removeAll(coming);
    }
  }

  /// The copies on their way to a row: not [sweep]'s.
  final _coming = <String>{};

  /// A copy the platform made that is kept as something else ([ImageIntake.path]).
  Future<void> discard(String path) => _delete(path);

  Future<List<ImageImported>> _keepTogether(
    List<ImageIntake> intakes, {
    required InboxOrigin origin,
    String? appName,
    String? into,
  }) async {
    final paths = <ImageIntake, String>{
      for (final i in intakes)
        if (i.status == ImageIntake.kept) i: await _putAway(i.path!),
    };
    var entryId = into ?? '';
    var wasListed = true;
    Map<String, InboxImage>? kept;
    var fresh = const <String>{};
    if (paths.isNotEmpty) {
      final pictures = [
        for (final MapEntry(key: i, value: path) in paths.entries)
          InboxNewPicture(
            i.hash!,
            (id, entryId) => InboxImage(
              id: id,
              entryId: entryId,
              filePath: path,
              mimeType: i.mimeType,
              width: i.width,
              height: i.height,
              sizeBytes: i.sizeBytes,
              contentHash: i.hash!,
              screenshot: looksLikeScreenshot(i.name, i.mimeType, i.width, i.height),
              appName: appName,
            ),
          ),
      ];
      bool there(InboxImage image) => File(image.filePath).existsSync();
      try {
        if (into == null) {
          final done = await _repository.keepImages(pictures, origin: origin, appName: appName, copyExists: there);
          entryId = done.entryId;
          wasListed = done.wasListed;
          kept = done.pictures;
        } else {
          final done = await _repository.addImages(into, pictures, copyExists: there);
          kept = done?.pictures;
          fresh = done?.fresh ?? const {};
        }
      } catch (e) {
        debugPrint('inbox: pictures not kept (${e.runtimeType})');
      }
      // A copy no row has: the picture was there already, twice among these, or its entry is gone.
      final used = {for (final i in kept?.values ?? const <InboxImage>[]) i.filePath};
      for (final path in paths.values) {
        if (!used.contains(path)) await _delete(path);
      }
    }
    poke();
    return [
      for (final i in intakes)
        switch (i.status) {
          ImageIntake.notImage => const ImageNotImage(),
          ImageIntake.tooLarge => const ImageTooLarge(),
          ImageIntake.kept => switch (kept?[i.hash]) {
            final InboxImage image => ImageKept(
              entryId: entryId,
              wasListed: wasListed,
              filePath: image.filePath,
              screenshot: image.screenshot,
              picture: image.id,
              isNew: into == null || fresh.contains(i.hash),
            ),
            null => const ImageNotKept(),
          },
          _ => const ImageNotKept(),
        },
    ];
  }

  /// [path], where the platform put a copy, moved to [keptFolder]; where it is when it can't be.
  Future<String> _putAway(String path) async {
    try {
      final file = File(path);
      final sep = Platform.pathSeparator;
      if (file.parent.path.endsWith('$sep$keptFolder')) return path;
      final folder = Directory('${file.parent.path}$sep$keptFolder');
      await folder.create(recursive: true);
      return (await file.rename('${folder.path}$sep${_nameOf(path)}')).path;
    } catch (_) {
      return path;
    }
  }

  // ── the worker ────────────────────────────────────────────────────────────

  bool _started = false;
  bool _disposed = false;
  bool _working = false;
  bool _again = false;
  bool _failedThisRound = false;

  /// Timed retries since the last round where nothing failed (or the network or accounts last changed).
  int _retries = 0;
  StreamSubscription<void>? _watch;
  Set<String>? _listed;
  final _timers = <Timer>{};
  Completer<void>? _idle;

  /// The worker: once now and on each [poke], every listed picture not yet
  /// read is read, and every one read whose names weren't looked for yet is
  /// checked; one at a time. A read that fails is kept as failed and tried
  /// again after [retryDelays], and when its page is opened; so is a look-up no
  /// account answered. Copies of entries that left are swept once their Undo has had its time.
  void start() {
    if (_started || _disposed) return;
    _started = true;
    unawaited(
      () async {
        await _repository.ready();
        if (_disposed) return;
        // What failed last time is tried again.
        await _repository.retryFailedImages();
        await _repository.retryUnreachedImages();
        await sweep();
        _listed = _repository.listedPictures.keys.toSet();
        poke();
      }().catchError((Object e) {
        debugPrint('inbox: pictures not started (${e.runtimeType})');
      }),
    );
    _watch = _repository.changes.listen((_) {
      final now = _repository.listedPictures.keys.toSet();
      final before = _listed;
      _listed = now;
      if (before == null) return;
      if (before.difference(now).isNotEmpty) _after(const Duration(milliseconds: graceMs + 1000), sweep);
      // A new picture listed: there may be work.
      if (now.difference(before).isNotEmpty) poke();
    });
  }

  /// The network is back, the account in use changed or was reconnected, an
  /// account was added: the names no account could be asked about, again.
  Future<void> askAgain() async {
    if (_disposed) return;
    _retries = 0;
    // What other accounts said may not hold for the ones there are now.
    _rounds.clear();
    if (await _repository.retryUnreachedImages()) poke();
    unawaited(_lookUp(unanswered.value.toList()));
    unawaited(copied.readAll());
  }

  void _after(Duration delay, FutureOr<void> Function() action) {
    if (_disposed) return;
    late final Timer timer;
    timer = Timer(delay, () {
      _timers.remove(timer);
      unawaited(Future.sync(action).catchError((Object _) {}));
    });
    _timers.add(timer);
  }

  /// Wakes the worker: something may be waiting to be read or looked for.
  void poke() {
    if (_disposed) return;
    if (_working) {
      _again = true;
      return;
    }
    _working = true;
    unawaited(_run());
  }

  /// Completes once the worker has nothing left to do (tests).
  Future<void> idle() {
    if (!_working) return Future.value();
    return (_idle ??= Completer<void>()).future;
  }

  Future<void> _run() async {
    try {
      do {
        _again = false;
        _failedThisRound = false;
        try {
          await _workAll();
        } catch (e) {
          debugPrint('inbox: pictures not worked (${e.runtimeType})');
        }
        if (!_failedThisRound) {
          _retries = 0;
        } else if (_retries < retryDelays.length) {
          _after(retryDelays[_retries++], _retryAll);
        }
      } while (_again && !_disposed);
    } finally {
      _working = false;
      final idle = _idle;
      _idle = null;
      idle?.complete();
    }
  }

  Future<void> _retryAll() async {
    await _repository.retryFailedImages();
    await _repository.retryUnreachedImages();
    poke();
  }

  Future<void> _workAll() async {
    await _repository.ready();
    for (final image in _repository.imagesToWork) {
      if (_disposed) return;
      if (image.textState == ImageTextState.pending) await _read(image);
      final now = _repository.image(image.id);
      if (now != null && now.textState == ImageTextState.read && now.songsState == ImageSongsState.pending) {
        await _check(now);
      }
    }
  }

  Future<void> _read(InboxImage image) async {
    // The listener's own songs stay on the list, in the lines as they are read now.
    Future<void> keep(String state, [OcrText? text]) => _locked(() {
      final now = _repository.image(image.id);
      // Gone meanwhile, or its reading cleared: nobody waits for this any more.
      if (now == null || now.textState != ImageTextState.pending) return Future.value();
      final own = [
        for (final s in now.songList) s.added ? s.readAgain(text?.lines ?? const []) : s.copyWith(also: const []),
      ];
      return _repository.setImageText(image.id, state, text?.text, text?.lines ?? const [], own.isEmpty ? null : own);
    });
    if (!File(image.filePath).existsSync()) return keep(ImageTextState.failed);
    final OcrText read;
    try {
      read = await _reader.read(image.filePath);
    } catch (e) {
      debugPrint('inbox: picture not read (${e.runtimeType})');
      _failedThisRound = true;
      return keep(ImageTextState.failed);
    }
    return read.isEmpty ? keep(ImageTextState.none) : keep(ImageTextState.read, read);
  }

  /// Picks the names out of [image]'s text and looks for them. The names are
  /// picked out once a picture and kept: a look-up no account answered
  /// (offline, signed out, none at all, nothing in [lookupTimeout], or it wants
  /// to be left alone) keeps them as [ImageSong.unlooked] and is tried again
  /// with them, never asking the model again, nor the accounts for a name that was answered ([_rounds]).
  Future<void> _check(InboxImage image) async {
    // Its reading may be cleared, or started over, while the names are looked for: then they are of nothing any more.
    InboxImage? still() {
      final now = _repository.image(image.id);
      return now != null && now.textState == ImageTextState.read && now.readAt == image.readAt ? now : null;
    }

    final text = OcrText(image.lines);
    var candidates = image.names;
    if (candidates == null) {
      final read = await _names.read(text);
      if (still() == null) return;
      candidates = read.candidates;
      await _repository.setImageNames(image.id, read.by.code, candidates);
    }
    final earlier = _rounds[image.id] ?? const <SongCandidate, ImageSong?>{};
    final looked = await _finder.find(
      [
        for (final c in candidates)
          if (!earlier.containsKey(c)) c,
      ],
      text.text,
      timeout: lookupTimeout,
    );
    if (still() == null) return;
    final settled = {...earlier, ...looked.settled};
    if (looked.left.isNotEmpty) {
      _rounds[image.id] = settled;
      // Getting on: the waits start over.
      if (looked.settled.isNotEmpty) _retries = 0;
      if (looked.failed) _failedThisRound = true;
      // The names left because an account wants to be left alone are looked for once it has been.
      if (looked.rest case final rest?) {
        _after(rest, () async {
          await _repository.retryUnreachedImages();
          poke();
        });
      }
    } else {
      _rounds.remove(image.id);
    }
    final names = candidates;
    await _locked(() {
      final now = still();
      if (now == null) return Future.value();
      final before = now.songList;
      final others = [
        for (final r in _repository.pictures(image.entryId).shown)
          if (r.id != image.id) ...r.songList,
      ];
      final songs = <ImageSong>[
        for (final name in names)
          ?(settled.containsKey(name) ? settled[name] : _notReached(before, name, looked.left[name])),
      ].oneRowEach();
      return _repository.setImageSongs(image.id, [
        for (final s in _withHandMade(songs, before)) s.asOn(others),
      ], reached: looked.left.isEmpty);
    });
  }

  /// Not reached: what was found before is no less true.
  static ImageSong? _notReached(List<ImageSong> before, SongCandidate name, ImageSong? left) {
    final was = before
        .where(
          (s) => _isNamed(s, name.key, name.title, name.artist) || !s.added && s.alsoNamed(name.title, name.artist),
        )
        .firstOrNull;
    if (was != null && was.answers.isNotEmpty) return was;
    return name.weak ? null : left;
  }

  /// What earlier look-ups of a picture's names settled, by its id, while some are still to be asked about.
  final _rounds = <String, Map<SongCandidate, ImageSong?>>{};

  /// Hand-made changes since (a song saved, torn off or picked) stand, and so
  /// does a song the listener put there; one read now that is that very song is
  /// another place it stands at, not a second row.
  static List<ImageSong> _withHandMade(List<ImageSong> read, List<ImageSong> before) {
    final made = before.where((s) => !s.byHand && (s.touched || s.dismissed)).toList();
    final merged = [
      for (final r in read)
        () {
          final was = before
              .where((s) => !s.byHand && _isNamed(s, r.key, r.candidateTitle, r.candidateArtist))
              .firstOrNull;
          // Words of the picture that turned out to be this song are marked still.
          final song = r.copyWith(also: {...r.also, ...?was?.also.where((p) => p.spans.isNotEmpty)}.toList());
          if (was == null || !made.contains(was)) return song;
          // Its other accounts' answers are as new as the look-up; but not once the listener made it another song.
          final known = was.answers;
          final told = was.isStill(song)
              ? {
                  for (final e in song.answers.entries)
                    if (!known.containsKey(e.key)) e.key: e.value,
                }
              : const <String, ImageMatch>{};
          return was.withAnswers(told).copyWith(key: song.key, lines: song.lines, also: song.also);
        }(),
    ];
    // One put right by hand whose name isn't read this time, too.
    final lost = made.where(
      (own) =>
          own.touched && !own.dismissed && !read.any((r) => _isNamed(own, r.key, r.candidateTitle, r.candidateArtist)),
    );
    return [
      ...before.where((s) => s.added),
      ...merged,
      ...lost,
      ...before.where((s) => s.byHand && !s.added),
    ].takenIn();
  }

  /// Whether [song] is the name [key] ([title] by [artist]) stands for, though another song may have its title now.
  static bool _isNamed(ImageSong song, String key, String title, String? artist) =>
      song.key == key ||
      !song.byHand &&
          song.candidateArtist != null &&
          artist != null &&
          ImageNoise.fold(song.candidateTitle) == ImageNoise.fold(title) &&
          ImageNoise.fold(song.candidateArtist!) == ImageNoise.fold(artist);

  /// 重新识别 the picture [id]: read again from the start (after 清除识别结果, or a
  /// read that failed). A song torn off of it is wanted again if it is named, and so it is on the entry's other pictures.
  Future<void> reread(String id) async {
    final row = _repository.image(id);
    if (row == null) return;
    final torn = {
      for (final s in row.songList)
        if (s.dismissed) s.key,
    };
    if (torn.isNotEmpty) {
      await edit(
        row.entryId,
        (pictures) => {
          for (final r in pictures.rows)
            if (r.id != id) r.id: [for (final s in r.songList) torn.contains(s.key) ? s.copyWith(dismissed: false) : s],
        },
      );
    }
    await _restart(id, (s) => !s.dismissed && (s.byHand || s.touched), _repository.rereadImage);
    poke();
  }

  /// The picture [id]'s reading goes ([how]), but for the songs to [keep].
  Future<void> _restart(
    String id,
    bool Function(ImageSong) keep,
    Future<void> Function(String, List<ImageSong>?) how,
  ) => _locked(() {
    final kept = [
      for (final s in _repository.image(id)?.songList ?? const <ImageSong>[])
        if (keep(s)) s,
    ];
    _rounds.remove(id);
    return how(id, kept.isEmpty ? null : kept);
  });

  /// [entryId]'s page opened: a read that failed is tried again now, and so is a look-up no account answered.
  Future<void> opened(String entryId) async {
    final read = await _repository.retryImages(entryId);
    final looked = await _repository.retryUnreachedImages(entryId);
    if (read || looked) poke();
  }

  /// 清除识别结果 of the picture [id]: the text read off it and the songs found on
  /// it go; the picture stays, and so do the songs the listener put there.
  Future<void> clear(String id) => _restart(id, (s) => !s.dismissed && s.byHand, _repository.clearImageReading);

  /// Looks the names on [entryId]'s pictures up again (an account added since,
  /// a search that failed), with the names already picked out: the model isn't
  /// asked again. What was found and done by hand stays until the new answer.
  Future<void> recheck(String entryId) async {
    if (await _repository.lookAgainImages(entryId)) poke();
  }

  // ── an entry's pictures (YOI-226) ─────────────────────────────────────────

  /// The picture [id] taken out of its entry, its songs with it, unless another
  /// picture names them or the listener put them on the list; [putPictureBack]
  /// brings all of it back until [sweep] has let it go. False when it isn't
  /// there, or is the only one: that is the entry's to archive.
  Future<bool> takePictureOut(String id) async {
    final row = _repository.image(id);
    if (row == null || !_repository.pictures(row.entryId).shown.any((r) => r.id != id)) return false;
    if (!await _repository.takeOutImage(id)) return false;
    _after(const Duration(milliseconds: graceMs + 1000), sweep);
    return true;
  }

  /// [takePictureOut] undone; false: it has gone for good.
  Future<bool> putPictureBack(String id) async {
    final back = await _repository.takeOutImage(id, back: true);
    if (back) poke();
    return back;
  }

  Future<void> _writes = Future.value();

  /// Every change of a list goes one after the other: look-ups answer whenever they do.
  Future<T> _locked<T>(Future<T> Function() write) {
    final done = _writes.then((_) => write());
    _writes = done.then<void>((_) {}, onError: (Object _) {});
    return done;
  }

  /// [change] of [entryId]'s list, as it is written to its pictures.
  Future<void> edit(String entryId, SongEdits Function(InboxPictures pictures) change) => _locked(() async {
    await _repository.ready();
    final pictures = _repository.pictures(entryId);
    final before = {for (final r in pictures.rows) r.id: r.songList};
    final edits = {
      for (final e in change(pictures).entries)
        if (!listEquals(e.value, before[e.key])) e.key: e.value,
    };
    if (edits.isNotEmpty) await _repository.setImageSongsOnly(edits);
  });

  /// 从图片中移除: the song [key] torn off [entryId]'s list, as it was before; null when it isn't there.
  Future<TornOff?> remove(String entryId, String key) async {
    TornOff? was;
    await edit(entryId, (pictures) {
      final row = pictures.songs.where((s) => s.key == key).firstOrNull;
      if (row == null) return const {};
      was = TornOff(row.copies);
      return pictures.changed(row, row.song.copyWith(dismissed: true));
    });
    return was;
  }

  /// [remove] undone.
  Future<void> putBack(String entryId, TornOff torn) => edit(entryId, (pictures) => pictures.putBack(torn));

  /// Changes the song [key] of [entryId]'s list; nothing when it isn't there (any more).
  Future<void> updateSong(String entryId, String key, ImageSong Function(ImageSong song) change) =>
      edit(entryId, (pictures) {
        final row = pictures.song(key);
        return row == null ? const {} : pictures.changed(row, change(row.song));
      });

  // ── a song put on the list by the listener, and what one account has ──────

  /// Asked now.
  final looking = ValueNotifier<Set<ImageLookUp>>(const {});

  /// Asked, and the account couldn't be: they are asked again once the network or the accounts change.
  final unanswered = ValueNotifier<Set<ImageLookUp>>(const {});

  final _same = StreamController<ImageLookUp>.broadcast();

  /// A song put on the list turned out to be one that is there already: that one (its key), the only one left.
  Stream<ImageLookUp> get same => _same.stream;

  void _change(
    ValueNotifier<Set<ImageLookUp>> of, {
    Set<ImageLookUp> add = const {},
    Set<ImageLookUp> drop = const {},
  }) {
    if (_disposed) return;
    final now = {...of.value.difference(drop), ...add};
    if (!setEquals(now, of.value)) of.value = now;
  }

  /// Puts [song] ([ImageSong.added]) on top of [entryId]'s list, unless its
  /// words name a song that is there. [on]: where its words stand on each picture they are from; null: on the first.
  Future<ImageSongAdded> add(String entryId, ImageSong song, {Map<String, List<ImageSpan>>? on}) async {
    var added = (key: song.key, isNew: true);
    await edit(entryId, (pictures) {
      final there = pictures.songs.where((s) => s.isKnownAs(song.key) || s.song.reads(song.query)).firstOrNull;
      if (there != null) {
        added = (key: there.key, isNew: false);
        return const {};
      }
      if (pictures.shown.isEmpty) return const {};
      final places = {
        for (final e in (on ?? const <String, List<ImageSpan>>{}).entries)
          if (pictures.shown.any((r) => r.id == e.key)) e.key: e.value,
      };
      return pictures.put(
        song.copyWith(addedAt: _clock()),
        places.isNotEmpty ? places : {pictures.shown.first.id: on == null ? song.spans : const []},
      );
    });
    return added;
  }

  /// What [profileId]'s account has for the songs [keys], asked now and kept.
  /// [justAdded]: the listener put them on the list this moment, and if one
  /// turns out to be one that is there already, there is one row ([same]). At
  /// any other time no answer takes a row away: another account may know two songs of the list as one.
  Future<void> lookUp(String entryId, Iterable<String> keys, String profileId, {bool justAdded = false}) =>
      _lookUp([for (final key in keys) (entryId: entryId, key: key, profileId: profileId)], justAdded: justAdded);

  /// Each of [asks] that isn't being asked already, in their order.
  Future<void> _lookUp(List<ImageLookUp> asks, {bool justAdded = false}) async {
    final own = asks.toSet().difference(looking.value);
    if (own.isEmpty) return;
    _change(looking, add: own);
    _change(unanswered, drop: own);
    try {
      await _repository.ready();
      await Future.wait([
        for (final ask in own)
          // Each is in the account's queue before the next one starts.
          _ask(ask, justAdded).whenComplete(() {
            _change(looking, drop: {ask});
          }),
      ]);
    } finally {
      _change(looking, drop: own);
    }
  }

  Future<void> _ask(ImageLookUp ask, bool justAdded) async {
    var told = false;
    while (!told && !_disposed) {
      final pictures = _repository.pictures(ask.entryId);
      final row = pictures.song(ask.key);
      if (row == null) return;
      if (row.song.link?.read == false) {
        if (!await copied.readSong(ask.entryId, row.key)) {
          _change(unanswered, add: {ask});
          return;
        }
        continue;
      }
      final answer = await _finder.answerIn(ask.profileId, row.song, pictures.textOf(row));
      if (answer == null) {
        _change(unanswered, add: {ask});
        _goOnWith(ask.profileId);
        return;
      }
      await edit(ask.entryId, (now) {
        final song = now.song(ask.key);
        // Put right meanwhile: that was the answer for the name it had. This account's own pick stands.
        told =
            song == null ||
            song.song.answers[ask.profileId]?.fixed == true ||
            listEquals(song.song.asked, row.song.asked);
        return told && song != null ? _answered(now, song, ask, answer, justAdded) : const {};
      });
    }
  }

  final _goingOn = <String>{};

  /// What [profileId]'s account wasn't asked because it wants to be left alone, once it has been.
  void _goOnWith(String profileId) {
    final rest = _finder.rest(profileId);
    if (!_started || rest <= Duration.zero || !_goingOn.add(profileId)) return;
    _after(rest, () {
      _goingOn.remove(profileId);
      return _lookUp([
        for (final a in unanswered.value)
          if (a.profileId == profileId) a,
      ]);
    });
  }

  SongEdits _answered(InboxPictures pictures, ItemSong row, ImageLookUp ask, ImageMatch answer, bool justAdded) {
    final song = row.song;
    final others = !justAdded || !song.added || song.answers.isNotEmpty || !answer.found
        ? const <ItemSong>[]
        : [
            for (final s in pictures.songs)
              if (s.key != row.key && s.song.answers[ask.profileId]?.found == true) s,
          ];
    final twin =
        others.where((s) => s.song.answers[ask.profileId]!.mediaId == answer.mediaId).firstOrNull ??
        // A text's song, found as another release than the picture's own reading of it: still one song.
        others
            .where(
              (s) =>
                  song.from != null &&
                  !s.song.byHand &&
                  !s.song.touched &&
                  song.sameSong(s.song, s.song.answers[ask.profileId]!, answer.title, answer.artist),
            )
            .firstOrNull;
    if (twin != null && song.from != null && !twin.song.byHand && !twin.song.touched) {
      copied.took(song.from!, twin.copies);
      return pictures.tookIn(
        row,
        twin,
        song.withAnswers({
          for (final e in twin.song.answers.entries)
            if (e.value.found) e.key: e.value,
          ask.profileId: answer,
        }),
      );
    }
    if (twin != null) {
      _same.add((entryId: ask.entryId, key: twin.key, profileId: ask.profileId));
      return pictures.joined(row, twin);
    }
    // The listener picked it meanwhile: that stands.
    return song.answers[ask.profileId]?.fixed == true
        ? const {}
        : pictures.changed(row, song.withAnswer(ask.profileId, answer));
  }

  /// Every song of [entryId] that [profileId]'s account hasn't answered for, asked now, from the top of the first picture.
  Future<void> lookIn(String entryId, String profileId) async {
    await _repository.ready();
    final pictures = _repository.pictures(entryId);
    final shown = pictures.shown;
    // The names read are the worker's while it is still to look for them.
    final settled = {
      for (final r in shown)
        if (r.songsState == ImageSongsState.checked) r.id,
    };
    final read = {for (final r in shown) r.id: (r.text ?? '').split('\n')};
    int order(String id) {
      final at = shown.indexWhere((r) => r.id == id);
      return at < 0 ? 0x7fffffff : at;
    }

    (int, int) place(ItemSong row) {
      final first = row.copies.reduce((a, b) => order(b.picture) < order(a.picture) ? b : a);
      return (
        order(first.picture),
        placeOf(first.song.candidateTitle, first.song.lines, read[first.picture] ?? const []),
      );
    }

    final songs = [
      for (final row in pictures.songs)
        if (row.song.answers[profileId] == null && row.copies.any((c) => c.song.byHand || settled.contains(c.picture)))
          (row.key, place(row)),
    ];
    final at = {for (final (i, s) in songs.indexed) s.$1: i};
    songs.sort((a, b) {
      if (a.$2.$1 != b.$2.$1) return a.$2.$1.compareTo(b.$2.$1);
      if (a.$2.$2 != b.$2.$2) return a.$2.$2.compareTo(b.$2.$2);
      return at[a.$1]!.compareTo(at[b.$1]!);
    });
    await lookUp(entryId, [for (final s in songs) s.$1], profileId);
  }

  /// The songs a search for [query] turns up in [profileId]'s account: what 换一首 chooses from; null: not reached.
  Future<List<ImageSongChoice>?> choices(String profileId, String query) =>
      _finder.choices(profileId, query, choicesShown);

  /// The songs found on [entryId]'s pictures (not torn off), as they are in
  /// [profileId]'s account, in the list's order (全部收进歌单), and how many weren't there.
  Future<({List<MediaId> ids, int missing})> foundIn(String entryId, String profileId) async {
    await _repository.ready();
    final pictures = _repository.pictures(entryId);
    final ids = await Future.wait([
      for (final row in pictures.songs)
        if (row.song.answers.values.any((m) => m.found)) _finder.idIn(profileId, row.song, pictures.textOf(row)),
    ]);
    return (ids: ids.nonNulls.toSet().toList(), missing: ids.where((id) => id == null).length);
  }

  /// Deletes the copies of entries neither listed nor archived (an archived one
  /// comes back as it was) once [grace] ms have passed since they left, and so
  /// those of pictures taken out of their entry; and anything else in the folder
  /// older than [strayMs] that no entry holds, unless something of the Inbox's couldn't be read ([InboxRepository.holdsMore]).
  Future<void> sweep({int grace = graceMs}) async {
    await _repository.ready();
    final now = _clock();
    final keep = <String>{};
    final drop = <String>{};
    for (final (image, entry) in _repository.imagesWithEntries) {
      final stays = entry != null && (entry.listed || entry.state == InboxState.archived);
      final leftLately = entry != null && now - entry.updatedAt < grace;
      final takenOutAt = image.takenOutAt;
      final out = takenOutAt != null && now - takenOutAt >= grace;
      final name = _nameOf(image.filePath);
      if ((stays || leftLately) && !out) {
        keep.add(name);
      } else if (out && _repository.image(image.id)?.takenOutAt == null) {
        // Back this very moment.
        keep.add(name);
      } else {
        // What the listener put on the list while looking at this one stays on it.
        if (stays || leftLately) await edit(image.entryId, (pictures) => pictures.handedOn(image));
        await _repository.deleteImage(image.id);
        drop.add(name);
      }
    }
    final dir = await _directory();
    if (dir == null || !await dir.exists()) return;
    for (final folder in [dir, Directory('${dir.path}${Platform.pathSeparator}$keptFolder')]) {
      if (!await folder.exists()) continue;
      await for (final f in folder.list()) {
        if (f is! File) continue;
        final name = _nameOf(f.path);
        if (keep.contains(name)) continue;
        try {
          if (drop.contains(name) ||
              !_repository.holdsMore &&
                  now - (await f.lastModified()).millisecondsSinceEpoch >= strayMs &&
                  !_isHeld(name)) {
            await f.delete();
          }
        } catch (_) {}
      }
    }
  }

  /// Whether [name] is on its way to a row, or has one by now.
  bool _isHeld(String name) =>
      _coming.contains(name) || _repository.imagesWithEntries.any((i) => _nameOf(i.$1.filePath) == name);

  static String _nameOf(String path) {
    final i = path.lastIndexOf(RegExp(r'[/\\]'));
    return i < 0 ? path : path.substring(i + 1);
  }

  Future<void> _delete(String path) async {
    try {
      final f = File(path);
      if (await f.exists()) await f.delete();
    } catch (_) {}
  }

  void dispose() {
    _disposed = true;
    unawaited(_watch?.cancel());
    unawaited(_same.close());
    for (final t in _timers) {
      t.cancel();
    }
    _timers.clear();
  }
}
