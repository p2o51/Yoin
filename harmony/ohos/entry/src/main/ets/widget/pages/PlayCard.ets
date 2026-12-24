// Continue playing (继续播放; Android widget/PlayWidget.kt, the 11-23 redesign with the owner's 11-29 rules).
// HarmonyOS card style: one solid background per card, the system's corner, 12–14 vp margins; no guide shapes.
// Data comes from the app (CardStore binding): layout = strip (1*2) | square (2*2) | wide (2*4) | large (4*4),
// the hero (where the listener stopped — the song, 从「album」继续播放 — or the song playing / paused) and the
// recent items. The keys are a `call` (CardsPlugin yoinCardPlay): play, pause and next run with Yoin in the
// background. The pill spells PLAY / PAUSE in English and shows the symbol in other languages, as the app's
// transport does (card_word_only / card_icon_only). No eyebrow label; the 1*2 shows albums only. Album names
// come without Apple Music's " - Single" / " - EP" (Dart cardAlbumName). The picker's preview before Yoin wrote
// anything (sample) is the layout with placeholder covers and sample words, never a blank card.

interface CardItem {
  entity: string;
  id: string;
  title: string;
  subtitle: string;
  image: string;
  letter: string;
  tone: number;
}

interface CardHero {
  state: string;
  title: string;
  subtitle: string;
  from: string;
  entity: string;
  id: string;
  canSkip: boolean;
  image: string;
  albumImage: string;
}

interface CardGlyphs {
  playLight: string;
  playDark: string;
  pauseLight: string;
  pauseDark: string;
  nextLight: string;
  nextDark: string;
  playlistLight: string;
  playlistDark: string;
}

const EMPTY_HERO: CardHero = {
  state: 'resume', title: '', subtitle: '', from: '', entity: '', id: '', canSkip: false, image: '', albumImage: ''
};
const EMPTY_GLYPHS: CardGlyphs = {
  playLight: '', playDark: '', pauseLight: '', pauseDark: '', nextLight: '', nextDark: '', playlistLight: '', playlistDark: ''
};

/** The preview's recent strip: placeholder covers. */
const SAMPLE_ITEMS: CardItem[] = [0, 1, 2, 3, 4].map((i: number): CardItem => {
  const item: CardItem = { entity: 'album', id: `sample${i}`, title: '', subtitle: '', image: '', letter: '', tone: -1 };
  return item;
});

const storage = new LocalStorage();

@Entry(storage)
@Component
struct PlayCard {
  @LocalStorageProp('layout') layout: string = 'square';
  @LocalStorageProp('items') items: CardItem[] = [];
  @LocalStorageProp('hasHero') hasHero: boolean = false;
  @LocalStorageProp('hero') hero: CardHero = EMPTY_HERO;
  @LocalStorageProp('glyphs') glyphs: CardGlyphs = EMPTY_GLYPHS;
  @LocalStorageProp('sample') sample: boolean = false;

  private playing(): boolean {
    return this.hero.state === 'playing';
  }

