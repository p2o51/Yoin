/// Yoin's shared numbers, mirrored from `:shared` YoinTokens.kt (iOS branch,
/// shared/src/commonMain/.../tokens/YoinTokens.kt). Lengths are logical
/// pixels (1 dp = 1 vp = 1 lp). When a value changes there, change it here.
library;

/// The floating bottom bar (FloatingBottomBar.kt, WindowAdaptiveRuntime.kt; iOS ShellBar).
abstract final class BarTokens {
  /// The bar surface's corner (MaterialTheme.shapes.extraLarge). Dart-only.
  static const double corner = 28;

  /// Bar glyph size and glyph → label gap (YoinButtonGroup BarIconSize / BarIconLabelRow). Dart-only.
  static const double iconSize = 24;
  static const double iconLabelGap = 8;

  /// Outer height of the portrait bar's pill surface (row 68 = 48 button + 10 × 2).
  static const double height = 68;

  /// Height of fixed-height children inside the portrait bar's inner row.
  static const double buttonHeight = 48;

  /// The inner row's horizontal padding, each side.
  static const double rowPadding = 10;

  /// Portrait bar: horizontal margin to the window edge.
  static const double horizontalMargin = 16;

  /// The portrait bar's vertical margin (top and bottom).
  static const double portraitVerticalMargin = 12;

  /// Gap between bar islands (split button / pill / nav buttons).
  static const double itemGap = 8;

  /// Detail chrome: the Play split button's fixed width.
  static const double splitWidth = 156;

  /// M3 SplitButton: gap between the two halves and their inner corner radius.
  static const double splitGap = 2;
  static const double splitInnerCorner = 4;

  /// CenteredBar detail pose: the now-playing pill's fixed width.
  static const double detailPillWidth = 200;

  /// The centred bar (Medium / Wide): 60 = 44 button + 8 × 2.
  static const double centeredHeight = 60;
  static const double centeredButtonHeight = 44;

  /// CenteredBar: gap from the window bottom (above the nav bar).
  static const double centeredBottomMargin = 24;
  static const double centeredBottomMarginWide = 28;

  /// Floating bar → the content above it (FloatingBarContentGap): part of the centred bar's reserve.
  static const double floatingContentGap = 12;

  /// CenteredBar: horizontal margin inside a narrow pane (bar = pane − 40, max 600).
  static const double centeredHorizontalMargin = 20;

  /// Edit pose: a press squares Undo / Add / Done off to this corner (M3 Expressive's small shape).
  static const double editPressedCorner = 8;

  /// CenteredBar: width cap.
  static const double centeredMaxWidth = 600;

  /// The merged bar (Wide detail column open) spans both columns: up to 720.
  static const double mergedMaxWidth = 720;

  /// Long-press Library's search hint (YoinButtonGroup LibrarySearchShortcutHint): a 46 circle with
  /// a 21 glyph in a 48 box, 26 in from the bar's end (nav pose), lifted 46 above the bar's top.
  /// It shows 240 ms into a press and leaves 120 ms after it, scaling in from 0.68 and out to 0.82.
  static const double searchHintBox = 48;
  static const double searchHintSurface = 46;
  static const double searchHintIcon = 21;
  static const double searchHintEndInset = 26;
  static const double searchHintLift = -46;
  static const int searchHintDelayMs = 240;
  static const int searchHintSettleMs = 120;
  static const double searchHintEnterScale = 0.68;
  static const double searchHintExitScale = 0.82;

  /// Home's scroll-hide (ShellBarScrollHide.kt HideDistance): the feed scrolls this far to take the
  /// bar fully out, moving it 1:1 with the content. It leaves on the Memories pose
  /// ([MemoriesTokens.barHideAlphaGain], [MemoriesTokens.barHideTravel]), as on Android.
  static const double scrollHideDistance = 96;

  /// Physical px/s past which a gesture's release picks the bar's end by the fling's direction
  /// over its position (FlingDecisionVelocity; raw px on Android too).
  static const double scrollHideFlingDecisionPx = 300;
}

/// The Button Group on a short window (ShellChromeForm.EdgeSplit, WindowAdaptiveRuntime.kt Edge-split geometry,
/// YoinEdgeSplitGroup.kt, NowPlayingPill.kt NowPlayingPillVertical, PlaySplitButton.kt PlaySplitButtonVertical): two
/// 64 dp capsules upright on the cutout's edge, navigation / Play above the cutout, the upright pill below it.
abstract final class EdgeSplitTokens {
  /// Inset of both capsules from their edge (the cutout's), inside the cutout band.
  static const double groupInset = 8;

  /// Capsule width: 6 padding + 52 button + 6 padding.
  static const double groupWidth = 64;

  /// Air between the capsules and the page content.
  static const double contentGap = 12;

  /// Content inset on the capsules' edge: 8 + 64 + 12 = 84.
  static const double contentStart = groupInset + groupWidth + contentGap;

  static const double topMargin = 14;
  static const double bottomMargin = 16;

  /// The upper capsule's top sits at least this far under the status inset.
  static const double topInsetAir = 4;
  static const double cutoutGap = 8;

  /// Stand-in cutout (centred, 36 tall) when the edge has none: keeps the lower capsule put.
  static const double nominalCutoutHeight = 36;

  /// Below this a capsule can't hold its buttons; the cutout is treated as a corner.
  static const double minCapsule = 128;

  /// Inside a capsule: 6 padding around the 52 wide buttons; Play ⇄ ▾ 2 apart.
  static const double capsulePadding = 6;
  static const double buttonWidth = 52;
  static const double splitGap = 2;

  /// Home / Library: 4 apart, the unselected one 56 tall (the selected one takes the rest), 26 corners, 22 glyphs.
  static const double navGap = 4;
  static const double navRestingHeight = 56;
  static const double navCorner = 26;
  static const double navIconSize = 22;

  /// Detail chrome: the nav column shrinks to 0.94 as it fades (navAlpha = 1 − m / 0.6), the upright
  /// Play split grows from 0.94 as it comes (splitAlpha = (m − 0.4) / 0.6).
  static const double morphScale = 0.06;
  static const double morphFadeSpan = 0.6;
  static const double morphSplitStart = 0.4;

  /// Long-press Library's hint opens toward the content, 4 past the capsule, and leaves after 1.4 s.
  static const double searchHintGap = 4;
  static const int searchHintHoldMs = 1400;

  /// Now Playing up, a bar-less page: the capsules slide over their edge by the content band × 1.15.
  static const double exitTravelFactor = 1.15;

  // ---- the upright pill (NowPlayingPillVertical) ----
  static const double pillCorner = 26;

  /// The text stops above the cover: 9 inset + 34 cover + 10 air; 10 under the capsule's top.
  static const double pillTextBottom = 53;
  static const double pillTextTop = 10;
  static const double pillCoverBottom = 9;
  static const double pillTitleSize = 13;
  static const double pillTitleLine = 17;
  static const double pillArtistSize = 11;
  static const double pillArtistLine = 15;
  static const double pillArtistAlpha = 0.8;

  /// The progress wash rises from the bottom; its top edge is a 12-step sine.
  static const int pillWaveSteps = 12;

  // ---- the upright Play split (PlaySplitButtonVertical) ----
  /// ▾ is 52 × 46 under Play; a roomy capsule adds a 40 tall Shuffle segment.
  static const double splitMenuHeight = 46;
  static const double splitShuffleHeight = 40;
  static const double splitOuterCorner = 26;
  static const double splitInnerCorner = 8;
  static const double splitPlayIcon = 26;
  static const double splitMenuIcon = 20;
  static const double splitShuffleIcon = 20;
}

/// The kickstand (tabletop) Now Playing (NowPlayingScreen.kt TabletopPlayingContent): the display above the hinge,
/// the control deck below it.
abstract final class TabletopTokens {
  /// The display half's padding (inside the system insets) and the deck's.
  static const double displayPaddingH = 24;
  static const double displayPaddingV = 12;
  static const double deckPaddingH = 24;
  static const double deckPaddingV = 16;

  /// The cover: min(width × 0.42 − 32, display height − 104), at least 96, 16 of air on every side.
  static const double coverWidthShare = 0.42;
  static const double coverWidthInset = 32;
  static const double coverHeightInset = 104;
  static const double coverMin = 96;
  static const double coverAir = 16;
  static const double coverToText = 20;

  /// Eyebrow → title 8, title → artist 2, artist → lyrics 12.
  static const double eyebrowGap = 8;
  static const double titleToArtist = 2;
  static const double artistToLyrics = 12;

  /// The lyrics emphasis: title 24 → 15, artist 16 → 12, lyric scale 0.95 → 1.70; the collapsed peek is 104 tall.
  static const double titleSize = 24;
  static const double titleShrink = 9;
  static const double artistSize = 16;
  static const double artistShrink = 4;
  static const double lyricScale = 0.95;
  static const double lyricScaleGrowth = 0.75;
  static const double collapsedLyrics = 104;

  /// The close chevron, 4 in from the display's top end.
  static const double closeInset = 4;

  /// The deck: 72 controls and pills, 20 between them.
  static const double controlSize = 72;
  static const double pillHeight = 72;
  static const double controlsToPills = 20;

  /// A posture swap into or out of the hinge layout scales the bodies from / to this.
  static const double postureSwapScale = 0.88;
}

/// Now Playing: the phone column's component sizes and the height budget's slots (NowPlayingBudget.kt, NowPlayingMetrics.kt, NowPlayingScreen.kt; iOS NowPlayingView). `_NOMINAL` is a slot's resting height, `_MIN` what it compresses to.
abstract final class NowPlayingTokens {
  /// The column's side padding.
  static const double columnPadding = 24;

  /// The column's bottom edge never sits closer than this to the window bottom.
  static const double columnBottomFloor = 16;

  /// Gap between the cover and the rating column.
  static const double ratingGap = 12;

  /// The phone's rating column (the 48 capsule in 56).
  static const double phoneRatingColumn = 56;
  static const double ratingBarWidth = 48;

  /// The rating bar is the cover's height minus this (8 gap + 44 heart + 6).
  static const double ratingBarInset = 58;
  static const double ratingToHeartGap = 8;
  static const double heartSize = 44;
  static const double heartBottomGap = 6;

  static const double phoneCoverMax = 312;

  /// A phone column whose lyrics rest on one line: the cover takes a Fold 8 outer screen's share of the
  /// width, never under the floor for the spine's sake.
  static const double shortCoverShare = phoneCoverMax / 475;
  static const double shortCoverFloor = 180;
  static const double phoneFocusCoverMax = 420;
  static const double coverFloor = 96;
  static const double enlargedCoverComfort = 168;

  static const double topBarNominal = 56;
  static const double topBarMin = 48;

  /// One-line windows: the top bar's text tabs rise this far in with the docked cover (alpha = expand
  /// progress) and sink as far out on collapse; below [topBarTabsShownFrom] they are not laid out at all.
  static const double topBarTabsRise = 8;
  static const double topBarTabsShownFrom = 0.01;
  static const double coverGapNominal = 16;
  static const double coverGapMin = 8;
  static const double tabRowNominal = 30;
  static const double tabRowAir = 10;
  static const double enlargedToolTabRow = 44;
  static const double tabGapNominal = 4;
  static const double controlsSlotNominal = 148;
  static const double controlsAirMin = 8;
  static const double heroSlotNominal = 86;
  static const double heroAirMin = 4;
  static const double heroOneLineAir = 12;
  static const double accessorySlotNominal = 68;
  static const double accessoryAirMin = 8;
  static const double oneLineRowNominal = 44;
  static const double oneLineAirMin = 4;
  static const double lyricFrameHysteresis = 8;

  /// Focus (tap the cover): it grows at most this much, and only when it grows by max(40, 12 %).
  static const double coverFocusMaxScale = 1.5;
  static const double coverFocusMinGrowth = 40;
  static const double coverFocusMinGrowthFraction = 0.12;

  /// LyricsDisplay geometry: list padding, line gap, bottom fade, active-line anchor.
  static const double lyricsListPadding = 12;
  static const double lyricsListLineGap = 2;
  static const double lyricsFadeBottom = 24;
  static const double lyricsAnchorFraction = 0.22;

  /// Clean lyric lines the list keeps: phone / panel 2, enlarged 3.
  static const int phoneCleanLines = 2;
  static const int enlargedCleanLines = 3;

  /// Transport: 56 controls, rows 56 + 4 + 56.
  static const double controlSize = 56;
  static const double controlRowGap = 4;

  /// Pills (Queue / Devices / Write): 44 tall; 48 when the Cast button's touch target shows.
  static const double pillHeight = 44;
  static const double pillRowWithCast = 48;

  /// Hero: the gap between artist and title lines.
  static const double heroLineGap = 2;
  static const double wideTitleLineGap = 2;

  /// Lyric lines carry 4 above and below.
  static const double lyricLinePads = 8;

  /// Line height when a text style has none: font size × this.
  static const double lineHeightFallback = 1.25;

  /// DualPane (two-column player).
  static const double dualPaneStackWidth = 312;
  static const double dualPaneCoverMin = 168;
  static const double dualPaneCoverFloor = 140;
  static const double wideRatingRow = 48;
  static const double wideFrameNominal = 16;
  static const double wideFrameMin = 8;
  static const double wideBarGapNominal = 8;
  static const double wideBarGapMin = 4;
  static const double wideCoverToRatingNominal = 12;
  static const double wideCoverToRatingMin = 8;
  static const double wideRatingToTransportNominal = 24;
  static const double wideRatingToTransportMin = 12;
  static const double wideTransportToTitleNominal = 16;
  static const double wideTransportToTitleMin = 8;
  static const double wideColumnGap = 24;
  static const double wideRightColumnMin = 320;

  /// Landscape handset.
  static const double landscapeRatingRow = 48;
  static const double landscapeRatingGap = 12;
  static const double landscapeCoverWidthShare = 0.42;
  static const double landscapeCoverFloor = 120;
  static const double landscapeColumnGap = 28;
  static const double landscapeFocusRightMin = 360;

  /// Phone column details (NowPlayingScreen.kt, PlaybackControls.kt, RatingSlider.kt).
  /// StageTopBar: the ⌄ ChevronDown glyph.
  static const double chevronGlyph = 28;

  /// CompactTextTabs: tabs 12 apart; the selected one stretches × this from its leading edge.
  static const double tabGap = 12;
  static const double tabSelectedStretch = 1.08;

  /// Transport rows: gap between PAUSE / Next, and Previous → the progress row.
  static const double transportGap = 8;

  /// PlaybackTimeLabel: min widths of the elapsed / remaining labels, and their gap to the bar.
  static const double timeLabelMinStart = 44;
  static const double timeLabelMinEnd = 52;
  static const double timeLabelGap = 8;

  /// Hero on one row (short screens): artist 12 after the title, capped at this share of the row.
  static const double heroOneLineGap = 12;
  static const double heroOneLineArtistShare = 0.4;

  /// RatingSlider: the number's colour crosses onSurfaceVariant → onPrimary from this fill to full.
  static const double ratingLabelCrossover = 0.8;

  /// The Expanded stage's tab group row (FullscreenTabGroup / YoinTabGroup) and its gap to the page.
  static const double expandedTabRow = 52;
  static const double expandedTabGap = 12;
  static const double tabGroupGap = 8;

  /// The AI loading About over content already shown: an indicator opens between
  /// the About and Note tabs — in the text tabs a [tabBusySlot] slot holding a
  /// [tabBusyIndicator] one (CompactTabBusySlot / Size), in the tab group a
  /// [tabGroupBusy] one (YoinTabGroup TabBusySize).
  static const double tabBusySlot = 32;
  static const double tabBusyIndicator = 20;
  static const double tabGroupBusy = 36;

  /// StageTabs: the text tabs lift this far as they fade out, the group settles from this far below;
  /// a pressed text tab dips to [tabPressedStretch], an unselected one reads at [tabIdleAlpha].
  static const double tabCompactLift = 6;
  static const double tabGroupDrop = 8;
  static const double tabPressedStretch = 0.92;
  static const double tabIdleAlpha = 0.5;

  /// BottomPills: the gap between Queue, Devices and Write (ButtonGroup spacedBy(2.dp)).
  static const double pillGap = 2;

  /// BottomPills' pill: side padding (0.3 × height), icon (0.36 × height), icon → label (PillLabelGap).
  static const double pillPaddingH = pillHeight * 0.3;
  static const double pillIcon = pillHeight * 0.36;
  static const double pillLabelGap = 4;

  /// A pressed pill's label widens by this fraction (BottomPills labelWidthMultiplier 1.8).
  static const double pillPressWiden = 0.8;

  /// An icon-only pill never measures narrower than M3's ButtonDefaults.MinWidth.
  static const double pillIconOnlyMin = 58;

  /// Headroom for the press bulge and rounding before the pills fold to icons (PillsSafetyMargin).
  static const double pillsSafetyMargin = 12;

  /// The Devices pill's corner (RoundedCornerShape(20.dp); the others are capsules).
  static const double devicesPillCorner = 20;
}

/// The 16:9 one-line lyric row's once-a-day unfold hint (NowPlayingScreen.kt
/// OneLineLyricRow / UnfoldHintSymbol, NowPlayingPresentation.kt).
abstract final class LyricIdleHintTokens {
  /// A line held at least this long counts as "stopped" (intro, break, a long note).
  static const int delayMs = 8000;

  /// How long the hint (and its moving symbol) stays before the lyric returns.
  static const int showMs = 1800;

  /// The symbol's box (Yoin Symbols' 24 grid).
  static const double symbol = 24;

  /// The two chevrons press this far toward the centre line, then spring this far outward and settle.
  static const double press = 1.8;
  static const double bounce = 2.6;
}

/// Now Playing's notes (NoteContent.kt NoteLine / NoteSortToggle / NoteWriteBarDefaults,
/// NoteFullscreenPane.kt, compact/NoteCompactPane.kt).
abstract final class NowPlayingNoteTokens {
  /// NoteLine: the fixed time-stamp column; rows' vertical padding; the un-lit scale.
  static const double stampColumn = 40;
  static const double glanceRowPadV = 4;
  static const double pageRowPadV = 6;
  static const double glanceInactiveScale = 0.94;

  /// A line open in the write bar for rewriting: its alpha (Android 0.38).
  static const double editingAlpha = 0.38;
  static const double pageInactiveScale = 0.97;
  static const double metaGap = 2;

  /// A legacy note with no moment: a hollow dot in the stamp column.
  static const double hollowDot = 6;
  static const double hollowDotStroke = 1.5;
  static const double hollowDotInset = 2;

