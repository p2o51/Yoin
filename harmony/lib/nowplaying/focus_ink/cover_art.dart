/// One song's cover, made ready for Focus (Android FocusInkStage.kt loadTrackArt): its picture and the small copies
/// the shaders blur with, and the colours, bars and cut read off it once.
library;

import 'dart:async';
import 'dart:collection';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/cache/cover_cache.dart';
import '../../ui/component/artwork_image.dart';
import 'cover_cut.dart';
import 'cover_ink.dart';
import 'cover_matte.dart';
import 'ink_color.dart';

/// Everything about a cover that isn't a picture. Computed on another isolate by [readFocusCover].
@immutable
final class FocusCoverReading {
  const FocusCoverReading({
    required this.palette,
    required this.stillLight,
    required this.stillDark,
    required this.topLuminance,
    required this.matte,
    required this.subjects,
    required this.cut,
  });

  /// The live pool's colours, and which way their paper goes ([FocusInkPalette.dark]).
  final FocusInkPalette palette;

  /// The colours of the still picture drawn without a shader, by the app's theme.
  final FocusInkPalette stillLight;
  final FocusInkPalette stillDark;

  /// Mean relative luminance of what stands under the status bar.
  final double topLuminance;

  /// The white or black bars it is printed with: the stage shows, and reads, the picture inside them.
  final FocusCoverMatte matte;
  final FocusCoverSubjects subjects;

  /// Where a side edge that dissolves stands on wide layouts (see [focusWideCoverCut]).
  final FocusCoverCut cut;
}

/// A cover ready for the stage. Immutable, and owned by whoever was handed it: call [dispose] once, when neither the
/// stage nor a frame being built draws it any more. A [clone] is owned and disposed on its own; the textures behind
/// them are freed with the last one.
final class FocusCoverArt {
  FocusCoverArt._(this.coverKey, this.reading, this.cover, this.cover128, this.cover32, this.small, this.band);

  /// The artwork itself, whatever size or signature its url had: songs of one album share it. Empty for no cover.
  /// Seeds the cover's edge shape.
  final String coverKey;
  final FocusCoverReading reading;

  /// The picture as decoded, bars and all; null when the song has none, or it couldn't be loaded.
  final ui.Image? cover;

  /// The picture at 128×128 and 32×32, its bars painted over: the shaders' stand-ins for mip levels.
  final ui.Image? cover128;
  final ui.Image? cover32;

  /// 32×32: the cover blurred, and blurred on (what the pool takes the cover's running colours from).
  final ui.Image small;
  final ui.Image band;

  FocusInkPalette get palette => reading.palette;
  FocusCoverMatte get matte => reading.matte;
  FocusCoverCut get cut => reading.cut;
  bool get hasCover => cover != null;

  bool _disposed = false;
  bool get debugDisposed => _disposed;

  FocusCoverArt clone() {
    assert(!_disposed);
    return FocusCoverArt._(
      coverKey,
      reading,
      cover?.clone(),
      cover128?.clone(),
      cover32?.clone(),
      small.clone(),
      band.clone(),
    );
  }

  void dispose() {
    if (_disposed) return;
    _disposed = true;
    for (final image in [cover, cover128, cover32, small, band]) {
      image?.dispose();
    }
  }
}

/// How wide Focus decodes a cover (px) in a window [widthDp] wide.
int focusCoverDecodeWidth(double widthDp, double devicePixelRatio) =>
    (widthDp * devicePixelRatio).round().clamp(256, 1600);

/// Makes [FocusCoverArt]s: one load per cover at a time however many ask, the last [capacity] kept ready.
final class FocusCoverArtLoader {
  FocusCoverArtLoader({this.capacity = 4, ImageProvider Function(String url, int width)? provider})
    : _provider = provider ?? _artwork;

  /// The song playing, the ones before and after it, and one more.
  final int capacity;
  final ImageProvider Function(String url, int width) _provider;

  final LinkedHashMap<String, FocusCoverArt> _cache = LinkedHashMap();
  final Map<String, _Job> _jobs = {};
  bool _closed = false;

