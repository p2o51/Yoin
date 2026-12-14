/// Audio files shared into the Inbox from another app (WeChat, Files; Inbox
/// phase 2; Android data/inbox/InboxAudioFiles.kt). The ArkTS share handler
/// copies each into the app's own Inbox folder (`<filesDir>/inbox/audio/`,
/// private) and reads its tags (AVMetadataExtractor); here it is checked and
/// kept as a song entry that plays from the copy at once
/// ([InboxOriginalType.file]), then looked for in each account like any other.
///
/// The copy lives only as long as the entry is listed (owner's decision):
/// archived (once the archive's Undo has had its time, [graceMs]), added to a
/// library, rolled off, or undone, it goes ([sweep]).
library;

import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import 'inbox_models.dart';
import 'inbox_repository.dart';

/// A file shared in, as the platform handed it over: its display [name] and
/// [mimeType] as the sharing app gave them, the [path] of Yoin's copy (null
/// when it couldn't be copied), and what its tags say.
@immutable
final class SharedAudio {
  const SharedAudio({
    required this.name,
    this.mimeType,
    this.path,
    this.sizeBytes,
    this.title,
    this.artist,
    this.album,
    this.durationSec,
    this.coverPath,
    this.tooLarge = false,
  });

  final String? name;
  final String? mimeType;
  final String? path;
  final int? sizeBytes;
  final String? title;
  final String? artist;
  final String? album;
  final int? durationSec;
  final String? coverPath;
  final bool tooLarge;

  static SharedAudio? fromMap(Object? map) {
    if (map is! Map) return null;
    String? s(String k) {
      final v = map[k];
      return v is String && v.trim().isNotEmpty ? v.trim() : null;
    }

    final durationMs = map['durationMs'];
    return SharedAudio(
      name: s('name'),
      mimeType: s('mime'),
      path: s('path'),
      sizeBytes: (map['size'] as num?)?.toInt(),
      title: s('title'),
      artist: s('artist'),
      album: s('album'),
      durationSec: durationMs is num && durationMs > 0 ? ((durationMs + 500) ~/ 1000) : null,
      coverPath: s('coverPath'),
      tooLarge: map['tooLarge'] == true,
    );
  }
}

sealed class InboxImport {
  const InboxImport();
}

final class InboxImportKept extends InboxImport {
  const InboxImportKept({
    required this.entryId,
    required this.wasListed,
    required this.title,
    required this.artist,
    required this.format,
    this.coverUrl,
  });

  final String entryId;
  final bool wasListed;
  final String title;
  final String artist;
  final String? coverUrl;
  final String format;
}

/// Not an audio file Yoin plays (by its name and type).
final class InboxImportNotAudio extends InboxImport {
  const InboxImportNotAudio();
}

/// Larger than [InboxAudioFiles.maxBytes].
final class InboxImportTooLarge extends InboxImport {
  const InboxImportTooLarge();
}

/// It couldn't be read (the app took its permission back, the disk is full).
final class InboxImportFailed extends InboxImport {
  const InboxImportFailed();
}

class InboxAudioFiles {
  InboxAudioFiles({
    required InboxRepository repository,
    required Future<Directory?> Function() directory,
    void Function(String entryId)? matchMissing,
    int Function()? clock,
  }) : _repository = repository,
       _directory = directory,
       _matchMissing = matchMissing,
       _clock = clock ?? (() => DateTime.now().millisecondsSinceEpoch);

  final InboxRepository _repository;
  final Future<Directory?> Function() _directory;
  final void Function(String entryId)? _matchMissing;
  final int Function() _clock;

  /// How long a copy outlives its entry leaving the list: the archive's Undo has had its time.
  static const graceMs = 30000;

  /// The largest file kept (a long lossless live set fits).
  static const maxBytes = 600 * 1024 * 1024;

  /// The formats Yoin keeps, by extension.
  static const formats = {'mp3', 'm4a', 'flac', 'ogg', 'opus', 'wav', 'aac'};

  static const _mimeFormats = {
    'audio/mpeg': 'mp3',
    'audio/mp3': 'mp3',
    'audio/mp4': 'm4a',
    'audio/x-m4a': 'm4a',
    'audio/m4a': 'm4a',
    'audio/aac': 'aac',
    'audio/flac': 'flac',
    'audio/x-flac': 'flac',
    'audio/ogg': 'ogg',
    'application/ogg': 'ogg',
    'audio/opus': 'opus',
    'audio/wav': 'wav',
    'audio/x-wav': 'wav',
    'audio/wave': 'wav',
  };

  /// The file's format by its name, else its type; null when it isn't audio Yoin keeps.
  static String? formatOf(String? name, String? mimeType) {
    if (name != null) {
      final dot = name.lastIndexOf('.');
      final ext = dot < 0 ? '' : name.substring(dot + 1).toLowerCase();
      if (formats.contains(ext)) return ext;
    }
    if (mimeType == null) return null;
    final type = mimeType.toLowerCase().split(';').first.trim();
    return _mimeFormats[type];
  }

