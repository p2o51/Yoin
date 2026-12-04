/// Home numbers that lib/theme/tokens.dart does not carry yet (HomeTokens has
/// only part of the feed). Values are Android's, with the Kotlin source in the
/// comment. TODO(harmony): move into tokens.dart (HomeTokens / a SeamTokens
/// block) so the Kotlin side can follow — tokens.dart is shared and was not
/// editable from the Home task.
library;

import '../theme/tokens.dart';

/// The feed frame and list (FeedUnits.kt, HomeEditorialContent.kt).
abstract final class HomeFeedMetrics {
  /// FeedCappedMargin / FeedLandscapeMargin / FeedWideMargin.
  static const double cappedMargin = 16;
  static const double landscapeMargin = 24;

  /// The Capped frame's container cap; its content is this minus both margins.
  static const double cappedContainerMax = 720;

  /// Gap between list items (landscape handset: [itemSpacingLandscape]).
  static const double itemSpacing = 18;
  static const double itemSpacingLandscape = 10;

  /// The header's gap under the status bar, and its min height.
  static const double headerTopPadding = 12;
  static const double headerMinHeight = 48;

  /// Landscape handset: bottom clearance (the bar is in the side band).
  static const double landscapeBottomPadding = 16;

  /// The feed rises this far on its first entrance (and settles back on leave).
  static const double entranceRise = 16;

  /// FeedWideMargin: the Wide frame fills the canvas inside these margins.
  static const double wideMargin = 32;

  /// FeedCappedRestMax: the widest resting Capped container; past it the Capped margins stop centring.
  static const double cappedRestMax = 840;

  /// Feed units (FeedUnits.kt): content narrower than this is N = 1 (PhoneNarrow).
  static const double phoneNarrowBelow = 310;

  /// Content narrower than this is N = 2 (the phone).
  static const double threeUnitsMinContent = 448;

  /// N = floor((C + unitGap) / unitPitch): a unit is ≥ 130 wide, 10 apart.
  static const double unitGap = 10;
  static const double unitPitch = 140;

  /// N's ranges: non-Wide 3..4 past the phone, Wide 5..8.
  static const int cappedMaxUnits = 4;
  static const int wideMinUnits = 5;
  static const int maxUnits = 8;

  /// feedCoverColumns = floor((c + 12) / 124) in 3..10.
  static const double coverColumnUnit = 124;
  static const double coverColumnGutter = 12;
  static const int minCoverColumns = 3;
  static const int maxCoverColumns = 10;

  /// Float-sum guard (FEED_EDGE_EPSILON): an ulp below a breakpoint keeps its tier.
  static const double edgeEpsilon = 0.01;
}

/// Account control (HomeAccountSwitcher.kt).
abstract final class HomeHeaderMetrics {
  static const double touchBox = 48;
  static const double avatar = 32;
  static const double avatarGap = 2;
  static const double avatarRing = 1.5;

  /// HomeGreetingEndGap: between the greeting's last letter and the account control.
  static const double greetingEndGap = 8;

  /// HomeGreetingMaxLines: the greeting wraps to this many lines at most beside "Home".
  static const int greetingMaxLines = 2;

  /// The reconnect dot: M3's 6 dp small badge, cut out of the avatar by a
  /// 1 dp ring of the header's colour (HomeAccountDotRing).
  static const double reconnectDot = 6;
  static const double reconnectDotRing = 1;
}

/// Section titles and section columns (HomeWidgetGrid.kt HomeSectionTitle).
/// Home's account card and hold-to-fan column (HomeAccountSwitcher.kt,
/// HomeAccountQuickSwitch.kt).
abstract final class HomeAccountMetrics {
  static const double cardCorner = 28;
  static const double bigAvatar = 72;
  static const double rowAvatar = 40;
  static const double scrimAlpha = 0.32;
  static const double cardMaxWidth = 420;
  static const double cardMargin = 16;
  static const double cardTop = 56;
  static const double cardPadding = 20;
  static const double cardGap = 12;
  static const double cardGapSmall = 8;
  static const double cardElevation = 6;
  static const double dividerHeight = 16;
  static const double rowPaddingV = 10;
  static const double rowGap = 16;

  /// Reconnect beside Manage accounts: the gap between them, the rows' gap
  /// when they wrap, and T7's loading indicator sized into its label
  /// (HomeAccountReconnectIndicator).
  static const double reconnectGap = 8;
  static const double reconnectIndicator = 24;

