/// What the Inbox needs from the platform besides the share target
/// ([OpenInHost.sharedFiles]): the "+" sheet's album barcode.
///
/// HarmonyOS: `yoin/inbox` (ohos/entry/src/main/ets/yoin/inbox/InboxPlugin.ets):
/// Scan Kit's default scanning page (`scanBarcode.startScanForResult`, EAN /
/// UPC only, no camera permission of Yoin's). Elsewhere (Windows, tests):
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

abstract interface class InboxHost {
  /// Whether a camera scanner may be offered at all (a device without one gets typed digits).
  bool get canScan;

  Future<BarcodeScan> scanBarcode();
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
}

/// No scanner (Windows, tests).
final class NoInboxHost implements InboxHost {
  const NoInboxHost();

  @override
  bool get canScan => false;

  @override
  Future<BarcodeScan> scanBarcode() async => const BarcodeScanUnavailable();
}

/// main() puts the channel host in on HarmonyOS; everywhere else there is none.
final inboxHostProvider = Provider<InboxHost>((ref) => const NoInboxHost());
