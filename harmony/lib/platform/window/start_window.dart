import 'package:flutter/services.dart';

/// The system's start window (HarmonyOS: the launch mark on the page colour). The app says when what it drew stands
/// in for it, so nothing shows between the two.
abstract interface class StartWindowHost {
  /// Flutter's own copy is on screen, the window in its final form: the start window may go.
  Future<void> release();
}

/// `yoin/window`'s `releaseStartWindow` (ArkTS `YoinStartWindow`).
final class ChannelStartWindowHost implements StartWindowHost {
  const ChannelStartWindowHost([this._channel = const MethodChannel('yoin/window')]);

  final MethodChannel _channel;

  @override
  Future<void> release() async {
    try {
      await _channel.invokeMethod<void>('releaseStartWindow');
    } on MissingPluginException {
      // No such window here.
    } on PlatformException {
      // The system takes it away by itself.
    }
  }
}

/// Hosts without one (the Windows build, tests).
final class NoStartWindowHost implements StartWindowHost {
  const NoStartWindowHost();

  @override
  Future<void> release() async {}
}
