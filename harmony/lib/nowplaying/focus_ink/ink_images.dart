// The ink's textures. Every image the ink makes is counted, so a leak shows in a test, and disposed by its owner at
// once (a full window's image is 26 MB on a 3120 x 2080 screen).
import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';

/// An image the ink made and owns. [dispose] may be called twice.
class InkImage {
  InkImage(this.image) {
    _live++;
  }

  /// Images made and not yet disposed, over the whole process (the paper's tiles aside).
  @visibleForTesting
  static int get live => _live;
  static int _live = 0;

  final ui.Image image;
  bool _disposed = false;

  ui.Size get size => ui.Size(image.width.toDouble(), image.height.toDouble());

  void dispose() {
    if (_disposed) return;
    _disposed = true;
    _live--;
    image.dispose();
  }
}

/// What [draw] paints, as a texture of [width] x [height] px, on the GPU: nobody waits for it.
InkImage inkShoot(int width, int height, void Function(ui.Canvas canvas) draw) {
  final recorder = ui.PictureRecorder();
  draw(ui.Canvas(recorder, ui.Rect.fromLTWH(0, 0, width.toDouble(), height.toDouble())));
  final picture = recorder.endRecording();
  try {
    return InkImage(picture.toImageSync(width, height));
  } finally {
    picture.dispose();
  }
}

/// An image from raw RGBA bytes.
Future<ui.Image> inkImageOf(Uint8List rgba, int width, int height) {
  final done = Completer<ui.Image>();
  ui.decodeImageFromPixels(rgba, width, height, ui.PixelFormat.rgba8888, done.complete);
  return done.future;
}

/// One cover as the passes read it. The images stay the caller's: it keeps them while a frame names them (the old
/// cover's through a track change) and disposes them.
@immutable
class InkCoverTextures {
  const InkCoverTextures({required this.full, required this.at128, required this.at32, required this.small, required this.band});

  /// The picture; null where there is none (the cover pass then draws nothing).
  final ui.Image? full;

  /// 128 x 128 and 32 x 32 copies that stand in for mipmaps, any white or black bars painted over.
  final ui.Image? at128;
  final ui.Image? at32;

  /// 32 x 32: the cover blurred, and blurred on (the palette's `small` and `band`): the pool's spilled edge colours.
  final ui.Image small;
  final ui.Image band;

  @override
  bool operator ==(Object other) =>
      other is InkCoverTextures &&
      identical(full, other.full) &&
      identical(at128, other.at128) &&
      identical(at32, other.at32) &&
      identical(small, other.small) &&
      identical(band, other.band);

  @override
  int get hashCode => Object.hash(full, at128, at32, small, band);
}