  /// The card's contents come in over p from here to 1.
  static const double contentFrom = 0.55;

  // The column: items the size of the header's button, 60 apart, 12 under it.
  static const double fanItem = 48;
  static const double fanAvatar = 36;

  /// A fan avatar whose account can't be used now (HomeAccountFanItem's `usable`).
  static const double fanUnusableAlpha = 0.5;
  static const double fanStep = 60;
  static const double fanFirstGap = 12;
  static const double fanReach = 200;
  static const double fanLabelMax = 196;
  static const double fanStagger = 0.12;
  static const double labelPaddingH = 12;
  static const double labelPaddingV = 6;
  static const double labelOut = 4;
  static const double labelOutLift = 6;
  static const double labelOutEnter = 8;
}

/// Edit Home's plates, tray and spacing (HomeEditTokens.kt, HomePlateVariant V1).
abstract final class HomeEditMetrics {
  static const double plateCorner = 20;
  static const double plateInset = 4;
  static const double plateOutsetMin = 8;
  static const double plateOutsetMax = 24;
  static const double plateOutsetV = 12;

  /// The feed's gap between sections while editing (18 → 32 on the edit progress).
  static const double editItemSpacing = 32;
  static const double placeholderHeight = 72;
  static const double placeholderGap = 4;
  static const double trayGap = 12;
  static const double trayRowGap = 8;

  /// A tray row (HomeEditTray.kt): its height, side padding, the gap before its + and the +'s size.
  static const double trayRowHeight = 64;
  static const double trayRowPadding = 16;
  static const double trayRowContentGap = 12;
  static const double showButtonSize = 40;

  /// The "New" chip: its gap after the title and its padding.
  static const double newChipGap = 8;
  static const double newChipPaddingH = 6;
  static const double newChipPaddingV = 2;

  /// The footer's "Edit Home" (and "Reset Home"): height, side padding, icon and the gap after it.
  static const double footerButtonHeight = 48;
  static const double footerButtonPadding = 16;
  static const double footerIconSize = 18;
  static const double footerIconGap = 8;
  static const double actionGap = 4;
  static const double dragLiftScale = 1.02;

  /// The lifted plate's shadow: an elevation of 6 dp (HomeEditTokens.LiftShadow), at this alpha.
  static const double liftShadow = 6;
  static const double liftShadowAlpha = 0.24;

  /// A section drag scrolls the feed while the finger is this close to its
  /// top or bottom edge, up to [autoScrollMax] dp/s (HomeRowsResize.kt AutoScrollEdge/Max).
  static const double autoScrollEdge = 64;
  static const double autoScrollMax = 900;

  /// The feed's cache extent while a section is lifted: the whole feed.
  static const double dragCacheExtent = 100000;

  /// The header through P (HomeEditHeader.kt): "Home" fades out over [titleOut],
  /// "Edit Home" in over [titleIn]; the header's controls are gone by P ½.
  static const (double, double) titleOut = (0.2, 0.6);
  static const (double, double) titleIn = (0.4, 0.8);
  static const (double, double) iconsOut = (0.0, 0.5);

  /// A full-bleed shelf cut back to its plate fades over this much inside the plate's edges (HomePlateTrial.ShelfFade).
  static const double shelfFade = 12;
}

/// Edit Home's wiggle (HomeEditTokens.kt §3, HomeEditGeometry.kt).
abstract final class HomeWiggleMetrics {
  /// The sway's frequency, detuned per section by up to ± [swayDetune].
  static const double swayHz = 2.4;
  static const double swayDetune = 0.07;

  /// Block-mode sway is this × Θ (the kick gets the full Θ).
  static const double blockSwayFactor = 0.6;

  /// The envelope while a section is carried.
  static const double dragEnvelope = 0.6;

  /// IdleSettle: this long without a touch and the sway settles.
  static const int idleMs = 6000;

  /// The sway fades out over this distance from the status bar and the bar; the safe area keeps [safeGap] off them.
  static const double bandFade = 48;
  static const double safeGap = 8;

  /// Block-mode amplitude Θ: this corner displacement over the plate's half-diagonal, clamped (degrees).
  static const double thetaCorner = 2;
  static const double thetaMinDeg = 0.15;
  static const double thetaMaxDeg = 0.8;

  /// Card amplitude A_c = [cardAmpDeg] × [cardAmpWidth] / card width (about 1 dp at the card's edge), clamped.
  static const double cardAmpDeg = 1.1;
  static const double cardAmpWidth = 100;
  static const double cardAmpMinDeg = 0.35;
  static const double cardAmpMaxDeg = 1.1;

