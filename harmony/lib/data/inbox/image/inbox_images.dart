/// Screenshots and photos in the Inbox (YOI-97, the Inbox as a junk drawer;
/// Android data/inbox/image/InboxImages.kt). Each one shared in or picked is
/// copied into the app's own Inbox image folder by the platform
/// (`<filesDir>/inbox/images`, private, never backed up; ArkTS
/// InboxImageIntake.ets makes it no larger than it needs to be and turns it
/// the right way up) and kept as an image entry on top of the list at once
/// ([keep]). Then, in the background and one at a time: its text is read on
/// the device ([InboxTextReader]: Core Vision Kit), the names in it picked out
/// ([ImageNameReader]: the AI service set up in Settings, else the rules) and
/// looked for in the listener's accounts ([ImageSongFinder]). Both answers are
/// kept in the Inbox's book, so neither is worked out twice. The picture never
/// leaves the device; its text does only when the AI service in Settings is
/// asked for the names.
///
/// The copy lives as long as the entry is listed, as a shared audio file's
/// does ([sweep]).
library;

import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../../../platform/inbox/inbox_host.dart';
import '../inbox_models.dart';
import '../inbox_repository.dart';
import 'image_song_finder.dart';
import 'image_text.dart';
import 'inbox_image_models.dart';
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
  const ImageKept({required this.entryId, required this.wasListed, required this.filePath, required this.screenshot});
  final String entryId;
  final bool wasListed;
  final String filePath;
  final bool screenshot;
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
    return OcrText(OcrMerge.readingOrder([for (final l in lines) if (l.text.trim().isNotEmpty) l]));
  }
}

class InboxImages {
  InboxImages({
    required InboxRepository repository,
    required InboxTextReader reader,
    required ImageSongFinder finder,
    required Future<Directory?> Function() directory,
    ImageNameReader? names,
    int Function()? clock,
    this.retryDelays = defaultRetryDelays,
  }) : _repository = repository,
       _reader = reader,
       _finder = finder,
       _directory = directory,
       _names = names ?? ImageNameReader.rulesOnly(),
       _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  final InboxRepository _repository;
  final InboxTextReader _reader;
  final ImageSongFinder _finder;
  final Future<Directory?> Function() _directory;
  final ImageNameReader _names;
  final int Function() _clock;
  final List<Duration> retryDelays;

  /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time.
  static const graceMs = 30000;

  /// How long after a failed read the worker tries again: once after each, in one run of the app.
  static const defaultRetryDelays = [
    Duration(seconds: 15),
    Duration(seconds: 30),
    Duration(seconds: 60),
    Duration(seconds: 120),
    Duration(seconds: 240),
  ];

  /// Most pictures taken in at a time (a share of many): the free Inbox holds ten things.
  static const maxPerShare = 10;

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

  /// Keeps a picture the platform copied in ([intake]); [appName] is the app it came from as it names itself.
  Future<ImageImported> keep(ImageIntake intake, {required InboxOrigin origin, String? appName}) async {
    switch (intake.status) {
      case ImageIntake.notImage:
        return const ImageNotImage();
      case ImageIntake.tooLarge:
        return const ImageTooLarge();
      case ImageIntake.kept:
        break;
      default:
        return const ImageNotKept();
    }
    final path = intake.path!;
    final screenshot = looksLikeScreenshot(intake.name, intake.mimeType, intake.width, intake.height);
    final InboxImageKept kept;
    try {
      kept = await _repository.keepImage(
        hash: intake.hash!,
        origin: origin,
        appName: appName,
        image: (entryId) => InboxImage(
          entryId: entryId,
          filePath: path,
          mimeType: intake.mimeType,
          width: intake.width,
          height: intake.height,
          sizeBytes: intake.sizeBytes,
          contentHash: intake.hash!,
          screenshot: screenshot,
          appName: appName,
        ),
        copyExists: (image) => File(image.filePath).existsSync(),
      );
    } catch (e) {
      debugPrint('inbox: picture not kept (${e.runtimeType})');
      await _delete(path);
      return const ImageNotKept();
    }
    final image = _repository.image(kept.entryId);
    if (kept.reusedCopy) await _delete(path);
    poke();
    return ImageKept(
      entryId: kept.entryId,
      wasListed: kept.wasListed,
      filePath: image?.filePath ?? path,
      screenshot: image?.screenshot ?? screenshot,
    );
  }

  // ── the worker ────────────────────────────────────────────────────────────

  bool _started = false;
  bool _disposed = false;
  bool _working = false;
  bool _again = false;
  bool _failedThisRound = false;
  int _retries = 0;
  StreamSubscription<void>? _watch;
  Set<String>? _listed;
  final _timers = <Timer>{};
  Completer<void>? _idle;

  /// The worker: once now and on each [poke], every listed picture not yet
  /// read is read, and every one read whose names weren't looked for yet is
  /// checked; one at a time. A read that fails is kept as failed and tried
  /// again after [retryDelays], and when its page is opened. Copies of
  /// entries that left are swept once their Undo has had its time.
  void start() {
    if (_started || _disposed) return;
    _started = true;
    unawaited(
      () async {
        await _repository.ready();
        if (_disposed) return;
        // What failed last time is tried again.
        await _repository.retryFailedImages();
        await sweep();
        _listed = _repository.listedImages.keys.toSet();
        poke();
      }().catchError((Object e) {
        debugPrint('inbox: pictures not started (${e.runtimeType})');
      }),
    );
    _watch = _repository.changes.listen((_) {
      final now = _repository.listedImages.keys.toSet();
      final before = _listed;
      _listed = now;
      if (before == null) return;
      if (before.difference(now).isNotEmpty) _after(const Duration(milliseconds: graceMs + 1000), sweep);
      // A new picture listed: there may be work.
      if (now.difference(before).isNotEmpty) poke();
    });
  }

