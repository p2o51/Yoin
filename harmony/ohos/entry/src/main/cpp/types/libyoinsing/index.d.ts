/** Whether this device can separate vocals. Asks the system on a thread of its own. */
export const isSupported: () => Promise<boolean>;

export interface NativeSource {
  /** An open file (the player keeps a descriptor of its own), or `url`. */
  fd?: number;
  url?: string;
  headers?: Record<string, string>;
  /** Where a stream is kept while it plays. */
  cacheDir: string;
  /** Prepared to start here. */
  startMs: number;
  /** Where the player whose place it takes last sought to: a file's times may be a guess that depends on it. */
  originMs?: number;
  /** The vocals' level at the start, 0 to 1; without it 1, the song itself. */
  vocalGain?: number;
  /** Played, it stays silent until join() (or letGo()). */
  held?: boolean;
}

/** See PlayerEvent in player.h. */
export type OnEvent = (event: number, a: number, b: number, text: string) => void;

/** A player for one song, which it starts to open. Hand it to the calls below; close() it when done. */
export interface NativePlayer {}

export const open: (source: NativeSource, onEvent: OnEvent) => NativePlayer;
export const play: (player: NativePlayer) => void;
export const pause: (player: NativePlayer) => void;
/** `originMs` as in NativeSource; without it, `ms`. */
export const seek: (player: NativePlayer, ms: number, originMs?: number) => void;
/** 0 to 1: the app's volume with the song's gain. 0 silences the output itself too. */
export const setVolume: (player: NativePlayer, volume: number) => void;
/** Sing on: the vocals glide from the song's own level to `gain`. */
export const cutIn: (player: NativePlayer, gain: number) => void;
/** Sing off: they glide back. */
export const cutOut: (player: NativePlayer) => void;
/** The slider: `gain` at once, without a click. */
export const setVocalGain: (player: NativePlayer, gain: number) => void;
/**
 * A held player starts exactly where the normal one is and fades in over `fadeMs`. `lineMs`: the place in the song that
 * is heard (ms) less the time (ms of the monotonic clock). May be corrected until the event that it joined; NaN takes it
 * back, and so does seek().
 */
export const join: (player: NativePlayer, lineMs: number, fadeMs: number) => void;
/** Held no more, without joining. */
export const letGo: (player: NativePlayer) => void;
/** The whole sound heads for `level` (0 or 1) in a straight line. */
export const fade: (player: NativePlayer, level: number, ms: number) => void;
/** Moves the song on (or back) by `ms`, unheard, over some seconds. */
export const shift: (player: NativePlayer, ms: number) => void;
/** Moves the song on (or back) by `ms`, up to 500, as good as unheard, in some seven times as long; what is left of a shift too. */
export const slide: (player: NativePlayer, ms: number) => void;
/** The song is where shift() and slide() sent it. */
export const settled: (player: NativePlayer) => boolean;
/** By how much the normal player, sent to `ms`, will name its place later than this one: an event answers. */
export const askSkew: (player: NativePlayer, ms: number) => void;
/** Keeps line() up to date (a held player does so by itself). */
export const measure: (player: NativePlayer, on: boolean) => void;
/** This player's own line, as join() takes one, once it is settled(); NaN while it isn't known. */
export const line: (player: NativePlayer) => number;
export const position: (player: NativePlayer) => number;
export const duration: (player: NativePlayer) => number;
/** No event follows. Resolves once everything is freed. */
export const close: (player: NativePlayer) => Promise<void>;
