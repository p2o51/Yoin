/// The marks a release or a song carries next to its name (Android PR #343, owner 2026-11-25 / 26): the
/// Explicit "E" ([ContentRating]) and the release's kind ([ReleaseType]: EP / Single / Compilation), with the
/// pure rules every platform applies to them. A port of :shared
/// `com.gpo.yoin.shared.release.ReleaseMarks.kt` (facade `YoinReleaseMarks`); it answers exactly as
/// shared/src/commonTest/resources/golden/release-marks.json says (test/data/release/release_marks_golden_test.dart).
/// Fix a rule on the Kotlin side first, regenerate the vectors there, then follow here.
library;

import 'dart:math' as math;
import 'dart:typed_data';

import '../model/model.dart';

/// Whether a song or a release is marked explicit, as its service says. Nullable, it is a tri-state:
/// [explicit], [clean], or null = unknown (the service didn't say). Only [explicit] is ever shown (the
/// "E" after the title, docs/design.md); [clean] is kept so a clean edition is known as such.
///
/// - Apple Music: `attributes.contentRating`, "explicit" or "clean"; absent is unknown.
/// - Subsonic / OpenSubsonic: `explicitStatus` on songs and albums ("explicit" / "clean"; "" or absent is
///   unknown — plain Subsonic servers never send it; Navidrome fills it from ITUNESADVISORY).
/// - Spotify (no Spotify provider on HarmonyOS; kept so the golden vectors replay whole): a track's
///   `explicit`; an album from its tracks ([fromTracks]).
enum ContentRating {
  explicit,
  clean;

  /// The stored name (caches, snapshots, the player's item): Kotlin's, so every platform's files agree.
  String get storageName => switch (this) {
    ContentRating.explicit => 'Explicit',
    ContentRating.clean => 'Clean',
  };

  /// Apple Music's `contentRating` ("explicit" / "clean"); anything else, or none, is unknown.
  static ContentRating? fromAppleMusic(String? value) => switch (value?.trim().toLowerCase()) {
    'explicit' => ContentRating.explicit,
    'clean' => ContentRating.clean,
    _ => null,
  };

  /// OpenSubsonic's `explicitStatus` ("explicit" / "clean"); "" or none is unknown.
  static ContentRating? fromOpenSubsonic(String? value) => fromAppleMusic(value);

  /// Spotify's `explicit` flag; null (not sent) is unknown.
  static ContentRating? fromExplicitFlag(bool? explicit) => switch (explicit) {
    true => ContentRating.explicit,
    false => ContentRating.clean,
    null => null,
  };

  /// A release's rating from its tracks' ([ratings]): explicit as soon as one is; clean only when
  /// [complete] (every track of the release is in [ratings]) and each is known clean; else unknown.
  static ContentRating? fromTracks(List<ContentRating?> ratings, {required bool complete}) {
    if (ratings.contains(ContentRating.explicit)) return ContentRating.explicit;
    if (complete && ratings.isNotEmpty && ratings.every((r) => r == ContentRating.clean)) return ContentRating.clean;
    return null;
  }

  /// A stored name ([storageName]); unknown for null or a name this build doesn't know.
  static ContentRating? fromStorage(String? name) {
    for (final r in ContentRating.values) {
      if (r.storageName == name) return r;
    }
    return null;
  }
}

/// The release-kind filter of the artist page's discography (All / Albums / Singles & EPs / Compilations),
/// shared with Library's Albums view (owner 2026-11-26: "EP 和专辑能不能试着分开？"). Kinds come from the
/// service only ([ReleaseType]); an unknown kind is only under [all].
enum ReleaseKindFilter {
  all,
  albums,
  singlesAndEps,
  compilations;

  bool accepts(ReleaseType? type) => switch (this) {
    ReleaseKindFilter.all => true,
    ReleaseKindFilter.albums => type == ReleaseType.album,
    ReleaseKindFilter.singlesAndEps => type == ReleaseType.single || type == ReleaseType.ep,
    ReleaseKindFilter.compilations => type == ReleaseType.compilation,
  };

  /// The filters worth showing for [types]: none unless the list holds at least two kinds, else All first.
  static List<ReleaseKindFilter> offeredFor(Iterable<ReleaseType?> types) {
    final kinds = [
      for (final f in ReleaseKindFilter.values.skip(1))
        if (types.any(f.accepts)) f,
    ];
    return kinds.length >= 2 ? [ReleaseKindFilter.all, ...kinds] : const [];
  }
}

