// Types for libmusickit_probe_napi.so (spikes/applemusic/probe/napi_probe.cpp, napi_fh.cpp). Spike branch only.
export const run: (flags: string) => string;
/** "ok", or why the Apple libraries / libam_bridge.so did not load. */
export const fhLoad: () => string;
/** FootHillConfig::config(deviceId) — must run before the first exchange. */
export const fhConfig: (deviceId: string) => string;
/** The SPC for one key, or an error string. */
export const fhExchange: (adamId: string, cert: ArrayBuffer, keyUri: string, keyFormatVersion: string) => ArrayBuffer | string;
/** "rc=0 ok ctx=set …" when Apple accepted the license (CKC). */
export const fhContext: (adamId: string, license: string) => string;
/** Pastis decryptor from the license bytes: "rc=0 decryptor created" on success. */
export const fhDecryptor: (type: number, key: string, track: number) => string;
export const fhReset: (adamId: string) => string;
export const fhRelease: () => void;
/** Phase 2: demux + decrypt in memory + AAC decode; returns a report (counts and levels only). */
export const p2Decode: (init: ArrayBuffer, segments: ArrayBuffer[], renderSeconds: number, volume: number) => string;
