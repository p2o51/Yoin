/// The tide code in a still picture (Android data/inbox/image/InboxPictureCodes.kt's TideCodeReader, YOI-246), read on
/// the device: any place in it, codes from 14 px tall.
library;

import 'dart:async';
import 'dart:isolate';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';

import 'tide_code.dart';
import 'tide_code_content.dart';

abstract final class TidePictures {
  /// The picture is halved until its long side is under twice this, as on Android.
  static const int maxSide = 1600;

  /// What the picture at [path] says; null when it holds no code Yoin knows, or can't be opened.
  static Future<TideCodeContent?> read(String path) async {
    try {
      final reading = await readingOf(path);
      return reading == null ? null : TideCodeContent.read(reading.id);
    } catch (e) {
      debugPrint('tide code: picture not read (${e.runtimeType})');
      return null;
    }
  }

  @visibleForTesting
  static Future<TideCodeReading?> readingOf(String path) async {
    final (:rgba, :width, :height, :fold) = await _decode(path);
    final pixels = TransferableTypedData.fromList([rgba]);
    // It goes over the whole picture at several sizes: seconds of work on a slow phone.
    return Isolate.run(
      () => TideCode.decode(grayOf(pixels.materialize().asUint8List(), width, height, fold: fold)),
      debugName: 'tide code',
    );
  }

  static Future<({Uint8List rgba, int width, int height, int fold})> _decode(String path) async {
    final buffer = await ui.ImmutableBuffer.fromFilePath(path);
    final descriptor = await ui.ImageDescriptor.encoded(buffer);
    try {
      var sample = 1;
      while (math.max(descriptor.width, descriptor.height) ~/ (sample * 2) >= maxSide) {
        sample *= 2;
      }
      // The codec halves once, a mean of four pixels; further it would skip some, so the rest is folded in [grayOf].
      final codec = await descriptor.instantiateCodec(
        targetWidth: sample == 1 ? null : math.max(1, descriptor.width ~/ 2),
        targetHeight: sample == 1 ? null : math.max(1, descriptor.height ~/ 2),
      );
      try {
        final image = (await codec.getNextFrame()).image;
        try {
          final data = (await image.toByteData(format: ui.ImageByteFormat.rawStraightRgba))!;
          return (
            rgba: data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes),
            width: image.width,
            height: image.height,
            fold: math.max(1, sample ~/ 2),
          );
        } finally {
          image.dispose();
        }
      } finally {
        codec.dispose();
      }
    } finally {
      descriptor.dispose();
      buffer.dispose();
    }
  }

  /// [rgba]'s luma, each [fold] × [fold] pixels their mean.
  static TideGray grayOf(Uint8List rgba, int width, int height, {int fold = 1}) {
    final w = width ~/ fold;
    final h = height ~/ fold;
    final out = Uint8List(w * h);
    for (var y = 0; y < h; y++) {
      for (var x = 0; x < w; x++) {
        var sum = 0;
        for (var dy = 0; dy < fold; dy++) {
          var at = ((y * fold + dy) * width + x * fold) * 4;
          for (var dx = 0; dx < fold; dx++, at += 4) {
            sum += (rgba[at] * 299 + rgba[at + 1] * 587 + rgba[at + 2] * 114) ~/ 1000;
          }
        }
        out[y * w + x] = sum ~/ (fold * fold);
      }
    }
    return TideGray(w, h, out);
  }
}
