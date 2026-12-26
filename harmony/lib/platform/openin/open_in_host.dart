/// What Open in Yoin needs from the platform (docs/open-in-yoin.md):
/// - text shared to Yoin from the system share sheet ([shared]);
/// - what the clipboard says without being read ([probe]): its change count
///   and whether it holds a URL;
/// - the system Paste button over the Paste card ([showPaste] / [hidePaste]),
///   whose tap reads the clipboard once ([pasted]);
/// - the Inbox drop area's own Paste button ([showInboxPaste] /
///   [hideInboxPaste]), whose tap reads pictures or text ([inboxPasted]).
///
/// HarmonyOS: `yoin/open_in` (ohos/entry/src/main/ets/yoin/openin/
/// OpenInPlugin.ets): Share Kit's `systemShare.getSharedData` in onCreate /
/// onNewWant, `pasteboard.getChangeCount` / `detectPatterns` (no permission),
/// and the PasteButton security control drawn by the Index page (no
/// READ_PASTEBOARD; owner 2026-12-03). Elsewhere (Windows, tests): [NoOpenInHost].
library;

import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Audio files shared to Yoin (Inbox phase 2), already copied into the app's
/// Inbox folder by the ArkTS side: one map per file ({name, mime, path, size,
/// title, artist, album, durationMs, coverPath, tooLarge}), and the bundle
/// name of the app that shared them when the system says.
final class SharedFiles {
  const SharedFiles(this.files, {this.appBundle});

  final List<Map<Object?, Object?>> files;
  final String? appBundle;
}

/// What the Inbox drop area's Paste button read (YOI-97): pictures already
/// copied in by the ArkTS side (one intake map each, as a share's), else the
/// text, else nothing ([denied] when the tap wasn't granted).
final class InboxPaste {
  const InboxPaste({this.images = const [], this.text = '', this.denied = false});

  final List<Map<Object?, Object?>> images;
  final String text;
  final bool denied;

  static InboxPaste fromArguments(Object? args) {
    if (args is! Map) return const InboxPaste();
    return InboxPaste(
      images: [
        for (final f in (args['images'] as List?) ?? const [])
          if (f is Map) f.cast<Object?, Object?>(),
      ],
      text: args['text'] is String ? args['text'] as String : '',
      denied: args['denied'] == true,
    );
  }
}

/// The drop area's 粘贴 as its slot draws it, for the platform's button to
/// stand in the same size (its own defaults are bigger, so the key grew as it
/// came up). Logical pixels, the text's own scaling already in [fontSize].
final class InboxPasteLook {
  const InboxPasteLook({
    required this.fontSize,
    required this.fontWeight,
    required this.iconSize,
    required this.gap,
    required this.padding,
  });

  final double fontSize;
  final int fontWeight;
  final double iconSize;

  /// Between the icon and the text.
  final double gap;

  /// Each side.
  final double padding;

  @override
  bool operator ==(Object other) =>
      other is InboxPasteLook &&
      other.fontSize == fontSize &&
      other.fontWeight == fontWeight &&
      other.iconSize == iconSize &&
      other.gap == gap &&
      other.padding == padding;

  @override
  int get hashCode => Object.hash(fontSize, fontWeight, iconSize, gap, padding);
}

/// The clipboard as far as it can be known without reading it.
final class ClipboardProbe {
  const ClipboardProbe({required this.changeCount, required this.hasUrl});

  /// Bumped by every copy; -1 when unknown.
  final int changeCount;
  final bool hasUrl;
}

abstract interface class OpenInHost {
  /// Whether this platform has the Paste button at all.
  bool get supportsPaste;

  /// Text shared to Yoin, once each (a cold start's waits until [ready]).
  Stream<String> get shared;

  /// Audio files shared to Yoin, once each (a cold start's wait until [ready]).
  Stream<SharedFiles> get sharedFiles;

  /// The Paste button's text, empty when the clipboard held none (or the tap wasn't granted).
  Stream<String> get pasted;

  /// What the Inbox drop area's Paste button read, once each.
  Stream<InboxPaste> get inboxPasted;

  /// Dart listens: a share that started the app comes now.
  Future<void> ready();

  Future<ClipboardProbe?> probe();

  /// The Paste button at [rect] (logical pixels: vp on HarmonyOS), in [background] / [foreground].
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground});

  Future<void> hidePaste();

  /// The Inbox drop area's own Paste button at [rect] (YOI-97), beside the card's, drawn as [look].
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  });

  Future<void> hideInboxPaste();
}