/// Where a mark sits on a cover's band ([ReleaseMarks.coverBand]).
enum CoverBandRole { kind, version, explicit }

/// A mark to place on the band: its natural (unconstrained) width and its height, in logical pixels.
final class CoverBandItem {
  const CoverBandItem(this.width, this.height);
  final int width;
  final int height;
}

/// One placed mark: [x] from the band's start edge (mirror it for RTL), [y] from the top, at [width].
final class CoverBandPlaced {
  const CoverBandPlaced(this.role, this.x, this.y, this.width, this.height);
  final CoverBandRole role;
  final int x;
  final int y;
  final int width;
  final int height;
}

/// The marks the band shows, start to end (kind, version, E), and the band's height.
final class CoverBandLayout {
  const CoverBandLayout(this.band, this.start, this.placed);
  final int band;
  final int start;
  final List<CoverBandPlaced> placed;
}

/// The ink of the plain labels on a cover's band ([ReleaseMarks.bandLabelInk]): white ([light]) or black at
/// [alpha] over the band, which reads at [contrast] : 1 against it.
final class BandLabelInk {
  const BandLabelInk(this.light, this.alpha, this.contrast);
  final bool light;
  final double alpha;
  final double contrast;
}

/// What a run of a release label is ([ReleaseMarks.labelRuns]): set at the label's size ([latin]), a size down
/// and raised a touch ([cjk]), or the raised "·" between labels ([dot]).
enum LabelRunKind { latin, cjk, dot }

/// One run of a release label: its [text] and how it is set ([kind]).
final class LabelRun {
  const LabelRun(this.text, this.kind);
  final String text;
  final LabelRunKind kind;

  @override
  bool operator ==(Object other) => other is LabelRun && other.text == text && other.kind == kind;

  @override
  int get hashCode => Object.hash(text, kind);

  @override
  String toString() => 'LabelRun($text, ${kind.name})';
}

/// The pure rules behind the marks (Kotlin ReleaseMarkRules / YoinReleaseMarks).
abstract final class ReleaseMarks {
  // ── the E's geometry (Android ExplicitBadge.kt) ────────────────────────────────────────────────────

  /// Google Sans Flex's cap height (OS/2 sCapHeight 1432 / 2000 em): the badge's side on every title but
  /// Now Playing's.
  static const double capHeightEm = 0.716;

  /// Google Sans Flex's x-height (OS/2 sxHeight 1023 / 2000 em): Now Playing's (hero) badge's side.
  static const double xHeightEm = 0.5115;

  /// The knocked-out E's own cap height, as a share of the square.
  static const double letterShare = 0.58;

  /// The square's corner, as a share of its side.
  static const double cornerShare = 0.2;

  /// The square is never smaller than this, so the E still reads on small text.
  static const double minSideDp = 9;

  /// A hero badge is never taller than this, whatever the title's size.
  static const double heroMaxSideDp = 18;

  /// Space between a title's last glyph and the badge, as the note marker's in a list row.
  static const double gapDp = 6;

  /// On a cover's band the E is set as if for a 17sp label: about the tags' cap height, a touch larger.
  static const double bandBadgeTextSp = 17;

  /// How far in from the shape's start the band's row may begin when it needs more than the cover's width.
  static const double bandInsetFraction = 0.08;

  /// Below this a version tag on the band is dropped rather than cut to an ellipsis.
  static const double bandMinTagWidthDp = 40;

  /// Space between two marks on the band.
  static const double bandGapDp = 4;

  /// Space kept free at the band's end for the memory sticker on the cover's top-end corner.
  static const double bandStickerRoomDp = 14;

  /// The square's side for a title of [fontSize]: its cap height, at least [minSide]; [hero] (Now Playing's
  /// big titles): its x-height instead, at most [heroMaxSide] (and still at least [minSide]).
  static double badgeSide(
    double fontSize, {
    bool hero = false,
    double minSide = minSideDp,
    double heroMaxSide = heroMaxSideDp,
  }) {
    if (hero) return math.max(math.min(_f(fontSize * _f(xHeightEm)), heroMaxSide), minSide);
    return math.max(_f(fontSize * _f(capHeightEm)), minSide);
  }

  /// Space between the title and the badge: [minGap], growing with large type (a third of [fontSize]); a
  /// [hero] badge sits half its own side away instead (at least [minGap]). Whole pixels, half up.
  static int badgeGap(
    double fontSize, {
    bool hero = false,
    double minSide = minSideDp,
    double heroMaxSide = heroMaxSideDp,
    double minGap = gapDp,
  }) {
    final grown = hero
        ? _f(badgeSide(fontSize, hero: true, minSide: minSide, heroMaxSide: heroMaxSide) * 0.5)
        : _f(fontSize * _f(0.33));
    return _roundToInt(math.max(grown, minGap));
  }