  private open(entity: string, id: string): void {
    if (this.sample) {
      this.openApp();
      return;
    }
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'open', 'entity': entity, 'id': id }
    });
  }

  /** The hero's tap: its page while resuming, Yoin (Now Playing) while a song is loaded. */
  private openHero(): void {
    if (this.hero.state === 'resume' && this.hero.id.length > 0) {
      this.open(this.hero.entity, this.hero.id);
    } else if (!this.sample && (this.hero.state === 'playing' || this.hero.state === 'paused')) {
      // The media card's own way in (SystemSession.ets YOIN_ACTION_KEY; EntryAbility opens Now Playing).
      postCardAction(this, {
        action: 'router',
        abilityName: 'EntryAbility',
        params: { 'yoinAction': 'openNowPlaying' }
      });
    } else {
      this.openApp();
    }
  }

  /**
   * A key, with Yoin left where it is (Android WidgetPlayActivity): a 'call' starts EntryAbility in the
   * background if needed. Resume carries on where the listener stopped; toggle pauses or plays; next skips.
   */
  private press(op: string): void {
    if (this.sample) {
      this.openApp();
      return;
    }
    postCardAction(this, {
      action: 'call',
      abilityName: 'EntryAbility',
      params: { 'method': 'yoinCardPlay', 'op': op, 'entity': this.hero.entity, 'id': this.hero.id }
    });
  }

  private openApp(): void {
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'app' }
    });
  }

  @Builder
  Cover(image: string, radius: number) {
    if (image.length > 0) {
      Image('memory://' + image)
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .borderRadius(radius)
    } else {
      Column()
        .width('100%')
        .height('100%')
        .borderRadius(radius)
        .backgroundColor($r('app.color.card_placeholder'))
    }
  }

  /**
   * A recent item's cover, [size] vp: a playlist with no artwork wears its letter cover, as in the app (Dart
   * LetterCover, Android WidgetCover): its letter at half the side on one of the theme's containers, or the
   * playlist symbol when its name has none.
   */
  @Builder
  ItemCover(item: CardItem, size: number) {
    if (item.image.length > 0 || item.tone < 0) {
      this.Cover(item.image, 4)
    } else {
      Stack() {
        if (item.letter.length > 0) {
          Text(item.letter)
            .fontSize(`${size * 0.5}vp`)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.letterInk(item.tone))
            .maxLines(1)
        } else {
          this.Glyph(this.glyphs.playlistLight, this.glyphs.playlistDark, '42%', '')
        }
      }
      .width('100%')
      .height('100%')
      .borderRadius(4)
      .backgroundColor(this.letterFace(item.tone))
    }
  }

  /** LetterCoverColors' face: primaryContainer, tertiaryContainer, else secondaryContainer. */
  private letterFace(tone: number): Resource {
    return tone === 1 ? $r('app.color.card_backdrop_1') : (tone === 2 ? $r('app.color.card_pill') : $r('app.color.card_shelf'));
  }

  private letterInk(tone: number): Resource {
    return tone === 1 ? $r('app.color.card_on_backdrop_1') :
      (tone === 2 ? $r('app.color.card_on_pill') : $r('app.color.card_on_shelf'));
  }

  /** A theme's glyph pair, [pct] of the box; [fallback] (a plain symbol) before Yoin drew them (the preview). */
  @Builder
  Glyph(light: string, dark: string, pct: string, fallback: string) {
    Stack() {
      if (light.length > 0) {
        Image('memory://' + light).width(pct).height(pct).opacity($r('app.float.card_light_only'))
      }
      if (dark.length > 0) {
        Image('memory://' + dark).width(pct).height(pct).opacity($r('app.float.card_dark_only'))
      }
      if (light.length === 0 && dark.length === 0) {
        Text(fallback).fontSize(16).fontColor($r('app.color.card_on_pill'))
      }
    }
    .width('100%')
    .height('100%')
  }

  /** The pill: PLAY / PAUSE (English) or the symbol, on tertiaryContainer; a little over half the card's height on 1*2. */
  @Builder
  Pill(height: number) {
    Stack() {
      Stack() {
        if (this.playing()) {
          this.Glyph(this.glyphs.pauseLight, this.glyphs.pauseDark, '46%', '❚❚')
        } else {
          this.Glyph(this.glyphs.playLight, this.glyphs.playDark, '46%', '▶')
        }
      }
      .width(height)
      .height(height)
      .opacity($r('app.float.card_icon_only'))

      Text(this.playing() ? $r('app.string.card_pause_word') : $r('app.string.card_play_word'))
        .fontSize(height * 0.42)
        .fontWeight(this.playing() ? FontWeight.Bold : FontWeight.Medium)
        .letterSpacing(this.playing() ? 0.5 : 0)
        .fontColor($r('app.color.card_on_pill'))
        .maxLines(1)
        .opacity($r('app.float.card_word_only'))
    }
    .width(height * 1.7)
    .height(height)
    .borderRadius(height / 2)
    .backgroundColor($r('app.color.card_pill'))
    .onClick(() => this.press(this.hero.state === 'resume' ? 'resume' : 'toggle'))
  }

  /** Next: a quiet round key, only while a song is loaded. */
  @Builder
  Next(size: number) {
    Stack() {
      this.Glyph(this.glyphs.nextLight, this.glyphs.nextDark, '44%', '▶❙')
    }
    .width(size)
    .height(size)
    .borderRadius(size / 2)
    .backgroundColor($r('app.color.card_key'))
    .onClick(() => this.press('next'))
  }

  private showsNext(): boolean {
    return this.hero.state !== 'resume' && this.hero.canSkip;
  }

  /** Title, then 从「album」继续播放 (resume) or album · artist (playing). No eyebrow. */
  @Builder
  Words(titleSize: number, titleLines: number) {
    if (this.sample) {
      this.SampleWords(titleSize)
    } else {
      this.HeroWords(titleSize, titleLines)
    }
  }

  /** The preview's words (Android widget_preview_song / widget_preview_from). */
  @Builder
  SampleWords(titleSize: number) {
    Column() {
      Text($r('app.string.card_preview_song'))
        .fontSize(titleSize)
        .fontWeight(FontWeight.Medium)
        .fontColor($r('app.color.card_on_surface'))
        .maxLines(1)
      Text($r('app.string.card_preview_from'))
        .fontSize(12)
        .fontColor($r('app.color.card_on_surface_variant'))
        .maxLines(2)
        .margin({ top: 2 })
    }
    .alignItems(HorizontalAlign.Start)
    .onClick(() => this.openApp())
  }

  @Builder
  HeroWords(titleSize: number, titleLines: number) {
    Column() {
      Text(this.hero.title)
        .fontSize(titleSize)
        .fontWeight(FontWeight.Medium)
        .fontColor($r('app.color.card_on_surface'))
        .maxLines(titleLines)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
      if (this.hero.state === 'resume' && this.hero.from.length > 0) {
        Text($r('app.string.card_play_from', this.hero.from))
          .fontSize(12)
          .fontColor($r('app.color.card_on_surface_variant'))
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .margin({ top: 2 })
      } else if (this.hero.subtitle.length > 0) {
        Text(this.hero.subtitle)
          .fontSize(12)
          .fontColor($r('app.color.card_on_surface_variant'))
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .margin({ top: 2 })
      }
    }
    .alignItems(HorizontalAlign.Start)
    .onClick(() => this.openHero())
  }

  /** 1*2: the album's cover and the pill (albums only: a playlist shows its song's album). */
  @Builder
  Strip() {
    Row() {
      Stack() {
        this.Cover(this.hero.albumImage, 4)
      }
      .height('76%')
      .aspectRatio(1)
      .onClick(() => this.openHero())

      Blank()

      this.Pill(40)
    }
    .width('100%')
    .height('100%')
    .padding({ left: 10, right: 12 })
  }

  /** 2*2: a big cover, the pill over its top-right corner; next below it while a song is loaded. */
  @Builder
  Square() {
    Stack({ alignContent: Alignment.TopStart }) {
      Stack() {
        this.Cover(this.hero.image, 6)
      }
      .width('68%')
      .aspectRatio(1)
      .position({ x: '9%', y: '18%' })
      .onClick(() => this.openHero())

      Stack() {
        this.Pill(36)
      }
      .position({ x: '52%', y: '9%' })

      if (this.showsNext()) {
        Stack() {
          this.Next(32)
        }
        .position({ x: '72%', y: '72%' })
      }
    }
    .width('100%')
    .height('100%')
  }

  /** 2*4: the hero over a strip of recent covers (two segments, one background). */
  @Builder
  Wide() {
    Column() {
      Row() {
        Stack() {
          this.Cover(this.hero.image, 4)
        }
        .width(64)
        .height(64)
        .onClick(() => this.openHero())

        Column() {
          this.Words(16, 1)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        .margin({ left: 12, right: 8 })

        if (this.showsNext()) {
          this.Next(36)
        }
        Stack() {
          this.Pill(40)
        }
        .margin({ left: 8 })
      }
      .width('100%')
      .height(64)

      Row() {
        ForEach((this.sample ? SAMPLE_ITEMS : this.items).slice(0, 5), (item: CardItem) => {
          Stack() {
            this.ItemCover(item, 48)
          }
          .width(48)
          .height(48)
          .onClick(() => this.open(item.entity, item.id))
        }, (item: CardItem) => `${item.id}|${item.image}|${item.letter}`)
      }
      .width('100%')
      .layoutWeight(1)
      .justifyContent(this.items.length > 3 || this.sample ? FlexAlign.SpaceBetween : FlexAlign.Start)
      .alignItems(VerticalAlign.Bottom)
    }
    .width('100%')
    .height('100%')
    .padding(12)
  }

  @Builder
  Recent(item: CardItem) {
    Row() {
      Stack() {
        this.ItemCover(item, 50)
      }
      .width(50)
      .height(50)

      Column() {
        Text(item.title)
          .fontSize(13)
          .fontWeight(FontWeight.Medium)
          .fontColor($r('app.color.card_on_surface'))
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(item.subtitle)
          .fontSize(11)
          .fontColor($r('app.color.card_on_surface_variant'))
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      .margin({ left: 10 })
    }
    .width('48%')
    .onClick(() => this.open(item.entity, item.id))
  }

  /** 4*4: the hero (cover, words, keys), then recently played in two columns. */
  @Builder
  Large() {
    Column() {
      Row() {
        Stack() {
          this.Cover(this.hero.image, 4)
        }
        .width(124)
        .height(124)
        .onClick(() => this.openHero())

        Column() {
          this.Words(18, 2)
          Blank()
          Row() {
            this.Pill(48)
            if (this.showsNext()) {
              Stack() {
                this.Next(40)
              }
              .margin({ left: 10 })
            }
          }
        }
        .layoutWeight(1)
        .height(124)
        .alignItems(HorizontalAlign.Start)
        .margin({ left: 14 })
      }
      .width('100%')
      .alignItems(VerticalAlign.Top)

      if (this.items.length > 0) {
        Text($r('app.string.card_play_recent'))
          .fontSize(12)
          .fontColor($r('app.color.card_on_surface_variant'))
          .width('100%')
          .margin({ top: 14, bottom: 8 })
        Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.SpaceBetween }) {
          ForEach(this.items.slice(0, 4), (item: CardItem) => {
            this.Recent(item)
          }, (item: CardItem) => `${item.id}|${item.image}|${item.letter}`)
        }
        .width('100%')
      }
    }
    .width('100%')
    .height('100%')
    .padding(14)
  }

  @Builder
  Empty() {
    Column() {
      Text($r('app.string.card_play_empty'))
        .fontSize(14)
        .fontColor($r('app.color.card_on_surface_variant'))
        .textAlign(TextAlign.Center)
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .padding(16)
    .onClick(() => this.openApp())
  }

  build() {
    Stack() {
      if (!this.hasHero && !this.sample) {
        this.Empty()
      } else if (this.layout === 'strip') {
        this.Strip()
      } else if (this.layout === 'wide') {
        this.Wide()
      } else if (this.layout === 'large') {
        this.Large()
      } else {
        this.Square()
      }
    }
    .width('100%')
    .height('100%')
    // One solid background for the whole card; the system draws its corner.
    .backgroundColor($r('app.color.card_surface'))
  }
}
