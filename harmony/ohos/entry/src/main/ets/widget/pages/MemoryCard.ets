// The Memories service card (Android widget/MemoryWidget.kt; the 11-23 redesign with the owner's 11-29 rules).
// Data comes from the app (CardStore memoryBinding): layout = anchor (2*2) | single (2*4) | timeline (4*4).
// One memory a day from a fixed order (CardStore.memoryIndex over Dart's memoryDailyOrder), moved on by this card's
// own 换一张 (a `message`, no app needed), in the album's own colour, one solid background: its title, the
// ScoreEmblem (drawn by Dart, one per theme; never over Spotify artwork, where it sits beside the cover), how long
// ago; the 2*4 sets the excerpt level with the cover's foot, the 4*4 adds the most recently heard to pick from.
// Excerpts are whole sentences Dart chose to fit each size: never cut, never an ellipsis. The 2*2 keeps its
// composition (owner: 「暂时还是按照现在的吧」) with the ScoreEmblem in place of the Cookie12 badge (Android's
// MemoryAnchorLayout on a 184 grid). The 1*2 is gone. Colours come as light and dark pairs: both layers are
// drawn and the theme's resource opacity (card_light_only / card_dark_only) shows one. The picker's preview
// before Yoin wrote anything (sample) is the layout with a placeholder cover and sample words.

interface MemoryItem {
  session: string;
  album: string;
  artist: string;
  score: string;
  lastHeard: string;
  image: string;
}

interface MemoryTone {
  bg: string;
  ink: string;
  sub: string;
  chip: string;
  chipInk: string;
}

/** The day's memory (CardStore MemoryCardEntry). */
interface Memory {
  session: string;
  album: string;
  artist: string;
  score: string;
  lastHeard: string;
  title: string;
  excerpt: string;
  excerptSingle: string;
  spotify: boolean;
  heardRank: number;
  light: MemoryTone;
  dark: MemoryTone;
  image: string;
  emblemLight: string;
  emblemDark: string;
  shuffleLight: string;
  shuffleDark: string;
}

interface TimelineItem {
  index: number;
  image: string;
  lastHeard: string;
  current: boolean;
}

const NO_TONE: MemoryTone = { bg: '#00000000', ink: '#FF000000', sub: '#99000000', chip: '#22000000', chipInk: '#FF000000' };
const NO_MEMORY: Memory = {
  session: '', album: '', artist: '', score: '', lastHeard: '', title: '', excerpt: '', excerptSingle: '',
  spotify: false, heardRank: -1, light: NO_TONE, dark: NO_TONE, image: '', emblemLight: '', emblemDark: '',
  shuffleLight: '', shuffleDark: ''
};

/** The preview's memory (Android's static preview colours: widget_preview_memory_*). */
const SAMPLE_LIGHT: MemoryTone = { bg: '#FFF6E7E3', ink: '#FF5A2E26', sub: '#AD5A2E26', chip: '#FFEBC3B9', chipInk: '#FF5A2E26' };
const SAMPLE_DARK: MemoryTone = { bg: '#FF2E1A16', ink: '#FFF6DDD6', sub: '#ADF6DDD6', chip: '#FF5A2E26', chipInk: '#FFF6DDD6' };
const SAMPLE_MEMORY: Memory = {
  session: '', album: '', artist: '', score: '8.6', lastHeard: '', title: '', excerpt: '', excerptSingle: '',
  spotify: false, heardRank: -1, light: SAMPLE_LIGHT, dark: SAMPLE_DARK, image: '', emblemLight: '', emblemDark: '',
  shuffleLight: '', shuffleDark: ''
};

// Every card page shares one module scope: its LocalStorage needs its own name.
const memoryStorage = new LocalStorage();

@Entry(memoryStorage)
@Component
struct MemoryCard {
  @LocalStorageProp('layout') layout: string = 'anchor';
  @LocalStorageProp('items') items: MemoryItem[] = [];
  @LocalStorageProp('hasItems') hasItems: boolean = false;
  @LocalStorageProp('memory') memory: Memory = NO_MEMORY;
  @LocalStorageProp('timeline') timeline: TimelineItem[] = [];
  @LocalStorageProp('sample') sample: boolean = false;

  /** The memory shown: the day's, or the preview's sample. */
  private shown(): Memory {
    return this.sample && !this.hasItems ? SAMPLE_MEMORY : this.memory;
  }

  /** 换一张: this card's next memory (EntryFormAbility.onFormEvent), Yoin not woken; other cards keep theirs. */
  private shuffle(): void {
    if (this.sample) {
      return;
    }
    postCardAction(this, { action: 'message', params: { 'op': 'shuffle' } });
  }

  /** A timeline cover: that memory (its place in the daily order), for today, on this card. */
  private show(index: number): void {
    postCardAction(this, { action: 'message', params: { 'op': 'show', 'index': index } });
  }

