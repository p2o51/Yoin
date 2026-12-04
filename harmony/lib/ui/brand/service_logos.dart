/// The music services' own logos, as brand artwork (AGENTS.md: brand marks
/// stay in the app, they are not Yoin Symbols; Android ui/brand/ServiceLogos.kt).
/// Shared by Share elsewhere's tiles, the friends' apps chips and Settings ›
/// Smart assist › Magic links & sharing.
///
/// Logos from Simple Icons (https://simpleicons.org, CC0 1.0; Settings › Open
/// source licenses): Spotify, Apple Music, TIDAL, LINE (for LINE MUSIC),
/// NetEase Cloud Music and Deezer, single paths ([ServiceLogoPaths]) drawn in
/// one colour. Simple Icons has no Amazon Music, Qobuz or QQ Music (its "QQ"
/// is the messenger): those keep a monogram until there is artwork Yoin may use.
library;

import 'package:flutter/material.dart';

import '../../data/openin/music_link.dart';
import 'service_logo_paths.dart';

abstract final class ServiceLogos {
  /// The service's logo path data, or null where Yoin has none (a monogram stands in).
  static String? path(MusicLinkService service) => switch (service) {
    MusicLinkService.spotify => ServiceLogoPaths.spotify,
    MusicLinkService.appleMusic => ServiceLogoPaths.appleMusic,
    MusicLinkService.tidal => ServiceLogoPaths.tidal,
    MusicLinkService.lineMusic => ServiceLogoPaths.lineMusic,
    MusicLinkService.netEaseMusic => ServiceLogoPaths.netEaseMusic,
    MusicLinkService.deezer => ServiceLogoPaths.deezer,
    MusicLinkService.amazonMusic || MusicLinkService.qobuz || MusicLinkService.qqMusic => null,
  };

  /// The brand colour (Simple Icons' hex where it has the logo); null for a black mark (TIDAL): the theme's ink.
  static Color? brandColor(MusicLinkService service) => switch (service) {
    MusicLinkService.spotify => const Color(0xFF1ED760),
    MusicLinkService.appleMusic => const Color(0xFFFA243C),
    MusicLinkService.lineMusic => const Color(0xFF00C300),
    MusicLinkService.netEaseMusic => const Color(0xFFD43C33),
    MusicLinkService.deezer => const Color(0xFFA238FF),
    MusicLinkService.qqMusic => const Color(0xFF31C27C),
    MusicLinkService.qobuz => const Color(0xFF4A86F7),
    MusicLinkService.amazonMusic => const Color(0xFF25D1DA),
    MusicLinkService.tidal => null,
  };

  /// The stand-in letters for a service without a logo (as Android's Music links list draws them).
  static String monogram(MusicLinkService service) => switch (service) {
    MusicLinkService.tidal => 'T',
    MusicLinkService.qobuz => 'Q',
    MusicLinkService.qqMusic => 'QQ',
    MusicLinkService.netEaseMusic => '网', // i18n-allow: the app's own mark
    MusicLinkService.amazonMusic => 'a',
    MusicLinkService.lineMusic => 'L',
    MusicLinkService.deezer => 'D',
    MusicLinkService.spotify || MusicLinkService.appleMusic => '',
  };

  static final Map<MusicLinkService, Path> _parsed = {};

  /// The logo as a [Path] on the 24 × 24 grid (parsed once).
  static Path? parsed(MusicLinkService service) {
    final data = path(service);
    if (data == null) return null;
    return _parsed.putIfAbsent(service, () => parseSvgPath(data));
  }
}

/// The logo's ink: the brand colour pulled toward the theme's ink until it
/// reads on the surface (a little in the dark, more in the light, where a
/// bright green or red would glare); a black mark (TIDAL) takes the theme's ink.
Color serviceLogoInk(BuildContext context, MusicLinkService service) {
  final scheme = Theme.of(context).colorScheme;
  final brand = ServiceLogos.brandColor(service);
  if (brand == null) return scheme.onSurface;
  final dark = scheme.surface.computeLuminance() < 0.5;
  return Color.lerp(brand, scheme.onSurface, dark ? 0.08 : 0.28)!;
}

