/// What a tide code says (Android :shared TideCodeContent.kt, YOI-246; docs/tidecode-prototype.md "What the ID
/// means"): a song or an album, by its public number in Apple Music's catalogue. No server is asked what a code
/// stands for. Golden: shared/src/commonTest/resources/golden/tide-code-content.json.
library;

import 'package:flutter/foundation.dart';

import 'tide_code.dart';

/// What a tide code can open. [tag]: its five bits, printed on cards already shared and so never changed or used again.
enum TideCodeKind {
  song(1),
  album(2);

  const TideCodeKind(this.tag);
  final int tag;
}

/// The 40 bits, highest first: 5 for the kind ([TideCodeKind.tag]), 35 for the number. The kinds 0 and 3–31 are
/// reserved, and no item has the number 0: a code that says either is none Yoin knows, which also turns away 15 of
/// 16 misreads.
@immutable
final class TideCodeContent {
  TideCodeContent(this.kind, this.number) {
    if (number < 1 || number > maxNumber) throw RangeError.range(number, 1, maxNumber, 'number');
  }

  /// Numbers take 33 bits today (6817316271).
  static const int numberBits = 35;
  static const int maxNumber = (1 << numberBits) - 1;

  final TideCodeKind kind;
  final int number;

  /// What [TideCode.encode] prints.
  int get id => (kind.tag << numberBits) | number;

  /// What the code [id] says; null for none this Yoin knows.
  static TideCodeContent? read(int id) {
    if (id < 0 || id > TideCode.maxId) return null;
    final tag = id >> numberBits;
    final number = id & maxNumber;
    if (number == 0) return null;
    for (final kind in TideCodeKind.values) {
      if (kind.tag == tag) return TideCodeContent(kind, number);
    }
    return null;
  }

  static final _digits = RegExp(r'^[0-9]+$');

  /// [number] as Apple Music writes it; null when it is no catalogue number (a library ID, a playlist).
  static TideCodeContent? of(TideCodeKind kind, String number) {
    if (!_digits.hasMatch(number)) return null;
    final value = int.tryParse(number);
    return value == null || value < 1 || value > maxNumber ? null : TideCodeContent(kind, value);
  }

  @override
  bool operator ==(Object other) => other is TideCodeContent && other.kind == kind && other.number == number;

  @override
  int get hashCode => Object.hash(kind, number);

  @override
  String toString() => 'TideCodeContent(${kind.name} $number)';
}