  /// Rotations smaller than this are not drawn; an envelope at or below [swayFloor] sways nothing.
  static const double minAngleDeg = 0.0005;
  static const double swayFloor = 0.0005;

  /// Kicks: normalised (a kick of amplitude a first peaks at a), started at a × [kickGain] on the kick spring.
  static const double kickGain = 31.6;
  static const double kickEntry = 1;
  static const double kickTap = 0.5;
  static const double kickDrop = 0.7;
  static const double kickNeighbour = 0.35;

  /// A block's entry kick fires when its ripple reaches this.
  static const double entryKickAt = 0.85;

  /// The entry ripple: each block further from the entry one starts this much later, at most [rippleMaxSteps] steps.
  static const double rippleStep = 0.06;
  static const int rippleMaxSteps = 4;

  /// The kick spring (YoinMotion.homeEditKickSpring): damping .3, stiffness 450.
  static const double kickDamping = 0.3;
  static const double kickStiffness = 450;
}

/// Edit Home's row resize (HomeRowsResize.kt HomeRowsTokens, d1-rows.md §3).
abstract final class HomeRowsMetrics {
  /// A stop changes this far past the midpoint between two stops.
  static const double hysteresis = 6;

  /// A release this fast (dp/s) travels one more stop when its short projection crosses the next midpoint.
  static const double flingVelocity = 650;
  static const double projectSeconds = 0.15;

  /// Released past the smallest or largest stop, the spring takes this share of the finger's velocity.
  static const double overVelocityShare = 0.25;

  /// Past the smallest or largest stop the height follows the finger on a rubber band (HomeEditTokens.RubberD / RubberK).
  static const double rubberRange = 56;
  static const double rubberK = 0.55;

  /// The finger's velocity: capped, over the last 100 ms, stale after 60 ms (HomeEditTokens.MaxV / Velocity*).
  static const double maxVelocity = 8000;
  static const int velocityWindowMs = 100;
  static const int velocityStaleMs = 60;
  static const int velocityMinDtMs = 4;

  /// Cards arriving with the larger stop grow from this scale.
  static const double incomingScale = 0.88;

  /// The handle: the ⌟ glyph's box, stroke, inset from the plate's corner, touch box.
  static const double handleGlyph = 24;
  static const double handleStroke = 3;
  static const double handleInset = 6;
  static const double handleTouch = 48;

  /// The glyph's corner sits this far into the touch box from its top-left: the box's bottom-right is the plate's corner.
  static const double handleCornerInTouch = handleTouch - handleInset;

  /// Held: the glyph grows by this much (on top of the tick pulse).
  static const double heldScale = 0.12;

  /// Hovered (mouse, trackpad): the handle's held look, this much of it.
  static const double hoverHot = 0.6;

  /// The handle's pulse on a stop crossing: one bounce 1 → 1.2 → 1 (HomeEditTokens.PulseVelocity).
  static const double pulseVelocity = 11.3;

  /// The settle stops within this many dp (HomeEditTokens.SettlePxThreshold).
  static const double settleThreshold = 0.4;

  // Card transition windows over the stop-to-stop progress p (d1-rows.md §3.0).
  static const double kindOutStart = 0.08;
  static const double kindOutEnd = 0.42;
  static const double kindInStart = 0.48;
  static const double kindInEnd = 0.86;
  static const double incomingFirst = 0.08;
  static const double incomingSpread = 0.32;
  static const double incomingSpan = 0.55;
  static const double incomingLone = 0.15;
}

abstract final class HomeSectionMetrics {
  static const double titleSize = 18;
  static const double titleBottomPadding = 6;

  /// Column spacing: Activities 10, Jump Back In 16, shelves 12.
  static const double activitiesSpacing = 10;
  static const double jbiSpacing = 16;
  static const double shelfSpacing = 12;
}

/// Activities bento (HomeEditorialContent.kt ActivityHeroCard … StripCard).
abstract final class HomeBentoMetrics {
  static const double heroCover = 96;
  static const double wideCover = 80;
  static const double smallCover = 48;
  static const double heroHeight = 124;
  static const double heroPadding = 14;
  static const double heroGap = 14;
  static const double heroColumnSpacing = 3;
  static const double smallPadding = 10;
  static const double smallSpacing = 4;
  static const double smallGap = 10;
  static const double smallTitleLineHeight = 17;
  static const double widePadding = 12;
  static const double wideGap = 12;
  static const double wideColumnSpacing = 2;