/// The service's logo (or monogram) in [ink], [size] across. Decorative: the name beside it is what's read.
class ServiceLogo extends StatelessWidget {
  const ServiceLogo(this.service, {super.key, required this.size, this.ink});

  final MusicLinkService service;
  final double size;
  final Color? ink;

  @override
  Widget build(BuildContext context) {
    final color = ink ?? serviceLogoInk(context, service);
    final path = ServiceLogos.parsed(service);
    if (path != null) {
      return ExcludeSemantics(
        child: SizedBox.square(
          dimension: size,
          child: CustomPaint(painter: _LogoPainter(path, color)),
        ),
      );
    }
    final monogram = ServiceLogos.monogram(service);
    return ExcludeSemantics(
      child: Text(
        monogram,
        maxLines: 1,
        textScaler: TextScaler.noScaling,
        style: Theme.of(context).textTheme.labelLarge!.copyWith(
          fontSize: size * (monogram.length > 1 ? 0.62 : 0.8),
          fontWeight: FontWeight.w700,
          color: color,
          height: 1,
        ),
      ),
    );
  }
}

class _LogoPainter extends CustomPainter {
  _LogoPainter(this.path, this.color);

  final Path path;
  final Color color;

  static const _grid = 24.0;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final scale = size.shortestSide / _grid;
    canvas.save();
    canvas.translate((size.width - _grid * scale) / 2, (size.height - _grid * scale) / 2);
    canvas.scale(scale);
    canvas.drawPath(
      path,
      Paint()
        ..isAntiAlias = true
        ..color = color
        ..style = PaintingStyle.fill,
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(_LogoPainter old) => old.path != path || old.color != color;
}

/// The service's logo (or monogram) on a faint wash of its colour: the one
/// place its brand shows in Share elsewhere (Android ServiceBadge).
class ServiceBadge extends StatelessWidget {
  const ServiceBadge(this.service, {super.key, this.size = 28});

  final MusicLinkService service;
  final double size;

  @override
  Widget build(BuildContext context) {
    final ink = serviceLogoInk(context, service);
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(color: ink.withValues(alpha: 0.16), shape: BoxShape.circle),
      alignment: Alignment.center,
      child: ServiceLogo(service, size: size * 0.55, ink: ink),
    );
  }
}