  /// Compact window: line gap, list padding, edge fades.
  static const double compactLineGap = 2;
  static const double compactListPadV = 12;
  static const double compactFadeTop = 16;
  static const double compactFadeBottom = 24;

  /// Expanded page: list padding and fades, header gap, the undo row, the empty label's room.
  static const double pageTopPadding = 4;
  static const double pageBottomPadding = 48;
  static const double pageFadeTop = 24;
  static const double pageFadeBottom = 64;
  static const double headerBottomGap = 6;
  static const double deletedRowHeight = 48;
  static const double emptyMinHeight = 64;

  /// The empty page's doodle: its widest (narrower columns shrink it at its aspect ratio), the gap to the label.
  static const double doodleMaxWidth = 240;
  static const double doodleGap = 8;

  /// The "Writing…" row's dashed underline.
  static const double draftDash = 4;
  static const double draftDashGap = 3;
  static const double draftStroke = 1;
  static const double draftUnderlineGap = 3;

  /// NoteSortToggle: the capsule's inset and each option's padding.
  static const double sortInset = 3;
  static const double sortOptionPadH = 10;
  static const double sortOptionPadV = 4;

  /// NoteWriteBar: resting capsule, the gap above it in the accessory slot, corners, insets.
  static const double barIdleHeight = 56;
  static const double barTopGap = 12;
  static const double barIdleCorner = 28;
  static const double barOpenCorner = 20;
  static const double barPadStart = 10;
  static const double barPadEnd = 14;
  static const double barPadV = 10;
  static const double barItemGap = 10;
  static const double barFooterGap = 8;
  static const double barFooterInset = 4;
  static const int barOpenMinLines = 2;
  static const int barOpenMaxLines = 6;
  static const double barVeilAlpha = 0.92;
  static const double barWriteGlyph = 20;

  /// The bar's stamp chip.
  static const double stampChipHeight = 36;
  static const double stampChipPadH = 12;
  static const double stampChipGlyph = 16;
  static const double stampChipGlyphGap = 6;
  static const double stampChipTintAlpha = 0.12;

  /// JournalSavePill.
  static const double savePillPadH = 16;
  static const double savePillPadV = 8;
  static const double savePillGlyph = 16;
  static const double savePillGap = 6;
}

/// Album / playlist / artist detail pages (AlbumDetailScreen.kt, AlbumSpectrum.kt; iOS AlbumDetailView, AlbumScrapbookView, ArtistDetailView).
/// Now Playing's About and its Ask bar (AboutReceipt.kt, AboutFullscreenPane.kt,
/// AskGeminiBar.kt, GeminiPrompts.kt, AboutEntrySheet.kt).
abstract final class NowPlayingAboutTokens {
  /// The receipt card: corner, padding, line padding, the label column.
  static const double receiptCorner = 16;
  static const double receiptPadH = 16;
  static const double receiptPadV = 6;
  static const double receiptLinePadV = 8;
  static const double receiptLabelWidth = 96;
  static const double receiptLabelGap = 12;
  static const double receiptLabelTop = 2;

  /// The lyrics' other credits: the "N more" line's padding; the notices' padding and line gap.
  static const double creditsTogglePadV = 10;

  /// "N more" and the first roles beside it: space between, no glyph (AboutReceipt.kt).
  static const double creditsToggleGap = 8;
  static const double noticesPadV = 10;
  static const double noticeGap = 2;

  /// The dashed rule: dash length (the gap is 3/4 of it), stroke.
  static const double dash = 4;
  static const double dashStroke = 1;

  /// A paragraph section's vertical padding, heading gap and side inset.
  static const double paragraphPadV = 14;
  static const double paragraphGap = 6;
  static const double paragraphInset = 4;

  /// The link at the end of the review: the gap over it, the pointer wash's corner.
  static const double linkGap = 8;
  static const double linkCorner = 8;
  static const double linkSpacing = 16;

  /// The expanded pane: top padding, bottom room under the Ask bar, the scroll's bottom fade.
  static const double paneTop = 8;
  static const double paneBottom = 96;
  static const double paneFadeBottom = 64;
  static const double paneStatusPadV = 12;
  static const double receiptStatusGap = 12;
  static const double loadingGap = 8;

  /// The compact carousel: a paragraph page's line cap; the status row's indicator.
  static const int carouselParagraphLines = 6;
  static const Duration carouselDwell = Duration(seconds: 7);
  static const double statusIndicator = 32;
  static const double statusGap = 8;

  /// The bottom fade of a compact About page taller than its window (CarouselOverflowFade).
  static const double carouselOverflowFade = 40;

  /// Thinking dots: size, gap, the dim end of their blink, the period and step.
  static const double dot = 6;
  static const double dotGap = 5;
  static const double dotDim = 0.25;
  static const double dotReduced = 0.6;
  static const Duration dotBlink = Duration(milliseconds: 500);
  static const Duration dotStep = Duration(milliseconds: 150);

  /// The Ask bar: idle (a pill) and focused heights, the pinned corner, its insets.
  static const double askIdleHeight = 56;
  static const double askFocusedHeight = 252;
  static const double askCorner = 28;
  static const double askPadH = 20;
  static const double askPadV = 16;
  static const double askIndicator = 28;
  static const double askIndicatorGap = 16;
  static const double askFieldGap = 12;
  static const double askLoadingIndicator = 28;

  /// The open card's @ button (YOI-94): its touch target overhangs the mark-high line, and its glyph.
  static const double askAttachTarget = 40;
  static const double askAttachGlyph = 22;

  /// An attached item's chip in the open card's top line: gap before it, its padding, the ×.
  static const double askChipGap = 8;
  static const double askChipPadStart = 12;
  static const double askChipPadEnd = 8;
  static const double askChipClose = 16;
  static const double askChipCloseGap = 4;

  /// The Expanded page's accessory slot while the Ask bar is focused (Android 276 dp).
  static const double askFocusedSlot = 276;

  /// While the AI thinks, the bar lightens this far toward the page.
  static const double askThinkingLighten = 0.45;

  /// Quick prompts: pill padding and gap, the row's top gap.
  static const double promptPadH = 14;
  static const double promptPadV = 9;
  static const double promptGap = 8;
  static const double promptTop = 8;
  static const double promptFadeEdge = 20;

  /// The long-pressed row's sheet: side padding, heading inset, row height.
  static const double sheetPadH = 16;
  static const double sheetHeadingInset = 8;
  static const double sheetGap = 12;

  /// The AI wash over Now Playing (drawGeminiWash) and the key hint's pink.
  static const double washBlueHue = 217;
  static const double washRainbowMix = 0.8;
  static const double keyHintHue = 345;
  static const double keyHintStrength = 0.55;
}

abstract final class DetailTokens {
  /// The desktop album page's selected row: secondaryContainer at this alpha. Dart-only.
  static const double selectedRowAlpha = 0.6;

  /// The page title → its version tag, and the tag (or title) → the Explicit "E" (AlbumTopHeader, 8dp).
  static const double titleTrailingGap = 8;

  /// The hero cover: min(width × fraction, max), this far below the header.
  static const double albumCoverWidthFraction = 0.74;
  static const double albumCoverMax = 300;
  static const double albumCoverTopGap = 28;

  /// The Album's Compact hero (AlbumSpectrumBar.kt AlbumHeroCoverTopGap / AlbumHeroCoverBottomGap): the cover
  /// starts this far under the header, so the page dots clear it by ≈16 as the meta line clears them (owner
  /// 2026-11-27; it sat [albumCoverTopGap] down, centred in its band), and the score row starts this far under
  /// it. The butterfly's band stays the cover ± half of DetailLayoutTokens.heroBand.
  static const double albumHeroCoverTopGap = 4;
  static const double albumHeroCoverBottomGap = 28;

  /// Strips the cover breaks into for the spectrum bar.
  static const int spectrumStrips = 28;

  /// The first open's staged reveal (StagedReveal.kt at Album/PlaylistDetailScreen):
  /// the hero cover rises this far and grows from this scale on the hero beat,
  /// the hero details rise this far on the meta beat.
  static const double revealCoverRise = 20;
  static const double revealCoverScaleFrom = 0.94;
  static const double revealDetailsRise = 14;

  /// Detail headers: back button → title (AlbumDetailScreen.kt, ArtistDetailScreen.kt).
  static const double headerTitleGap = 14;

  /// Pulled up, the cover docks as a stamp at the title row's end (AlbumSpectrumBar.kt).
  static const double albumStamp = 48;
  static const double albumStampEndInset = 16;

  /// The title gives up the stamp plus this gap when pulled up (AlbumDetailScreen.kt).
  static const double albumBarTitleGap = 12;

  /// Page 0 → scrapbook cover flight (AlbumPageFlight.kt): the hero text fades out by pager t = 1 / this.
  static const double albumFlightTextFade = 3.5;

  /// Playlist header: room the ⋮ takes at the end, and the stamp's extra gap before it (PlaylistDetailScreen.kt).
  static const double playlistMenuReserve = 40;
  static const double playlistMenuGap = 4;

  /// Album page 2, the scrapbook (AlbumScrapbookPage.kt).
  /// Pieces sit this far apart down the page.
  static const double scrapbookPieceGap = 28;

  /// Opening cover, and the score emblem overhanging it by these shares of its size (x / y).
  static const double scrapbookCover = 148;
  static const double scrapbookBadge = 64;
  static const double scrapbookBadgeOverhangX = 0.3;
  static const double scrapbookBadgeOverhangY = 0.24;

  /// A track's notes ride this far up over its ticket.
  static const double scrapbookPieceOverlap = 12;

  /// The album-note sticky tucks this far over the review; its width cap.
  static const double scrapbookStickyTuck = 6;
  static const double scrapbookStickyMaxWidth = 280;

  /// Ticket: the number stub's width (perforation at its edge) and the notch radius.
  static const double scrapbookTicketStub = 48;
  static const double scrapbookTicketNotch = 7;

  /// Dot paper: pitch and dot radius.
  static const double scrapbookDotSpacing = 16;
  static const double scrapbookDotRadius = 1.2;

  /// scrapLayer: while the pager drags, a piece trails by depth × this share of the page and leans this much further.
  static const double scrapbookParallaxShare = 0.12;
  static const double scrapbookLeanDegrees = 3;

  /// Artist page (ArtistDetailScreen.kt, DetailBackdrops.kt).
  /// Round portrait: min(width × fraction, max).
  static const double artistPortraitWidthFraction = 0.52;
  static const double artistPortraitMax = 216;

  /// The pinwheel band is the portrait plus this tall.
  static const double artistBandExtra = 150;

  /// The Yoin mark behind the portrait: portrait × scale; rests at this angle, turns this much per px scrolled.
  static const double artistMarkScale = 2.1;
  static const double artistMarkRestDegrees = 30;
  static const double artistMarkDegreesPerPx = 0.06;

  /// Discography: the year column's width, and the releases shown before "Show all".
  static const double artistYearColumn = 48;
  static const int artistCollapsedCount = 8;

  /// The column's bottom padding, so the last release clears the bar.
  static const double artistBottomPadding = 120;
}

/// Detail pages outside the Compact pull-up (Android AlbumDetailScreen /
/// AlbumSpectrumBar / PlaylistDetailScreen / ArtistDetailScreen on main,
/// adaptive-principles §1): Short portrait, landscape handset, the Medium
/// overview and the Wide identity column.
abstract final class DetailLayoutTokens {
  /// The page column's width cap on Medium (YoinPageWidths.Feed) and its inset.
  static const double pageMaxWidth = 720;
  static const double pageInset = 16;

  /// albumHeroFitsPortrait: what the portrait hero needs besides its cover band
  /// (chrome: status bar, header, dots, bar + nav; text: meta, count, one title line × font scale).
  static const double portraitChromeReserve = 220;
  static const double portraitTextReserve = 250;

  /// Compact hero band: the cover plus this (albumHeroBandPx).
  static const double heroBand = 56;

  /// Short portrait: the cover on the 16 line, min(width × fraction, width − chrome − meta, max).
  static const double shortCoverStart = 16;
  static const double shortCoverFraction = 0.62;
  static const double shortCoverMax = 260;
  static const double shortMetaMinWidth = 112;
  static const double shortHorizontalChrome = 48;
  static const double shortHeroGap = 16;
  static const double shortTitlesGap = 24;

  /// Short / Landscape covers sit this far under the header.
  static const double sideCoverTopGap = 4;

  /// Landscape handset (Album): cover min(256, height − header − 24) at start 48, 40 to the meta.
  static const double landscapeCoverSide = 256;
  static const double landscapeCoverBottomRoom = 24;
  static const double albumLandscapeCoverStart = 48;
  static const double landscapeGutter = 40;
  static const double landscapeMetaMaxWidth = 300;
  static const double landscapeHeroEnd = 8;
  static const double landscapeMetaGap = 16;

  /// The landscape bar's stamp (AlbumBarLandscapeStampSize).
  static const double landscapeStamp = 44;

  /// Playlist landscape: start 44, top 24, room under the cover 36, 20 meta → titles.
  static const double playlistLandscapeCoverStart = 44;
  static const double playlistLandscapeTop = 24;
  static const double playlistLandscapeCoverBottomRoom = 36;
  static const double playlistLandscapeTitlesGap = 20;

  /// Medium overview: a fixed 240 cover beside the meta, 24 apart, 24 under the row; list top 4.
  static const double mediumCoverSide = 240;
  static const double mediumHeroGap = 24;
  static const double mediumHeroBottom = 24;
  static const double listTopPadding = 4;

  /// Playlist Medium: the cover steps in this far for its sleeves; the row starts 8 down.
  static const double playlistMediumSleeveRoom = 40;
  static const double playlistMediumTop = 8;

  /// Wide full window: identity column 400 (cover 360 centred, 16 to the meta) beside a list capped at 800.
  static const double wideIdentityWidth = 400;
  static const double wideCoverSide = 360;
  static const double wideMargin = 40;
  static const double wideEnd = 24;
  static const double wideTop = 24;
  static const double wideBottom = 120;
  static const double wideMetaGap = 16;
  static const double wideListMaxWidth = 800;
  static const double wideListTop = 16;

  /// A list's bottom room: the bar's height and margins above the nav inset.
  static const double listBottomPadding = 112;

  /// The liner notes after a pulled-up list: 8 in, 28 down; they fade in over the last 40 %.
  static const double footerInset = 8;
  static const double footerTop = 28;
  static const double footerFadeStart = 0.6;

  /// The whole mark hugging a side cover (Landscape, a column): 1.3 × the cover, the arms
  /// reaching 0.46 of its side from the centre, kept 8 off the page edge.
  static const double huggingMarkScale = 1.3;
  static const double huggingArmReach = 0.46;
  static const double huggingEdgeClearance = 8;

  /// Playlist sleeves keep this far off the edge of their room.
  static const double sleeveEdgeClearance = 8;

  /// Artist: Medium / Wide hero (portrait 180 / 220, ring reach 0.62 / 0.78, at least 56 apart; the insets follow
  /// the ring, ArtistWideHeroGeometry).
  static const double artistMediumPortrait = 180;
  static const double artistWidePortrait = 220;
  static const double artistMediumRingReach = 0.62;
  static const double artistWideRingReach = 0.78;
  static const double artistWideHeroGap = 56;

  /// Air between the Medium / Wide hero's ring and the name column, and between the ring and the top of the page
  /// (owner 2026-11-30: at Wide the ring, 61.6 past a 220 portrait, ran into the name 56 away). See
  /// ArtistWideHeroGeometry.
  static const double artistRingClearance = 24;

  /// The artist sections' side padding below Medium's hero (Wide's is [artistDesktopInset]) and the section
  /// header's own inset: where 最常播放 / 作品列表 start, which the hero's ring lines up with.
  static const double artistSectionsInset = 16;
  static const double artistSectionTitleInset = 8;
  static const double artistIdentityGap = 6;
  static const double artistFollowLabelGap = 4;

  /// Artist landscape: portrait 220 at start 40 (ring reach 0.62), top 28, end 24, 48 to Most Played.
  static const double artistLandscapePortrait = 220;
  static const double artistLandscapeRingReach = 0.62;
  static const double artistLandscapeStart = 40;
  static const double artistLandscapeTop = 28;
  static const double artistLandscapeEnd = 24;
  static const double artistLandscapeGap = 48;
  static const double artistLandscapeSectionGap = 20;
  static const double artistLandscapeBottom = 24;

  /// Artist Wide desktop: Most Played 480 beside the discography, 48 apart, the row set 40 in.
  static const double artistDesktopMostPlayed = 480;
  static const double artistDesktopMostPlayedGap = 48;
  static const double artistDesktopInset = 40;
}

/// "Score bloom" (component/RatingBloom.kt): a committed rating pops its badge.
abstract final class RatingBloomTokens {
  /// The pop starts this small and springs back to 1 (overshooting) on the slow expressive spatial spring.
  static const double fromScale = 0.72;

  /// It rises by up to this much while small: the pop reads stronger with a lift.
  static const double lift = 6;

  /// Quiet this long after the badge appears before a change counts as a commit: the page-open
  /// resolve (the score arrives async) never blooms.
  static const Duration settle = Duration(milliseconds: 800);
}

/// Android MetaLine (component/MetaLine.kt): groups never joined by a glyph.
abstract final class MetaLineTokens {
  /// Gap between groups.
  static const double groupGap = 12;

  /// A Stat's number → unit gap.
  static const double innerGap = 4;

  /// A Stat's unit (and a muted group) at this alpha of the ink.
  static const double mutedAlpha = 0.6;

  /// Sharing a line (MetaOverflow.share), the narrowest a later group is drawn before it drops (MetaShareMinWidth).
  static const double shareMinWidth = 40;

  /// The first text group's part of a shared line, against each later one's (ShareLeadWeight / ShareTrailWeight).
  static const int shareLeadWeight = 3;
  static const int shareTrailWeight = 2;
}

/// An album's version tag after its name (component/AlbumVersionTitle.kt).
abstract final class AlbumVersionTagTokens {
  /// Name → tag (TagGap).
  static const double gap = 6;
}

/// The release labels (component/CoverBandBadges.kt, owner 2026-11-29: plain text, no chip). Their type, ink
/// and the band's own geometry (gaps, insets, sticker room) are :shared's (lib/data/release/release_marks.dart).
abstract final class CoverBandTokens {
  /// A list row's label at its end ("EP · 全景声") never grows past this (RowEndBadges, RowLabelMaxWidth).
  static const double rowLabelMax = 112;
}

/// Home's phone feed (HomeEditorialContent.kt, HomeRowPresets.kt, HomeWidgetGrid.kt, RediscoverSection.kt; iOS HomeView).
abstract final class HomeTokens {
  /// The greeting / title keep this clear of the account button (HomeMemoryPill.kt).
  static const double headerTitleBreathing = 24;