  /// Whether the badge may follow a title in a [maxWidth] box, leaving the title [titleRoom]: the title keeps
  /// at least half the box, or all of itself if it is shorter ([naturalTitle]).
  static bool explicitBadgeFits(int maxWidth, int titleRoom, int naturalTitle) =>
      titleRoom >= math.min(naturalTitle, maxWidth ~/ 2);

  // ── release kinds ───────────────────────────────────────────────────────────────────────────────────

  /// Spotify `album_type` (no Spotify on HarmonyOS; kept for the golden replay): a "single" of 4+ tracks is an EP.
  static ReleaseType? spotifyReleaseType(String? albumType, int? totalTracks) => switch (albumType?.toLowerCase()) {
    'album' => ReleaseType.album,
    'compilation' => ReleaseType.compilation,
    'single' => (totalTracks ?? 0) >= 4 ? ReleaseType.ep : ReleaseType.single,
    _ => null,
  };

  /// Whether [loadedTracks] are a release's whole tracklist (Spotify; kept for the golden replay).
  static bool tracklistComplete(int loadedTracks, int? totalTracks, int? pageTotal) {
    final total = totalTracks ?? pageTotal;
    return total != null && loadedTracks >= total;
  }

  /// OpenSubsonic `releaseTypes`: the first recognised value wins.
  static ReleaseType? subsonicReleaseType(Iterable<String> releaseTypes) {
    for (final type in releaseTypes) {
      final kind = switch (type.trim().toLowerCase()) {
        'album' => ReleaseType.album,
        'ep' => ReleaseType.ep,
        'single' => ReleaseType.single,
        'compilation' => ReleaseType.compilation,
        _ => null,
      };
      if (kind != null) return kind;
    }
    return null;
  }

  /// Apple Music has no release-type field: a compilation says `isCompilation`, a single `isSingle`, and an
  /// EP only by its [name] (" - EP"; a single's " - Single"). `isSingle` false and no EP name is an album;
  /// neither flag nor suffix is unknown. A library album passes its catalog album's flags (each flag: the
  /// resource's own when it has the key, else the catalog's).
  static ReleaseType? appleMusicReleaseType(String? name, {bool? isCompilation, bool? isSingle}) {
    if (isCompilation == true) return ReleaseType.compilation;
    if (isSingle == true || (name?.endsWith(' - Single') ?? false)) return ReleaseType.single;
    if (name?.endsWith(' - EP') ?? false) return ReleaseType.ep;
    if (isSingle == false) return ReleaseType.album;
    return null;
  }

  /// The kind worth a tag beside a cover or a row: an EP or a single (an album is the default).
  static bool showsKindTag(ReleaseType? type) => type == ReleaseType.ep || type == ReleaseType.single;

  /// The kind the album page's header names: the real one, Album when unknown.
  static ReleaseType headerKind(ReleaseType? type) => type ?? ReleaseType.album;

  /// [name] without Apple Music's " - EP" / " - Single" when the kind is shown beside it; unchanged otherwise
  /// (and when nothing would be left).
  static String nameWithoutKindSuffix(String name, ReleaseType? type) {
    final shown = switch (type) {
      ReleaseType.ep => _removeSuffix(name, ' - EP'),
      ReleaseType.single => _removeSuffix(name, ' - Single'),
      _ => name,
    };
    return shown.trim().isEmpty ? name : shown;
  }

  // ── the release labels (owner 2026-11-29: plain text, not chips) ──────────────────────────────────

  // A release's kind ("EP", "Single") and its version ("全景声") are words, not badges: plain text with no chip
  // behind it, a size smaller than labelSmall and without its letter-spacing, fainter than the title's ink, so
  // the solid "E" square beside them is the only block. Several labels read as one line, joined with " · ".

  /// The labels' size (sp), Medium, no letter-spacing; line height [labelLineHeightSp].
  static const double labelTextSp = 10;

  static const double labelLineHeightSp = 14;

  /// Between two labels ("EP · 全景声").
  static const String labelSeparator = ' · ';

  /// On the band: white at this alpha when that reads at [bandLabelMinContrast] on the shape's colour…
  static const double bandLabelLightAlpha = 0.8;

  /// …else black at this alpha (a darker shade of the shape's own colour).
  static const double bandLabelDarkAlpha = 0.64;