/// Parses SVG path data — M, L, H, V, C, S, Q, T, A and Z, absolute or
/// relative, with SVG's packed numbers ("1.5.3", "-.24-2.19") and arc flags
/// ("a9 9 0 00-.24-2.19") — into a [Path].
Path parseSvgPath(String data) {
  final path = Path();
  final reader = _PathReader(data);
  var x = 0.0, y = 0.0, startX = 0.0, startY = 0.0;
  // The last control point, for S and T.
  double? cx, cy;
  String? previous;
  String? command;
  while (true) {
    reader.skipSeparators();
    if (reader.done) break;
    final c = reader.peekCommand();
    if (c != null) {
      command = c;
      reader.advance();
    } else if (command == null) {
      throw FormatException('Path data starts with a number', data);
    }
    final cmd = command;
    final rel = cmd == cmd.toLowerCase();
    final ox = rel ? x : 0.0, oy = rel ? y : 0.0;
    switch (cmd.toUpperCase()) {
      case 'M':
        x = ox + reader.number();
        y = oy + reader.number();
        startX = x;
        startY = y;
        path.moveTo(x, y);
        // Extra pairs after a moveto are linetos.
        command = rel ? 'l' : 'L';
        cx = cy = null;
      case 'L':
        x = ox + reader.number();
        y = oy + reader.number();
        path.lineTo(x, y);
        cx = cy = null;
      case 'H':
        x = ox + reader.number();
        path.lineTo(x, y);
        cx = cy = null;
      case 'V':
        y = oy + reader.number();
        path.lineTo(x, y);
        cx = cy = null;
      case 'C':
        final x1 = ox + reader.number(), y1 = oy + reader.number();
        final x2 = ox + reader.number(), y2 = oy + reader.number();
        x = ox + reader.number();
        y = oy + reader.number();
        path.cubicTo(x1, y1, x2, y2, x, y);
        cx = x2;
        cy = y2;
      case 'S':
        final cubic = previous != null && 'CcSs'.contains(previous);
        final x1 = cubic && cx != null ? 2 * x - cx : x;
        final y1 = cubic && cy != null ? 2 * y - cy : y;
        final x2 = ox + reader.number(), y2 = oy + reader.number();
        x = ox + reader.number();
        y = oy + reader.number();
        path.cubicTo(x1, y1, x2, y2, x, y);
        cx = x2;
        cy = y2;
      case 'Q':
        final x1 = ox + reader.number(), y1 = oy + reader.number();
        x = ox + reader.number();
        y = oy + reader.number();
        path.quadraticBezierTo(x1, y1, x, y);
        cx = x1;
        cy = y1;
      case 'T':
        final quad = previous != null && 'QqTt'.contains(previous);
        final x1 = quad && cx != null ? 2 * x - cx : x;
        final y1 = quad && cy != null ? 2 * y - cy : y;
        x = ox + reader.number();
        y = oy + reader.number();
        path.quadraticBezierTo(x1, y1, x, y);
        cx = x1;
        cy = y1;
      case 'A':
        final rx = reader.number().abs(), ry = reader.number().abs();
        final rotation = reader.number();
        final largeArc = reader.flag();
        final sweep = reader.flag();
        x = ox + reader.number();
        y = oy + reader.number();
        path.arcToPoint(
          Offset(x, y),
          radius: Radius.elliptical(rx, ry),
          rotation: rotation,
          largeArc: largeArc,
          clockwise: sweep,
        );
        cx = cy = null;
      case 'Z':
        path.close();
        x = startX;
        y = startY;
        cx = cy = null;
        // Z takes no numbers: a number after it would need a new command.
        command = null;
      default:
        throw FormatException('Unknown path command $cmd', data);
    }
    previous = cmd;
  }
  return path;
}

class _PathReader {
  _PathReader(this.data);

  final String data;
  int i = 0;

  bool get done => i >= data.length;

  void skipSeparators() {
    while (i < data.length && (data[i] == ' ' || data[i] == ',' || data[i] == '\n' || data[i] == '\t' || data[i] == '\r')) {
      i++;
    }
  }

  String? peekCommand() {
    final c = data[i];
    return 'MmLlHhVvCcSsQqTtAaZz'.contains(c) ? c : null;
  }

  void advance() => i++;

  /// An arc flag: one digit, which may sit right against the next number.
  bool flag() {
    skipSeparators();
    if (i >= data.length || (data[i] != '0' && data[i] != '1')) throw FormatException('Bad arc flag', data, i);
    return data[i++] == '1';
  }

  double number() {
    skipSeparators();
    final start = i;
    if (i < data.length && (data[i] == '-' || data[i] == '+')) i++;
    var dot = false;
    while (i < data.length) {
      final c = data[i];
      if (c.codeUnitAt(0) >= 0x30 && c.codeUnitAt(0) <= 0x39) {
        i++;
      } else if (c == '.' && !dot) {
        dot = true;
        i++;
      } else {
        break;
      }
    }
    if (i < data.length && (data[i] == 'e' || data[i] == 'E')) {
      i++;
      if (i < data.length && (data[i] == '-' || data[i] == '+')) i++;
      while (i < data.length && data[i].codeUnitAt(0) >= 0x30 && data[i].codeUnitAt(0) <= 0x39) {
        i++;
      }
    }
    final value = double.tryParse(data.substring(start, i));
    if (value == null) throw FormatException('Expected a number', data, start);
    return value;
  }
}