  /// Activities bento: row height and the gap between cards (HomeRowPresets.kt).
  static const double activityRowHeight = 118;
  static const double activityRowGap = 10;

  /// Card container = lerp(surfaceContainerLow, backdrop base, this).
  static const double cardWashFraction = 0.30;

  /// Jump Back In: the 1×1 cover, and the grid's column / row gaps (HomeWidgetGrid.kt).
  static const double jbiCover = 100;
  static const double jbiColumnGap = 12;
  static const double jbiRowGap = 16;

  /// Recently Added: track-tile cover, album-card cover (every phone shelf's card: Recently Added's albums,
  /// Recently Played, Your Playlists, Made For You, Other accounts; 108 since Android #434, in step with Jump
  /// Back In's three columns), and the gap inside the track grid.
  static const double recentlyAddedTrackCover = 52;
  static const double recentlyAddedAlbumCover = 108;
  static const double recentlyAddedTileGap = 8;

  /// Rediscover card (RediscoverSection.kt): height, backdrop, padding, shelf gap.
  static const double rediscoverCardHeight = 132;
  static const double rediscoverBackdrop = 104;
  static const double rediscoverPadding = 14;
  static const double rediscoverGap = 12;

  /// Rediscover score badge: height, horizontal padding, how far it hangs past the backdrop.
  static const double rediscoverBadgeHeight = 24;
  static const double rediscoverBadgePadding = 8;
  static const double rediscoverBadgeHang = 6;

  /// An album cover's memory mark (HomeAlbumMemoryMark.kt, the Memories pill's
  /// sticker): a 12 Cookie12Sided on a 16 page-coloured disc, its line 1.25
  /// (dashes 2 with 1.5 gaps for notes only, PillOutlineAlpha 0.6), the disc
  /// lifted half its size above the cover's top edge.
  static const double memoryMarkBacking = 16;
  static const double memoryMarkCookie = 12;
  static const double memoryMarkLine = 1.25;
  static const double memoryMarkDash = 2;
  static const double memoryMarkGap = 1.5;
  static const double memoryMarkNotesAlpha = 0.6;
  static const double memoryMarkLift = memoryMarkBacking / 2;
}

/// Home's Lyric Cards (Android ui/home/HomeLyricHighlight.kt and
/// edit/HomeLyricCountHandle.kt): the card, the shelf's page dots, and the
/// count handle's picker.
abstract final class HomeLyricCardTokens {
  /// The card: padding, cover, width beside a neighbour, height, shelf gap, and how much of the next card peeks.
  static const double padding = 16;
  static const double art = 40;
  static const double width = 290;
  static const double height = 216;
  static const double gap = 8;
  static const double peek = 40;

  /// The section's column spacing (shelf → dots) and inside a card (head → lines → kind).
  static const double sectionSpacing = 12;
  static const double cardSpacing = 12;

  /// Cover → title column in the card's head.
  static const double headGap = 10;

  /// The passage: titleMedium at this size and line height, medium weight; at most this many lines.
  static const double textSize = 17;
  static const double textLineHeight = 24;
  static const int textMaxLines = 4;

  /// Page dots: the current card a pill this wide, the others dots; height and gap.
  static const double dotActive = 18;
  static const double dot = 6;
  static const double dotGap = 6;

  /// The intro card: padding, line spacing and the buttons' gap.
  static const double introPadding = 20;
  static const double introSpacing = 10;
  static const double introButtonGap = 8;

  /// The count handle (HomeLyricCountHandle.kt): pulled this far down the dots are fully open; from
  /// there one count per [countStep]; a dot's slot; the picker's gap from the handle and its corners.
  static const double countReveal = 40;
  static const double countStep = 36;
  static const double countDotPitch = 28;
  static const double countPickerGap = 4;
  static const double countPickerRadius = 24;
  static const double countPickerPaddingH = 10;
  static const double countPickerPaddingV = 14;
  static const double countPickerSpacing = 8;
  static const int countPickerElevation = 6;

  /// The picker's dots: the count's own one, the others; the picker grows from this scale at its corner.
  static const double countDotCurrent = 12;
  static const double countDot = 8;
  static const double countPickerScaleFrom = 0.8;
}

/// Home's Memories bubble (Android ui/home/HomeMemoryBubble.kt): the resting
/// ⌄ at the page's top centre and the bubble it speaks from.
abstract final class HomeBubbleTokens {
  /// The body: one or two lines where the header's title was; fully round ends.
  static const double bodyHeight = 60;
  static const double corner = 30;

  /// The left round block (a memory's cover, a tip's symbol tile), its inset and the gap to the lines.
  static const double coverSize = 40;
  static const double coverInset = 15;
  static const double coverTitleGap = 12;
  static const double tipIconSize = 22;

  /// The lines stop this far before the body's right end.
  static const double contentTrail = 20;

  /// With this much room beside the cover, a memory says when it was written too.
  static const double saysMoreFrom = 200;

  /// The tail: its sharp tip this far above the chevron, the chevron this far
  /// above the body's top, each flank's base this far either side of it, and
  /// how the flanks leave the tip (out, then down).
  static const double tipAboveChevron = 26;
  static const double chevronAboveBody = 10;
  static const double tailFlank = 46;
  static const double tipLean = 6;
  static const double tipDrop = 18;

  /// The body ends this far right of the chevron; at least [minLeft] left of
  /// it, at most [maxWidth] wide.
  static const double reach = 80;
  static const double minLeft = 150;
  static const double maxWidth = 440;

  /// The resting ⌄: its touch box, glyph, distance below the status bar,
  /// the pull's nudge, and its ink at rest (full inside a speaking bubble).
  static const double arrowTouch = 48;
  static const double arrowIcon = 20;
  static const double arrowBelowTop = 2;
  static const double arrowPullNudge = 2;
  static const double arrowRestAlpha = 0.62;

  /// The arrow fades over the first stretch of scroll (the pull only works at the top).
  static const double arrowScrollFade = 48;

  /// Flying back into the arrow: shrinks by this much toward the tail's tip and lifts this far.
  static const double flyShrink = 0.75;
  static const double flyLift = 20;

  /// Body colour = lerp(surfaceContainerHigh, the cover's base, this).
  static const double coverWash = 0.30;
}

/// Memories, the album-first journal pulled down from Home (Android
/// BackMotionTokens.Memories*, MemoriesTopBarTokens, MemoryCardTokens,
/// MemoryDiaryTokens, MemoriesLayoutTokens, MemoriesMorphTokens).
abstract final class MemoriesTokens {
  // ---- the reveal q (Home ⇄ Memories) ----
  /// Pull from Home: release past this fraction of the page, or faster than
  /// [revealFlingFraction] page heights a second, opens (RevealState defaults).
  static const double revealPositionThreshold = 0.5;
  static const double revealFlingFraction = 1.6;

  /// Overshoot past closed saturates at this fraction (iOS rubber band).
  static const double revealRubberBand = 0.30;

  /// Retreat to Home from the card body: commit past this travel (also the
  /// system back's full travel) or an upward release faster than [dismissFling] dp/s.
  static const double dismissTrigger = 112;
  static const double dismissFling = 600;

  /// The same from the 64 dp top bar.
  static const double barDismissTrigger = 56;
  static const double barDismissFling = 450;

  /// A flick back the other way at this speed (dp/s) returns, past any threshold.
  static const double flickBack = 350;

  /// Home waits behind the open deck at this scale / alpha.
  static const double homeBehindScale = 0.94;
  static const double homeBehindAlpha = 0.5;

  /// The bar leaves with the reveal: alpha 1 − hide × this, and slides this far.
  static const double barHideAlphaGain = 1.4;
  static const double barHideTravel = 120;

  // ---- the diary p (card ⇄ diary) ----
  /// p = travel / this.
  static const double diaryMorphDistance = 320;

  /// The first dp of a pull past the top of the diary text move p at half speed.
  static const double diaryPullBand = 24;

  /// The card's own pull-down: 0.3× rubber band, floored at −90 dp.
  static const double diaryRubberBand = 0.3;
  static const double diaryRubberBandFloor = 90;

  /// Touch slop of the router (prototype 8 dp).
  static const double touchSlop = 8;

  // ---- layout ----
  static const double mediumFrom = 600;
  static const double shortBelow = 760;
  static const double phoneCover = 256;
  static const double phoneCoverShort = 168;
  static const double phoneSeal = 96;
  static const double phoneSealShort = 72;
  static const double phoneAir1 = 59;
  static const double phoneAir1Short = 24;
  static const double mediumCoverMax = 360;
  static const double mediumCoverOffset = 580;
  static const double mediumSealRatio = 0.375;
  static const double sealMin = 96;
  static const double sealMax = 124;
  static const double mediumAir1Min = 24;
  static const double mediumAir1Max = 120;
  static const double mediumAir1Ratio = 0.2;

  // ---- spread (≥ 900 wide; phone landscape) ----
  static const double spreadFrom = 900;
  static const double landscapeBelow = 480;
  static const double spreadLeftRatio = 0.46;
  static const double spreadLeftMin = 400;
  static const double spreadLeftMax = 600;
  static const double spreadGutters = 104;
  static const double spreadMeasureMin = 360;
  static const double spreadMeasureMax = 560;
  static const double spreadCoverMin = 300;
  static const double spreadCoverOfLeft = 96;
  static const double spreadCoverOfHeight = 386;
  static const double spreadSealRatio = 0.4;
  static const double spreadMinCover = 200;
  static const double landscapeLeftMin = 280;
  static const double landscapeMeasureMin = 240;
  static const double landscapeMinCover = 88;
  static const double landscapeSealRatio = 0.55;
  static const double landscapeSealMin = 48;
  static const double landscapeSealMax = 72;
  static const double pillStartSpread = 32;
  static const double dotsEndSpread = 26;

  /// The left page: 32 each side; its citation 420 and album row 400 at most.
  static const double spreadPagePadding = 32;
  static const double spreadCiteMax = 420;
  static const double spreadAlbumMax = 400;
  static const double spreadGoHeight = 48;

  /// The right page: 40 in from the left page, ≥ 24 at its end, 44 under the ending.
  static const double spreadRightStart = 40;
  static const double spreadRightEndMin = 24;
  static const double spreadRightBottom = 44;
  static const double spreadCentreClearance = 160;
  static const double spreadRightMinTop = 24;
  static const double spreadLandscapeParagraphGap = 28;

  /// Ladder: the cover steps down by this until the left page fits.
  static const double spreadLadderStep = 8;

  /// Medium: the card in a 480 column, the diary in a 640 one.
  static const double cardColumn = 480;
  static const double diaryColumn = 640;

  // ---- top bar ----
  static const double barHeight = 64;
  static const double pillHeight = 36;
  static const double pillWidth = 88;
  static const double pillWidthDiary = 36;
  static const double hitHeight = 48;
  static const double pillStartPhone = 16;
  static const double pillStartMedium = 24;
  static const double dotsEndPhone = 12;
  static const double dotsEndMedium = 18;
  static const double dotPitch = 18;
  static const double dotBox = 32;
  static const double dotOverhang = 7;
  static const double dotSize = 7;
  static const double dotSizeCurrent = 12;
  static const double barCover = 40;
  static const double slotClearOfDots = 12;

  // ---- card ----
  static const double cardSidePadding = 28;
  static const double sealOverhangRight = 0.3;
  static const double sealOverhangBottom = 0.24;
  static const double excerptClear = 24;
  static const double excerptGap = 16;
  static const double excerptAttributionGap = 8;
  static const double buttonHeight = 48;
  static const double buttonGap = 10;
  static const double teaserBottom = 40;
  static const double teaserBottomShort = 28;
  static const double diaryTonalAlpha = 0.14;
  static const double coverCornerCard = 8;
  static const double coverCornerBar = 4;

  // ---- diary ----
  static const double diarySide = 24;
  static const double diaryTopInset = 12;
  static const double diaryBottomInset = 100;
  static const double diaryEmblem = 48;
  static const double diaryEmblemGap = 14;
  static const double diaryHeadGap = 28;
  static const double diaryHeadGapWithAsk = 24;
  static const double diaryParagraphTop = 10;
  static const double diaryRowMin = 48;
  static const double diaryRowBleed = 12;
  static const double diaryEndGap = 56;
  static const double diaryRunOut = 28;
  static const double diaryRunOutBottom = 22;
  static const double diaryStatGap = 48;
  static const double diaryStatRunGap = 16;
  static const double diaryGoTop = 32;
  static const double diaryBottomFade = 40;
  static const double diaryLinerColumn = 40;
  static const double diaryWriterInset = 14;
  static const double diaryRailWidth = 2;

  // ---- morph (choreography windows of p, not back thresholds) ----
  static const double titleHold = 0.2;
  static const double titleSwapFrom = 0.42;
  static const double titleSwapTo = 0.78;
  static const double emblemSwapFrom = 0.6;
  static const double emblemSwapTo = 0.95;
  static const double albumRowLift = 36;
  static const double albumRowFadeTo = 0.32;
  static const double teaserDrop = 56;
  static const double teaserFadeTo = 0.3;
  static const double excerptFadeTo = 0.26;
  static const double blockFadeFrom = 0.26;
  static const double blockFadeStep = 0.04;
  static const double blockFadeTo = 0.92;
  static const double blockStagger = 28;
  static const double blockLagExtra = 36;
  static const double slotAFadeTo = 0.45;
  static const double slotALift = 6;
  static const double slotBFadeFrom = 0.55;
  static const double slotBFadeTo = 0.92;
  static const double slotBDrop = 10;
  static const double pillNarrowTo = 0.6;
  static const double pillLabelFadeTo = 0.4;
  static const double reducedSwap = 0.5;

  /// Fallback A: the album-name title flies to the bar's album name and is gone by here.
  static const double albumTitleFadeFrom = 0.36;
  static const double albumTitleFadeTo = 0.72;

  /// The 96's "Avg." caption leaves first (by this much of its travel).
  static const double captionFadeTo = 0.4;

  /// The flying cover hands over to the bar's 40 dp cover inside
  /// [coverFloorFrom]…1 / [coverSwapFrom]…[coverSwapTo] of its flight.
  static const double coverSwapFrom = 0.62;
  static const double coverSwapTo = 0.9;
  static const double coverFloorFrom = 0.75;

  /// The page's own cover belongs to the bar once it flies: its alpha meets the bar's parallax this fast.
  static const double coverParallaxLead = 5;

  /// Diary blocks past this index share its timing.
  static const int blockMaxIndex = 6;

  /// Frozen collapse (a diary closed with its title under the bar): the cover
  /// waits in the bar until the sinking text is gone (fp = p / [frozenCoverSpan]),
  /// the text fades over [frozenTextFadeFrom] + k·step … [frozenTextFadeTo], the
  /// card's title and emblem come back over [frozenCardFadeFrom]…[frozenCardFadeTo].
  static const double frozenCoverSpan = 0.55;
  static const double frozenTextFadeFrom = 0.55;
  static const double frozenTextFadeStep = 0.02;
  static const double frozenTextFadeTo = 0.95;
  static const double frozenCardFadeFrom = 0.3;
  static const double frozenCardFadeTo = 0.55;

  /// Frozen: the diary's scroll returns to its top, unseen, below this p.
  static const double frozenResetBelow = 0.05;

  /// The diary is composed (and drawn) above this p.
  static const double diaryHiddenBelow = 0.0005;

  /// The card's title and buttons take taps only below this p.
  static const double cardInputBelow = 0.05;

  /// Slot B's album line (15 × 1.3) and artist line (13 × 1.3): fallback A's flight lands on the first.
  static const double barAlbumLine = 19.5;
  static const double barArtistLine = 16.9;

  /// Slot B: the album column, then this gap and the 18 dp ⌄.
  static const double slotBChevronGap = 6;
  static const double slotBChevron = 18;

  /// The award starts once the reveal is this open (q ≤ this).
  static const double awardRevealGate = 0.15;
}

/// The Memories deck's aurora (MemoriesAuroraBackground.kt): three radial
/// blooms in the cards' palettes, turned by the pager's position.
abstract final class MemoriesAuroraTokens {
  /// A bloom's core alpha cap: dark (screen-blended) / light (over).
  static const double alphaDark = 0.26;
  static const double alphaLight = 0.2;

  /// One memory turns the orbit a little under a fifth; the breath follows at its own pace.
  static const double driftPerPage = 0.18;
  static const double breathPerPage = 1.9;

  /// The blooms' anchors, as fractions of the deck (x, y): base, accent, their mix.
  static const List<(double, double)> anchors = [(0.24, 0.22), (0.78, 0.44), (0.34, 0.80)];

  /// Each bloom's orbit: this share of the width / height around its anchor.
  static const double orbitX = 0.20;
  static const double orbitY = 0.16;

  /// The vertical orbit runs this much faster than the horizontal one.
  static const double orbitYRate = 1.3;

  /// Radius: half the longest side, give or take the wobble, smaller for each deeper bloom.
  static const double radius = 0.5;
  static const double radiusWobble = 0.12;
  static const double depthStep = 0.18;

  /// Below this presence nothing is drawn.
  static const double minPresence = 0.01;

  /// The deck counts as gone once Memories is this far retreated (q).
  static const double hiddenReveal = 0.999;
}

/// Library root, Compact (LibraryScreen.kt, LibraryFilterRow.kt, ExpressiveComponents.kt, SongListItem.kt; iOS LibraryView, SearchView).
abstract final class LibraryTokens {
  /// ExpressiveSegmentChip: height, corner, padding (h / v), gap between chips.
  static const double chipHeight = 44;
  static const double chipCorner = 18;
  static const double chipPaddingH = 16;
  static const double chipPaddingV = 10;
  static const double chipGap = 8;

  /// LibraryFilterRow: the ✕ glyph.
  static const double clearIcon = 20;

  /// The grid: column / row gaps, top padding, cover → title.
  static const double gridGutterH = 12;
  static const double gridGutterV = 16;
  static const double gridTopPadding = 8;
  static const double coverToTitle = 5;

  /// A short shelf's grown cells (LibrarySparseGrid.kt): never fewer columns
  /// than this, and the sort row it counts above the first row.
  static const int sparseMinColumns = 3;
  static const double sparseSortRow = 48;

  /// Albums' kind filter row (All / Albums / Singles & EPs / Compilations, PR #343) under the sort row:
  /// the room it keeps below itself before the first row of covers.
  static const double kindFilterBottom = 12;

  /// floatingBottomGroupContentPadding: room the list keeps over the bottom bar.
  static const double bottomGroupPadding = 108;

  /// LibraryScrollerTopInset: the fast scroller's track starts this far into the grid.
  static const double scrollerTopInset = 8;