  /// The least contrast a label keeps against the band (small secondary text: WCAG's 3 : 1).
  static const double bandLabelMinContrast = 3;

  /// At a list row's end, on the page: onSurfaceVariant at this alpha.
  static const double rowLabelAlpha = 0.78;

  // Owner 2026-11-30 (PR #409): "EP · 全景声" read as two sizes on two lines. Google Sans Flex has no Han, so the
  // CJK falls back to HarmonyOS Sans SC, whose ideographs fill nearly the whole em (about 0.9) where the Latin
  // capitals fill 0.716; set separately, each piece also centred its own line box, so the CJK sat lower. A label
  // is therefore set on ONE baseline, its CJK runs a size down ([labelCjkScale]: the ideographs about as tall as
  // the capitals, a touch taller since their strokes are lighter) and the "·" raised to the capitals' middle
  // ([labelDotRiseEm]), and the run is centred on the band by the capitals' middle, not by its line box.

  /// A label's CJK runs are set at this share of [labelTextSp].
  static const double labelCjkScale = 0.84;

  /// A label's CJK runs sit this share of their own size above the shared baseline.
  static const double labelCjkRiseEm = 0.045;

  /// The "·" between labels sits this share of [labelTextSp] above the shared baseline (GSF's middle dot is at
  /// its x-height's middle; this lifts it to the capitals' and the ideographs' middle).
  static const double labelDotRiseEm = 0.07;

  /// The middle dot between labels.
  static const String labelDot = '·';

  /// [text] in runs: CJK (Han, kana, Hangul, CJK punctuation and full-width forms), the label dot ([labelDot]),
  /// and the rest (Latin, digits, spaces). A space between two runs stays with the Latin side. Read by code
  /// point, so a supplementary-plane ideograph stays whole.
  static List<LabelRun> labelRuns(String text) {
    final runs = <LabelRun>[];
    final current = StringBuffer();
    LabelRunKind? kind;
    for (final cp in text.runes) {
      final k = cp == 0xB7
          ? LabelRunKind.dot
          : _isCjk(cp)
          ? LabelRunKind.cjk
          : LabelRunKind.latin;
      if (k != kind || k == LabelRunKind.dot) {
        if (current.isNotEmpty) runs.add(LabelRun(current.toString(), kind!));
        current.clear();
        kind = k;
      }
      current.writeCharCode(cp);
    }
    if (current.isNotEmpty) runs.add(LabelRun(current.toString(), kind!));
    return runs;
  }

  static bool _isCjk(int cp) =>
      (cp >= 0x1100 && cp <= 0x11FF) ||
      (cp >= 0x2E80 && cp <= 0x2FDF) ||
      (cp >= 0x3000 && cp <= 0x303F) ||
      (cp >= 0x3040 && cp <= 0x30FF) ||
      (cp >= 0x3100 && cp <= 0x31FF) ||
      (cp >= 0x3400 && cp <= 0x4DBF) ||
      (cp >= 0x4E00 && cp <= 0x9FFF) ||
      (cp >= 0xA960 && cp <= 0xA97F) ||
      (cp >= 0xAC00 && cp <= 0xD7AF) ||
      (cp >= 0xF900 && cp <= 0xFAFF) ||
      (cp >= 0xFE30 && cp <= 0xFE4F) ||
      (cp >= 0xFF00 && cp <= 0xFFEF) ||
      (cp >= 0x20000 && cp <= 0x3134F);

  /// [labels] trimmed, the blank ones left out, joined with [labelSeparator]; null when none is left.
  static String? joinLabels(List<String?> labels) {
    final kept = [
      for (final l in labels)
        if (l != null && l.trim().isNotEmpty) l.trim(),
    ];
    return kept.isEmpty ? null : kept.join(labelSeparator);
  }

  /// The ink of the labels on a band of colour [bandRgb] (0xRRGGBB, opaque sRGB; any alpha byte is ignored):
  /// white at [bandLabelLightAlpha] when that keeps [bandLabelMinContrast] against the band, else black at
  /// [bandLabelDarkAlpha]. One of the two always keeps it (the least over the whole sRGB cube is 3.00 : 1, a mid
  /// green under white). The cover-tinted shapes take white unless bright (yellow, cyan, pale grey); the
  /// no-palette fallback (secondaryContainer) takes black in light and white in dark. Contrast is WCAG's, the
  /// ink blended over the band in sRGB as the platforms draw it.
  static BandLabelInk bandLabelInk(int bandRgb) {
    final white = _blendedContrast(0xFFFFFF, _f(bandLabelLightAlpha), bandRgb);
    if (white >= bandLabelMinContrast) return BandLabelInk(true, bandLabelLightAlpha, white);
    return BandLabelInk(false, bandLabelDarkAlpha, _blendedContrast(0x000000, _f(bandLabelDarkAlpha), bandRgb));
  }

