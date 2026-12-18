import 'package:flutter/material.dart';

import 'color_scheme.dart';
import 'tokens.dart';

/// The icon's violet arm (DefaultColorScheme.kt YoinSeedArgb). HarmonyOS has
/// no public wallpaper-colour API, so Yoin's own seed is the default.
const Color yoinSeed = Color(0xFF7B3FE4);

/// Yoin's theme for one brightness: the SPEC_2025 Expressive scheme from
/// [seed] (identical to Android's), Google Sans Flex, M3.
ThemeData yoinTheme(Brightness brightness, {Color seed = yoinSeed}) {
  final scheme = yoinExpressiveScheme(seed, brightness);
  final textTheme = yoinTextTheme().apply(
    bodyColor: scheme.onSurface,
    displayColor: scheme.onSurface,
  );
  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: scheme.surface,
    fontFamily: _family,
    textTheme: textTheme,
    splashFactory: InkSparkle.splashFactory,
    // No shadow on hover or press anywhere (YOI-97; Android YoinButtons.kt): a filled button's hover lift, a FAB's
    // rise from 6 to 8, a chip's press elevation, all held at rest.
    filledButtonTheme: const FilledButtonThemeData(style: ButtonStyle(elevation: WidgetStatePropertyAll(0))),
    floatingActionButtonTheme: const FloatingActionButtonThemeData(
      elevation: 6,
      focusElevation: 6,
      hoverElevation: 6,
      highlightElevation: 6,
    ),
    chipTheme: const ChipThemeData(pressElevation: 0),
  );
}

const String _family = 'GoogleSansFlex';
const List<String> _cjkFallback = ['HarmonyOS Sans SC', 'HarmonyOS Sans', 'sans-serif'];

/// Google Sans Flex at one weight, with opsz following the size (Type.kt). [display] marks a title (D2,
/// Type.kt GoogleSansFlexDisplay): at [TypeTokens.displayMinSize] and up it takes the display optical size.
TextStyle gsf(
  double size, {
  int weight = 400,
  double? height,
  double letterSpacing = TypeTokens.letterSpacing,
  double round = 0,
  bool display = false,
}) {
  return TextStyle(
    fontFamily: _family,
    fontFamilyFallback: _cjkFallback,
    fontSize: size,
    height: height,
    fontWeight: FontWeight.values.firstWhere(
      (w) => w.value == weight,
      orElse: () => FontWeight.w400,
    ),
    letterSpacing: letterSpacing,
    fontVariations: gsfVariations(size, weight: weight, round: round, display: display),
  );
}

/// Whether [size] is a display title's size (D2): [TypeTokens.displayMinSize] and up.
bool isDisplaySize(double size) => size >= TypeTokens.displayMinSize;

/// [gsf]'s variable axes at [size]: wght, opsz (the size, or the display optical size for a [display] title
/// 24 and up), ROND. For a role restyled at another size or weight, whose copyWith would keep the old axes.
List<FontVariation> gsfVariations(double size, {int weight = 400, double round = 0, bool display = false}) {
  final opsz = display && isDisplaySize(size)
      ? TypeTokens.displayOpticalSize
      : size.clamp(TypeTokens.opticalSizeMin, TypeTokens.opticalSizeMax);
  return [
    FontVariation.weight(weight.toDouble()),
    FontVariation('opsz', opsz.toDouble()),
    if (round > 0) FontVariation('ROND', round),
  ];
}

/// The display / headline roles (24 and up) are cut at the display optical size (Type.kt YoinTypography).
TextStyle _style(TypeStyleToken t) => gsf(
      t.size,
      weight: t.weight,
      height: t.lineHeight / t.size,
      letterSpacing: t.letterSpacing,
      display: isDisplaySize(t.size),
    );

TextTheme yoinTextTheme() => TextTheme(
      displayLarge: _style(TypeTokens.displayLarge),
      displayMedium: _style(TypeTokens.displayMedium),
      displaySmall: _style(TypeTokens.displaySmall),
      headlineLarge: _style(TypeTokens.headlineLarge),
      headlineMedium: _style(TypeTokens.headlineMedium),
      headlineSmall: _style(TypeTokens.headlineSmall),
      titleLarge: _style(TypeTokens.titleLarge),
      titleMedium: _style(TypeTokens.titleMedium),
      titleSmall: _style(TypeTokens.titleSmall),
      bodyLarge: _style(TypeTokens.bodyLarge),
      bodyMedium: _style(TypeTokens.bodyMedium),
      bodySmall: _style(TypeTokens.bodySmall),
      labelLarge: _style(TypeTokens.labelLarge),
      labelMedium: _style(TypeTokens.labelMedium),
      labelSmall: _style(TypeTokens.labelSmall),
    );