  /// LibrarySortRow: the press area bleeds this far past the label (padded, then pulled back).
  static const double sortRowPressBleed = 8;

  /// The grid / list switch (LibraryLayoutToggle): its 20 mark in a 48 button whose padding reaches
  /// this far into the page margin, so the mark's edge sits on the page's.
  static const double layoutToggleIcon = 20;
  static const double layoutTogglePressBleed = 14;

  /// The collection as rows (LibraryCollection.kt, LibraryMorphCell.kt): the row's artwork (and height),
  /// artwork → text, text → the end marks, the gap between rows, and past Compact the narrowest row
  /// (rows sit side by side).
  static const double listThumb = 56;
  static const double listTextGap = 12;
  static const double listTrailingGap = 8;
  static const double listRowGap = 12;
  static const double listMinWidth = 320;

  /// A view's loading / empty line in the collection: never shorter than this.
  static const double statusMinHeight = 160;

  /// SongListItem: padding (h / v), the Thumb cover, cover → text.
  static const double rowPaddingH = 16;

  /// Add to library's spinner (TrackLibraryButton, 22).
  static const double libraryAddProgress = 22;

  /// The line under a song after Add to library starts under its title (Android 76).
  static const double libraryAddFeedbackStart = 76;
  static const double libraryAddFeedbackBottom = 10;

  /// The hairline between the search scopes and the type chips (Android SearchFilterDividerHeight).
  static const double searchScopeDividerHeight = 24;
  static const double rowPaddingV = 10;
  static const double rowThumb = 48;
  static const double rowGap = 12;

  /// ExpressiveMetaPill: padding (h / v), its surfaceContainerHighest alpha.
  static const double metaPillPaddingH = 10;
  static const double metaPillPaddingV = 6;
  static const double metaPillAlpha = 0.9;
}

/// The empty, waiting and error states' doodles (ui/component/doodle/Doodle.kt, EmptyDoodles.kt and the
/// pages that place them, PR #440): no panel, the line centred under the doodle.
abstract final class DoodleTokens {
  /// How wide a page's doodle gets (DoodleMaxWidth), and the gap to its words (EmptyDoodleColumn).
  static const double maxWidth = 220;
  static const double gap = 16;

  /// The words' side room on an empty page (EmptyState: 24 a side, so the doodle measures 48 narrower).
  static const double linePaddingH = 24;

  /// Room an empty view keeps for its line (and some air) under the doodle (EmptyLineReserve).
  static const double emptyLineReserve = 96;

  /// Room an error keeps for its message, buttons and diagnostics: Library and its search
  /// (ErrorReserve), Home, a detail page and Memories.
  static const double libraryErrorReserve = 180;
  static const double homeErrorReserve = 140;
  static const double detailErrorReserve = 120;
  static const double memoriesErrorReserve = 120;

  /// Memories with nothing kept, and Now Playing with nothing to play: one line under the doodle.
  static const double oneLineReserve = 64;

  /// The lyrics page's no-lyrics doodle (LyricsDisplay: smaller, it sits beside the cover); the
  /// full-screen lyrics take a page's.
  static const double lyricsWidth = 180;
  static const double lyricsGap = 12;
  static const double lyricsReserve = 48;

  /// The empty playlist's cassette (PlaylistDoodleSize): smaller, it sits under the hero; the room its
  /// line keeps under it.
  static const double playlistWidth = 160;
  static const double playlistGap = 12;
  static const double playlistReserve = 48;
}

/// Library search (LibraryScreen.kt search results; iOS SearchView).
abstract final class SearchTokens {
  /// LibrarySearchFilterRow's vertical padding: it sits this far under the field.
  static const double filterRowPaddingV = 8;

  /// SearchResultsBottomReserve.
  static const double resultsBottomReserve = 24;

  /// SectionHeader: padding above / below.
  static const double sectionHeaderTop = 18;
  static const double sectionHeaderBottom = 6;

  /// The All page (owner 2026-11-20, #Yoin:#18): each section shows at most
  /// this many rows of Home-style tiles, of which at most [allMaxWide] are 1×2
  /// (a note or memory beside its cover). Counts, not lengths (ALL_MAX_ROWS / ALL_MAX_WIDE).
  static const int allMaxRows = 4;
  static const int allMaxWide = 3;

  // The tiles (Android LibrarySearchTiles.kt; Dart-only until the Kotlin side takes them).

  /// Between tiles in a row, and under each row (TileGap / TileRowGap).
  static const double tileGap = 12;
  static const double tileRowGap = 16;

  /// The tiled pages' side margin and top padding.
  static const double tilePageSide = 16;
  static const double tilePageTop = 8;

  /// A section header's end inset (its Show all carries its own padding) and Show all's padding.
  static const double tileHeaderEnd = 4;
  static const double showAllPaddingH = 12;
  static const double showAllPaddingV = 6;

  /// Cover → caption, and the words' top inset beside a 1×2's cover.
  static const double tileCaptionGap = 6;
  static const double tileSideTop = 2;
  static const double tileSideSpacing = 2;

  /// Lines of a note or memory's words: in All's 1×2, and in the Memories list.
  static const int tileTextLines = 4;
  static const int memoriesTextLines = 6;

  /// The memory mark beside a title (a Spotify cover wears none) and beside a 1×2's score.
  static const double inlineMarkSize = 12;
  static const double inlineMarkGap = 4;
  static const double sideMarkSize = 16;
  static const double sideMarkGap = 6;
  static const double inlineMarkStroke = 1.25;
  static const double inlineMarkDash = 2;
  static const double inlineMarkDashGap = 1.5;

  /// Another account's light badge.
  static const double otherAccountBadge = 8;
  static const double otherAccountBadgeGap = 4;

  /// The best-match card.
  static const double bestCorner = 28;
  static const double bestMarginTop = 8;
  static const double bestMarginBottom = 4;
  static const double bestPadding = 16;
  static const double bestArt = 104;
  static const double bestTextStart = 16;
  static const double bestMemoryTop = 6;

  /// Memories with nothing matching: the empty line's padding.
  static const double memoriesEmptyPadding = 24;

  /// The All page's columns past a phone: the Library grid's smallest cell
  /// (landscape handset: [tileMinCellCompactHeight]), between 3 and [tileMaxColumns].
  static const double tileMinCell = 96;
  static const double tileMinCellCompactHeight = 100;
  static const int tileMinColumns = 3;
  static const int tileMaxColumns = 8;

  /// The marker-pen ink under a hit, as fractions of the line's height.
  static const double markerOverhang = 0.12;
  static const double markerTopStart = 0.40;
  static const double markerTopEnd = 0.34;
  static const double markerBottomEndInset = 0.04;
  static const double markerBottomEnd = 0.06;
  static const double markerBottomStartInset = 0.05;
  static const double markerBottomStart = 0.02;
  static const double markerStroke = 0.10;
}

/// Settings' account list (HarmonyOS v1; the Kotlin side has no Settings
/// tokens yet — add these there when it follows).
abstract final class SettingsTokens {
  static const double pagePadding = 16;
  static const double sectionTop = 8;
  static const double sectionLabelInset = 8;
  static const double sectionLabelGap = 12;
  static const double rowPadding = 16;
  static const double rowGap = 2;
}

/// Corner radii (Shape.kt YoinArtworkShapes / YoinContainerShapes).
abstract final class ShapeTokens {
  static const double thumb = 4;
  static const double cover = 4;
  static const double hero = 8;
  static const double nowPlayingCover = 16;
  static const double card = 16;
  static const double panel = 20;
  static const double listRow = 12;
}

/// One text style: size and line height, static-cut weight, tracking.
final class TypeStyleToken {
  const TypeStyleToken(this.size, this.lineHeight, this.weight, this.letterSpacing);

  final double size;
  final double lineHeight;
  final int weight;
  final double letterSpacing;
}

/// The M3 type scale set in Google Sans Flex (Type.kt YoinTypography).
abstract final class TypeTokens {
  /// Set solid: 0 tracking, except a hair on the two smallest labels.
  static const double letterSpacing = 0;
  static const double smallLabelLetterSpacing = 0.1;

  static const displayLarge = TypeStyleToken(57, 64, 400, letterSpacing);
  static const displayMedium = TypeStyleToken(45, 52, 400, letterSpacing);
  static const displaySmall = TypeStyleToken(36, 44, 400, letterSpacing);
  static const headlineLarge = TypeStyleToken(32, 40, 400, letterSpacing);
  static const headlineMedium = TypeStyleToken(28, 36, 400, letterSpacing);
  static const headlineSmall = TypeStyleToken(24, 32, 400, letterSpacing);
  static const titleLarge = TypeStyleToken(22, 28, 400, letterSpacing);
  static const titleMedium = TypeStyleToken(16, 24, 500, letterSpacing);
  static const titleSmall = TypeStyleToken(14, 20, 500, letterSpacing);
  static const bodyLarge = TypeStyleToken(16, 24, 400, letterSpacing);
  static const bodyMedium = TypeStyleToken(14, 20, 400, letterSpacing);
  static const bodySmall = TypeStyleToken(12, 16, 400, letterSpacing);
  static const labelLarge = TypeStyleToken(14, 20, 500, letterSpacing);
  static const labelMedium = TypeStyleToken(12, 16, 500, smallLabelLetterSpacing);
  static const labelSmall = TypeStyleToken(11, 16, 500, smallLabelLetterSpacing);

  /// The variable font's opsz range; opsz follows the type size inside it.
  static const double opticalSizeMin = 6;
  static const double opticalSizeMax = 144;

  /// D2 (owner, option C): titles this size and larger (the display / headline roles, the big rounded
  /// titles) are cut at [displayOpticalSize]; smaller text is unchanged.
  static const double displayMinSize = 24;

  /// The display master's optical size: tighter Latin fitting (about 3–5 % narrower), finer joins. CJK falls
  /// back to other fonts and draws as before.
  static const double displayOpticalSize = 72;
}

/// A spring: damping ratio and stiffness (s⁻², Compose units, mass 1).
final class SpringToken {
  const SpringToken(this.damping, this.stiffness);

  final double damping;
  final double stiffness;
}

/// Motion. The spatial / effects buckets are M3's MotionScheme.expressive()
/// and standard(); the rest are Yoin's own springs.
abstract final class MotionTokens {
  static const expressiveFastSpatial = SpringToken(0.6, 800);
  static const expressiveDefaultSpatial = SpringToken(0.8, 380);
  static const expressiveSlowSpatial = SpringToken(0.8, 200);
  static const expressiveFastEffects = SpringToken(1, 3800);
  static const expressiveDefaultEffects = SpringToken(1, 1600);
  static const expressiveSlowEffects = SpringToken(1, 800);

  static const standardFastSpatial = SpringToken(0.9, 1400);
  static const standardDefaultSpatial = SpringToken(0.9, 700);
  static const standardSlowSpatial = SpringToken(0.9, 300);

  /// The Now Playing stage reshape: fast, near-critical.
  static const stageSettle = SpringToken(0.85, 700);

  /// Artwork dissolve: critically damped, slow.
  static const artworkDissolve = SpringToken(1, 45);

  /// Home edit mode's kick: light, ringing.
  static const homeEditKick = SpringToken(0.3, 450);

  /// Seam halftone flow settle (critically damped equivalent).
  static const double seamFlowSettleStiffness = 90;

  /// The landing mascot's own springs (YoinMotion.mascot*Spring; a character,
  /// not a surface): land = the fins flying into the mark; gesture = a wave,
  /// a nod, a cheer; hop = the vertical kick of a nod or a cheer; shake = the
  /// head ringing out a "no" (also the refused form's sideways shake).
  static const mascotLand = SpringToken(0.62, 340);
  static const mascotGesture = SpringToken(0.5, 420);
  static const mascotHop = SpringToken(0.42, 520);
  static const mascotShake = SpringToken(0.18, 520);

  /// Predictive back settle: low-bouncy, medium-low stiffness × this.
  static const double predictiveBackSpeedMultiplier = 1.3;

  /// Fast scroller: hides this long after scrolling and holding stop, sliding toward the edge.
  static const int fastScrollerHideDelayMs = 1600;
  static const double fastScrollerHideSlide = 32;

  /// Content filling in place, its container's size and place fixed (YOI-99: a
  /// share-elsewhere tile's answer replacing its skeleton): a cross-fade on the
  /// standard curve (Android YoinMotion.FILL_IN_PLACE_MS). Dart-only.
  static const int fillInPlaceMs = 220;
}

/// The shared sheets: the queue sheet's editing (QueueSheet.kt), the song
/// sheet (TrackMenu.kt) and Add to playlist (AddToPlaylistSheet.kt).
abstract final class SheetTokens {
  /// QueueRowHeight: every queue row is this tall, so a drag reads its slot from its offset alone.
  static const double queueRowHeight = 64;
  static const double queueCover = 48;
  static const double queueRowPaddingH = 24;

  /// The drag handle's touch box, and the row's end padding when it shows.
  static const double queueHandleBox = 48;
  static const double queueHandlePaddingEnd = 8;

  /// Swipe to remove: past this fraction of the row's width, or flung faster
  /// than this (px/s), the row leaves.
  static const double swipeRemoveFraction = 0.4;
  static const double swipeRemoveVelocity = 800;

  /// TrackMenuCoverSize, TrackMenuRowHeight, TrackMenuRowGap, TrackMenuGroupGap, TrackMenuQuickHeight.
  static const double trackMenuCover = 56;
  static const double trackMenuRowHeight = 56;
  static const double trackMenuRowGap = 2;
  static const double trackMenuGroupGap = 12;
  static const double trackMenuQuickHeight = 76;

  /// ButtonGroupDefaults.ConnectedSpaceBetween: the top row's gap.
  static const double trackMenuQuickGap = 2;

  /// The song sheet's side padding, row padding (h), icon → label, cover → text.
  static const double trackMenuPaddingH = 16;
  static const double trackMenuRowPaddingH = 20;
  static const double trackMenuIconGap = 16;

  /// TrackMenuRecordHeight: the record row's bar across, and its note button (Now Playing's 48, smaller).
  static const double trackMenuRecordHeight = 40;

  /// The record row's bar → note button (TrackMenuRecordRow's spacedBy).
  static const double trackMenuRecordGap = 8;

  /// TrackMenuRecordScoreEndPadding: the score's room from the bar's end, inside the 20 end cap's straight part.
  static const double trackMenuRecordScoreEndPadding = 16;

  /// A lying bar's start words (ColumnBarLabelLayer atStart): in from the start, and stopping this far before the
  /// end, where the number sits (StartLabelEndReserve).
  static const double trackMenuRecordStartPadding = 16;
  static const double trackMenuRecordStartEndReserve = 64;

  /// Settings-style segmented group: outer corner, inner corner.
  static const double segmentOuterCorner = 20;
  static const double segmentInnerCorner = 4;

  /// Add to playlist's Saved in sheet (PlaylistPickerSheet.kt, YOI-49): the 56 dp cover, a row's
  /// minimum height and padding (h / v), cover → text; the title row's height and padding (start /
  /// end); the checking indicator; the toggle mark's box, its shape, glyph and stroke, the pending
  /// dot; Find and Sort's height and padding; the column wide windows get (a dialog's width).
  static const double playlistThumb = 56;
  static const double playlistRowMinHeight = 72;
  static const double playlistRowPaddingH = 16;
  static const double playlistRowPaddingV = 8;
  static const double playlistRowGap = 14;
  static const double playlistTitleRowHeight = 56;
  static const double playlistTitleStart = 24;
  static const double playlistTitleEnd = 12;
  static const double playlistCheckingIndicator = 28;
  static const double playlistMarkBox = 32;
  static const double playlistMarkShape = 26;
  static const double playlistMarkGlyph = 18;
  static const double playlistMarkStroke = 1.75;
  static const double playlistPendingDot = 10;
  static const double playlistFindHeight = 48;
  static const double playlistFindPaddingH = 16;
  static const double playlistSheetMaxWidth = 560;

  /// A playlist's name at Spotify's size (owner 2026-12-07: ~17sp regular): bodyLarge one step up.
  static const double playlistRowTitleScale = 17 / 16;

  /// Devices sheet (DevicesSheet.kt): header padding (start / top / end / bottom), list
  /// padding (h / top / bottom), row gap; a row's padding (h / v), icon, icon → text,
  /// trailing box, spinner and its stroke; a disabled row's alpha; a message's padding.
  static const double devicesHeaderStart = 24;
  static const double devicesHeaderTop = 8;
  static const double devicesHeaderEnd = 12;
  static const double devicesHeaderBottom = 4;
  static const double devicesListPaddingH = 16;
  static const double devicesListTop = 8;
  static const double devicesListBottom = 16;
  static const double devicesRowGap = 6;
  static const double deviceRowPaddingH = 16;
  static const double deviceRowPaddingV = 14;
  static const double deviceIcon = 22;
  static const double deviceIconGap = 12;
  static const double deviceTrailing = 24;
  static const double deviceSpinner = 18;
  static const double deviceSpinnerStroke = 2;
  static const double deviceDisabledAlpha = 0.6;
  static const double devicesMessagePaddingH = 8;
  static const double devicesMessagePaddingV = 2;
  static const double devicesEmptyPaddingV = 12;
}

/// Library's New playlist button (M3 ExtendedFloatingActionButton, LibraryScreen.kt PlaylistsTabContent).
abstract final class PlaylistFabTokens {
  static const double height = 56;
  static const double corner = 16;
  static const double paddingH = 16;
  static const double iconGap = 12;
  static const double elevation = 3;
  static const double endMargin = 16;
}

/// The user's own Memory title editor (Android showcase MemoryTitleEditor +
/// DiaryWriterTokens it shares).
abstract final class MemoryTitleTokens {
  /// The empty field's hint (DiaryWriterTokens.PlaceholderAlpha).
  static const double placeholderAlpha = 0.7;

  /// Above the Cancel / Save row.
  static const double rowTop = 6;

  /// The edit row's height: its 48 dp hit row plus [rowTop].
  static const double rowHeight = 54;

  /// The journal Save pill (DiaryWriterTokens.PillHeight).
  static const double pillHeight = 36;

  /// Air kept between the title block and the keyboard (DiaryWriterTokens.ImeClearance).
  static const double imeClearance = 24;

  /// What a scrolled field keeps visible under it: the row and the clearance.
  static const double scrollClearance = rowHeight + imeClearance;

  /// Above the album name a written title brings onto the card (MemoryCardMetrics.albumTop).
  static const double cardAlbumTop = 20;
  static const double cardAlbumTopShort = 16;

  /// The album name under a written title on the spread's left page (spreadAlbumStyle).
  static const double spreadAlbum = 20;
  static const double spreadAlbumTight = 18;
}