  static ImageProvider _artwork(String url, int width) => artworkImageProvider(url, cacheWidth: width);

  static String _keyOf(String url, int width) => '$width|${coverCacheKey(url)}';

  /// Starts loading [url]'s cover, decoded [width] px wide ([focusCoverDecodeWidth]). No url, or a cover that can't
  /// be had: a plain grey one without a picture (not kept, so the next request tries again).
  FocusCoverArtLoad load(String? url, {required int width}) {
    final key = url == null ? '' : _keyOf(url, width);
    final held = _cache.remove(key);
    if (held != null) {
      _cache[key] = held;
      return FocusCoverArtLoad._ready(held.clone());
    }
    final running = _jobs[key];
    final job = running ?? (_jobs[key] = _Job());
    final load = FocusCoverArtLoad._waiting(this, key, job);
    if (running == null) unawaited(_run(job, key, url, width));
    return load;
  }

  Future<void> _run(_Job job, String key, String? url, int width) async {
    FocusCoverArt? art;
    try {
      art = url == null ? null : await _make(job, url, width);
      if (art == null && job.wanted) art = await _plain(url == null ? '' : artworkCoverOf(url));
    } catch (e) {
      debugPrint('focus cover failed: $e');
      art?.dispose();
      art = null;
    }
    if (identical(_jobs[key], job)) _jobs.remove(key);
    for (final waiter in job.waiters.toList()) {
      waiter._finish(art?.clone());
    }
    job.waiters.clear();
    if (art == null) return;
    if (!art.hasCover || _closed || capacity <= 0) {
      art.dispose();
      return;
    }
    _cache.remove(key)?.dispose();
    _cache[key] = art;
    while (_cache.length > capacity) {
      _cache.remove(_cache.keys.first)!.dispose();
    }
  }

  /// Null: there is no picture, or nobody waits for it any more.
  Future<FocusCoverArt?> _make(_Job job, String url, int width) async {
    final cover = await _decode(_provider(url, width));
    if (cover == null) return null;
    final made = <ui.Image>[cover];
    try {
      // (skipped past while it was being read: the cover that is wanted now goes first)
      if (!job.wanted) return _drop(made);
      final data = await cover.toByteData(format: ui.ImageByteFormat.rawRgba);
      if (data == null || !job.wanted) return _drop(made);
      final read = await compute(readFocusCover, (
        rgba: data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes),
        width: cover.width,
        height: cover.height,
      ), debugLabel: 'focusCover');
      if (!job.wanted) return _drop(made);
      made.add(await _upload(read.copy128, 128));
      made.add(await _upload(read.copy32, 32));
      made.add(await _upload(read.reading.palette.small, 32));
      made.add(await _upload(read.reading.palette.band, 32));
      return FocusCoverArt._(artworkCoverOf(url), read.reading, made[0], made[1], made[2], made[3], made[4]);
    } catch (_) {
      _drop(made);
      rethrow;
    }
  }

  static Null _drop(List<ui.Image> images) {
    for (final image in images) {
      image.dispose();
    }
  }

  static Future<FocusCoverArt> _plain(String coverKey) async {
    final FocusCoverReading reading = _plainReading ?? await compute(_readPlain, null, debugLabel: 'focusCover');
    _plainReading = reading;
    final small = await _upload(reading.palette.small, 32);
    try {
      return FocusCoverArt._(coverKey, reading, null, null, null, small, await _upload(reading.palette.band, 32));
    } catch (_) {
      small.dispose();
      rethrow;
    }
  }

  static FocusCoverReading? _plainReading;

  /// Lets go of the covers kept ready; those handed out stay their owners'.
  void clear() {
    for (final art in _cache.values) {
      art.dispose();
    }
    _cache.clear();
  }

  void dispose() {
    _closed = true;
    clear();
  }
}

/// The app's one loader.
final focusCoverArtLoaderProvider = Provider<FocusCoverArtLoader>((ref) {
  final loader = FocusCoverArtLoader();
  ref.onDispose(loader.dispose);
  return loader;
});

