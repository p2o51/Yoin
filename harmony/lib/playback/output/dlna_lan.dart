/// Where a renderer may be (shared dlna/DlnaLan.kt). Anyone on the Wi-Fi can
/// answer the search, and a renderer is later handed the stream URL with the
/// server's token in it, so an answer only ever leads to the machine that sent
/// it: the description is on the sender's address (dlna_discovery.dart), its
/// control URLs are on the description's host (dlna_protocol.dart) and that
/// host is on the LAN. Hosts are IP literals, as renderers write them; a name
/// is refused rather than looked up.
library;

import 'dart:io' show InternetAddress;

abstract final class DlnaLan {
  /// Private or link-local, IPv4 or IPv6 (10/8, 172.16/12, 192.168/16, 169.254/16, fe80::/10, fc00::/7).
  static bool isLanAddress(InternetAddress address) {
    final bytes = _bytes(address);
    final (a, b) = (bytes[0], bytes[1]);
    if (bytes.length == 4) {
      return a == 10 || (a == 172 && b >= 16 && b < 32) || (a == 192 && b == 168) || (a == 169 && b == 254);
    }
    return (a == 0xFE && (b & 0xC0) == 0x80) || (a & 0xFE) == 0xFC;
  }

  /// [uri]'s host as an address when it is an IP literal (an IPv6 scope left off), never through DNS; null for a name.
  static InternetAddress? literalHost(Uri uri) {
    final host = uri.host;
    if (host.contains(':')) return InternetAddress.tryParse(host.split('%').first);
    final address = InternetAddress.tryParse(host);
    // One spelling per address: "192.168.001.010" isn't read the same way by every HTTP client.
    // Dart's [InternetAddress.address] repeats the text it parsed, so the bytes are written out again.
    return address != null && address.rawAddress.join('.') == host ? address : null;
  }

  /// The same machine, whatever the spelling or IPv6 scope.
  static bool sameAddress(InternetAddress a, InternetAddress b) {
    final (left, right) = (_bytes(a), _bytes(b));
    if (left.length != right.length) return false;
    for (var i = 0; i < left.length; i++) {
      if (left[i] != right[i]) return false;
    }
    return true;
  }

  /// Same host for a control URL: both literals of one address, any port.
  static bool sameHost(Uri a, Uri b) {
    final (left, right) = (literalHost(a), literalHost(b));
    return left != null && right != null && sameAddress(left, right);
  }

  /// An IPv4-mapped IPv6 address (::ffff:a.b.c.d) counts as its IPv4 one: the JVM folds it on parsing, Dart doesn't.
  static List<int> _bytes(InternetAddress address) {
    final raw = address.rawAddress;
    final mapped = raw.length == 16 && raw[10] == 0xFF && raw[11] == 0xFF && raw.take(10).every((byte) => byte == 0);
    return mapped ? raw.sublist(12) : raw;
  }
}