const _openInChannel = MethodChannel('yoin/open_in');

/// HarmonyOS: the ArkTS side in OpenInPlugin.ets.
final class ChannelOpenInHost implements OpenInHost {
  ChannelOpenInHost({MethodChannel channel = _openInChannel}) : _channel = channel {
    _channel.setMethodCallHandler(_onCall);
  }

  final MethodChannel _channel;
  final _shared = StreamController<String>.broadcast();
  final _sharedFiles = StreamController<SharedFiles>.broadcast();
  final _pasted = StreamController<String>.broadcast();
  final _inboxPasted = StreamController<InboxPaste>.broadcast();

  Future<Object?> _onCall(MethodCall call) async {
    if (call.method == 'inboxPasted') {
      _inboxPasted.add(InboxPaste.fromArguments(call.arguments));
      return null;
    }
    if (call.method == 'sharedFiles') {
      final args = call.arguments;
      if (args is Map) {
        final files = [
          for (final f in (args['files'] as List?) ?? const [])
            if (f is Map) f.cast<Object?, Object?>(),
        ];
        final app = args['app'];
        if (files.isNotEmpty) {
          _sharedFiles.add(SharedFiles(files, appBundle: app is String && app.isNotEmpty ? app : null));
        }
      }
      return null;
    }
    final text = call.arguments is String ? call.arguments as String : '';
    switch (call.method) {
      case 'shared':
        if (text.trim().isNotEmpty) _shared.add(text);
      case 'pasted':
        _pasted.add(text);
    }
    return null;
  }

  @override
  bool get supportsPaste => true;

  @override
  Stream<String> get shared => _shared.stream;

  @override
  Stream<SharedFiles> get sharedFiles => _sharedFiles.stream;

  @override
  Stream<String> get pasted => _pasted.stream;

  @override
  Stream<InboxPaste> get inboxPasted => _inboxPasted.stream;

  @override
  Future<void> ready() => _invoke('ready');

  @override
  Future<ClipboardProbe?> probe() async {
    try {
      final answer = await _channel.invokeMapMethod<String, Object?>('probe');
      if (answer == null) return null;
      return ClipboardProbe(changeCount: (answer['changeCount'] as num?)?.toInt() ?? -1, hasUrl: answer['url'] == true);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  @override
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground}) => _invoke('showPaste', {
    'x': rect.left,
    'y': rect.top,
    'height': rect.height,
    'background': background.toARGB32(),
    'foreground': foreground.toARGB32(),
  });

  @override
  Future<void> hidePaste() => _invoke('hidePaste');

  @override
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  }) => _invoke('showInboxPaste', {
    'fontSize': look.fontSize,
    'fontWeight': look.fontWeight,
    'iconSize': look.iconSize,
    'gap': look.gap,
    'padding': look.padding,
    'x': rect.left,
    'y': rect.top,
    'height': rect.height,
    'background': background.toARGB32(),
    'foreground': foreground.toARGB32(),
  });

  @override
  Future<void> hideInboxPaste() => _invoke('hideInboxPaste');

  Future<void> _invoke(String method, [Object? arguments]) async {
    try {
      await _channel.invokeMethod<void>(method, arguments);
    } on PlatformException {
      // Nothing to do: the card keeps its ✕.
    } on MissingPluginException {
      // Not on HarmonyOS.
    }
  }
}

/// No share target, no clipboard (Windows, tests).
final class NoOpenInHost implements OpenInHost {
  const NoOpenInHost();

  @override
  bool get supportsPaste => false;

  @override
  Stream<String> get shared => const Stream.empty();

  @override
  Stream<SharedFiles> get sharedFiles => const Stream.empty();

  @override
  Stream<String> get pasted => const Stream.empty();

  @override
  Future<void> ready() async {}

  @override
  Future<ClipboardProbe?> probe() async => null;

  @override
  Future<void> showPaste(Rect rect, {required Color background, required Color foreground}) async {}

  @override
  Future<void> hidePaste() async {}

  @override
  Stream<InboxPaste> get inboxPasted => const Stream.empty();

  @override
  Future<void> showInboxPaste(
    Rect rect, {
    required Color background,
    required Color foreground,
    required InboxPasteLook look,
  }) async {}

  @override
  Future<void> hideInboxPaste() async {}
}

/// main() puts the channel host in on HarmonyOS; everywhere else there is none.
final openInHostProvider = Provider<OpenInHost>((ref) => const NoOpenInHost());
