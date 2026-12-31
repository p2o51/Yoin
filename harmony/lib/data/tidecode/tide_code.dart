/// 潮汐码 (tide code), YOI-146: a strip of dots that carries a 40-bit ID (Android :shared TideCode.kt, which
/// HarmonyOS can't call; docs/tidecode-prototype.md). Keep the two alike: a card shared from one is read by the
/// other.
///
/// Two formats ([TideFormat]); the reader takes both:
///  - **v2** (what cards print): the Yoin mark ([TideMark]) is the anchor and the 75 slots flow out of its right fin.
///    Its design box is [TideCode.v2Width] × [TideCode.height], the mark's box first.
///  - **v1** (the first prototype, kept readable): two rings on the right and a lead dot on the left.
///
/// Every slot is binary (dot or no dot). Reed–Solomon RS(15, 8) over GF(32), one 5-bit symbol per 5 neighbouring
/// slots, with parity held back as a check, so a damaged code fails instead of reading as another ID.
///
/// All coordinates are design units ([TideCode.height] = 44); the card scales them. v2's slots are v1's shifted
/// right by [TideCode.v2Shift].
library;

import 'package:flutter/foundation.dart';

import 'tide_reader.dart';
import 'tide_rs.dart';

abstract final class TideCode {
  static const double height = 44;
  static const double width = 196;
  static const int idBits = 40;
  static const int maxId = (1 << idBits) - 1;

  static const double dotDiameter = 6.2;

  /// v1's lead dot: always printed, the third locator point.
  static const double anchorX = 5;
  static const double anchorY = 22;
  static const double anchorDiameter = 8.5;

  /// v1's two locator rings (◎): outer diameter, ring stroke, centre dot.
  static const double ringUpperX = 175.5;
  static const double ringUpperY = 12.5;
  static const double ringLowerX = 186.5;
  static const double ringLowerY = 31.5;
  static const double ringOuterDiameter = 17;
  static const double ringStroke = 3;
  static const double ringDotDiameter = 3;

  /// The 75 slot centres (x, y), sorted by x; slots 5s..5s+4 hold RS symbol s.
  static final Float64List _slots = Float64List.fromList(const [
    21.3, 14.2, 21.3, 30.4, 26.1, 22.3, 30.9, 14.3, 30.9, 29.9, //
    35.7, 6.2, 35.7, 21.7, 35.7, 37.5, 40.5, 13.6, 40.5, 29.1, //
    45.3, 5.5, 45.3, 20.8, 45.3, 37.3, 50.1, 12.5, 50.1, 28.8, //
    54.9, 4.4, 54.9, 20.6, 54.9, 38.1, 59.7, 12.4, 59.7, 29.7, //
    64.5, 4.1, 64.5, 21.4, 64.5, 39.2, 69.3, 13.1, 69.3, 30.9, //
    74.1, 4.8, 74.1, 22.6, 74.1, 39.9, 78.9, 14.3, 78.9, 31.7, //
    83.7, 5.9, 83.7, 23.4, 83.7, 39.6, 88.5, 15.2, 88.5, 31.5, //
    93.3, 6.9, 93.3, 23.3, 93.3, 38.5, 98.1, 15.2, 98.1, 30.5, //
    102.9, 7.0, 102.9, 22.4, 102.9, 37.4, 107.7, 14.3, 107.7, 29.3, //
    112.5, 6.3, 112.5, 21.2, 112.5, 36.9, 117.3, 13.2, 117.3, 28.7, //
    122.1, 5.1, 122.1, 20.5, 122.1, 37.3, 126.9, 12.4, 126.9, 29.0, //
    131.7, 4.2, 131.7, 20.8, 131.7, 38.4, 136.5, 12.5, 136.5, 30.1, //
    141.3, 4.2, 141.3, 21.8, 141.3, 39.5, 146.1, 13.4, 146.1, 31.2, //
    150.9, 5.1, 150.9, 22.9, 150.9, 39.9, 155.7, 14.6, 155.7, 31.7, //
    160.5, 6.3, 160.5, 23.5, 160.5, 39.3, 165.3, 31.2, 170.1, 38.2, //
  ]);

  static const int slotCount = 75;

  /// v2: the mark's box, first in the code, centred on its height. 1.2 × [height], so the drawing, 0.79 of its box
  /// tall, is as tall as the dots beside it; only the box's paper reaches past the code's top and bottom.
  static const double markSize = 52.8;

  /// v2: the mark's box's top: [markSize] centred on [height].
  static const double markTop = (height - markSize) / 2;

  /// v2: a slot's x is v1's plus this (the mark's box, then ~2 dp to the first dots).
  static const double v2Shift = 38.2;

  /// v2: the code's width, the mark's box to the last slot's edge.
  static const double v2Width = 211.7;

  /// v1: XORed over the slot bits so any ID prints about half its slots.
  static const String _mask = '010100101110110001110010111000110001000101100110101110010011110010001110011';

  /// v2's mask: 6 symbols from every codeword under v1's, so one format never reads as the other
  /// (scripts/tidecode/pick_mask_v2.py).
  static const String _maskV2 = '111110100100010001010001100110110110010010111000010011000011111100011010111';