/// All Memories, the memory ledger (Android ui/memories/ledger
/// MemoryLedgerScreen, MemoryGridView, ui/home/HomeMemoryLedger).
abstract final class MemoryLedgerTokens {
  // ---- the grid ----
  static const double weekGap = 5;
  static const double dayGap = 3;

  /// The gap between a month's four quads.
  static const double monthQuadGap = 2;

  /// The grid's cap on the page: phone / large screen.
  static const double gridMax = 640;
  static const double gridMaxWide = 760;

  // ---- the page ----
  static const double pageSide = 16;
  static const double pageTop = 8;
  static const double pageBottom = 24;
  static const double statsTop = 8;
  static const double gridTop = 24;
  static const double barTop = 20;
  static const double barBottom = 4;
  static const double sinceTop = 28;
  static const double emptyTop = 32;
  static const double statGap = 12;
  static const double statGapWide = 24;
  static const double statFigure = 24;
  static const double statFigureWide = 40;

  /// The view / sort buttons under the grid.
  static const double menuHeight = 36;
  static const double menuIcon = 18;

  /// Month headers on the timeline, phone / large screen.
  static const double monthHeader = 30;
  static const double monthHeaderWide = 40;
  static const double monthTop = 36;
  static const double monthTopWide = 48;

  /// The least rule left on either side of the quiet months' line.
  static const double quietRuleMin = 24;

  /// A timeline album's cover: this share of the column on a phone, capped.
  static const double timelineCoverShare = 0.66;
  static const double timelineCoverMax = 300;
  static const double timelineCoverCorner = 16;
  static const double cardCorner = 20;
  static const double cardCoverCorner = 12;
  static const double noteCorner = 24;
  static const double listAlbumCover = 56;
  static const double listSongCover = 40;
  static const double songCardCover = 44;
  static const double noteCover = 32;

  /// Another account's "From …" line (Android ledger FromLine): its mark, the
  /// gap after it, and the gap after a timeline card's date.
  static const double fromMark = 14;
  static const double fromMarkGap = 4;
  static const double fromAfterDate = 10;

  /// The gap above a scores card's "From …" lines (the card's 6dp rhythm).
  static const double fromInScores = 6;

  // ---- Home's Memories card ----
  static const double homeCardMax = 560;
  static const double homeCardCorner = 28;

  // ---- the grid's lift into the top bar (MemoryGridLift.kt) ----
  /// Past this many rows the bar's squares would be specks; extra squares then share places.
  static const int liftMaxBarRows = 8;

  /// How far into the lift the bar counts as formed (white bar content, light status bar icons).
  static const double liftFormed = 0.5;

  /// The spread of the squares' take-offs, oldest first (share of the lift).
  static const double liftLag = 0.1;

  /// A square's corner in flight, as a share of its side (gone as it lands).
  static const double liftCorner = 0.18;

  /// The black veil under the formed bar's title.
  static const double liftVeil = 0.24;
}

/// Now Playing FOCUS (tap the cover; NowPlayingBudget.kt focus solver,
/// FocusRetreat.kt, NowPlayingScreen.kt focus idle) and the lyrics outro
/// (UpNextTiming.kt, LastLineStretch.kt, LyricsFullscreenPane.kt).
abstract final class NowPlayingFocusTokens {
  /// The cover's top margin never drops below this; the air under the
  /// transport + hero in focus (nominal / min).
  static const double topMin = 12;
  static const double bottomNominal = 20;
  static const double bottomMin = 8;

  /// Short windows (one resting lyric line): the cover's top in focus.
  static const double topShort = 16;

  /// Focus lyrics: printed this much larger, the current line pinned to the
  /// top with one whole line above; three clean lines, or two.
  static const double lyricScale = 1.6;
  static const double lyricsAnchorFraction = 0;
  static const int linesAbove = 1;
  static const int cleanLines = 3;
  static const int minCleanLines = 2;

  /// Equal margins hold while the cover keeps this share of its resting size;
  /// the transport's narrowest designed width.
  static const double equalMarginCoverKeep = 0.7;
  static const double minColumn = 272;

  /// The top bar lifts this far as it retreats (fade over the first 1/1.4).
  static const double retreatLift = 10;
  static const double retreatFadeRate = 1.4;

  /// The rating column slides this far toward the end as it retreats.
  static const double ratingRetreatShift = 72;

  /// The pills sink this far as they retreat.
  static const double pillRetreatDrop = 8;

  /// Focus at ease: this long without a touch while synced lyrics play.
  static const int idleMs = 4000;

  /// Focus lyrics: the line just sung and the ones before it.
  static const double aboveAlpha = 0.42;
  static const double farAboveAlpha = 0.12;
  static const double fadeTop = 12;

  /// Lyrics outro: the next song shows from this long before the end, hands
  /// over this long before it (never closer than the min lead); the last line
  /// keeps the stage at least this long; quantized steps; tick slack.
  static const int upNextRevealLeadMs = 10000;
  static const int upNextHandoffLeadMs = 1400;
  static const int upNextHandoffMinLeadMs = 900;
  static const int upNextMinLastLineMs = 2000;
  static const int upNextRevealSteps = 24;
  static const int upNextHandoffTickSlackMs = 300;

  /// The next title surfaces faintly in the outro's second half, rising this far.
  static const double upNextRevealAlpha = 0.4;
  static const double upNextRevealLateStart = 0.5;
  static const double upNextRise = 28;
  static const double upNextRiseWindow = 24;
  static const double upNextGap = 24;

  /// The held last line widens by this much at the outro's peak.
  static const double lastLineStretchMax = 0.08;
}

/// Now Playing's focus effects (LyricHalftone.kt, NowPlayingSpine.kt,
/// TransportPulse.kt): the lyric halftone's dots, the spine on short
/// windows, and where a new song's first line lands for the background.
abstract final class NowPlayingEffectTokens {
  /// Focus prints every lyric line through a grid of dots this far apart.
  static const double lyricDotsCell = 4;

  /// At or above this radius a 4 dp cell is fully covered: solid text, no mask.
  static const double lyricDotsSolid = 3;

  /// Where the current line starts developing from.
  static const double lyricDotsDevelopFrom = 1;

  /// Other lines' resting dots; fuller on tablets and the fold's inner screen
  /// (medium width AND height); the next lines readable; under the transport loose.
  static const double lyricDotsRest = 1.3;
  static const double lyricDotsRestLarge = 1.8;
  static const double lyricDotsReadable = 2.2;
  static const double lyricDotsLoose = 1;

  /// How many lines after the current one print as [lyricDotsReadable].
  static const int lyricDotsReadableLines = 2;

  /// How many lines before the current one print as [lyricDotsReadable]: the
  /// line just sung stays readable; the lines above it rest as fine dots.
  static const int lyricDotsReadableLinesAbove = 1;

  /// The current line develops dots → solid, a sung line breaks back (EaseOutCubic).
  static const int lyricDotsDevelopMs = 700;
  static const int lyricDotsBreakMs = 600;

  /// The spine shows only in a band at least this wide between the cover and the rating bar.
  static const double spineMinWidth = 24;

  /// The air beside the band: before the rating bar, and on the cover's side too where the room between
  /// them is [spineFillRoom] or more (a block of text stands clear of both).
  static const double spineAir = 12;

  /// [spineAir] before the rating bar, from its column's edge: the bar stands inside its column.
  static const double spineAirBeforeRating =
      spineAir - (NowPlayingTokens.phoneRatingColumn - NowPlayingTokens.ratingBarWidth) / 2;
  static const double spineFillRoom = 84;

  /// A fact rests this long; one longer than the band waits, then pans at this speed.
  static const int spineDwellMs = 9000;
  static const int spinePanDelayMs = 1200;
  static const double spinePanSpeed = 18;

  /// A swipe moves the fact at this share of the finger, never past the
  /// reach, and steps past the step of finger travel.
  static const double spineSwipeDamping = 0.15;
  static const double spineSwipeReach = 14;
  static const double spineSwipeStep = 32;

  /// The band's ends fade over this much; nothing is cut.
  static const double spineFadeEdge = 20;

  /// Where a new song's title lands below the top of the expanded lyrics page
  /// (48 top padding + half a title card), and the compact window's first line.
  static const double lyricsPageLandingFromTop = 84;
  static const double lyricsWindowLandingFromTop = 28;
}

/// Pointer and keyboard input on PC windows (MateBook 2in1, later Windows):
/// the M3 state layers (hover 8 %, focus 10 %) and focus indicator (3 dp,
/// 2 dp outside the target), and the keyboard seek step (Now Playing ←/→).
abstract final class DesktopInputTokens {
  static const double hoverStateLayerAlpha = 0.08;
  static const double focusStateLayerAlpha = 0.10;
  static const double focusRingWidth = 3;
  static const double focusRingOffset = 2;

  /// The ring's corner where the target's own shape isn't known.
  static const double focusRingCorner = 12;

  static const int seekStepMs = 5000;
}

/// The desktop shell's context menu (desktopApp shell/ContextMenu.kt, the popup spec's Menu): [width] wide,
/// [rowHeight] rows radius [rowCorner] inside a [padding] inset on a [corner] surface; the head's cover.
abstract final class DesktopMenuTokens {
  static const double width = 248;
  static const double padding = 6;
  static const double corner = 16;
  static const double rowHeight = 32;
  static const double rowCorner = 10;
  static const double rowPaddingH = 10;
  static const double icon = 18;
  static const double iconGap = 12;
  static const double headCover = 40;
  static const double headGap = 10;
  static const double dividerInsetH = 10;
  static const double dividerInsetV = 4;
  static const double dividerAlpha = 0.7;
  static const double hairlineAlpha = 0.5;
  static const double elevation = 6;

  /// From the window's edges: a menu that would cross one flips to the pointer's other side, then clamps.
  static const double margin = 8;

  /// Opening: a fade and a [scaleFrom] → 1 scale from the pointer's corner; closing a little faster.
  static const double scaleFrom = 0.94;
  static const Duration open = Duration(milliseconds: 150);
  static const Duration close = Duration(milliseconds: 100);
}

/// Repeat off's line across the play-mode symbol (`:shared` YoinTokens.RepeatOffSlash): fractions of the
/// symbol's shorter side.
abstract final class RepeatOffSlashTokens {
  /// The line's width: Yoin Symbols' own line, 1.5 on the 24 artboard.
  static const double stroke = 0.0625;

  /// The gap it cuts in the symbol, in line widths (the line included).
  static const double halo = 2.2;

  /// From the symbol's corners to the line's ends: as far as the repeat arrows reach.
  static const double inset = 0.18;
}

/// The desktop shell (Android ui/desktop/DesktopShellMetrics.kt, DesktopLayout.kt, DesktopPlayerBar.kt,
/// DesktopRail.kt, AlbumDesktopOverview.kt, HomeMemoryDeck.kt; prototype V1 "tinted rooms", owner
/// 2026-12-03): the title row, three rounded rooms over a full-width playback bar, and full-window Focus.
/// Android-only constants so far (not in `:shared` YoinTokens.kt).
abstract final class DesktopShellTokens {
  /// The smallest window the shell takes; anything narrower or shorter is the touch shell.
  static const double minWidth = 960;
  static const double minHeight = 600;

  /// Between the rooms, and from the rooms to the window's edges.
  static const double gap = 8;

  /// The title row without a caption bar: this far from the top, this tall.
  static const double stripTop = 6;
  static const double stripHeight = 44;

  /// The rooms start this far below the title row.
  static const double roomsGap = 6;

  /// The Library panel collapsed: the rail of covers.
  static const double railWidth = 76;

  /// The Library panel open (YOI-93, the Mac's ShellLayout): its least width (the head and the chips fit), its
  /// first width, and its most, this share of the window. Dragged narrower than half way between the rail and
  /// [libraryMinOpen] it snaps to the rail.
  static const double libraryMinOpen = 264;
  static const double libraryDefaultWidth = 320;
  static const double libraryMaxShare = 0.45;

  /// From this width the panel's rows say what each item is at their end.
  static const double libraryKindMinWidth = 400;

  /// The rail and the panel cross-fade as the Library's edge moves: the rail is gone [railFadeSpan] past its
  /// width; the panel shows from [panelFadeFrom], fully [panelFadeSpan] later.
  static const double railFadeSpan = 70;
  static const double panelFadeFrom = 130;
  static const double panelFadeSpan = 90;

  /// The open panel's head (title and keys), its keys, the search field and the chips.
  static const double libraryHeadStart = 16;
  static const double libraryHeadEnd = 8;
  static const double libraryHeadTop = 10;
  static const double libraryKey = 36;
  static const double libraryKeyIcon = 20;
  static const double librarySearchHeight = 36;
  static const double librarySearchInset = 12;
  static const double librarySearchIcon = 16;
  static const double librarySearchIconGap = 8;
  static const double libraryChipsTop = 10;
  static const double libraryChipsBottom = 4;
  static const double libraryChipHeight = 32;
  static const double libraryChipGap = 6;
  static const double libraryChipPadding = 12;
  static const double libraryChipCheckPadding = 8;
  static const double libraryChipCheck = 18;
  static const double libraryChipCheckGap = 6;
  static const double libraryKindGap = 12;
  static const double libraryEmptyPadding = 20;

  /// The rail's handle at its foot (it opens the panel).
  static const double railHandle = 32;
  static const double railHandleIcon = 18;
  static const double railHandleBottom = 8;
  static const double railHandleRoom = 52;

  /// The gutter between the Library and the page: the hairline drawn on it while hovered or dragged.
  static const double gutterLine = 2;
  static const double gutterLineInset = 24;

  /// The full-screen Library's head: its height and the title's start.
  static const double libraryPageHead = 56;
  static const double libraryPageTitleStart = 24;

  /// Home in the desktop shell lays out in two columns from this page width (the Mac's homeTwoColumns: 1000
  /// of content and its 32 margins), so beside an open Library it is the phone's one column.
  static const double homeTwoColumnMinWidth = 1064;
  static const double panelWidth = 360;
  static const double panelMinWidth = 280;

  /// The narrowest the stage gets beside the panel (the panel narrows first).
  static const double stageMinWidth = 560;
  static const double roomCorner = 20;

  /// The playback bar, bar v3e (owner 2026-12-04, YOI-18; the prototype's dkBar3, as the Mac and Android
  /// apps): a room [barCover] + 16 tall. Left: Now Playing's two rows ([barRow1] over [barRow2]) and the
  /// volume; right, from the window's edge in: the panel's arrow and the cover, the title, the score ring
  /// over the heart, then Note, Devices, Queue and Focus ([toolSize] each, no gap).
  static const double barHeight = barCover + 16;
  static const double barStartPadding = 14;
  static const double barEndPadding = 6;
  static const double barRow1 = 38;
  static const double barRow2 = 26;

  /// PLAY / PAUSE: a [barPlaySize] circle while paused, a [barPlayPillWidth] pill while playing (the width
  /// springs); the glyph, and the state layer's alphas under the pointer and while pressed.
  static const double barPlaySize = 36;
  static const double barPlayPillWidth = 60;
  static const double barPlayIcon = 20;
  static const double barHoverAlpha = 0.08;
  static const double barPressAlpha = 0.14;

  /// PREVIOUS / NEXT / the speaker: plain glyphs in a round [barPlainKey] box (PREVIOUS as short as its
  /// row), [barKeyGap] after the play key and after PREVIOUS.
  static const double barPlainKey = 36;
  static const double barKeyIcon = 20;
  static const double barKeyGap = 2;

  /// Shuffle and repeat at the first row's end (YOI-153): bare glyphs ([barKeyIcon]) in a [barModeKey] box,
  /// a [barModeDot] dot under the glyph when lit.
  static const double barModeKey = 32;
  static const double barModeDot = 4;

  /// The times either side of the wave: their least widths and gaps, the length's trailing inset.
  static const double barTimeStartMin = 34;
  static const double barTimeEndMin = 30;
  static const double barTimeStartGap = 6;
  static const double barTimeEndGap = 8;
  static const double barTimeTrail = 2;
  static const double barTimeSize = 12;

  /// The transport column around the wave: PREVIOUS, the two times and their gaps.
  static const double barTransportExtra =
      barPlainKey + barKeyGap + barTimeStartMin + barTimeStartGap + barTimeEndGap + barTimeEndMin + barTimeTrail;

  /// The wave: this share of the window, clamped.
  static const double barWaveFraction = 0.2;
  static const double barWaveMin = 200;
  static const double barWaveMax = 340;

  /// The volume: its lead, the speaker, and with room a slim slider (track, knob radius, its height).
  static const double barVolumeLead = 22;
  static const double barVolumeSlider = 96;
  static const double barVolumeSliderGap = 2;
  static const double barVolumeSliderHeight = 24;
  static const double barVolumeTrack = 4;
  static const double barVolumeKnob = 6;
  static const double barVolumeTrackAlpha = 0.14;
  static const double barVolumeKey = barVolumeLead + barPlainKey;
  static const double barVolumeWithSlider = barVolumeKey + barVolumeSliderGap + barVolumeSlider;

  /// The least room between the volume and the tools.
  static const double barSpacerMin = 12;

  /// The title and artist (right-aligned): their margins, widest, and the least they keep before the volume
  /// slider gives way; their sizes and line heights.
  static const double barTitleMargin = 12;
  static const double barTitleMax = 240;
  static const double barTitleMin = 120;
  static const double barTitleSize = 15;
  static const double barTitleLine = 21;
  static const double barArtistSize = 13;
  static const double barArtistLine = 18;
  static const double barTitleRadius = 6;

  /// The cover and the panel's arrow at the far right: the press shape, the cover's corner and hover lift,
  /// the arrow's column, glyph and hover nudge.
  static const double barCoverKeyRadius = 10;
  static const double barCoverRadius = 8;
  static const double barCoverHover = 1.04;
  static const double barArrowWidth = 22;
  static const double barArrowIcon = 18;
  static const double barArrowNudge = 2;
  static const int barCoverRequest = 168;

  /// The bar's Focus key's glyph (a little under the other tools', as on the Mac).
  static const double barFocusIcon = 20;

  /// The ring-over-heart column's lead.
  static const double barRateLead = 12;

  /// The song's side without the title: the rate column, the title's margins, the cover and its arrow.
  static const double barSongFixed = barRateLead + heart + barTitleMargin * 2 + barCover + barArrowWidth;

  /// The title row's and the bar's round keys, and the gap between the bar's tools.
  static const double toolSize = 40;
  static const double toolGap = 6;
  static const double toolIconSize = 22;

