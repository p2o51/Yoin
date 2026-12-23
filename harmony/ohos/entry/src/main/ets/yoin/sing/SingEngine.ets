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
}

/**
 * A player that can turn a song's vocals down while it plays (Android's SingController with its live mix): an
 * [EnginePlayer] for downloaded songs and http(s) streams, stereo at 48 kHz. With the vocals at 1 it plays the song
 * itself. The level holds across seeks and songs.
 */
export interface SingPlayer extends EnginePlayer {
  /** Where the next source starts, so it is prepared there and needs no seek. Before [prepareForMusic]. */
  startAt(ms: number): void;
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