  /// The desktop shell's row 1 (3 : 2): the second card's share of the row, and its chrome around the widest
  /// of its lines (padding either side, the cover, the gap) with a little slack.
  static const double desktopSecondShare = 2 / 5;
  static const double desktopSecondSlack = 2;
  static const double desktopSecondChrome = widePadding * 2 + wideCover + wideGap + desktopSecondSlack;
  static const double stripPaddingH = 16;
  static const double stripPaddingV = 12;
  static const double stripGap = 10;
  static const double stripSubtitleGap = 12;
  static const double stripSubtitleAlpha = 0.6;

  /// Landscape handset recipe: hero 2 / small 1 / wide 1.4 in one 124 row, 12 apart.
  static const double landscapeRowHeight = 124;
  static const double landscapeGap = 12;
  static const double landscapeHeroWeight = 2;
  static const double landscapeSmallWeight = 1;
  static const double landscapeWideWeight = 1.4;

  /// The phone takes this many entries; the hero is picked from the first [heroWindow].
  static const int phoneEntries = 8;
  static const int heroWindow = 6;

  /// Seated supporting cards at the default L preset on a phone.
  static const int phoneSupporting = 3;

  /// Units grid (feed units ≥ 3): row 1 is 124 for N ≤ 4 and 128 from N = 5.
  static const double unitsRow1HeightWide = 128;

  /// Units grid: the hero is found in the first 16 entries; at most 20 are read (ActivityBentoUnits*Entries).
  static const int unitsHeroWindow = 16;
  static const int unitsEntries = 20;
}

/// Jump Back In (HomeWidgetGrid.kt, HomeRowPresets.kt).
abstract final class HomeJbiMetrics {
  static const int phoneColumns = 3;
  static const int phoneRows = 4;

  /// The phone shelf's rows at the S / M / XL row presets (L is [phoneRows]).
  static const int phoneRowsS = 2;
  static const int phoneRowsM = 3;
  static const int phoneRowsXl = 6;
  static const int phoneCells = 12;
  static const double captionGap = 5;
  static const double titleSize = 16;
  static const double titleLineHeight = 22;

  /// Medium / Wide fallback: cover = clamp(column × fraction, min, max).
  static const double wideCoverFraction = 0.84;
  static const double wideCoverMax = 128;
  static const int landscapeMaxColumns = 6;
  static const int landscapeRows = 2;

  /// Templated lanes (HomeJbiTemplate.kt): rows by lane count — ≤ 3 lanes 4, ≤ 5 lanes 3, else 2.
  static const int fourRowMaxColumns = 3;
  static const int threeRowMaxColumns = 5;

  /// Lane start offsets, in row pitches: each lane drifts to one of these, never its left neighbour's.
  static const List<double> driftSteps = [0, 0.25, 0.5];

  // Signal cards (WidgetCard12 / WidgetRatingColumn).
  static const double signalCopyGap = 16;
  static const double signalCopySpacing = 3;
  static const double signalBasisGap = 6;
  static const double signalBasisLift = 3;
  static const double signalBasisAlpha = 0.85;
  static const int signalCommentMaxLines = 3;
  static const double headlineSize = 17;
  static const double headlineLineHeight = 24;
}

/// Recently Added / Recently Played / Your Playlists (HomeEditorialContent.kt, HomeFeedDensity.kt).
/// Rediscover (RediscoverSection.kt): the card's height before font scale,
/// its 104 backdrop and 14 padding, the score sticker hanging 6 past the cover.
abstract final class HomeRediscoverMetrics {
  static const double cardHeight = 132;
  static const double backdrop = 104;
  static const double padding = 14;
  static const double gap = 12;
  static const double shelfCardFraction = 0.86;
  static const double titleSize = 20;
  static const double titleLineHeight = 26;
  static const double titleTop = 2;
  static const double footnoteTop = 4;
  static const double badgeHeight = 24;
  static const double badgePadding = 8;
  static const double badgeHang = 6;
  static const double badgeLine = 1.5;
}

abstract final class HomeShelfMetrics {
  static const double itemGap = 14;
  static const double trackGridRowGap = 14;
  static const double trackTitleSize = 13;
  static const double albumCardCaptionGap = 6;
  static const double trackGridMin = 226.78;
  static const double trackGridMax = 340;
  static const double trackGridShare = 2.6 / 3.6;
  static const double trackGridLandscapeShare = 0.45;
  static const int phoneTrackRows = 2;
  static const int phoneTrackColumns = 2;
  static const int phoneAlbums = 12;