  /// WCAG contrast of [inkRgb] at [alpha] over [bandRgb] against [bandRgb].
  static double _blendedContrast(int inkRgb, double alpha, int bandRgb) {
    double channel(int rgb, int shift) => ((rgb >> shift) & 0xFF).toDouble();
    double linear(double c) {
      final s = c / 255.0;
      return s <= 0.04045 ? s / 12.92 : math.pow((s + 0.055) / 1.055, 2.4).toDouble();
    }

    double luminance(double r, double g, double b) => 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b);
    double mixed(int shift) => channel(inkRgb, shift) * alpha + channel(bandRgb, shift) * (1 - alpha);
    final band = luminance(channel(bandRgb, 16), channel(bandRgb, 8), channel(bandRgb, 0));
    final ink = luminance(mixed(16), mixed(8), mixed(0));
    return (math.max(band, ink) + 0.05) / (math.min(band, ink) + 0.05);
  }

  // ── the cover's band (Android CoverBandBadges) ─────────────────────────────────────────────────────

  /// The marks on the band of a [width] × [height] box whose cover sits in the bottom-end [coverFraction]:
  /// start-aligned with the cover's start edge, centred in the band above it, sliding toward the shape's
  /// top-start lobe (no further than [bandInsetFraction] of the width) only as far as the row needs, and
  /// stopping [stickerRoom] short of the end. When the band is short the marks are kept in the order E,
  /// kind, version; the version may be cut (never below [minTagWidth]), the others are whole or left out,
  /// and a mark taller than the band is left out. [gap] between marks.
  static CoverBandLayout coverBand({
    required int width,
    required int height,
    required double coverFraction,
    required int stickerRoom,
    required int gap,
    required int minTagWidth,
    CoverBandItem? kind,
    CoverBandItem? version,
    CoverBandItem? explicit,
  }) {
    final rest = _f(1 - _f(coverFraction));
    final band = _roundToInt(_f(height * rest));
    final coverStart = _roundToInt(_f(width * rest));
    final minStart = _roundToInt(_f(width * _f(bandInsetFraction)));
    final int end = width - math.max<int>(minStart, stickerRoom);
    var room = math.max<int>(end - minStart, 0);
    final items = {CoverBandRole.kind: kind, CoverBandRole.version: version, CoverBandRole.explicit: explicit};
    final widths = <CoverBandRole, int>{};
    for (final role in const [CoverBandRole.explicit, CoverBandRole.kind, CoverBandRole.version]) {
      final item = items[role];
      if (item == null) continue;
      final need = widths.isEmpty ? 0 : gap;
      final int left = room - need;
      final int? w = role == CoverBandRole.version
          ? (left >= math.min(item.width, minTagWidth) ? math.min(item.width, left) : null)
          : (item.width <= left ? item.width : null);
      if (w == null) continue;
      if (item.height > band) continue;
      widths[role] = w;
      room -= w + need;
    }
    final row = [
      for (final role in const [CoverBandRole.kind, CoverBandRole.version, CoverBandRole.explicit])
        if (widths.containsKey(role)) role,
    ];
    final int total = row.fold<int>(0, (s, r) => s + widths[r]!) + gap * math.max<int>(row.length - 1, 0);
    final int start = math.min<int>(math.max<int>(end - total, minStart), math.max<int>(coverStart, minStart));
    var x = start;
    final placed = <CoverBandPlaced>[];
    for (final role in row) {
      final w = widths[role]!;
      final h = items[role]!.height;
      placed.add(CoverBandPlaced(role, x, (band - h) ~/ 2, w, h));
      x += w + gap;
    }
    return CoverBandLayout(band, start, placed);
  }

  static String _removeSuffix(String s, String suffix) =>
      s.endsWith(suffix) ? s.substring(0, s.length - suffix.length) : s;

  static final Float32List _f32 = Float32List(1);

  /// [x] as a 32-bit float, the way Kotlin's Float arithmetic holds it (the vectors are Kotlin's).
  static double _f(double x) {
    _f32[0] = x;
    return _f32[0];
  }

  /// Kotlin's `roundToInt`: half up.
  static int _roundToInt(double x) => (x + 0.5).floor();
}