final class _Job {
  final Set<FocusCoverArtLoad> waiters = {};

  bool get wanted => waiters.isNotEmpty;
}

/// One request to a [FocusCoverArtLoader].
final class FocusCoverArtLoad {
  FocusCoverArtLoad._ready(FocusCoverArt art) {
    _finish(art);
  }

  FocusCoverArtLoad._waiting(FocusCoverArtLoader loader, String key, _Job job)
    : _loader = loader,
      _key = key,
      _job = job {
    job.waiters.add(this);
  }

  FocusCoverArtLoader? _loader;
  String? _key;
  _Job? _job;
  final Completer<FocusCoverArt?> _done = Completer();

  /// The art, the caller's to dispose of. Null once cancelled, or if it failed outright.
  Future<FocusCoverArt?> get art => _done.future;

  /// No longer wanted. A load nobody else waits for stops at its next step.
  void cancel() {
    final job = _job;
    if (job == null || _done.isCompleted) return;
    job.waiters.remove(this);
    // The next request for this cover starts afresh: this job may stop anywhere.
    if (!job.wanted && identical(_loader!._jobs[_key], job)) _loader!._jobs.remove(_key);
    _finish(null);
  }

  void _finish(FocusCoverArt? art) {
    _done.complete(art);
    _loader = null;
    _job = null;
  }
}

/// Follows the song: [want] its cover, and [onArt] gets the art of the one wanted last, never one that arrives after
/// the song changed.
///
/// [onArt] owns what it gets. Skipping away and back can hand over the cover already on stage once more: compare
/// [FocusCoverArt.coverKey] and dispose of the spare one.
final class FocusCoverArtFeed {
  FocusCoverArtFeed(this._loader, {required this.onArt, this.retries = _retries});

  /// How long after a cover failed to load it is asked for again, each time.
  final List<Duration> retries;

  final FocusCoverArtLoader _loader;
  final void Function(FocusCoverArt art) onArt;

  FocusCoverArtLoad? _load;
  (String?, int)? _wanted;
  Timer? _again;

  /// Asks for [url]'s cover, [width] px wide; nothing happens while that is the one wanted already. Songs of one
  /// album, whose covers share a url, bring no new art. Never calls [onArt] before it returns.
  void want(String? url, {required int width}) {
    final wanted = (url == null ? null : coverCacheKey(url), width);
    if (wanted == _wanted) return;
    _wanted = wanted;
    _again?.cancel();
    _load?.cancel();
    _ask(url, width, 0);
  }

  /// A cover that can't be had is asked for again: the first time quietly, the song before keeps the stage meanwhile;
  /// after that the plain grey one stands in for it.
  void _ask(String? url, int width, int tried) {
    final load = _load = _loader.load(url, width: width);
    unawaited(
      load.art.then((art) {
        if (!identical(_load, load)) {
          art?.dispose();
          return;
        }
        _load = null;
        final failed = url != null && !(art?.hasCover ?? false);
        if (failed && tried < retries.length) _again = Timer(retries[tried], () => _ask(url, width, tried + 1));
        if (art == null) return;
        if (failed && (tried == 0 && retries.isNotEmpty || tried > 1)) {
          art.dispose();
        } else {
          onArt(art);
        }
      }),
    );
  }

  /// Lets the next [want] ask for the same cover again (it may have failed; Focus is opened anew).
  void forget() {
    _again?.cancel();
    _load?.cancel();
    _load = null;
    _wanted = null;
  }

  void dispose() => forget();

  static const List<Duration> _retries = [
    Duration(seconds: 1),
    Duration(seconds: 3),
    Duration(seconds: 8),
    Duration(seconds: 20),
    Duration(seconds: 60),
  ];
}

/// [provider]'s first frame, the caller's to dispose of; null when it can't be loaded.
Future<ui.Image?> _decode(ImageProvider provider) {
  final done = Completer<ui.Image?>();
  final stream = provider.resolve(ImageConfiguration.empty);
  late final ImageStreamListener listener;
  listener = ImageStreamListener(
    (info, _) {
      if (!done.isCompleted) done.complete(info.image.clone());
      info.dispose();
      stream.removeListener(listener);
    },
    onError: (_, _) {
      if (!done.isCompleted) done.complete(null);
      stream.removeListener(listener);
    },
  );
  stream.addListener(listener);
  return done.future;
}

