// The Memories service card (Android widget/MemoryWidget.kt; the 11-23 redesign with the owner's 11-29 rules).
// Data comes from the app (CardStore memoryBinding): layout = anchor (2*2) | single (2*4) | timeline (4*4).
// One memory a day (CardStore.memoryIndex, moved on by 换一张 — the card's own `message`, no app needed) in
// the album's own colour, one solid background: its title, the ScoreEmblem (drawn by Dart, one per theme;
// never over Spotify artwork), how long ago; the 2*4 sets the excerpt level with the cover's foot, the 4*4
// adds the others to pick from. The 2*2 keeps today's composition (owner: 「暂时还是按照现在的吧」), on the
// day's memory. The 1*2 is gone. Colours come as light and dark pairs: both layers are drawn and the theme's
// resource opacity (card_light_only / card_dark_only) shows one.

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
  spotify: boolean;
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
  session: '', album: '', artist: '', score: '', lastHeard: '', title: '', excerpt: '', spotify: false,
  light: NO_TONE, dark: NO_TONE, image: '', emblemLight: '', emblemDark: '', shuffleLight: '', shuffleDark: ''
};

// MaterialShapes.Cookie12Sided fitted into a 100 x 100 box (Android cookieBadge), generated from lib/ui/shapes
// (the graphics-shapes port): the 2*2's badge, kept as it was.
const COOKIE = 'M50.00 0.52 C52.56 0.52 55.12 1.55 57.00 3.61 C59.49 6.34 63.35 7.38 66.88 6.25 ' +
  'C72.19 4.56 77.81 7.81 79.00 13.25 C79.79 16.87 82.62 19.69 86.23 20.48 ' +
  'C91.68 21.67 94.92 27.29 93.23 32.61 C92.11 36.13 93.14 39.99 95.88 42.48 ' +
  'C100.00 46.24 100.00 52.73 95.88 56.49 C93.14 58.98 92.11 62.83 93.23 66.36 ' +
  'C94.92 71.67 91.68 77.29 86.23 78.49 C82.62 79.28 79.79 82.10 79.00 85.71 ' +
  'C77.81 91.16 72.19 94.41 66.88 92.72 C63.35 91.59 59.49 92.63 57.00 95.36 ' +
  'C53.24 99.48 46.76 99.48 43.00 95.36 C40.51 92.63 36.65 91.59 33.12 92.72 ' +
  'C27.81 94.41 22.19 91.16 21.00 85.71 C20.21 82.10 17.38 79.28 13.77 78.49 ' +
  'C8.32 77.29 5.08 71.67 6.77 66.36 C7.89 62.83 6.86 58.98 4.12 56.49 ' +
  'C0.00 52.73 0.00 46.24 4.12 42.48 C6.86 39.99 7.89 36.13 6.77 32.61 ' +
  'C5.08 27.29 8.32 21.67 13.77 20.48 C17.38 19.69 20.21 16.87 21.00 13.25 ' +
  'C22.19 7.81 27.81 4.56 33.12 6.25 C36.65 7.38 40.51 6.34 43.00 3.61 ' +
  'C44.88 1.55 47.44 0.52 50.00 0.52 Z';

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

  /** 换一张: the next memory on every Memories card (EntryFormAbility.onFormEvent), Yoin not woken. */
  private shuffle(): void {
    postCardAction(this, { action: 'message', params: { 'op': 'shuffle' } });
  }

  /** A timeline cover: that memory, for today. */
  private show(index: number): void {
    postCardAction(this, { action: 'message', params: { 'op': 'show', 'index': index } });
  }

  private openMemory(): void {
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'memory', 'id': this.memory.session }
    });
  }

  private open(item: MemoryItem): void {
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { 'yoinCard': 'memory', 'id': item.session }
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
  Cover(item: MemoryItem) {
    if (item.image.length > 0) {
      Image('memory://' + item.image)
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .borderRadius(4)
    } else {
      Column()
        .width('100%')
        .height('100%')
        .borderRadius(4)
        .backgroundColor($r('app.color.card_placeholder'))
    }
  }

  @Builder
  ShapeFill(commands: string, fill: ResourceColor) {
    Shape() {
      Path()
        .width('100px')
        .height('100px')
        .commands(commands)
        .fill(fill)
        .stroke(Color.Transparent)
        .strokeWidth(0)
    }
    .viewPort({ x: 0, y: 0, width: '100px', height: '100px' })
    .width('100%')
    .height('100%')
  }

  /** 2*2: a big cover bottom-left, the Cookie12 score badge top-right biting its corner. */
  @Builder
  Anchor(item: MemoryItem) {
    Stack({ alignContent: Alignment.TopStart }) {
      Stack() {
        this.Cover(item)
      }
      .width('65%')
      .height('65%')
      .position({ x: '4%', y: '31%' })

      Stack() {
        this.ShapeFill(COOKIE, $r('app.color.card_backdrop_1'))
        Column() {
          if (item.score.length > 0) {
            Text(item.score)
              .fontSize(30)
              .fontWeight(FontWeight.Bold)
              .fontColor($r('app.color.card_badge_ink'))
              .maxLines(1)
            if (item.lastHeard.length > 0) {
              Text(item.lastHeard)
                .fontSize(10)
                .fontWeight(FontWeight.Medium)
                .fontColor($r('app.color.card_badge_ink'))
                .maxLines(1)
            }
          } else {
            Text(item.lastHeard.length > 0 ? item.lastHeard : item.album)
              .fontSize(13)
              .fontWeight(FontWeight.Bold)
              .fontColor($r('app.color.card_badge_ink'))
              .textAlign(TextAlign.Center)
              .maxLines(3)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
          }
        }
        .width('70%')
        .justifyContent(FlexAlign.Center)
      }
      .width('60%')
      .height('60%')
      .position({ x: '38%', y: '2%' })
    }
    .width('100%')
    .height('100%')
    .onClick(() => this.open(item))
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

  /** The ScoreEmblem as Dart drew it for the theme (light or dark layer). */
  @Builder
  Emblem(image: string) {
    if (image.length > 0) {
      Image('memory://' + image).width('100%').height('100%').objectFit(ImageFit.Contain)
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
        this.Image2(this.memory.image, 4)
      }
      .width(cover)
      .height(cover)

      if (!this.memory.spotify) {
        Stack() {
          this.Emblem(emblem)
        }
        .width(badge)
        .height(badge)
        .position({ x: cover - badge * 0.72, y: cover - badge * 0.72 })
      }
    }
    .width(cover + (this.memory.spotify ? 0 : badge * 0.28))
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
          Text(this.memory.lastHeard.length > 0 ? $r('app.string.card_memory_heard', this.memory.lastHeard) : '')
            .fontSize(12)
            .fontColor(tone.sub)
            .maxLines(1)
            .layoutWeight(1)
          if (this.memory.spotify) {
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

        Text(this.memory.title.length > 0 ? this.memory.title : this.memory.album)
          .fontSize(17)
          .fontWeight(FontWeight.Medium)
          .fontColor(tone.ink)
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .margin({ top: 2 })
        Text(this.memory.artist.length > 0 ? `${this.memory.album} · ${this.memory.artist}` : this.memory.album)
          .fontSize(12)
          .fontColor(tone.sub)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .margin({ top: 2 })

        Blank()

        if (this.memory.excerpt.length > 0) {
          Text(this.memory.excerpt)
            .fontSize(13)
            .fontColor(tone.ink)
            .maxLines(2)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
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

          Text(this.memory.lastHeard.length > 0 ? $r('app.string.card_memory_heard', this.memory.lastHeard) : '')
            .fontSize(12)
            .fontColor(tone.sub)
            .maxLines(1)
          Text(this.memory.title.length > 0 ? this.memory.title : this.memory.album)
            .fontSize(17)
            .fontWeight(FontWeight.Medium)
            .fontColor(tone.ink)
            .maxLines(3)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .margin({ top: 2 })
          Text(this.memory.artist.length > 0 ? `${this.memory.album} · ${this.memory.artist}` : this.memory.album)
            .fontSize(12)
            .fontColor(tone.sub)
            .maxLines(2)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .margin({ top: 2 })
          if (this.memory.spotify) {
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

      if (this.memory.excerpt.length > 0) {
        Text(this.memory.excerpt)
          .fontSize(14)
          .fontColor(tone.ink)
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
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
          this.SingleLayer(this.memory.light, this.memory.emblemLight, this.memory.shuffleLight)
        } else {
          this.TimelineLayer(this.memory.light, this.memory.emblemLight, this.memory.shuffleLight)
        }
      }
      .opacity($r('app.float.card_light_only'))

      Stack() {
        if (single) {
          this.SingleLayer(this.memory.dark, this.memory.emblemDark, this.memory.shuffleDark)
        } else {
          this.TimelineLayer(this.memory.dark, this.memory.emblemDark, this.memory.shuffleDark)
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
      if (!this.hasItems || this.items.length === 0) {
        this.Empty()
      } else if (this.layout === 'single') {
        this.Themed(true)
      } else if (this.layout === 'timeline') {
        this.Themed(false)
      } else {
        this.Anchor(this.items[0])
      }
    }
    .width('100%')
    .height('100%')
  }
}
