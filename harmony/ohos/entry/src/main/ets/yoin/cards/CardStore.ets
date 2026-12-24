import { common } from '@kit.AbilityKit';
import { fileIo } from '@kit.CoreFileKit';
import { formBindingData, formInfo, formProvider } from '@kit.FormKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { BusinessError } from '@kit.BasicServicesKit';

const DOMAIN = 0x5901;
const TAG = 'YoinCards';
const DAY_MS = 24 * 60 * 60 * 1000;

/** One recent item as the Continue playing card reads it (image = its formImages key, '' for none). */
export interface PlayCardEntry {
  entity: string;
  id: string;
  title: string;
  subtitle: string;
  image: string;
  /** A playlist's letter cover for when there is no image (Dart monogramOf): its letter ('' = none)… */
  letter: string;
  /** …and which container it sits on (LetterCoverTokens.tone); -1 = no letter cover (an album). */
  tone: number;
}

/**
 * What the Continue playing card leads with (Dart PlayCardHero): `resume` (where the listener stopped: the
 * song, 从「from」继续播放), `playing` or `paused` (the song, with pause / play and next).
 */
export interface PlayCardHero {
  state: string;
  title: string;
  subtitle: string;
  from: string;
  entity: string;
  id: string;
  canSkip: boolean;
  /** The album / playlist cover. */
  image: string;
  /** The song's album cover: the 1×2 shows albums only. */
  albumImage: string;
}

/** The key glyphs, by theme (Dart renders Yoin Symbols: the card can't load the symbol font). */
export interface PlayCardGlyphs {
  playLight: string;
  playDark: string;
  pauseLight: string;
  pauseDark: string;
  nextLight: string;
  nextDark: string;
  /** The letter cover's symbol when a playlist's name has no letter. */
  playlistLight: string;
  playlistDark: string;
}

/** What Dart published, as kept on disk (cards/play.json). */
interface PlaySaved {
  rev: number;
  items: PlayCardEntry[];
  hero: PlayCardHero | null;
  glyphs: PlayCardGlyphs;
}

/** The incoming item from Dart (yoin/cards publishPlay). */
export interface PlayPublishItem {
  entity: string;
  id: string;
  title: string;
  subtitle: string;
  cover: Uint8Array | null;
  letter: string;
  tone: number;
}

/** The incoming hero from Dart. */
export interface PlayPublishHero {
  state: string;
  title: string;
  subtitle: string;
  from: string;
  entity: string;
  id: string;
  canSkip: boolean;
  cover: Uint8Array | null;
  albumCover: Uint8Array | null;
}

/** One memory's colours for one theme (#AARRGGBB). */
export interface MemoryTone {
  bg: string;
  ink: string;
  sub: string;
  chip: string;
  chipInk: string;
}

/** One memory as the Memories card reads it (images = formImages keys, '' for none). */
export interface MemoryCardEntry {
  session: string;
  album: string;
  artist: string;
  score: string;
  /** When it was last heard (epoch ms; 0 = never in Yoin), worded into [lastHeard] at each binding. */
  lastPlayedAt?: number;
  /** "3 Days Ago"; '' = never. As saved: '' (older saves: the words of the day they were published). */
  lastHeard: string;
  title: string;
  /** The 4×4's excerpt (whole sentences that fit; '' for none) and the 2×4's narrower one. */
  excerpt: string;
  excerptSingle: string;
  spotify: boolean;
  /** Its place among the most recently heard (0 = newest) on the 4×4 timeline; -1 when not on it. */
  heardRank: number;
  light: MemoryTone;
  dark: MemoryTone;
  image: string;
  emblemLight: string;
  emblemDark: string;
  shuffleLight: string;
  shuffleDark: string;
}

interface MemorySaved {
  rev: number;
  items: MemoryCardEntry[];
}