Future<ui.Image> _upload(Uint32List argb, int size) async {
  final bytes = Uint8List(argb.length * 4);
  for (var i = 0; i < argb.length; i++) {
    final p = argb[i];
    bytes[i * 4] = (p >> 16) & 0xFF;
    bytes[i * 4 + 1] = (p >> 8) & 0xFF;
    bytes[i * 4 + 2] = p & 0xFF;
    bytes[i * 4 + 3] = 0xFF;
  }
  final buffer = await ui.ImmutableBuffer.fromUint8List(bytes);
  final descriptor = ui.ImageDescriptor.raw(buffer, width: size, height: size, pixelFormat: ui.PixelFormat.rgba8888);
  try {
    final codec = await descriptor.instantiateCodec();
    try {
      return (await codec.getNextFrame()).image;
    } finally {
      codec.dispose();
    }
  } finally {
    descriptor.dispose();
    buffer.dispose();
  }
}

FocusCoverReading _readPlain(void _) => _read(FocusInkSource.plain(), FocusCoverMatte.none, FocusCoverSubjects.none);

FocusCoverReading _read(FocusInkSource source, FocusCoverMatte matte, FocusCoverSubjects subjects) {
  final palette = focusCoverInk(source);
  return FocusCoverReading(
    palette: palette,
    stillLight: focusInkPalette(source, dark: false),
    stillDark: focusInkPalette(source, dark: true),
    // (off a letterbox the status bar stands on the paper, not on the picture)
    topLuminance: matte.inset[1] > 0 ? relativeLuminance(palette.paper) : source.topLuminance,
    matte: matte,
    subjects: subjects,
    cut: focusCoverCut(subjects),
  );
}

/// Reads a cover's pixels (rows of RGBA) and makes its small copies (ARGB, 128² and 32²). Heavy: for [compute].
@visibleForTesting
({FocusCoverReading reading, Uint32List copy128, Uint32List copy32}) readFocusCover(
  ({Uint8List rgba, int width, int height}) picture,
) {
  final (:rgba, width: w, height: h) = picture;
  final argb = Uint32List(w * h);
  for (var i = 0, j = 0; i < argb.length; i++, j += 4) {
    argb[i] = 0xFF000000 | (rgba[j] << 16) | (rgba[j + 1] << 8) | rgba[j + 2];
  }
  Uint32List scaled(Uint32List px, int pw, int ph, int to) =>
      bilinearResample(px, pw, ph, 0, 0, pw.toDouble(), ph.toDouble(), to, to);

  final matte = focusCoverMatte(argb, w, h);
  var inside = argb;
  var iw = w;
  var ih = h;
  if (!matte.isNone) {
    final win = matte.window;
    final x = (win[0] * w).round();
    final y = (win[1] * h).round();
    iw = math.min(math.max((win[2] * w).toInt(), 1), w - x);
    ih = math.min(math.max((win[3] * h).toInt(), 1), h - y);
    inside = Uint32List(iw * ih);
    for (var row = 0; row < ih; row++) {
      inside.setRange(row * iw, (row + 1) * iw, argb, (y + row) * w + x);
    }
  }
  final source = FocusInkSource.from(inside, iw, ih) ?? FocusInkSource.plain();
  // The blurred copies keep the cover's own place, its bars painted over: no white in the blur beside them.
  final copy128 = scaled(matte.isNone ? argb : focusMatteFilled(argb, w, h, matte), w, h, 128);
  final copy32 = scaled(scaled(copy128, 128, 128, 64), 64, 64, 32);
  final detail = focusColumnDetail(matte.isNone ? copy128 : scaled(inside, iw, ih, 128), 128, 128);
  return (
    reading: _read(source, matte, FocusCoverSubjects(const [], detail)),
    copy128: copy128,
    copy32: copy32,
  );
}
