/// What the Inbox needs from the platform besides the share target
/// ([OpenInHost.sharedFiles]): the "+" sheet's album barcode, and the
/// pictures of YOI-97 (picked from the photos, their text read, their lines
/// split into words).
///
/// HarmonyOS: `yoin/inbox` (ohos/entry/src/main/ets/yoin/inbox/InboxPlugin.ets):
/// Scan Kit's default scanning page (`scanBarcode.startScanForResult`, EAN /
/// UPC only, no camera permission of Yoin's); the system photo picker
/// (PhotoViewPicker, no media permission) with each picture copied in by
/// InboxImageIntake.ets; Core Vision Kit's on-device text recognition; and
/// Natural Language Kit's word segmentation. Elsewhere (Windows, tests):
/// [NoInboxHost], and the sheet takes typed digits.
library;

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// What a scan gave.
sealed class BarcodeScan {
  const BarcodeScan();
}

final class BarcodeScanned extends BarcodeScan {
  const BarcodeScanned(this.code);
  final String code;
}

/// The user backed out of the scanner.
final class BarcodeScanCancelled extends BarcodeScan {
  const BarcodeScanCancelled();
}

/// No scanner on this device (or it failed): the sheet asks for the digits instead.
final class BarcodeScanUnavailable extends BarcodeScan {
  const BarcodeScanUnavailable();
}

/// The device can't read text in pictures (no text recognition here), or the read failed.
final class InboxTextUnreadable implements Exception {
  const InboxTextUnreadable(this.code);
  final String code;

  @override
  String toString() => 'InboxTextUnreadable($code)';
}

abstract interface class InboxHost {
  /// Whether a camera scanner may be offered at all (a device without one gets typed digits).
  bool get canScan;

  Future<BarcodeScan> scanBarcode();

  /// Whether pictures can be picked from the device's photos here.
  bool get canPickImages;

  /// The photo picker, up to [max] pictures; each one picked is copied in
  /// (`{status, name, path, hash, mime, width, height, size}`, as a shared
  /// picture's). Empty when the listener backed out or there is no picker.
  Future<List<Map<Object?, Object?>>> pickImages({int max = 10});

  /// The text of the kept picture at [path], one map per line `{text, left,
  /// top, right, bottom}` in its pixels. Throws [InboxTextUnreadable].
  Future<List<Map<Object?, Object?>>> readText(String path);

  /// Each of [lines] split into words where the device can; a line it can't is left out.
  Future<Map<String, List<String>>> segmentWords(List<String> lines);
}

final class ChannelInboxHost implements InboxHost {
  const ChannelInboxHost({MethodChannel channel = const MethodChannel('yoin/inbox')}) : _channel = channel;

  final MethodChannel _channel;

  @override
  bool get canScan => true;

  @override
  Future<BarcodeScan> scanBarcode() async {
    try {
      final code = await _channel.invokeMethod<String>('scanBarcode');
      return code == null || code.trim().isEmpty ? const BarcodeScanCancelled() : BarcodeScanned(code.trim());
    } on PlatformException {
      return const BarcodeScanUnavailable();
    } on MissingPluginException {
      return const BarcodeScanUnavailable();
    }
  }

  @override
  bool get canPickImages => true;

  @override
  Future<List<Map<Object?, Object?>>> pickImages({int max = 10}) async {
    try {
      final picked = await _channel.invokeMethod<List<Object?>>('pickImages', {'max': max});
      return [for (final p in picked ?? const <Object?>[]) if (p is Map) p];
    } on PlatformException {
      return const [];
    } on MissingPluginException {
      return const [];
    }
  }

  @override
  Future<List<Map<Object?, Object?>>> readText(String path) async {
    try {
      final lines = await _channel.invokeMethod<List<Object?>>('readText', {'path': path});
      return [for (final l in lines ?? const <Object?>[]) if (l is Map) l];
    } on PlatformException catch (e) {
      throw InboxTextUnreadable(e.code);
    } on MissingPluginException {
      throw const InboxTextUnreadable('unsupported');
    }
  }

  @override
  Future<Map<String, List<String>>> segmentWords(List<String> lines) async {
    if (lines.isEmpty) return const {};
    try {
      final words = await _channel.invokeMethod<Map<Object?, Object?>>('segmentWords', {'lines': lines});
      return {
        for (final MapEntry(:key, :value) in (words ?? const {}).entries)
          if (key is String && value is List) key: [for (final w in value) if (w is String) w],
      };
    } on PlatformException {
      return const {};
    } on MissingPluginException {
      return const {};
    }
  }
}

/// No scanner (Windows, tests).
final class NoInboxHost implements InboxHost {
  const NoInboxHost();

  @override
  bool get canScan => false;

  @override
  Future<BarcodeScan> scanBarcode() async => const BarcodeScanUnavailable();

  @override
  bool get canPickImages => false;

  @override
  Future<List<Map<Object?, Object?>>> pickImages({int max = 10}) async => const [];

  @override
  Future<List<Map<Object?, Object?>>> readText(String path) async => throw const InboxTextUnreadable('unsupported');

  @override
  Future<Map<String, List<String>>> segmentWords(List<String> lines) async => const {};
}

/// main() puts the channel host in on HarmonyOS; everywhere else there is none.
final inboxHostProvider = Provider<InboxHost>((ref) => const NoInboxHost());