/** The incoming memory from Dart (yoin/cards publishMemory). */
export interface MemoryPublishItem {
  session: string;
  album: string;
  artist: string;
  score: string;
  lastPlayedAt: number;
  title: string;
  excerpt: string;
  excerptSingle: string;
  spotify: boolean;
  heardRank: number;
  light: MemoryTone;
  dark: MemoryTone;
  cover: Uint8Array | null;
  emblemLight: Uint8Array | null;
  emblemDark: Uint8Array | null;
  shuffleLight: Uint8Array | null;
  shuffleDark: Uint8Array | null;
}

/** One cover on the 4×4 Memories card's timeline ([index] = its place in the daily order). */
export interface MemoryTimelineEntry {
  index: number;
  image: string;
  lastHeard: string;
  current: boolean;
}

/** Each placed Memories card's own Shuffle offset (Android keeps it per widget in Glance state). */
interface MemoryOffsets {
  offsets: Record<string, number>;
}

/** form_config.json names. */
export const PLAY_FORM = 'play';
export const MEMORY_FORM = 'memory';

/** How many memories the 4×4 card's timeline holds. */
const TIMELINE_LIMIT = 6;

const NEUTRAL_LIGHT: MemoryTone = { bg: '#FFF4EAFF', ink: '#FF392B53', sub: '#AD392B53', chip: '#FFEADDFF', chipInk: '#FF2A1F3D' };
const NEUTRAL_DARK: MemoryTone = { bg: '#FF1D162B', ink: '#FFEDE0FF', sub: '#ADEDE0FF', chip: '#FF2A213D', chipInk: '#FFEDE0FF' };

/**
 * Memories card layout for a form dimension: anchor (2×2, kept as it was), single (2×4: one memory, the
 * excerpt level with the cover's foot) and timeline (4×4: the memory and the others to pick from). The 1×2
 * is gone (owner, 11-29); a card placed before maps to the anchor.
 */
export function memoryLayoutFor(dimension: number): string {
  switch (dimension) {
    case formInfo.FormDimension.Dimension_2_4:
      return 'single';
    case formInfo.FormDimension.Dimension_4_4:
      return 'timeline';
    default:
      return 'anchor';
  }
}

/** Continue playing layout for a form dimension: strip (1×2), square (2×2), wide (2×4), large (4×4). */
export function layoutFor(dimension: number): string {
  switch (dimension) {
    case formInfo.FormDimension.Dimension_1_2:
      return 'strip';
    case formInfo.FormDimension.Dimension_2_4:
      return 'wide';
    case formInfo.FormDimension.Dimension_4_4:
      return 'large';
    default:
      return 'square';
  }
}

/** Local days since 1970 (the Memories card changes at local midnight). */
export function localDay(nowMs: number): number {
  const offsetMs = new Date(nowMs).getTimezoneOffset() * 60000;
  return Math.floor((nowMs - offsetMs) / 86400000);
}

/**
 * Which memory shows on [day] after this card's [offset] Shuffles: `order[floorMod(day + offset, count)]` over the
 * published fixed daily order (Dart memoryDailyOrder; Android MemoryWidgetPick.index, iOS WidgetMemoryPick).
 */
export function memoryIndex(count: number, day: number, offset: number): number {
  if (count <= 0) {
    return 0;
  }
  return ((day + offset) % count + count) % count;
}

/**
 * How long ago [m] was heard, today (Android WidgetData.lastHeardText): the saved time, worded as the card is drawn, so
 * the midnight update moves it on while Yoin stays closed. '' when it was never played in Yoin.
 */
function lastHeardWords(ctx: common.Context, m: MemoryCardEntry): string {
  const at = m.lastPlayedAt;
  if (typeof at !== 'number') {
    return m.lastHeard ?? '';
  }
  if (at <= 0) {
    return '';
  }
  const days = Math.floor(Math.max(0, Date.now() - at) / DAY_MS);
  try {
    const words = ctx.resourceManager;
    if (days < 1) {
      return words.getStringByNameSync('card_heard_today');
    }
    if (days < 31) {
      return words.getIntPluralStringByNameSync('card_heard_days', days, days);
    }
    if (days < 365) {
      const months = Math.max(1, Math.floor(days / 30));
      return words.getIntPluralStringByNameSync('card_heard_months', months, months);
    }
    const years = Math.floor(days / 365);
    return words.getIntPluralStringByNameSync('card_heard_years', years, years);
  } catch (e) {
    hilog.warn(DOMAIN, TAG, 'last heard not worded: %{public}d', (e as BusinessError).code);
    return '';
  }
}