  /// A file's name without its extension, as a title ("02 晴天.flac" → "02 晴天").
  static String? nameOf(String? name) {
    if (name == null) return null;
    final base = name.substring(name.lastIndexOf('/') + 1);
    final dot = base.lastIndexOf('.');
    final stem = (dot < 0 ? base : base.substring(0, dot)).replaceAll('_', ' ').trim();
    return stem.isEmpty ? null : stem;
  }

  /// Keeps [audio] (already copied in by the platform); [appName] is the app it came from as it names itself.
  Future<InboxImport> import(SharedAudio audio, {String? appName}) async {
    final format = formatOf(audio.name, audio.mimeType) ?? formatOf(audio.path, null);
    final path = audio.path;
    if (format == null) {
      await _delete(path);
      await _delete(audio.coverPath);
      return const InboxImportNotAudio();
    }
    if (audio.tooLarge || (audio.sizeBytes ?? 0) > maxBytes) {
      await _delete(path);
      await _delete(audio.coverPath);
      return const InboxImportTooLarge();
    }
    if (path == null || !await File(path).exists()) return const InboxImportFailed();
    final size = await File(path).length();
    if (size <= 0) {
      await _delete(path);
      return const InboxImportFailed();
    }
    final cover = audio.coverPath != null && await File(audio.coverPath!).exists()
        ? Uri.file(audio.coverPath!).toString()
        : null;
    final title = audio.title ?? nameOf(audio.name) ?? format.toUpperCase();
    final artist = audio.artist ?? '';
    final draft = InboxDraft(
      kind: InboxKind.song,
      title: title,
      artist: artist,
      album: audio.album,
      artworkUrl: cover,
      durationSec: audio.durationSec,
      origin: InboxOrigin.file,
      originService: appName,
    );
    final result = await _repository.keepWithOriginal(
      draft,
      (entryId, now) => InboxOriginal(
        entryId: entryId,
        type: InboxOriginalType.file,
        tracks: [
          InboxOriginalTrack(
            title: title,
            artist: artist,
            album: audio.album,
            durationSec: audio.durationSec,
            source: path.substring(path.lastIndexOf(Platform.pathSeparator) + 1),
          ),
        ],
        coverUrl: cover,
        format: format,
        appName: appName,
        filePath: path,
        sizeBytes: size,
        readAt: now,
      ),
    );
    _matchMissing?.call(result.entryId);
    final entry = _repository.entry(result.entryId);
    return InboxImportKept(
      entryId: result.entryId,
      wasListed: result.wasListed,
      title: entry?.title ?? title,
      artist: entry?.artist ?? artist,
      coverUrl: entry?.artworkUrl ?? cover,
      format: format,
    );
  }

  Future<void> _delete(String? path) async {
    if (path == null) return;
    try {
      final f = File(path);
      if (await f.exists()) await f.delete();
    } catch (_) {}
  }

  /// Deletes the copies of entries no longer listed (archived, added to a
  /// library, rolled off, gone) once [grace] has passed since they left, and
  /// anything else in the folder that long that no entry holds.
  Future<void> sweep({int grace = graceMs}) async {
    await _repository.ready();
    final now = _clock();
    final keep = <String>{};
    final drop = <String>{};
    for (final (original, entry) in _repository.originalsWithEntries) {
      if (original.type != InboxOriginalType.file) continue;
      final names = [
        if (original.filePath != null) _nameOf(original.filePath!),
        if (original.coverUrl != null) _nameOf(Uri.parse(original.coverUrl!).path),
      ];
      final listed = entry?.listed == true;
      final leftLately = entry != null && now - entry.updatedAt < grace;
      if (listed || leftLately) {
        keep.addAll(names);
      } else {
        await _repository.deleteOriginal(original.entryId);
        drop.addAll(names);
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
    final i = path.lastIndexOf('/');
    final j = path.lastIndexOf(Platform.pathSeparator);
    return path.substring((i > j ? i : j) + 1);
  }

  StreamSubscription<void>? _watch;
  Set<String>? _listed;
  final _timers = <Timer>{};

  /// Sweeps whenever an entry with a copy leaves the list, once its Undo has
  /// had its time; and once now, for what left while Yoin wasn't running.
  void watch({Duration delay = const Duration(milliseconds: graceMs + 1000)}) {
    unawaited(sweep());
    _watch ??= _repository.changes.listen((_) {
      final now = _repository.listedOriginals.keys.toSet();
      final before = _listed;
      _listed = now;
      if (before != null && before.difference(now).isEmpty) return;
      late final Timer timer;
      timer = Timer(delay, () {
        _timers.remove(timer);
        unawaited(sweep());
      });
      _timers.add(timer);
    });
  }

  void dispose() {
    unawaited(_watch?.cancel());
    for (final t in _timers) {
      t.cancel();
    }
  }
}
