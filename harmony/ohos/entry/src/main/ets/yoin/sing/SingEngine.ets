import { deviceInfo } from '@kit.BasicServicesKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { EnginePlayer, EnginePlayerEvents } from '../playback/EnginePlayer';

const TAG = 'YoinSing';
const DOMAIN = 0x590b;

/** The first system with vocal separation (AudioSuite's node 204, HarmonyOS 6.0.2). */
const FIRST_API = 22;

/** What a Sing player tells on top of what every player does. */
export interface SingPlayerEvents extends EnginePlayerEvents {
  /** Whether the song's vocals can be turned down; false when the separation failed (the song itself plays on). */
  onVocals: (available: boolean) => void;
  /** Held till now, it plays in step with the normal player and fades in; the system mixes the first of it in [ms]. */
  onJoined: (ms: number) => void;
  /** The answer to [SingPlayer.askSkew] for [ms]; NaN: it can't be told. */
  onSkew: (ms: number, skew: number) => void;
}

/**
 * A player that can turn a song's vocals down while it plays (Android's SingController with its live mix): an
 * [EnginePlayer] for downloaded songs and http(s) streams, stereo at 48 kHz. With the vocals at 1 it plays the song
 * itself. The level holds across seeks and songs.
 */
export interface SingPlayer extends EnginePlayer {
  /**
   * Where the next source starts, so it is prepared there and needs no seek; [originMs] is where the player whose place
   * it takes last sought to. Before [prepareForMusic].
   */
  startAt(ms: number, originMs: number): void;
  /** Goes to [ms]; [originMs] as in [startAt]. */
  seekFrom(ms: number, originMs: number): void;
  /**
   * By how much the normal player, sent to [ms], will name its place later than this one (some files' times are a guess
   * after a seek): onSkew answers.
   */
  askSkew(ms: number): void;
  /** Played, the next source stays silent until [join] or [letGo]. Before [prepareForMusic]. */
  hold(): void;
  /**
   * Held: starts exactly where the normal player is, as soon as it can, and fades in over [fadeMs]. [line] is the place
   * in the song that is heard (ms) less the time (ms of the monotonic clock); it may be corrected until onJoined. NaN
   * takes it back, and so does a seek.
   */
  join(line: number, fadeMs: number): void;
  /** Held no more, without joining. */
  letGo(): void;
  /** Everything heads for silence (0) or full (1) in a straight line. */
  fade(level: number, ms: number): void;
  /** Moves the song on (or back) by some ms, unheard, over some seconds. */
  shift(ms: number): void;
  /**
   * Moves it by up to half a second in some seven times that: it leaves out (or says again) some 10 ms every so often,
   * where it fits best. What is left of a [shift] goes the same way.
   */
  slide(ms: number): void;
  /** The song is where [shift] and [slide] sent it. */
  settled(): boolean;
  /** Keeps [line] up to date; a held player does so by itself. */
  measure(on: boolean): void;
  /** Its own line, in the terms of [join], as it is once it is [settled]; NaN while it isn't known. */
  line(): number;
  /** Sing on: the vocals glide from their own level down to [gain] (0–1). */
  cutIn(gain: number): void;
  /** Sing off: they glide back. */
  cutOut(): void;
  /** The slider: [gain] at once. */
  setVocalGain(gain: number): void;
}

/** Makes a player; [cacheDir] is where a stream is kept while it plays. */
export type SingPlayerFactory = (events: SingPlayerEvents, cacheDir: string) => SingPlayer;

let asked: Promise<SingPlayerFactory | null> | null = null;

/**
 * The player's factory, or null where this device can't separate vocals: an older system, no NPU, no such library.
 * The native code is loaded here, the first time, and only on a system that may have it.
 */
export function singPlayers(): Promise<SingPlayerFactory | null> {
  if (asked === null) {
    asked = load();
  }
  return asked;
}

async function load(): Promise<SingPlayerFactory | null> {
  if (deviceInfo.sdkApiVersion < FIRST_API) {
    return null;
  }
  try {
    const native = await import('./NativeSingPlayer');
    const supported = await native.NativeSingPlayer.isSupported();
    hilog.info(DOMAIN, TAG, 'vocal separation: %{public}s', `${supported}`);
    return supported
      ? (events: SingPlayerEvents, cacheDir: string): SingPlayer => new native.NativeSingPlayer(events, cacheDir)
      : null;
  } catch (e) {
    hilog.warn(DOMAIN, TAG, 'not loaded: %{public}s', JSON.stringify(e));
    return null;
  }
}