  static String _maskOf(TideFormat format) => format == TideFormat.v2 ? _maskV2 : _mask;

  static double slotX(int i) => _slots[2 * i];
  static double slotY(int i) => _slots[2 * i + 1];

  /// What to print for [id], geometry only, in design units: v2's dots after the mark's box ([TideCodeLayout.mark]:
  /// the card draws [TideMark] there), or v1's lead dot, dots and rings.
  static TideCodeLayout encode(int id, [TideFormat format = TideFormat.v2]) {
    final bits = slotBits(id, format);
    final shift = format == TideFormat.v2 ? v2Shift : 0.0;
    final dots = [
      if (format == TideFormat.v1) const TideDot(anchorX, anchorY, anchorDiameter),
      for (var i = 0; i < slotCount; i++)
        if (bits[i]) TideDot(slotX(i) + shift, slotY(i), dotDiameter),
    ];
    if (format == TideFormat.v2) {
      return TideCodeLayout(v2Width, height, dots, const [], const TideMarkBox(0, markTop, markSize));
    }
    return TideCodeLayout(width, height, dots, const [
      TideRing(ringUpperX, ringUpperY, ringOuterDiameter, ringStroke, ringDotDiameter),
      TideRing(ringLowerX, ringLowerY, ringOuterDiameter, ringStroke, ringDotDiameter),
    ]);
  }

  /// Which of the 75 slots print a dot for [id].
  static List<bool> slotBits(int id, [TideFormat format = TideFormat.v2]) {
    if (id < 0 || id > maxId) throw RangeError.range(id, 0, maxId, 'id', 'a tide code ID is $idBits bits');
    return symbolsToBits(TideRs.encode([for (var k = 0; k < TideRs.k; k++) (id >> (35 - 5 * k)) & 31]), format);
  }

  static List<bool> symbolsToBits(List<int> codeword, TideFormat format) {
    final m = _maskOf(format);
    return List.generate(slotCount, (i) => ((codeword[i ~/ 5] >> (4 - i % 5)) & 1 == 1) != (m[i] == '1'));
  }

  static List<int> bitsToSymbols(List<bool> bits, TideFormat format) {
    final m = _maskOf(format);
    return List.generate(TideRs.n, (s) {
      var v = 0;
      for (var i = 5 * s; i < 5 * s + 5; i++) {
        v = (v << 1) | (bits[i] != (m[i] == '1') ? 1 : 0);
      }
      return v;
    });
  }

  static int idOf(List<int> codeword) {
    var id = 0;
    for (var k = 0; k < TideRs.k; k++) {
      id = (id << 5) | codeword[TideRs.parity + k];
    }
    return id;
  }

  /// Reads a code, v2 or v1, from a greyscale still image (any polarity, any position, the code tilted up to ±45°);
  /// null when none reads cleanly. Hundreds of milliseconds on a full picture: off the UI isolate.
  static TideCodeReading? decode(TideGray image) => TideReader(image).read();
}

/// The code's format: what the reader found, and what [TideCode.encode] draws.
enum TideFormat {
  /// The first prototype: rings and a lead dot, after the "Yoin" wordmark. Only read, no longer printed.
  v1,

  /// The Yoin mark is the anchor: what cards print.
  v2,
}

/// Where the mark goes in a v2 code: its box's top-left and side, design units.
@immutable
final class TideMarkBox {
  const TideMarkBox(this.x, this.y, this.size);
  final double x;
  final double y;
  final double size;
}

/// A filled dot, design units.
@immutable
final class TideDot {
  const TideDot(this.x, this.y, this.diameter);
  final double x;
  final double y;
  final double diameter;
}

/// A locator ring: an outer ring of [stroke] width with a centre dot.
@immutable
final class TideRing {
  const TideRing(this.x, this.y, this.outerDiameter, this.stroke, this.dotDiameter);
  final double x;
  final double y;
  final double outerDiameter;
  final double stroke;
  final double dotDiameter;
}

@immutable
final class TideCodeLayout {
  const TideCodeLayout(this.width, this.height, this.dots, this.rings, [this.mark]);
  final double width;
  final double height;
  final List<TideDot> dots;
  final List<TideRing> rings;
  final TideMarkBox? mark;
}

/// A code that read cleanly: the [id], whether the ink was lighter than the card ([lightInk]), how many symbols RS
/// corrected / filled in, where the code's corners are in the image (x, y pairs: top-left, top-right, bottom-right,
/// bottom-left of its design box) and its [format].
@immutable
final class TideCodeReading {
  const TideCodeReading({
    required this.id,
    required this.lightInk,
    required this.correctedSymbols,
    required this.erasedSymbols,
    required this.corners,
    required this.format,
  });

  final int id;
  final bool lightInk;
  final int correctedSymbols;
  final int erasedSymbols;
  final List<double> corners;
  final TideFormat format;
}

/// An 8-bit greyscale image, row-major (0 = black).
final class TideGray {
  TideGray(this.width, this.height, this.luma) {
    if (width <= 0 || height <= 0 || luma.length != width * height) throw ArgumentError('not a $width × $height image');
  }

  final int width;
  final int height;
  final Uint8List luma;
}