  private openMemory(): void {
    if (this.sample) {
      this.openApp();
      return;
    }
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'memory', 'id': this.memory.session }
    });
  }

  private openApp(): void {
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'app' }
    });
  }

  /**
   * 2*2 (kept as it shipped, the ScoreEmblem in place of the Cookie12 badge; Android MemoryAnchorLayout on a 184
   * grid): the cover 120 at the bottom-left, the emblem 110 at the top-right biting its corner; on a Spotify cover
   * both smaller and apart (cover 112, emblem 68: nothing is drawn over Spotify artwork). Inset from the corner.
   */
  @Builder
  Anchor() {
    Column() {
      Stack({ alignContent: Alignment.TopStart }) {
        Stack() {
          this.Image2(this.shown().image, 4)
        }
        .width(this.shown().spotify ? '60.87%' : '65.22%')
        .aspectRatio(1)
        .position({ x: 0, y: this.shown().spotify ? '39.13%' : '34.78%' })

        Stack() {
          this.EmblemThemed(this.shown().emblemLight, this.shown().emblemDark)
        }
        .width(this.shown().spotify ? '36.96%' : '59.78%')
        .aspectRatio(1)
        .position({ x: this.shown().spotify ? '63.04%' : '40.22%', y: 0 })
      }
      .width('88%')
      .aspectRatio(1)
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .onClick(() => this.openMemory())
  }

  @Builder
  Image2(image: string, radius: number) {
    if (image.length > 0) {
      Image('memory://' + image)
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .borderRadius(radius)
    } else {
      Column().width('100%').height('100%').borderRadius(radius).backgroundColor($r('app.color.card_placeholder'))
    }
  }

  /** The ScoreEmblem as Dart drew it for the theme (light or dark layer); the score on a disc before it was drawn. */
  @Builder
  Emblem(image: string) {
    if (image.length > 0) {
      Image('memory://' + image).width('100%').height('100%').objectFit(ImageFit.Contain)
    } else if (this.shown().score.length > 0) {
      Stack() {
        Text(this.shown().score)
          .fontSize(15)
          .fontWeight(FontWeight.Bold)
          .fontColor($r('app.color.card_badge_ink'))
          .maxLines(1)
      }
      .width('100%')
      .height('100%')
      .borderRadius(1000)
      .backgroundColor($r('app.color.card_backdrop_1'))
    }
  }

  /** Both themes' emblems, one shown (the 2*2 draws no background layer of its own). */
  @Builder
  EmblemThemed(light: string, dark: string) {
    Stack() {
      Stack() {
        this.Emblem(light)
      }
      .width('100%')
      .height('100%')
      .opacity($r('app.float.card_light_only'))

      Stack() {
        this.Emblem(dark)
      }
      .width('100%')
      .height('100%')
      .opacity($r('app.float.card_dark_only'))
    }
    .width('100%')
    .height('100%')
  }

  /** The memory's title (yours, else Yoin's, else the album); the preview's sample words. */
  @Builder
  Title(tone: MemoryTone, size: number, lines: number) {
    if (this.sample && !this.hasItems) {
      Text($r('app.string.card_preview_memory_title'))
        .fontSize(size)
        .fontWeight(FontWeight.Medium)
        .fontColor(tone.ink)
        .maxLines(lines)
        .margin({ top: 2 })
    } else {
      Text(this.shown().title.length > 0 ? this.shown().title : this.shown().album)
        .fontSize(size)
        .fontWeight(FontWeight.Medium)
        .fontColor(tone.ink)
        .maxLines(lines)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .margin({ top: 2 })
    }
  }

  @Builder
  AlbumLine(tone: MemoryTone, lines: number) {
    if (this.sample && !this.hasItems) {
      Text($r('app.string.card_preview_album'))
        .fontSize(12)
        .fontColor(tone.sub)
        .maxLines(1)
        .margin({ top: 2 })
    } else {
      Text(this.shown().artist.length > 0 ? `${this.shown().album} · ${this.shown().artist}` : this.shown().album)
        .fontSize(12)
        .fontColor(tone.sub)
        .maxLines(lines)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .margin({ top: 2 })
    }
  }

  /** 换一张: a round key in the album's chip colour. */
  @Builder
  ShuffleKey(tone: MemoryTone, glyph: string, size: number) {
    Stack() {
      if (glyph.length > 0) {
        Image('memory://' + glyph).width('52%').height('52%')
      }
    }
    .width(size)
    .height(size)
    .borderRadius(size / 2)
    .backgroundColor(tone.chip)
    .onClick(() => this.shuffle())
  }

  /** The cover with the emblem on its corner (beside it for Spotify artwork: nothing is drawn over it). */
  @Builder
  CoverWithEmblem(emblem: string, cover: number, badge: number) {
    Stack({ alignContent: Alignment.TopStart }) {
      Stack() {
        this.Image2(this.shown().image, 4)
      }
      .width(cover)
      .height(cover)

      if (!this.shown().spotify) {
        Stack() {
          this.Emblem(emblem)
        }
        .width(badge)
        .height(badge)
        .position({ x: cover - badge * 0.72, y: cover - badge * 0.72 })
      }
    }
    .width(cover + (this.shown().spotify ? 0 : badge * 0.28))
    .height(cover)
    .onClick(() => this.openMemory())
  }

  /** 2*4, one theme: the cover and the words; the excerpt sits level with the cover's foot. */
  @Builder
  SingleLayer(tone: MemoryTone, emblem: string, glyph: string) {
    Row() {
      this.CoverWithEmblem(emblem, 132, 44)

      Column() {
        Row() {
          Text(this.shown().lastHeard.length > 0 ? $r('app.string.card_memory_heard', this.shown().lastHeard) : '')
            .fontSize(12)
            .fontColor(tone.sub)
            .maxLines(1)
            .layoutWeight(1)
          if (this.shown().spotify) {
            Stack() {
              this.Emblem(emblem)
            }
            .width(30)
            .height(30)
            .margin({ right: 6 })
          }
          this.ShuffleKey(tone, glyph, 30)
        }
        .width('100%')

        this.Title(tone, 17, 2)
        this.AlbumLine(tone, 1)

        Blank()

        // Its last line sits on the cover's foot (owner: 「和专辑下面对齐」); whole sentences that fit, no ellipsis.
        if (this.shown().excerpt.length > 0) {
          Text(this.shown().excerpt)
            .fontSize(13)
            .fontColor(tone.ink)
        }
      }
      .layoutWeight(1)
      .height(132)
      .alignItems(HorizontalAlign.Start)
      .margin({ left: 14 })
      .onClick(() => this.openMemory())
    }
    .width('100%')
    .height('100%')
    .padding(12)
    .backgroundColor(tone.bg)
  }

  /** 4*4, one theme: the memory, its excerpt, then the others on a time line to pick from. */
  @Builder
  TimelineLayer(tone: MemoryTone, emblem: string, glyph: string) {
    Column() {
      Row() {
        this.CoverWithEmblem(emblem, 150, 54)

        Column() {
          Row() {
            Blank()
            this.ShuffleKey(tone, glyph, 32)
          }
          .width('100%')

          Text(this.shown().lastHeard.length > 0 ? $r('app.string.card_memory_heard', this.shown().lastHeard) : '')
            .fontSize(12)
            .fontColor(tone.sub)
            .maxLines(1)
          this.Title(tone, 17, 3)
          this.AlbumLine(tone, 2)
          if (this.shown().spotify) {
            Stack() {
              this.Emblem(emblem)
            }
            .width(40)
            .height(40)
            .margin({ top: 6 })
          }
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        .margin({ left: 14 })
        .onClick(() => this.openMemory())
      }
      .width('100%')
      .alignItems(VerticalAlign.Top)

      // Whole sentences that fit this size (Dart memoryExcerptFor), never cut, never an ellipsis.
      if (this.shown().excerpt.length > 0) {
        Text(this.shown().excerpt)
          .fontSize(14)
          .fontColor(tone.ink)
          .width('100%')
          .margin({ top: 14 })
      }

      Blank()

      Row() {
        ForEach(this.timeline, (t: TimelineItem) => {
          Column() {
            Stack() {
              this.Image2(t.image, 4)
            }
            .width(38)
            .height(38)

            Text(t.lastHeard)
              .fontSize(10)
              .fontColor(tone.sub)
              .width(46)
              .maxLines(2)
              .textAlign(TextAlign.Center)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
              .margin({ top: 4 })
          }
          .width(46)
          .opacity(t.current ? 1 : 0.5)
          .onClick(() => this.show(t.index))
        }, (t: TimelineItem) => `${t.index}|${t.image}|${t.current}`)
      }
      .width('100%')
      .justifyContent(this.timeline.length > 3 ? FlexAlign.SpaceBetween : FlexAlign.Start)
    }
    .width('100%')
    .height('100%')
    .padding(16)
    .backgroundColor(tone.bg)
  }

  /** Both themes, one shown (the theme's resource opacity); taps land on identical keys either way. */
  @Builder
  Themed(single: boolean) {
    Stack() {
      Stack() {
        if (single) {
          this.SingleLayer(this.shown().light, this.shown().emblemLight, this.shown().shuffleLight)
        } else {
          this.TimelineLayer(this.shown().light, this.shown().emblemLight, this.shown().shuffleLight)
        }
      }
      .opacity($r('app.float.card_light_only'))

      Stack() {
        if (single) {
          this.SingleLayer(this.shown().dark, this.shown().emblemDark, this.shown().shuffleDark)
        } else {
          this.TimelineLayer(this.shown().dark, this.shown().emblemDark, this.shown().shuffleDark)
        }
      }
      .opacity($r('app.float.card_dark_only'))
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  Empty() {
    Column() {
      Text($r('app.string.card_memory_empty'))
        .fontSize(14)
        .fontColor($r('app.color.card_on_surface_variant'))
        .textAlign(TextAlign.Center)
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .padding(16)
    .borderRadius(32)
    .backgroundColor($r('app.color.card_surface'))
    .onClick(() => this.openApp())
  }

  build() {
    Stack() {
      if ((!this.hasItems || this.items.length === 0) && !this.sample) {
        this.Empty()
      } else if (this.layout === 'single') {
        this.Themed(true)
      } else if (this.layout === 'timeline') {
        this.Themed(false)
      } else {
        this.Anchor()
      }
    }
    .width('100%')
    .height('100%')
  }
}