  /// The search field: this share of the row, at most [searchMaxWidth]; narrower than [searchMinWidth], a round key.
  static const double searchFraction = 0.32;
  static const double searchMaxWidth = 460;
  static const double searchMinWidth = 220;

  /// The search field's insides: padding, glyph, the Ctrl K key caps.
  static const double searchStartPadding = 14;
  static const double searchEndPadding = 8;
  static const double searchIcon = 20;
  static const double searchIconGap = 10;
  static const double keyCap = 22;
  static const double keyCapPadding = 6;
  static const double keyCapRadius = 6;
  static const double keyCapGap = 4;

  /// Before the account in the title row; a disabled key's ink.
  static const double accountGap = 2;
  static const double disabledAlpha = 0.32;

  /// Below this row width the title row drops the greeting.
  static const double greetingMinRowWidth = 1100;
  static const double greetingMaxWidth = 200;

  /// A caption with no button rect reported keeps room for three window buttons.
  static const double captionButtonsFallback = 140;

  /// The bar's cover.
  static const double barCover = 56;

  /// The heart (round-backed; its ground while not liked) and the score ring stacked [ringGap] above it,
  /// the same size; the heart's glyph; while held its face shrinks to [heartHeldScale] and gains a ring.
  static const double heart = 28;
  static const double ring = 28;
  static const double ringGap = 4;
  static const double heartIcon = 16;
  static const double heartGroundAlpha = 0.10;
  static const double heartHeldScale = 0.9;
  static const double heartHeldRing = 2;
  static const double heartHeldRingAlpha = 0.45;

  /// The ring's track and arc (fractions of a 32 box, the prototype's viewBox), its track alpha, the dashed
  /// ring of an unrated song, the number.
  static const double ringStrokeFraction = 2.5 / 32;
  static const double ringInsetFraction = 1.5 / 32;
  static const double ringTrackAlpha = 0.16;
  static const double ringDashStroke = 1.5;
  static const double ringDash = 3;
  static const double ringNumberSize = 10.5;
  static const double ringNumberTracking = -0.2;

  /// The ring as the clear button: its error tint while armed, the swell with the pointer on it, the bin.
  static const double ringClearTint = 0.22;
  static const double ringClearSwell = 0.14;
  static const double ringClearIcon = 16;
  static const double ringClearFromScale = 0.6;
  static const double ringClearFromTurn = -30;

  /// Hold the ring to rate (the prototype's dkRateHit, the Mac's RateHold; bar v3f, YOI-43): the hold (also
  /// the heart's long-press to Add to playlist), the rising bar ([rateBarGap] above the ring), the slop around
  /// the clear button (the ring), beside the bar and under its foot. Geometry in logical pixels from the
  /// ring's unscaled top-left corner.
  static const int rateHoldMs = 320;
  static const double rateBarGap = 16;
  static const double rateBarHeight = 168;
  static const double rateBarWidth = 48;
  static const double rateClearSlop = 4;
  static const double rateBarSideSlop = 28;
  static const double rateBarFootSlop = 6;

  /// The rising bar's shadow, its number riding the fill (from [rateRideFrom] of the way up), its label
  /// [rateLabelGap] above it.
  static const double rateBarShadowBlur = 18;
  static const double rateBarShadowY = 10;
  static const double rateBarShadowAlpha = 0.26;
  static const double rateBarFromScale = 0.6;
  static const double rateNumberTop = 12;
  static const double rateNumberRideInset = 10;
  static const double rateRideFrom = 0.8;
  static const double rateLabelGap = 6;
  static const double rateLabelPaddingH = 8;
  static const double rateLabelPaddingV = 3;
  static const double rateLabelRadius = 8;

  /// How long the bar's Undo stays (the Mac's and Android's 5 s).
  static const int undoSnackbarMs = 5000;

  /// Home edit mode's bar keys.
  static const double editIcon = 20;
  static const double editGap = 12;

  /// The rail's rows (collapsed / as a list), its covers, and the hover lift.
  static const double railRow = 54;
  static const double railRowExpanded = 60;
  static const double railCover = 48;
  static const double railHoverLift = 1.06;
  static const double railCoverInset = 14;
  static const double railKeyEnd = 10;
  static const double railBottomPadding = 24;
  static const double railCoverRadius = 8;
  static const int railCoverRequest = 144;
  static const double railNameGap = 14;
  static const double railDot = 12;
  static const double railDotRing = 2;
  static const double railDotOffset = 4;
  static const double railMarkInset = 3;
  static const double railMarkWidth = 4;
  static const int railLimit = 40;

  /// Focus: the bar fades after the pointer rests this long; the lyrics follow again this long after a scroll.
  static const int focusIdleMs = 4000;
  static const int lyricsRefollowMs = 4000;
  static const double focusEnterScale = 0.96;
  static const double focusBarScrimAlpha = 0.72;

  /// The album page: the scrapbook beside the list (a little over half, kept readable), the list never
  /// narrower than [albumListMinWidth]; the hero stacks under [albumHeroRowMinWidth].
  static const double scrapbookFraction = 0.54;
  static const double scrapbookMin = 340;
  static const double scrapbookMax = 640;
  static const double scrapbookFloor = 280;
  static const double albumListMinWidth = 340;
  static const double albumHeroRowMinWidth = 520;
  static const double albumCover = 200;
  static const double albumCoverStacked = 160;
  static const double albumCoverRadius = 16;
  static const int albumCoverRequest = 600;
  static const double albumBlocksMaxWidth = 460;
  static const double albumHeroGap = 16;
  static const double albumHeroRowGap = 24;
  static const double albumHeroBottom = 20;

  /// The album page's list insets, its header (room left at the end for the page's Play ▾ / Shuffle),
  /// the count line, and the hint under the list.
  static const double albumListStart = 24;
  static const double albumListEnd = 16;
  static const double albumListTop = 8;
  static const double albumHeaderEnd = 200;
  static const double albumHeaderBottom = 16;
  static const double albumHeaderBackGap = 8;
  static const double albumCountInset = 8;
  static const double albumCountBottom = 10;

  /// The album page's one-time floating hint pill (D8, 3 s, bottom-centred).
  static const int albumHintMs = 3000;
  static const double albumHintBottomInset = 16;
  static const double albumHintHorizontal = 20;
  static const double albumHintVertical = 12;
  static const double albumHintCorner = 28;
  static const double albumHintElevation = 6;

  /// Hover tooltip bubble with shortcut keycaps (Common.kt Tip / TipBubble).
  static const int tipDelayMs = 450;
  static const int tipWarmMs = 600;
  static const double tipGap = 6;
  static const double tipEdgeInset = 4;
  static const double tipMaxWidth = 280;
  static const double tipRadius = 8;
  static const double tipElevation = 2;
  static const double tipPaddingStart = 10;
  static const double tipPaddingEnd = 8;
  static const double tipPaddingVertical = 5;
  static const double tipKeysGap = 8;
  static const double tipKeyCapGap = 2;
  static const double tipKeyCapMin = 18;
  static const double tipKeyCapRadius = 5;
  static const double tipKeyCapPadding = 5;
  static const double tipKeyCapAlpha = 0.16;
  static const double tipRise = 4;
  static const double tipScaleFrom = 0.96;

  /// The scrapbook's room beside the list: its inset, ground alpha, close key.
  static const double scrapbookInset = 12;
  static const double scrapbookAlpha = 0.6;
  static const double scrapbookCloseInset = 10;
  static const double scrapbookCloseIcon = 18;

  /// The right panel's insets and its tab row.
  static const double panelStartPadding = 20;
  static const double panelEndInset = 12;
  static const double panelBottomPadding = 16;
  static const double panelTabRow = 48;

  /// Focus: the cover (its share of the window and the height kept for the titles, with or without
  /// lyrics; never under [focusCoverMin]), the frame's insets, the gap to the lyrics, the exit key.
  static const double focusCoverShareWithLyrics = 0.36;
  static const double focusCoverShareAlone = 0.5;
  static const double focusTitleReserveWithLyrics = 180;
  static const double focusTitleReserveAlone = 160;
  static const double focusCoverMin = 120;
  static const double focusCoverRadius = 28;
  static const int focusCoverRequest = 1200;
  static const double focusTitleGap = 20;
  static const double focusStart = 56;
  static const double focusEnd = 40;
  static const double focusTop = 72;
  static const double focusColumnGap = 64;
  static const double focusExitTop = 12;
  static const double focusExitEnd = 16;

  /// A detail page's Play ▾ / Shuffle at the stage's top end.
  static const double pageActionsTop = 14;
  static const double pageActionsEnd = 20;

  /// The keyboard shortcuts list.
  static const double shortcutRowGap = 4;
  static const double shortcutKeysWidth = 88;
  static const double shortcutListGap = 16;

  /// Home's hand of memory covers: card size, fan step, how long the hand rests between cards.
  static const double memoryDeckCard = 40;
  static const double memoryDeckFanDegrees = 9;
  static const int memoryDeckCycleMs = 3600;
  static const int memoryDeckMaxCards = 5;
  static const int memoryDeckMinCards = 3;

  /// The hand's box (× the card), the top card's lift and swell at the top of its swing (× the card),
  /// the pivot below the cards' foot (× the card), the cards' corner.
  static const double memoryDeckWidthFactor = 1.9;
  static const double memoryDeckHeightFactor = 1.35;
  static const double memoryDeckLift = 0.45;
  static const double memoryDeckLiftScale = 0.06;
  static const double memoryDeckPivotBelow = 0.15;
  static const double memoryDeckRadius = 6;

  /// Home's desktop header: its top, its height, the hand → pill gap.
  static const double homeHeaderTop = 12;
  static const double homeHeaderHeight = 48;
  static const double homeDeckGap = 12;
}

/// The first-run landing (ui/landing/: LandingStage.kt, LandingScenes.kt,
/// LandingPill.kt, LandingConnect.kt, LandingHomeStep.kt). Dart-only for now.
abstract final class LandingTokens {
  /// The floating window: corner, its gap above the pill, the scene's padding.
  static const double windowCorner = 28;
  static const double windowGap = 12;
  static const double scenePaddingH = 18;
  static const double scenePaddingV = 20;

  /// Scenes slide this far along the axis of travel while they cross-fade.
  static const double sceneSlide = 28;

  /// The column: 16 from the window edges, at most 560; two columns: at most
  /// 520 or 44 % of the window, 48 (or 6 %) from the end.
  static const double columnMargin = 16;
  static const double columnMax = 560;
  static const double twoColumnMax = 520;
  static const double twoColumnFraction = 0.44;
  static const double twoColumnEndMin = 48;
  static const double twoColumnEndFraction = 0.06;

  /// The hello pill: the whole bar on a phone, at most 380 elsewhere.
  static const double helloPillMax = 380;

  /// The window's room: below the status bar (two columns 28, else 18 + the
  /// mascot row + 14), and its minimum height (wide / medium).
  static const double topGapWide = 28;
  static const double topGap = 18;
  static const double mascotRowGap = 14;
  static const double minHeightWide = 380;
  static const double minHeightWideFraction = 0.62;
  static const double minHeightMedium = 360;
  static const double minHeightMediumFraction = 0.55;

  /// The mascot: 88 (medium 120) on the window, growing to 132 (170) with
  /// room; 300 (phone: 62 % of the width, at most 250) saying hello; 220 in
  /// the left column; 56 at the greeting corner after the hand-off.
  static const double mascotBase = 88;
  static const double mascotBaseMedium = 120;
  static const double mascotGrown = 132;
  static const double mascotGrownMedium = 170;
  static const double mascotHello = 300;
  static const double mascotHelloPhone = 250;
  static const double mascotHelloPhoneFraction = 0.62;
  static const double mascotColumn = 220;
  static const double mascotCorner = 56;
  static const double mascotCornerX = 44;
  static const double mascotCornerY = 32;

  /// The speech bubble: corner, padding, tail (22 × 11) and widths.
  static const double bubbleCorner = 22;
  static const double bubblePaddingStart = 18;
  static const double bubblePaddingTop = 13;
  static const double bubblePaddingBottom = 14;
  static const double bubbleTail = 11;
  static const double bubbleTailEdge = 8;
  static const double bubbleSideTailY = 26;
  static const double bubbleMaxWide = 360;
  static const double bubbleMaxWideFraction = 0.40;
  static const double bubbleMaxMedium = 420;
  static const double bubbleMax = 340;
  static const double bubbleTitleSize = 19;
  static const double bubbleTitleLine = 25;
  static const double bubbleBodySize = 15;
  static const double bubbleBodyLine = 21;
  static const double bubbleBodyGap = 4;

  /// The pill's step dots (current 22 wide), back glyph, primary padding.
  static const double dot = 8;
  static const double dotCurrent = 22;
  static const double dotGap = 6;
  static const double backGlyph = 22;
  static const double primaryPadding = 22;
  static const double primaryArrow = 20;
  static const double primaryArrowGap = 8;

  /// The pill rises this far in at first launch.
  static const double pillRise = 120;

  /// Pick tiles: corner 24 (32 picked), 44 avatar, 26 check.
  static const double tileCorner = 24;
  static const double tileCornerPicked = 32;
  static const double tileAvatar = 44;
  static const double tileGlyph = 24;
  static const double tileCheck = 26;
  static const double tileCheckGlyph = 18;
  static const double tileCheckStroke = 2;
  static const double tileGap = 8;
  static const double tileMorphTurn = 22.5;

  /// Groups (About, Apple's token rows, Home's sections): 22 / 20 outer, 4 inner, 2 apart.
  static const double groupCorner = 22;
  static const double rowOuter = 20;
  static const double rowInner = 4;
  static const double rowGap = 2;
  static const double markSize = 24;
  static const double markGlyph = 16;
  static const double serviceMarkGlyph = 15;

  /// A connect step's header mark and its button.
  static const double headerMark = 48;
  static const double headerGlyph = 26;
  static const double ctaHeight = 56;

  /// A refused form shakes sideways at this speed (px/s).
  static const double shakeVelocity = 900;

  /// Home step rows: the handle's box, the section sketch, the lift.
  static const double handleWidth = 36;
  static const double handleHeight = 44;
  static const double sectionGlyph = 36;
  static const double liftScale = 1.02;

  /// Ready: the account avatar.
  static const double readyAvatar = 40;
}

/// The tip pages (Android ui/tips TipScreen.kt, TipDemoPhone.kt,
/// TipIllustration.kt): the pager's chrome, the tile, and the demo phone.
abstract final class TipTokens {
  /// The bar row with the back button and "3 / 20".
  static const double barHeight = 64;
  static const double positionEnd = 24;

  /// A page: 24 around, at most the prose width, 28 under the phone, 16 between title and text.
  static const double pagePadding = 24;
  static const double proseMaxWidth = 640;
  static const double illustrationGap = 28;
  static const double titleGap = 16;
  static const double textGap = 16;
  static const double updatedGap = 12;

  /// The illustration's card (surfaceContainerLow) and its vertical padding.
  static const double illustrationCorner = 28;
  static const double illustrationPaddingV = 16;

  /// The symbol on its Expressive shape: 64 with a 30 glyph; it turns 40° and
  /// shrinks a fifth as its page slides away.
  static const double tileSize = 64;
  static const double tileSymbol = 30;
  static const double tileTurnDegrees = 40;
  static const double tileShrink = 0.2;

  /// Read / Next: 56 tall, 12 apart, 24 / 12 around; at least 16 off the bottom edge.
  static const double buttonHeight = 56;
  static const double buttonGap = 12;
  static const double buttonsPaddingH = 24;
  static const double buttonsPaddingV = 12;
  static const double bottomFloor = 16;

  /// The demo phone: 168 × 300 on the page, laid out as a 360-wide phone and
  /// drawn scaled down; a tall (20:9) one lays out 412 wide.
  static const double phoneWidth = 168;
  static const double phoneHeight = 300;
  static const double tallAspect = 9 / 20;
  static const double screenWidth = 360;
  static const double tallScreenWidth = 412;
  static const double phoneCorner = 24;
  static const double phoneBorder = 1.5;

  /// A tall window grows the phone, up to 36 % of its height, half its width and 1.7×.
  static const double phoneHeightShare = 0.36;
  static const double phoneWidthShare = 0.5;
  static const double phoneMaxGrow = 1.7;

  /// The demo touch: its radius, its dot, the ripple's spread and the hold ring.
  static const double fingerRadius = 14;
  static const double fingerDot = 0.42;
  static const double fingerPressShrink = 0.15;
  static const double rippleSpread = 1.4;
  static const double rippleStroke = 2;
  static const double ringRadius = 1.3;
  static const double ringStroke = 2.5;

  /// The script's clock (ms): a hold is the long-press timeout; the demo
  /// waits before it starts and between loops; a user's touch keeps it away this long.
  static const int holdMs = 550;
  static const int startDelayMs = 500;
  static const int loopGapMs = 700;
  static const int takeoverIdleMs = 5000;

  /// The touch's own short fades (ms): appear, press, ripple, lift.
  static const int fingerAppearMs = 180;
  static const int fingerTapMs = 70;
  static const int fingerHoldPressMs = 90;
  static const int fingerDragPressMs = 80;
  static const int rippleMs = 420;
  static const int liftMs = 220;
}

/// The tip scenes' own layout on the demo phone's 360-wide screen (Android
/// ui/tips scenes): where the made-up pages put their parts.
abstract final class TipSceneTokens {
  /// How far the all-accounts demo's swipe carries the deck before it lets go (Android SwipeTravel).
  static const double swipeTravel = 0.6;

  /// A page's top air, its side padding, a large title's gap to what follows.
  static const double pageTop = 24;
  static const double pagePaddingH = 16;
  static const double titleGap = 12;

  /// A sheet's top corners and its handle (32 × 4 in 22 of air each side).
  static const double sheetCorner = 28;
  static const double handleWidth = 32;
  static const double handleHeight = 4;
  static const double handlePadding = 22;

  /// The album page: cover, gap to the name, gap to the songs.
  static const double albumCover = 168;
  static const double albumTitleGap = 16;
  static const double albumRowsGap = 16;

  /// The playlist page's cover (smaller than an album's: the Remove demo needs the rows under it).
  static const double playlistCover = 120;

  /// The Cover stamp demo's pull: how far up the phone the finger goes, and
  /// the upward speed it lets go at (px/s), past the page's fling.
  static const double stampPull = 0.32;
  static const double stampFling = 900;

  /// Library's grid: top and bottom padding (room for the bar).
  static const double gridTop = 8;
  static const double gridBottom = 108;

  /// The bar's gap to the screen's bottom.
  static const double barBottom = 16;

  /// Now Playing: top air (rest / focus), the cover (rest / focus), the
  /// gaps to the title and to the transport.
  static const double npTop = 56;
  static const double npFocusTop = 96;
  static const double npCover = 280;
  static const double npFocusCover = 312;
  static const double npTitleGap = 20;
  static const double npTransportGap = 16;