  void _after(Duration delay, Future<void> Function() action) {
    if (_disposed) return;
    late final Timer timer;
    timer = Timer(delay, () {
      _timers.remove(timer);
      unawaited(action().catchError((Object _) {}));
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
        if (_failedThisRound && _retries < retryDelays.length) {
          _after(retryDelays[_retries++], () async {
            await _repository.retryFailedImages();
            poke();
          });
        }
      } while (_again && !_disposed);
    } finally {
      _working = false;
      final idle = _idle;
      _idle = null;
      idle?.complete();
    }
  }

  Future<void> _workAll() async {
    await _repository.ready();
    for (final image in _repository.imagesToWork) {
      if (_disposed) return;
      if (image.textState == ImageTextState.pending) await _read(image);
      final now = _repository.image(image.entryId);
      if (now != null && now.textState == ImageTextState.read && now.songsState == ImageSongsState.pending) {
        await _check(now);
      }
    }
  }

  Future<void> _read(InboxImage image) async {
    if (!File(image.filePath).existsSync()) {
      await _repository.setImageText(image.entryId, ImageTextState.failed, null, const []);
      return;
    }
    OcrText read;
    try {
      read = await _reader.read(image.filePath);
    } catch (e) {
      debugPrint('inbox: picture not read (${e.runtimeType})');
      _failedThisRound = true;
      await _repository.setImageText(image.entryId, ImageTextState.failed, null, const []);
      return;
    }
    if (read.isEmpty) {
      await _repository.setImageText(image.entryId, ImageTextState.none, null, const []);
    } else {
      await _repository.setImageText(image.entryId, ImageTextState.read, read.text, read.lines);
    }
  }

  /// Picks the names out of [image]'s text and looks for them; left for later when no account answered.
  Future<void> _check(InboxImage image) async {
    final text = OcrText(image.lines);
    final read = await _names.read(text);
    await _repository.setImageNamesBy(image.entryId, read.by.code);
    if (read.candidates.isEmpty) {
      await _repository.setImageSongs(image.entryId, const []);
      return;
    }
    final songs = await _finder.find(read.candidates, text.text);
    if (songs == null) return;
    // Hand-made changes since (a song saved, torn off or picked) stand.
    final before = {for (final s in _repository.image(image.entryId)?.songList ?? const <ImageSong>[]) s.key: s};
    await _repository.setImageSongs(image.entryId, [
      for (final s in songs)
        if (before[s.key] case final b? when b.saved || b.dismissed || b.fixed) b else s,
    ]);
  }

  /// 重新识别: read again from the start (after 清除识别结果, or a read that failed).
  Future<void> reread(String entryId) async {
    await _repository.rereadImage(entryId);
    poke();
  }

  /// Its page opened: a read that failed is tried again now.
  Future<void> opened(String entryId) async {
    if (await _repository.retryImage(entryId)) poke();
  }

  /// 清除识别结果: the text read and the songs found go; the picture stays.
  Future<void> clear(String entryId) => _repository.clearImageReading(entryId);

  /// Looks the names up again (an account added since, a search that failed).
  Future<void> recheck(String entryId) async {
    final image = _repository.image(entryId);
    if (image == null || image.textState != ImageTextState.read) return;
    await _repository.setImageSongs(entryId, null);
    final now = _repository.image(entryId);
    if (now != null) await _check(now);
  }

  /// Changes one song of [entryId]'s list ([change] on the one with [key]); a new one when [key] isn't there.
  Future<void> updateSong(String entryId, String key, ImageSong? Function(ImageSong? song) change) async {
    final image = _repository.image(entryId);
    if (image == null) return;
    final songs = image.songList;
    final at = songs.indexWhere((s) => s.key == key);
    final next = change(at >= 0 ? songs[at] : null);
    final List<ImageSong> updated;
    if (at >= 0 && next == null) {
      updated = [...songs]..removeAt(at);
    } else if (at >= 0) {
      updated = [...songs]..[at] = next!;
    } else if (next != null) {
      updated = [...songs, next];
    } else {
      return;
    }
    await _repository.setImageSongs(entryId, updated);
  }

  /// The songs a search for [query] turns up in each account: the 改 picker.
  Future<List<ImageSongChoice>> choices(String query) => _finder.choices(query);

  /// Deletes the copies of entries no longer listed once [grace] ms have
  /// passed since they left, and anything else in the folder that old no entry holds.
  Future<void> sweep({int grace = graceMs}) async {
    await _repository.ready();
    final now = _clock();
    final keep = <String>{};
    final drop = <String>{};
    for (final (image, entry) in _repository.imagesWithEntries) {
      final listed = entry?.listed == true;
      final leftLately = entry != null && now - entry.updatedAt < grace;
      final name = _nameOf(image.filePath);
      if (listed || leftLately) {
        keep.add(name);
      } else {
        await _repository.deleteImage(image.entryId);
        drop.add(name);
      }
    }
    final dir = await _directory();
    if (dir == null || !await dir.exists()) return;
    await for (final f in dir.list()) {
      if (f is! File) continue;
      final name = _nameOf(f.path);
      if (keep.contains(name)) continue;
      try {
        if (drop.contains(name) || now - (await f.lastModified()).millisecondsSinceEpoch >= grace) await f.delete();
      } catch (_) {}
    }
  }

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
    for (final t in _timers) {
      t.cancel();
    }
    _timers.clear();
  }
}
