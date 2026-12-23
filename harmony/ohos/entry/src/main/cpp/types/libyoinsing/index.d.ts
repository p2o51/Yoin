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
  /** The vocals' level at the start, 0 to 1; without it 1, the song itself. */
  vocalGain?: number;
}

/** See PlayerEvent in player.h. */
export type OnEvent = (event: number, a: number, b: number, text: string) => void;

/** A player for one song, which it starts to open. Hand it to the calls below; close() it when done. */
export interface NativePlayer {}

export const open: (source: NativeSource, onEvent: OnEvent) => NativePlayer;
export const play: (player: NativePlayer) => void;
export const pause: (player: NativePlayer) => void;
export const seek: (player: NativePlayer, ms: number) => void;
/** 0 to 1: the app's volume with the song's gain. */
export const setVolume: (player: NativePlayer, volume: number) => void;
/** Sing on: the vocals glide from the song's own level to `gain`. */
export const cutIn: (player: NativePlayer, gain: number) => void;
/** Sing off: they glide back. */
export const cutOut: (player: NativePlayer) => void;
/** The slider: `gain` at once, without a click. */
export const setVocalGain: (player: NativePlayer, gain: number) => void;
export const position: (player: NativePlayer) => number;
export const duration: (player: NativePlayer) => number;
/** No event follows. Resolves once everything is freed. */
export const close: (player: NativePlayer) => Promise<void>;