  /// Where the demo song is when a scene starts (ms).
  static const int demoPositionMs = 42000;

  /// A pull's refresh reads this long in the phone (ms).
  static const int refreshMs = 1200;

  /// The keyboard demo's tray: padding, key gap, a key's height, how far it sinks, its corner.
  static const double keyTrayPadding = 12;
  static const double keyGap = 8;
  static const double keyHeight = 48;
  static const double keyTravel = 4;
  static const double keyCorner = 10;

  /// Library's search field: its height, and how far it drops in from.
  static const double searchField = 56;
  static const double searchDrop = 24;

  /// Library's full-screen search in the phone: the input row's extra
  /// height and start inset, and the scale it opens from.
  static const double searchRowPadding = 16;
  static const double searchRowInset = 4;
  static const double searchEnterScale = 0.94;

  /// Lyric Cards' count handle in the phone: the pull goes this far past the dots' opening, and
  /// the slide back up this far past one step (HomeLyricCardTokens.countReveal / countStep).
  static const double lyricCountSlack = 8;

  /// The lyric scenes start the demo song here (ms): the second line is being sung.
  static const int lyricsStartMs = 5000;

  /// Home: a section's padding, its slot, the covers in it and their gap, a held section's lift, the avatar.
  static const double sectionPadding = 12;
  static const double sectionSlot = 164;
  static const double sectionCover = 68;
  static const double coverGap = 8;
  static const double liftScale = 1.02;
  static const double avatar = 40;

  /// How far the bar demo's drag scrolls Home's feed (past the bar's 96 of scroll-hide).
  static const double feedScrollTravel = 220;

  /// The account fan: each avatar's step down from the last, the one under the finger grown.
  static const double fanStep = 52;
  static const double fanOverScale = 1.15;

  /// Memories: the bar, the card's cover, the cover in the bar, the diary's rise.
  static const double barHeight = 64;
  static const double memoryCover = 200;
  static const double barCover = 40;
  static const double diaryRise = 56;

  /// A pull's travel for the whole way; the share of it the demo's drag covers.
  static const double pullDistance = 320;
  static const double pullShare = 0.4;
  static const double diaryDragShare = 0.6;

  /// All Memories' cards view: a card's edge.
  static const double ledgerCard = 76;

  /// The phone's home screen: icons, their corner, the mark's inset, gaps, padding, the menu's top.
  static const double appIcon = 60;
  static const double appIconCorner = 16;
  static const double appIconInset = 6;
  static const double appGap = 22;
  static const double desktopPadding = 20;
  static const double desktopTop = 56;
  static const double menuTop = 300;

  /// A 2×4 service widget: its height, padding, cover and play symbol.
  static const double cardSlot = 116;
  static const double cardPadding = 14;
  static const double cardCover = 88;
  static const double cardPlay = 36;

  /// The Welcome guide's mascot, and the name page's mark.
  static const double mascot = 200;
  static const double mark = 160;

  /// The name page's notes: how long a ring lives and the echo between its three rings (ms).
  static const int noteLifeMs = 2400;
  static const int noteEchoMs = 220;

  /// The screen-corners page starts at the roundest the demo uses (Android DemoStartDp).
  static const double cornersStart = 64;

  /// Where the other device is in the song a Continue On hand-off brings (Android's sample, 1:23).
  static const int continuePositionMs = 83000;

  /// The Devices sheet's tallest in the phone.
  static const double devicesSheetMax = 480;

  /// All Memories: room under the list, so its grid can scroll all the way up into the bar.
  static const double ledgerRoom = 520;

  /// Tabletop: how far the half-folded deck leans back (radians), the perspective it is seen in,
  /// the crease's line, and how long the deck takes to stand up before the layout swaps back (ms).
  static const double foldTilt = 0.6;
  static const double foldPerspective = 0.001;

  /// The Tabletop phone's screen is laid out this wide (a wide flip phone's inner screen, Pura X–like).
  static const double tabletopScreenWidth = 480;
  static const double creaseWidth = 1;
  static const int unfoldMs = 700;
}

/// Another account's things (Android MemoryOtherProfileLine.kt,
/// HomeOtherProfiles.kt AccountSwitchNoticeSheet, HomeEditorialContent
/// OtherProfileCard).
abstract final class OtherProfileTokens {
  // The one-off "this switches accounts" sheet.
  static const double noticeSide = 24;
  static const double noticeTop = 8;
  static const double noticeBottom = 20;
  static const double noticeGap = 12;
  static const double noticeButtonsTop = 8;
  static const double noticeButtonGap = 8;

  // A memory's "From …" line beside Go to album.
  static const double lineHeight = 20;
  static const double lineMaxWidth = 160;
  static const double lineMark = 16;
  static const double lineMarkGap = 6;
  static const double lineTextSize = 13;
  static const double lineAlpha = 0.72;

  /// Between Go to album and the line beside it (the diary's foot, the spread).
  static const double lineGoGap = 12;

  /// Above the line when it sits under the card's buttons.
  static const double lineCardGap = 8;

  // Home's shelf card: the account's mark before its name.
  static const double shelfMark = 14;
  static const double shelfMarkGap = 4;
}

/// The chrome seam's Dots and Cookie styles (SeamDissolveTokens in
/// SeamDissolve.kt: curve C and 曲奇浪口). The tide and the text fade share
/// HomeSeamMetrics; the bottom field is not ported.
abstract final class SeamTokens {
  /// Curve C band G at rest / fully stretched.
  static const double band = 12;
  static const double bandStretched = 34;

  /// The front's per-item bend and per-dot jitter, F.
  static const double front = 3;
  static const double frontStretched = 8;

  /// Whole-print dot radius, in cells; the radius curve's gamma.
  static const double dotRadius = 0.64;
  static const double dotGamma = 0.8;

  /// The halftone's screen frequency (the cover-swap halftone's).
  static const double pitch = 6;

  /// Disorder D = 1 − e^(−speed / this), dp/s (YoinMotion.SeamDisorderSpeed).
  static const double disorderSpeed = 200;

  // ── 曲奇浪口 ──
  static const double cookieBand = 12;
  static const double cookieBandStretched = 22;
  static const double cookieMinBand = 0.05;
  static const double cookieRest = 0.45;
  static const double cookieLobe = 30;
  static const int cookieMinLobes = 2;
  static const double cookieAmplitude = 4;
  static const double cookieAmplitudeStretched = 6;
  static const double cookieAmplitudeOfBand = 0.34;
  static const double cookieAmplitudeOfLobe = 0.2;
  static const double cookieEntry = 12;
  static const double cookieEnvelopeIn = 0.1;
  static const double cookieEnvelopeOut = 0.9;
  static const double cookieCharacterFrom = 0.5;
  static const double cookieCharacterTo = 1.8;
  static const double cookieMorphFrom = 0.2;
  static const double cookieMorphTo = 0.8;
  static const double cookieTipRadius = 4;
  static const double cookieNotch = 0.08;
  static const double cookieRoll = 0.25;
  static const double cookieLagPhase = 0.5;
  static const double cookieRipple = 0.12;
  static const double cookieRippleWavelength = 260;
  static const double cookieRippleTravel = 480;
  static const double cookieShoulder = 0.2;
  static const double cookieShoulderIn = 0.15;
  static const double cookieShoulderReach = 10;
  static const double cookieGuard = 16;
  static const double cookieCorner = 4;
  static const double cookieEdge = 0.6;
  static const double cookieVeil = 0.5;
  static const double cookieVeilDepth = 0.55;

  /// The lip's front is sampled this often (dp) when cut as a path.
  static const double cookieStep = 1;

  // ── The bottom field around the floating bar (dissolve-final §1.2) ──
  /// Where the approach starts: this far above the bar's top edge.
  static const double fieldStart = 20;

  /// The rest of the approach is hidden behind the bar's top edge.
  static const double fieldHidden = 28;

  /// A fling lifts the start this much further.
  static const double fieldStretch = 20;

  /// The pure field's coverage (k0 = √(coverage × 0.866 / π) ≈ 0.332 cells); the approach starts at this radius.
  static const double fieldCoverage = 0.40;
  static const double fieldApproachRadius = 0.62;

  /// The pure field thins to this share of k0 at the screen's bottom edge.
  static const double fieldThinning = 0.9;
  static const double fieldFront = 3;
  static const double fieldFrontNear = 10;
  static const double fieldFlowScale = 24;

  /// 退色: how far the dots ease toward the page colour at the bar's top and at the screen's edge.
  static const double fieldFadeAtBar = 0.16;
  static const double fieldFadeAtEdge = 0.32;
  static const double fieldFadeOvershoot = 20;

  /// 按亮度让位: similar dots vanish 1.5 from the bar and are whole again 7 further out.
  static const double yieldReach = 7;
  static const double yieldInset = 1.5;
  static const double yieldFullDelta = 6;
  static const double yieldNoneDelta = 18;

  /// Items whose bottom is within this of the window's bottom edge watch the field.
  static const double fieldWatch = 240;

  /// The content can still scroll this far when the approach starts to shrink (RevealDistance).
  static const double fieldRestDistance = 40;

  /// Dots smaller than this (px) are left out of a mask.
  static const double minDotRadius = 0.3;

  /// A print near the bar re-reads its own lightness at most this often (ms).
  static const int yieldProbeIntervalMs = 500;

  /// The lightness probe renders this many pixels per lattice cell.
  static const double yieldProbePixelsPerCell = 2;
}

/// Settings › Appearance › Scroll edge and its live previews (ScrollEdgePage.kt,
/// ScrollEdgePreview.kt, LandingEdgeStep.kt).
abstract final class ScrollEdgeTokens {
  static const double introBottom = 20;
  static const double footTop = 16;
  static const double textInset = 8;
  static const double cardGap = 10;
  static const double cardCorner = 24;
  static const double cardCornerSelected = 32;
  static const double cardPadding = 8;
  static const double cardPaddingBottom = 16;
  static const double cardNameTop = 8;
  static const double cardNameGap = 4;
  static const double cardDescriptionStart = 44;
  static const double cardDescriptionAlpha = 0.8;
  static const double defaultBadgeRadius = 10;
  static const double defaultBadgePaddingH = 9;
  static const double defaultBadgePaddingV = 2;

  /// The settings card's preview: this tall, a column per ~112dp (3..8).
  static const double previewHeight = 150;
  static const double previewColumnWidth = 112;
  static const int previewMinColumns = 3;
  static const int previewMaxColumns = 8;

  // ── The preview itself ──
  static const double previewCorner = 18;
  static const double chipGap = 5;
  static const double chipHeight = 14;
  static const double chipRadius = 7;
  static const List<double> chipWidths = [30, 24, 34, 28];
  static const double chipsPaddingH = 10;
  static const double chipsPaddingTop = 9;
  static const double chipsPaddingBottom = 7;
  static const double blockPaddingH = 10;
  static const double rowGap = 10;
  static const double columnGap = 7;
  static const double lineHeight = 4;
  static const double lineRadius = 2;
  static const double firstLineTop = 5;
  static const double secondLineTop = 3;
  static const int blockRepeats = 3;
  static const double restFraction = 0.42;
  static const double cyclePeriodSec = 7;
  static const double driftSlowDp = 14;
  static const double driftFastDp = 30;
  static const double seamSpeedPeakDp = 700;

  // ── The landing's picker ──
  static const double landingGap = 10;
  static const double landingAspect = 100 / 132;
  static const double landingCorner = 18;
  static const double landingCornerSelected = 26;
  static const double landingRing = 3;
  static const double landingNameTop = 8;
  static const double landingLineTop = 12;
  static const double landingLineRadius = 20;
  static const double landingLinePaddingH = 16;
  static const double landingLinePaddingV = 12;
}

/// Settings › Appearance › Screen corners (ScreenCorners.kt, ScreenCornersPage.kt,
/// ScreenCornerControl.kt).
abstract final class ScreenCornerTokens {
  /// No display report: the old stand-in.
  static const double fallback = 28;

  /// The slider's range.
  static const double min = 0;
  static const double max = 64;

  /// The bar: the rating bar's family, a little taller as a page's main control.
  static const double barHeight = 56;
  static const double barValueEnd = 20;
  static const double barHeadSquare = 0.6;
  static const double barValueCrossFrom = 0.8;
  static const double reportedDot = 2.5;
  static const double reportedDotLift = 8;
  static const double reportedDotCover = 0.2;
  static const double valueRowHeight = 48;
  static const double valueRowStart = 8;
  static const double sliderGap = 4;
  static const double hintTop = 8;

  /// Haptics: a firmer tick every this many dp.
  static const int segmentTick = 8;

  /// The window trace: its stroke, and how long it lingers after the finger lifts.
  static const double traceStroke = 3;
  static const Duration traceLinger = Duration(milliseconds: 1200);

  // ── The page ──
  static const double headerHeight = 64;
  static const double hintPaddingH = 28;
  static const double hintPaddingV = 4;
  static const double hintAlpha = 0.8;
  static const double examplesPaddingV = 16;
  static const double controlsPaddingH = 20;
  static const double controlsPaddingBottom = 24;
  static const double phoneMaxHeight = 320;
  static const double phoneBorder = 2;
  static const double phoneBorderAlpha = 0.35;
  static const double examplesGap = 14;
  static const double dotGap = 6;
  static const double dot = 6;
  static const double dotActiveWidth = 16;
  static const double dotAlpha = 0.3;
  static const double dotActiveAlpha = 0.9;

  /// One example: wait, move in, hold, move out, rest, next.
  static const Duration exampleLead = Duration(milliseconds: 400);
  static const Duration exampleHold = Duration(milliseconds: 900);
  static const Duration exampleRest = Duration(milliseconds: 300);

  /// Reduced motion holds each example here.
  static const double exampleReducedHold = 0.6;

  /// The examples' poses at full progress.
  static const double memoriesShrink = 0.22;
  static const double memoriesRise = 0.06;
  static const double memoriesFade = 0.35;
  static const double backShrink = 0.14;
  static const double backShift = 0.04;
}

/// Home's cold-start intro (Android HomeGreetingTitle.kt): the Yoin mark
/// blooms where the title sits, spins away, and the two lines rise in.
abstract final class HomeIntroTokens {
  /// The mark's box, and its nudge left of the title's start.
  static const double markSize = 56;
  static const double markOffsetX = -2;

  /// Each arm opens this long after the last; the mark leaves at [exitAtMs].
  static const int armStaggerMs = 70;
  static const int exitAtMs = 950;

  /// "Home" rises this long after the exit starts, the greeting after "Home" (one row, 2026-11-27).
  static const int titleAfterExitMs = 100;
  static const int greetingAfterTitleMs = 80;

  /// An arm's bloom: from this turn (degrees) and zero scale, on [bloom].
  static const double armStartTurn = -80;
  static const SpringToken bloom = SpringToken(0.55, 260);

  /// The exit: a shift left, a turn (degrees) and a shrink.
  static const double exitShift = 6;
  static const double exitTurn = 70;
  static const double exitShrink = 0.6;

  /// How far the greeting and the title rise in.
  static const double greetingRise = 12;
  static const double titleRise = 16;
}

/// The Continue On card (Android ui/continueon/ContinueOnCard.kt): a hand-off's
/// song, where the other device is in it, and "Continue here".
abstract final class ContinueOnCardTokens {
  /// Around the card in the window (horizontal, vertical), and its widest.
  static const double outerHorizontal = 16;
  static const double outerVertical = 24;
  static const double maxWidth = 420;

  /// YoinShapeTokens.ExtraLarge. Flat: no shadow (Android main 2026-11-13), the inverse surface sets it apart.
  static const double corner = 28;
  static const double padding = 16;

  /// Between the song row and the actions.
  static const double sectionGap = 14;
  static const double cover = 64;
  static const double coverGap = 14;

  /// Between the note and the buttons, and between the buttons.
  static const double actionGap = 8;
  static const double loading = 40;

  /// It rises from half its height and this scale.
  static const double enterScale = 0.92;
}

/// The Open in Yoin card (Android ui/openin/OpenInCard.kt): the clipboard /
/// share prompt over the shell, on Continue On's inverse surface.
abstract final class OpenInCardTokens {
  /// Around it in the window, and its widest.
  static const double outer = 16;
  static const double maxWidth = 420;

  /// YoinShapeTokens.ExtraLarge.
  static const double corner = 28;
  static const double paddingStart = 14;
  static const double paddingTop = 12;
  static const double paddingEnd = 12;
  static const double paddingBottom = 12;

  /// Between the lines row and the button row; between items in a row.
  static const double rowGap = 10;
  static const double itemGap = 12;

  /// A hit's cover; a found link's link glyph on its circle.
  static const double cover = 56;
  static const double foundMark = 40;
  static const double foundGlyph = 20;

  /// The account line under the lines: the service's glyph and the gap after it.
  static const double accountGlyph = 16;
  static const double accountGap = 6;

  /// The Split Button.
  static const double splitHeight = 40;
  static const double splitLeadingPadding = 14;
  static const double splitTrailingPadding = 10;
  static const double splitChevron = 18;

  /// Lines: between the service, title and artist.
  static const double lineGap = 2;

  /// It rises from half its height and this scale.
  static const double enterScale = 0.92;

  /// It leaves after this unless its menu is open (AUTO_DISMISS_MS); doubled
  /// while a screen reader is on (calculateRecommendedTimeoutMillis's spirit).
  static const int autoDismissMs = 12000;

  /// Settings › Magic links & sharing: a service's badge and the mark on it (Android LinkServiceBadge).
  static const double badge = 40;
  static const double badgeMark = 22;

  /// A friends' app row's place in the order (FriendAppRow): its circle and the empty one's stroke.
  static const double friendRank = 26;
  static const double friendRankStroke = 1.5;

  /// The Paste card's slot the system Paste button stands in (its own width
  /// is the system's: icon and "Paste"), as tall as the Split Button.
  static const double pasteSlotWidth = 104;

  /// Search's "Couldn't read details from this link" note (UnresolvedLinkSearchNote).
  static const double noteCorner = 16;
  static const double noteMarginH = 16;
  static const double noteMarginV = 4;
  static const double notePaddingStart = 16;
  static const double notePaddingEnd = 8;
  static const double notePaddingV = 6;
  static const double noteGap = 8;
}

/// NeoDB: the "别人怎么说" page (Android NeoDbVoicesScreen.kt), the rate
/// sheet's NeoDB line (AlbumDetailComponents AlbumNeoDbLine) and the Memories
/// diary's (MemoryDiary DiaryNeoDbLine).
abstract final class NeoDbTokens {
  /// The page's column on a wide window (YoinPageWidths.Feed).
  static const double pageMaxWidth = 720;