/**
 * The cards' data, shared by the app process (CardsPlugin, which writes it) and the form extension
 * (EntryFormAbility, which reads it on add, at midnight and on Shuffle). Kept as JSON + image files under
 * filesDir/cards so both processes see the same thing (Preferences caches per process). Only display data
 * lives here: titles, MediaId strings, colours and image bytes — never a URL or a credential.
 */
export class CardStore {
  private static dir(ctx: common.Context): string {
    return `${ctx.filesDir}/cards`;
  }

  private static ensureDir(ctx: common.Context): string {
    const dir = CardStore.dir(ctx);
    if (!fileIo.accessSync(dir)) {
      fileIo.mkdirSync(dir);
    }
    return dir;
  }

  private static readJson(path: string): Object | null {
    try {
      if (!fileIo.accessSync(path)) {
        return null;
      }
      return JSON.parse(fileIo.readTextSync(path)) as Object;
    } catch (e) {
      return null;
    }
  }

  /** Write-then-rename, so the other process never reads half a file. */
  private static writeJson(path: string, value: Object): void {
    const tmp = `${path}.tmp`;
    const file = fileIo.openSync(tmp, fileIo.OpenMode.CREATE | fileIo.OpenMode.TRUNC | fileIo.OpenMode.WRITE_ONLY);
    try {
      fileIo.writeSync(file.fd, JSON.stringify(value));
    } finally {
      fileIo.closeSync(file);
    }
    fileIo.renameSync(tmp, path);
  }