  /// Wider feeds (feed units ≥ 3): four track rows beside album cards stacked two high, 14 apart.
  static const int tallTrackRows = 4;
  static const double albumStackGap = 14;

  /// Track columns by cover columns: ≤ 4 → 2, ≤ 7 → 3, else 4; 3+ columns are whole 166 cells.
  static const int threeColumnsMaxCoverColumns = 7;
  static const int twoColumnsMaxCoverColumns = 4;
  static const int maxTrackColumns = 4;
  static const double trackTileWidth = (trackGridMax - HomeTokens.recentlyAddedTileGap) / 2;

  /// Album shelf depth under a 3 / 4-column grid (2 columns: [phoneAlbums]).
  static const int threeColumnAlbums = 16;
  static const int fourColumnAlbums = 20;
}

/// The backdrop cover (HomeWidgetGrid.kt WidgetBackdropArtwork).
abstract final class HomeBackdropMetrics {
  static const double artworkFraction = 0.72;
  static const double fallbackIcon = 24;
  static const double tonalElevation = 1;
}

/// ExpressiveSectionPanel (empty Activities card).
abstract final class HomeEmptyCardMetrics {
  static const double padding = 18;
  static const double spacing = 8;
}

/// The Error page (HomeScreen.kt error Column).
abstract final class HomeErrorMetrics {
  static const double gap = 8;
  static const double buttonGap = 12;
}

/// Press feedback (PressFeedback.kt).
abstract final class HomePressMetrics {
  static const double pressedScale = 0.97;
  static const double hoverScale = 1.01;
}

/// Album version tag (AlbumVersionTitle.kt).
abstract final class HomeVersionTagMetrics {
  static const double radius = 6;
  static const double paddingH = 6;
  static const double paddingV = 1;
  static const double gap = 6;
}

/// Status-bar seam: tide line + text fade (SeamDissolve.kt SeamDissolveTokens, SeamTide.kt).
abstract final class HomeSeamMetrics {
  static const double revealDistance = 40;
  static const double tideRest = 2;
  static const double tideHidden = 8;
  static const double tideAmplitude = 2.4;
  static const double tideAmplitudeStretched = 3.2;
  static const double tideFrontWavelength = 72;
  static const double tideBackWavelength = 116;
  static const double tideBackDrop = 6;
  static const double tideBackAmplitude = 1.1;
  static const double tideBackAlpha = 0.55;
  static const double tidePhaseTravel = 88;
  static const double tideHarmonic = 0.18;
  static const double tideStep = 3;
  static const double tideMargin = 20;
  static const double textBand = 10;
  static const double textBandStretched = 26;
  static const double textSizeFraction = 0.75;
  static const double textLead = 0.05;
  static const double stretchOnsetSpeed = 150;
  static const double stretchSpanSpeed = 1300;
  static const double restSpeed = 2;

  /// The afterglow's lag cap: lerp(band, bandStretched, stretch) × flowLag.
  static const double band = 12;
  static const double bandStretched = 34;
  static const double flowLag = 0.5;
}

/// Timings (HomeScreen.kt, HomeViewModel.kt, StagedReveal.kt, MarqueeText.kt).
abstract final class HomeTimings {
  static const Duration loadingIndicatorDelay = Duration(milliseconds: 180);
  static const Duration activityDebounce = Duration(milliseconds: 1000);
  static const Duration paletteWarmup = Duration(milliseconds: 350);
  static const Duration gridPoolsTtl = Duration(hours: 6);
  static const Duration activeSourceWait = Duration(seconds: 4);
  static const Duration greetingTickSlack = Duration(milliseconds: 500);
  static const List<Duration> stagedRevealDelays = [
    Duration.zero,
    Duration(milliseconds: 90),
    Duration(milliseconds: 170),
  ];
  static const Duration marqueeInitialDelay = Duration(milliseconds: 1200);
  static const Duration marqueeRepeatDelay = Duration(milliseconds: 1800);

  /// basicMarquee's default velocity, dp/s.
  static const double marqueeVelocity = 30;
}

/// Staged reveal rises (StagedReveal.kt use sites).
abstract final class HomeRevealMetrics {
  static const double heroRise = 18;
  static const double heroScaleFrom = 0.97;
  static const double rise = 16;
}

/// Loading indicator scale-in from (HOME_LOADING_INDICATOR_SCALE).
const double homeLoadingIndicatorScaleFrom = 0.6;