  // ---- top bar ----
  static const double topBarPaddingH = 12;
  static const double topBarPaddingV = 8;
  static const double topBarGap = 12;

  // ---- the list ----
  static const double sidePadding = 16;
  static const double listTop = 8;
  static const double listBottom = 16;
  static const double gridGap = 8;
  static const double messagePadding = 32;
  static const double emptyPaddingV = 24;
  static const double tailPaddingV = 8;
  static const double tailIndicator = 32;

  // ---- the spread ----
  static const double spreadPaddingV = 8;
  static const double spreadGap = 10;
  static const double spreadColumnGap = 8;
  static const double spreadLabelGap = 6;
  static const double spreadBarMax = 92;
  static const double spreadBarMin = 3;
  static const double spreadBarTopCorner = 12;
  static const double spreadBarBottomCorner = 4;
  static const double spreadAverageGap = 8;
  static const double spreadRatedBottom = 3;

  // ---- other catalogues' scores ----
  static const double referenceCorner = 18;
  static const double referencePaddingH = 14;
  static const double referencePaddingV = 10;
  static const double referenceMinWidth = 72;
  static const double referenceScaleBottom = 2;

  // ---- one voice ----
  static const double cardCorner = 24;
  static const double cardPaddingH = 16;
  static const double cardPaddingTop = 14;
  static const double cardPaddingBottom = 12;
  static const double cardGap = 10;
  static const double avatar = 20;
  static const double bylineGap = 8;

  /// The writer's name and, apart from it by space and tone, their instance.
  static const double bylineInstanceGap = 6;
  static const double grade = 10;
  static const double gradeGap = 2;

  // ---- the ways out ----
  static const double waysOutGap = 8;
  static const double waysOutTop = 8;
  static const double waysOutBottom = 12;

  /// NeoDB's pill, as tall as the split button beside it.
  static const double openNeoDbHeight = 40;

  /// The other places' split button (RYM, AOTY, Discogs, AllMusic, Wikipedia): the old row's height, and
  /// the Yoin press squeeze (YoinButtonDefaults.PressedScale).
  static const double elsewhereSplitHeight = 40;

  /// Between the site's pill and the ▾ circle, and the pill's side padding (51's sketch).
  static const double elsewhereSplitGap = 4;
  static const double elsewhereSplitLeadingPadding = 20;
  static const double elsewhereSplitPressedScale = 0.97;

  // ---- the rate sheet's line ----
  /// Between the review field and the line (the sheet's column spacing).
  static const double sheetLineTop = 20;
  static const double sheetLineCorner = 12;
  static const double sheetLinePaddingH = 4;
  static const double sheetLinePaddingV = 6;
  static const double sheetLineGap = 8;

  // ---- the Memories diary's line ----
  static const double diaryLineHeight = 48;
  static const double diaryLinePaddingH = 16;
  static const double diaryLineTop = 8;

  // ---- Settings › NeoDB (SettingsExpandableItem as a page) ----
  static const double settingsPanelPaddingH = 16;
  static const double settingsPanelPaddingV = 18;
  static const double settingsPanelGap = 14;
  static const double settingsTokenGap = 12;
  static const double settingsButtonGap = 8;
}

/// Cover artwork (ExpressiveComponents.kt ExpressiveMediaArtwork, ArtworkHalftone.kt).
abstract final class ArtworkTokens {
  /// The screen-print reveal's dot grid spacing (ArtworkHalftone: 6.dp).
  static const double halftonePitch = 6;

  /// The type icon a missing or failed cover shows.
  static const double fallbackIcon = 24;
}

/// The cover a playlist without artwork wears (YoinTokens.LetterCover; ui/component/letter_cover.dart): its name's
/// first letter or digit on a face in one of the theme's container colours. Tone 0 is the empty name's face
/// (secondaryContainer); tones 1–3 are primary / tertiary / secondary container faces, each with its own container
/// under a playlist's Ghostish backdrop (LetterCoverColors).
abstract final class LetterCoverTokens {
  /// The letter's size, a share of the face's side.
  static const double letterFraction = 0.5;

  /// The kind glyph's size on a face with no letter (an empty name, or one of emoji only).
  static const double glyphFraction = 0.42;

  /// How many tones a letter picks from (tone 0, no letter, aside).
  static const int tones = 3;

  /// The tone of a cover whose letter is [letter] (the name's first letter or digit, title case): 0 for none, else
  /// 1..[tones] by its lowercase first code unit, so every platform picks the same, and neighbouring letters
  /// (a, b, c) take different tones.
  static int tone(String letter) {
    final lower = letter.toLowerCase();
    return lower.isEmpty ? 0 : 1 + lower.codeUnitAt(0) % tones;
  }
}

/// Home edit mode's press, lift and drag (Android ui/home/edit HomeEditTokens.kt
/// §2.2–2.4, HomeDragEngine.kt: the press charge, the lift, the compact list's
/// strips and the drop slot), number for number. dp; times ms.
abstract final class HomeCarryTokens {
  // Press, charge and lift (§2.2–2.4).
  /// Side of the press square R_press, centred on the finger.
  static const double pressBox = 96;

  /// R_press grows by this × charge.
  static const double pressOutset = 4;

  /// The pressed block shrinks by this × charge, about the press point.
  static const double chargeScale = 0.012;

  /// Plate pre-show alpha at full charge.
  static const double chargePlateAlpha = 0.4;

  /// The lifted block grows by this × lift; a carried strip too.
  static const double liftScale = 0.02;

  /// Once P passes this the entry plate drops its charge latch.
  static const double latchClearP = 0.6;

  /// The entry plate stops growing from R_press once its ripple's smoothstep reaches this.
  static const double plateGrown = 0.9999;

  /// A charge below this draws nothing (no scale, no pre-show).
  static const double chargeFloor = 0.0005;

  /// P at or below this is at rest: an entry plate still latched goes.
  static const double progressRest = 0.001;

  // The compact list's strips (HomeEditList.kt).
  /// Cover edge = strip height − this, clamped to [stripCoverMin]..[stripCoverMax].
  static const double stripCoverInset = 24;
  static const double stripCoverMin = 24;
  static const double stripCoverMax = 36;

  /// Each cover after the first overlaps the previous by this × its edge.
  static const double stripCoverOverlap = 0.3;

  /// A strip shows at most this many of its section's covers.
  static const int stripCoverCount = 3;
  static const double stripPadding = 16;
  static const double stripContentGap = 12;
  static const double stripHandleSize = 24;

  /// Strip plate corners (HomeEditTokens.PlateRadius), at most half the strip.
  static const double plateRadius = 20;

  /// Gap between the safe area and the status tide or the bar.
  static const double safeGap = 8;

  /// A blank tap this soon after a scroll only stops the fling.
  static const int flingStopMs = 120;

  // Spring thresholds (§1.3): each sits on its own spring.
  static const double unitThreshold = 0.002;

  /// A block making way for the dragged one settles within this many px.
  static const double neighbourPxThreshold = 0.3;

  // The in-place drag (HomeDragEngine.kt HomeDragTokens; the decisions' numbers are :shared HomeDragTokens).
  /// The drop slot's frame (rule 4): its stroke, over the lifted plate colour at [slotFillAlpha].
  static const double slotStroke = 2;
  static const double slotFillAlpha = 0.55;
}

/// Home edit mode's compact list (Android ui/home/edit HomeEditList.kt HomeEditListTokens): one 64dp strip
/// per section, the header's switch above them, the tray and Reset below. dp.
abstract final class HomeEditListTokens {
  /// The fold's stagger (owner 2026-11-27, HomeEditList.kt MorphSpread): a block at the bottom of the screen
  /// starts this far into the progress after one at the top (lanes in between, in proportion).
  static const double morphSpread = 0.32;

  /// A block's cards are gone by this much of its own morph…
  static const double morphFeedOut = 0.5;

  /// …and sink to this scale on the way.
  static const double morphFeedScale = 0.94;

  /// The strip's plate is fully there by this much of its morph…
  static const double morphPlateIn = 0.22;

  /// …its covers, title and buttons come in from this much…
  static const double morphContentIn = 0.45;

  /// …growing from this scale.
  static const double morphContentScale = 0.9;

  /// The spring's overshoot past the list carries on into the strips' plates, this many times over.
  static const double morphOvershootGain = 3;

  /// A strip whose block is off screen rises from this many strip heights below its place.
  static const double morphOffscreenRise = 0.75;

  static const double rowHeight = 64;

  /// The row over the strips that holds the switch back to the full layout.
  static const double headerHeight = 48;
  static const double rowGap = 8;
  static const double hideButtonSize = 32;
  static const double hideIconSize = 18;
  static const double handleTouch = 40;

  /// The handle's touch box brings its own room at the strip's end.
  static const double stripEndPadding = 4;
}

/// Notes 0.6.4 (Android ui/component/NoteMarkupText.kt, ui/notes/editor/MentionPicker.kt,
/// NoteFormatToolbar.kt, ui/detail/AlbumScrapbookNotes.kt BacklinksSection): drawn mentions,
/// the long-press peek, the @ picker, the formatting row and 被提及.
abstract final class NoteMentionTokens {
  /// The drawn mention's pill, in ems of its own text: lead, cover, gap, tail, height.
  static const double pillPadStartEm = 0.22;
  static const double pillThumbEm = 1;
  static const double pillGapEm = 0.3;
  static const double pillPadEndEm = 0.45;
  static const double pillHeightEm = 1.3;

  /// The pill's fill (the mention colour at this alpha), deeper by [pillPressedAlpha] while pressed.
  static const double pillAlpha = 0.12;
  static const double pillPressedAlpha = 0.14;

  /// The cover's corner as a fraction of its side (an artist's picture is round); the
  /// kind's symbol on [thumbTintAlpha] of the mention colour while there is no picture.
  static const double thumbCornerFraction = 0.24;
  static const double thumbTintAlpha = 0.16;
  static const double thumbSymbolFraction = 0.72;

  /// The peek card: widest, padding, cover, gap, distance from the mention.
  static const double peekMaxWidth = 280;
  static const double peekPadding = 12;
  static const double peekArt = 56;
  static const double peekGap = 12;
  static const double peekMargin = 12;
  static const double peekCorner = 20;
  static const double peekElevation = 6;
  static const double peekEnterScale = 0.86;
  static const double peekExitScale = 0.92;

  /// The peek's album line: onSurfaceVariant at this alpha.
  static const double peekAlbumAlpha = 0.72;
}

abstract final class NoteEditorTokens {
  /// The editor's chip: its inset and corner.
  static const double chipPadH = 4;
  static const double chipCorner = 6;

  /// Markdown markers and a done to-do's words: the text colour at this alpha.
  static const double markerAlpha = 0.38;

  /// A heading's size in the editor (Android 1.1.em).
  static const double headingScale = 1.1;

  /// The @ picker (YOI-94, the Library search as a sheet): the accounts row's inset and gap above,
  /// an account chip's mark, the "type to search" line's inset.
  static const double pickerRowPadH = 16;
  static const double pickerAccountsTop = 8;
  static const double pickerAccountMark = 20;
  static const double pickerEmptyPadH = 24;
  static const double pickerEmptyPadV = 16;

  /// A drawn mention's cover, asked at this size.
  static const int coverSize = 120;

  /// The formatting row: each toggle, its glyph, the gap between them; the letters' sizes.
  static const double toolSize = 36;
  static const double toolGlyph = 20;
  static const double toolGap = 2;
  static const double toolLetter = 17;
  static const double toolBulletLetter = 22;
}

abstract final class NoteBacklinkTokens {
  /// The section: badge, its glyph, title row gaps, gap between clippings.
  static const double badge = 30;
  static const double badgeGlyph = 18;
  static const double titleGap = 10;
  static const double clipGap = 14;

  /// A clipping: padding, cover, row gap, the chevron, the tilt's share of a card's.
  static const double clipPadH = 14;
  static const double clipPadV = 12;
  static const double clipArt = 34;
  static const double clipRowGap = 10;
  static const double clipLineGap = 8;
  static const double chevron = 20;
  static const double tiltShare = 0.6;
  static const int snippetLines = 3;

  /// The highlighter over a mention that points here, over light paper: the tertiary container at this alpha.
  static const double markerAlpha = 0.55;
}

/// Share elsewhere's panel and re-pick sheet (Android ui/shareelsewhere/ShareElsewhereTiles.kt,
/// ShareElsewhereParts.kt, ShareElsewhereRepick.kt, ShareElsewhereSheetTop.kt) and the friends' apps parts
/// (FriendsApps.kt).
abstract final class ShareElsewhereTokens {
  /// The sheet's height, of the window's.
  static const double sheetHeightFraction = 0.9;

  /// The handle the panel draws inside its content (M3's size), with its air.
  static const double handleWidth = 32;
  static const double handleHeight = 4;
  static const double handleRadius = 2;
  static const double handleAir = 14;

  /// The panel's title, the reference and the tiles' inset.
  static const double titleInset = 24;
  static const double titleBottom = 8;
  static const double inset = 16;
  static const double tilesTop = 12;
  static const double tilesBottom = 24;

  /// The reference: its cover, the gap after it, its corners and padding; the query field's.
  static const double sourceCover = 48;
  static const double sourceCoverGap = 14;
  static const double sourceRadius = 20;
  static const double sourcePadH = 8;
  static const double sourcePadV = 6;
  static const double fieldRadius = 10;
  static const double fieldPadH = 10;
  static const double fieldPadV = 8;

  /// A tile: its inset, the gap between tiles, its corners and narrowest width.
  static const double tileInset = 16;
  static const double tileGap = 10;
  static const double tileRadius = 24;
  static const double tileMinWidth = 168;

  /// The tile's badge, its buttons (touch target included), their icon and gap.
  static const double badge = 40;
  static const double button = 44;
  static const double buttonIcon = 19;
  static const double buttonGap = 6;

  /// The match: its cover, the gap after it; the name's air above; the room above the match; "N more".
  static const double cover = 40;
  static const double coverGap = 10;
  static const double nameTop = 8;
  static const double matchTop = 12;
  static const double moreTop = 8;
  static const double moreHeight = 18;
  static const double metaGap = 6;

  /// The wash of the brand colour on a tile with a match, and the badge's.
  static const double tileWash = 0.10;
  static const double bannerWash = 0.10;

  /// song.link's banner: its glyph, the gaps beside its words, its link line's skeleton while the page is read.
  static const double bannerGlyph = 20;
  static const double bannerSkeleton = 96;
  static const double bannerGap = 12;
  static const double bannerBottom = 4;

  /// The 去平台里搜 rows under the tiles (YOI-99): the air above them, a row's padding, its badge and gaps, its
  /// launch glyph (Android WebSearchRows).
  static const double webTop = 4;
  static const double webRowPadH = 16;
  static const double webRowPadV = 12;
  static const double webBadge = 32;
  static const double webGap = 12;
  static const double webLaunch = 20;
  static const double segmentGap = 2;
  static const double segmentOuter = 20;
  static const double segmentInner = 4;

  /// Nothing found: its air and the gap between its lines.
  static const double nothingPadV = 28;
  static const double nothingGap = 12;

  /// The skeleton's blocks, its breath (ms) and alphas.
  static const double skeletonLine1 = 84;
  static const double skeletonLine1Height = 12;
  static const double skeletonLine2 = 48;
  static const double skeletonLine2Height = 10;
  static const int skeletonBreathMs = 900;
  static const double skeletonLow = 0.45;
  static const double skeletonHigh = 0.9;

  /// The entry stagger: one step (ms), the most steps, the rise.
  static const int staggerStepMs = 45;
  static const int staggerMaxSteps = 8;
  static const double staggerRise = 18;

  /// The "same recording" badge's padding.
  static const double badgePadH = 8;
  static const double badgePadV = 2;

  /// The re-pick sheet: its title's badge, the field's height and button, a row's cover, its list's tallest.
  static const double repickBadge = 28;
  static const double repickField = 52;
  static const double repickFieldButton = 40;
  static const double repickCover = 44;
  static const double repickListMax = 560;
  static const double repickRowPadH = 12;
  static const double repickRowPadV = 10;

  /// "Link copied" in the panel (HarmonyOS shows no copy confirmation of its own): how long it stays.
  static const int copiedMs = 1800;

  /// The friends' apps chips: their badge, gaps and padding; the illustrations' parts.
  static const double chipBadge = 30;
  static const double chipGap = 8;
  static const double chipPadStart = 6;
  static const double chipPadEnd = 14;
  static const double chipPadV = 6;
  static const double chipCheck = 16;
  static const double wayRadius = 24;
  static const double wayPad = 16;
  static const double wayGap = 10;
  static const double wayIcon = 28;
  static const double wayGlyph = 16;
  static const double illustrationRadius = 20;
  static const double illustrationPad = 14;
  static const double holdRing = 64;
  static const double holdButton = 44;
  static const double illustrationTileBadge = 22;
  static const double illustrationTileRadius = 12;
  static const int holdRingMs = 1400;

  /// The new-feature page: its widest, its doodle's widest, its padding.
  static const double promptMaxWidth = 560;
  static const double promptDoodleMax = 220;
  static const double promptPad = 24;
  static const double promptGap = 16;
}

/// A page's own actions in the floating bar's pill (Android ui/component/FloatingActions.kt); the pill itself is
/// [BarTokens]'.
abstract final class FloatingActionsTokens {
  /// The gap the content keeps from the pill at its end (FloatingActionsContentGap).
  static const double contentGap = 8;
}

/// A tip demo's step captions under the phone (Android ui/tips/TipDemoSteps.kt): the gap to the dots, the dots
/// (the current one a short pill), the gap to the line, the line's widest.
abstract final class TipStepTokens {
  static const double phoneGap = 14;
  static const double dot = 6;
  static const double dotOn = 18;
  static const double dotGap = 6;
  static const double lineGap = 8;
  static const double lineMaxWidth = 300;
  static const double linePadH = 16;
}

/// The Magic sharing tip's phone (Android TipMagicSharingScene.kt): the air above a full-height sheet, where the
/// settings page's scroll leaves the friends' apps group (its top, of the page's height), and how long it takes.
abstract final class MagicSharingTipTokens {
  static const double sheetTop = 24;
  static const double friendsGroupAlignment = 0.2;
  static const int settingsScrollMs = 900;
}

/// The Inbox drop area's pills (Android InboxScrapbook.kt DropPill): 粘贴 and its fellows.
abstract final class InboxDropTokens {
  static const double pillHeight = 48;
  static const double pillPadding = 16;
  static const double pillIcon = 18;
  static const double pillGap = 8;
}