  private static writeBytes(path: string, bytes: Uint8Array): void {
    const file = fileIo.openSync(path, fileIo.OpenMode.CREATE | fileIo.OpenMode.TRUNC | fileIo.OpenMode.WRITE_ONLY);
    try {
      fileIo.writeSync(file.fd, bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
    } finally {
      fileIo.closeSync(file);
    }
  }

  /** Writes [bytes] as image [name] (rev-stamped by the caller); '' when there are none. */
  private static image(dir: string, name: string, bytes: Uint8Array | null): string {
    if (bytes === null || bytes.byteLength === 0) {
      return '';
    }
    CardStore.writeBytes(`${dir}/${name}.img`, bytes);
    return name;
  }

  /** Deletes the images [old] named that [keep] doesn't. */
  private static removeStale(dir: string, old: string[], keep: string[]): void {
    const kept = new Set<string>(keep);
    old.filter((name: string) => name.length > 0 && !kept.has(name)).forEach((name: string) => {
      try {
        fileIo.unlinkSync(`${dir}/${name}.img`);
      } catch (e) {
        // already gone
      }
    });
  }

  // ---- Continue playing ----------------------------------------------------------------------------

  private static playImages(saved: PlaySaved): string[] {
    const g = saved.glyphs;
    const names = [g.playLight, g.playDark, g.pauseLight, g.pauseDark, g.nextLight, g.nextDark,
      g.playlistLight ?? '', g.playlistDark ?? ''];
    saved.items.forEach((e: PlayCardEntry) => names.push(e.image));
    if (saved.hero !== null) {
      names.push(saved.hero.image, saved.hero.albumImage);
    }
    return names;
  }

  /**
   * Replaces the Continue playing card's content. Image names carry the revision: the card caches images by
   * name, so a new cover needs a new name.
   */
  static savePlay(ctx: common.Context, items: PlayPublishItem[], hero: PlayPublishHero | null,
    glyphs: Map<string, Uint8Array>): void {
    const dir = CardStore.ensureDir(ctx);
    const rev = Date.now();
    const old = CardStore.readJson(`${dir}/play.json`) as PlaySaved | null;
    const entries: PlayCardEntry[] = [];
    items.forEach((item: PlayPublishItem, i: number) => {
      entries.push({
        entity: item.entity, id: item.id, title: item.title, subtitle: item.subtitle,
        image: CardStore.image(dir, `cover_${rev}_${i}`, item.cover), letter: item.letter, tone: item.tone
      });
    });
    let savedHero: PlayCardHero | null = null;
    if (hero !== null) {
      const image = CardStore.image(dir, `hero_${rev}`, hero.cover);
      const albumImage = hero.albumCover === hero.cover ? image : CardStore.image(dir, `heroAlbum_${rev}`, hero.albumCover);
      savedHero = {
        state: hero.state, title: hero.title, subtitle: hero.subtitle, from: hero.from, entity: hero.entity,
        id: hero.id, canSkip: hero.canSkip, image: image, albumImage: albumImage
      };
    }
    const glyph = (key: string): string => CardStore.image(dir, `${key}_${rev}`, glyphs.get(key) ?? null);
    const saved: PlaySaved = {
      rev: rev,
      items: entries,
      hero: savedHero,
      glyphs: {
        playLight: glyph('playLight'), playDark: glyph('playDark'), pauseLight: glyph('pauseLight'),
        pauseDark: glyph('pauseDark'), nextLight: glyph('nextLight'), nextDark: glyph('nextDark'),
        playlistLight: glyph('playlistLight'), playlistDark: glyph('playlistDark')
      }
    };
    CardStore.writeJson(`${dir}/play.json`, saved);
    if (old !== null && old.glyphs !== undefined) {
      CardStore.removeStale(dir, CardStore.playImages(old), CardStore.playImages(saved));
    }
    hilog.info(DOMAIN, TAG, 'play card saved: %{public}d items, hero %{public}s', entries.length,
      savedHero?.state ?? 'none');
  }

  // ---- Memories ------------------------------------------------------------------------------------

  private static memoryImages(saved: MemorySaved): string[] {
    const names: string[] = [];
    saved.items.forEach((e: MemoryCardEntry) => {
      names.push(e.image, e.emblemLight, e.emblemDark, e.shuffleLight, e.shuffleDark);
    });
    return names;
  }

  /** Replaces the Memories card's content (image names carry the revision, as for Continue playing). */
  static saveMemory(ctx: common.Context, items: MemoryPublishItem[]): void {
    const dir = CardStore.ensureDir(ctx);
    const rev = Date.now();
    const old = CardStore.readJson(`${dir}/memory.json`) as MemorySaved | null;
    const entries: MemoryCardEntry[] = [];
    items.forEach((item: MemoryPublishItem, i: number) => {
      entries.push({
        session: item.session,
        album: item.album,
        artist: item.artist,
        score: item.score,
        lastPlayedAt: item.lastPlayedAt,
        lastHeard: '',
        title: item.title,
        excerpt: item.excerpt,
        excerptSingle: item.excerptSingle,
        spotify: item.spotify,
        heardRank: item.heardRank,
        light: item.light,
        dark: item.dark,
        image: CardStore.image(dir, `memory_${rev}_${i}`, item.cover),
        emblemLight: CardStore.image(dir, `emblemL_${rev}_${i}`, item.emblemLight),
        emblemDark: CardStore.image(dir, `emblemD_${rev}_${i}`, item.emblemDark),
        shuffleLight: CardStore.image(dir, `shuffleL_${rev}_${i}`, item.shuffleLight),
        shuffleDark: CardStore.image(dir, `shuffleD_${rev}_${i}`, item.shuffleDark),
      });
    });
    const saved: MemorySaved = { rev: rev, items: entries };
    CardStore.writeJson(`${dir}/memory.json`, saved);
    if (old !== null) {
      CardStore.removeStale(dir, CardStore.memoryImages(old), CardStore.memoryImages(saved));
    }
    hilog.info(DOMAIN, TAG, 'memory card saved: %{public}d items', entries.length);
  }

  /** Every Memories card's Shuffle offset (cards/memory_offsets.json): formId → offset. */
  private static memoryOffsets(ctx: common.Context): Record<string, number> {
    const saved = CardStore.readJson(`${CardStore.dir(ctx)}/memory_offsets.json`) as MemoryOffsets | null;
    return saved === null || saved.offsets === undefined ? {} : saved.offsets;
  }

  /** This card's Shuffle offset (0 for a card never shuffled). */
  static memoryOffset(ctx: common.Context, formId: string): number {
    const offset = CardStore.memoryOffsets(ctx)[formId];
    return typeof offset === 'number' ? offset : 0;
  }

  private static setMemoryOffset(ctx: common.Context, formId: string, offset: number | null): void {
    const dir = CardStore.ensureDir(ctx);
    const offsets = CardStore.memoryOffsets(ctx);
    const kept: Record<string, number> = {};
    Object.keys(offsets).filter((id: string) => id !== formId).forEach((id: string) => {
      kept[id] = offsets[id];
    });
    if (offset !== null) {
      kept[formId] = offset;
    }
    const value: MemoryOffsets = { offsets: kept };
    CardStore.writeJson(`${dir}/memory_offsets.json`, value);
  }

  /** 换一张 (Shuffle) on one card: its next memory (Android MemoryWidgetPick.shuffled); other cards keep theirs. */
  static shuffleMemory(ctx: common.Context, formId: string): void {
    CardStore.setMemoryOffset(ctx, formId, CardStore.memoryOffset(ctx, formId) + 1);
  }

  /** A cover on one 4×4 card's timeline: the memory at [orderIndex], for today (Android offsetFor). */
  static showMemory(ctx: common.Context, formId: string, orderIndex: number): void {
    const saved = CardStore.readJson(`${CardStore.dir(ctx)}/memory.json`) as MemorySaved | null;
    const count = saved === null ? 0 : saved.items.length;
    if (count === 0) {
      return;
    }
    const day = localDay(Date.now());
    CardStore.setMemoryOffset(ctx, formId, ((orderIndex - day) % count + count) % count);
  }

  /** The binding data for one Memories card, plus the fds it opened. */
  static memoryBinding(ctx: common.Context, layout: string, formId: string = '', preview: boolean = false): BindingWithFds {
    const dir = CardStore.dir(ctx);
    const saved = CardStore.readJson(`${dir}/memory.json`) as MemorySaved | null;
    const fds: number[] = [];
    const images: Record<string, number> = {};
    const open = (name: string | undefined): string => {
      if (name === undefined || name.length === 0) {
        return '';
      }
      if (images[name] !== undefined) {
        return name;
      }
      try {
        const file = fileIo.openSync(`${dir}/${name}.img`, fileIo.OpenMode.READ_ONLY);
        images[name] = file.fd;
        fds.push(file.fd);
        return name;
      } catch (e) {
        return '';
      }
    };
    const all: MemoryCardEntry[] = saved === null ? [] : saved.items;
    const index = memoryIndex(all.length, localDay(Date.now()), CardStore.memoryOffset(ctx, formId));
    const items: MemoryCardEntry[] = [];
    let memory: MemoryCardEntry | null = null;
    if (all.length > 0) {
      const m = all[index];
      memory = {
        session: m.session,
        album: m.album,
        artist: m.artist,
        score: m.score,
        lastHeard: lastHeardWords(ctx, m),
        title: m.title ?? '',
        // The size's own excerpt: whole sentences that fit it, chosen by Dart (never cut, never an ellipsis).
        excerpt: (layout === 'single' ? m.excerptSingle : m.excerpt) ?? '',
        excerptSingle: m.excerptSingle ?? '',
        spotify: m.spotify === true,
        heardRank: typeof m.heardRank === 'number' ? m.heardRank : -1,
        light: m.light ?? NEUTRAL_LIGHT,
        dark: m.dark ?? NEUTRAL_DARK,
        image: open(m.image),
        emblemLight: open(m.emblemLight),
        emblemDark: open(m.emblemDark),
        shuffleLight: open(m.shuffleLight),
        shuffleDark: open(m.shuffleDark),
      };
      items.push(memory);
    }
    const timeline: MemoryTimelineEntry[] = [];
    if (layout === 'timeline') {
      // The most recently heard, newest first; each tap shows that one (its place in the daily order).
      const ranked: number[] = [];
      all.forEach((m: MemoryCardEntry, i: number) => {
        if (typeof m.heardRank === 'number' && m.heardRank >= 0) {
          ranked.push(i);
        }
      });
      ranked.sort((a: number, b: number) => all[a].heardRank - all[b].heardRank);
      ranked.slice(0, TIMELINE_LIMIT).forEach((i: number) => {
        const m = all[i];
        timeline.push({ index: i, image: open(m.image), lastHeard: lastHeardWords(ctx, m), current: i === index });
      });
    }
    const data: Record<string, Object> = {
      'layout': layout,
      // The 2×2 keeps today's anchor, which reads items[0]: the day's memory.
      'items': items,
      'hasItems': items.length > 0,
      'timeline': timeline,
      // The picker's preview before Yoin wrote anything: a sample layout, never a blank or failed card.
      'sample': preview && items.length === 0,
      'formImages': images,
    };
    if (memory !== null) {
      data['memory'] = memory;
    }
    return { binding: formBindingData.createFormBindingData(data), fds: fds };
  }

  /**
   * The binding for card [formId] of form [name]; [preview] (the picker's temporary card) shows a sample layout
   * while there is no data yet (Android's static previewLayout), never the empty state.
   */
  static bindingFor(ctx: common.Context, name: string, dimension: number, formId: string = '',
    preview: boolean = false): BindingWithFds {
    return name === MEMORY_FORM ?
      CardStore.memoryBinding(ctx, memoryLayoutFor(dimension), formId, preview) :
      CardStore.binding(ctx, layoutFor(dimension), preview);
  }

  /**
   * The binding data for one Continue playing card, plus the fds it opened (formImages). The caller closes
   * them once the system has the data.
   */
  static binding(ctx: common.Context, layout: string, preview: boolean = false): BindingWithFds {
    const dir = CardStore.dir(ctx);
    const saved = CardStore.readJson(`${dir}/play.json`) as PlaySaved | null;
    const fds: number[] = [];
    const images: Record<string, number> = {};
    const open = (name: string | undefined): string => {
      if (name === undefined || name.length === 0) {
        return '';
      }
      if (images[name] !== undefined) {
        return name;
      }
      try {
        const file = fileIo.openSync(`${dir}/${name}.img`, fileIo.OpenMode.READ_ONLY);
        images[name] = file.fd;
        fds.push(file.fd);
        return name;
      } catch (e) {
        return '';
      }
    };
    const items: PlayCardEntry[] = [];
    // The recent strip and list only on the sizes that show them (fewer images to hand over).
    const recents = layout === 'wide' ? 5 : (layout === 'large' ? 4 : 0);
    let hero: PlayCardHero | null = null;
    let glyphs: PlayCardGlyphs | null = null;
    if (saved !== null && saved.glyphs !== undefined) {
      const h = saved.hero;
      if (h !== null && h !== undefined) {
        hero = {
          state: h.state, title: h.title, subtitle: h.subtitle, from: h.from, entity: h.entity, id: h.id,
          canSkip: h.canSkip, image: layout === 'strip' ? '' : open(h.image), albumImage: open(h.albumImage)
        };
      }
      saved.items.filter((item: PlayCardEntry) => hero === null || item.id !== hero.id).slice(0, recents)
        .forEach((item: PlayCardEntry) => {
          // play.json written before letter covers has neither letter nor tone.
          items.push({
            entity: item.entity, id: item.id, title: item.title, subtitle: item.subtitle, image: open(item.image),
            letter: item.letter ?? '', tone: item.tone ?? -1
          });
        });
      const g = saved.glyphs;
      glyphs = {
        playLight: open(g.playLight), playDark: open(g.playDark), pauseLight: open(g.pauseLight),
        pauseDark: open(g.pauseDark), nextLight: open(g.nextLight), nextDark: open(g.nextDark),
        playlistLight: open(g.playlistLight), playlistDark: open(g.playlistDark)
      };
    }
    const data: Record<string, Object> = {
      'layout': layout,
      'items': items,
      'hasHero': hero !== null,
      'sample': preview && hero === null,
      'formImages': images,
    };
    if (hero !== null) {
      data['hero'] = hero;
    }
    if (glyphs !== null) {
      data['glyphs'] = glyphs;
    }
    return { binding: formBindingData.createFormBindingData(data), fds: fds };
  }

  /** A sample card that reads no file (the fallback when the data can't be read). */
  static sampleBinding(name: string, dimension: number): BindingWithFds {
    const data: Record<string, Object> = {
      'layout': name === MEMORY_FORM ? memoryLayoutFor(dimension) : layoutFor(dimension),
      'items': [] as Object[],
      'hasHero': false,
      'hasItems': false,
      'timeline': [] as Object[],
      'sample': true,
      'formImages': {} as Record<string, number>,
    };
    return { binding: formBindingData.createFormBindingData(data), fds: [] };
  }

  static closeFds(fds: number[]): void {
    fds.forEach((fd: number) => {
      try {
        fileIo.closeSync(fd);
      } catch (e) {
        // already closed
      }
    });
  }

  // ---- placed cards ------------------------------------------------------------------------------

  /** Placed cards of one form: formId → dimension (forms.json = Continue playing, as before the Memory card). */
  private static formsFile(name: string): string {
    return name === MEMORY_FORM ? 'forms_memory.json' : 'forms.json';
  }

  private static forms(ctx: common.Context, name: string = PLAY_FORM): Record<string, number> {
    const saved = CardStore.readJson(`${CardStore.dir(ctx)}/${CardStore.formsFile(name)}`);
    return saved === null ? {} : saved as Record<string, number>;
  }

  static addForm(ctx: common.Context, formId: string, dimension: number, name: string = PLAY_FORM): void {
    const dir = CardStore.ensureDir(ctx);
    const forms = CardStore.forms(ctx, name);
    forms[formId] = dimension;
    CardStore.writeJson(`${dir}/${CardStore.formsFile(name)}`, forms);
  }

  static removeForm(ctx: common.Context, formId: string): void {
    const dir = CardStore.ensureDir(ctx);
    if (CardStore.memoryOffsets(ctx)[formId] !== undefined) {
      CardStore.setMemoryOffset(ctx, formId, null);
    }
    [PLAY_FORM, MEMORY_FORM].forEach((name: string) => {
      const forms = CardStore.forms(ctx, name);
      if (forms[formId] === undefined) {
        return;
      }
      const kept: Record<string, number> = {};
      Object.keys(forms).filter((id: string) => id !== formId).forEach((id: string) => {
        kept[id] = forms[id];
      });
      CardStore.writeJson(`${dir}/${CardStore.formsFile(name)}`, kept);
    });
  }

  /** Pushes the current data to one placed card. */
  static async refreshOne(ctx: common.Context, formId: string): Promise<void> {
    const memory = CardStore.forms(ctx, MEMORY_FORM)[formId];
    const name = memory !== undefined ? MEMORY_FORM : PLAY_FORM;
    const dimension = memory !== undefined ? memory : CardStore.forms(ctx)[formId];
    const b = CardStore.bindingFor(ctx, name, dimension ?? formInfo.FormDimension.Dimension_2_2, formId);
    try {
      await formProvider.updateForm(formId, b.binding);
    } catch (e) {
      const err = e as BusinessError;
      hilog.warn(DOMAIN, TAG, 'updateForm %{public}s failed: %{public}d', formId, err.code ?? -1);
      // 16501001: the card was removed while we weren't looking.
      if (err.code === 16501001) {
        CardStore.removeForm(ctx, formId);
      }
    } finally {
      CardStore.closeFds(b.fds);
    }
  }

  /** Pushes the current data to every placed card of form [name]. */
  static async refreshAll(ctx: common.Context, name: string = PLAY_FORM): Promise<void> {
    const ids = Object.keys(CardStore.forms(ctx, name));
    for (const id of ids) {
      await CardStore.refreshOne(ctx, id);
    }
    hilog.info(DOMAIN, TAG, 'refreshed %{public}d placed card(s)', ids.length);
  }
}

export interface BindingWithFds {
  binding: formBindingData.FormBindingData;
  fds: number[];
}
