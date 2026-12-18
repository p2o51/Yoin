# Gapless playback on Windows (YOI-80, W6)

Status 2026-12-15: study done. A prototype is in the app behind a flag, off by default (see Option D). The default
player is still the plain libVLC one (`JnaVlcBackend`).

## The gap today

`VlcPlayerNative` opens the next song only after libVLC reports `MediaPlayerEndReached`. libVLC then has to open the
file or stream, buffer it (`--file-caching` / `--network-caching`) and start a new clock. That pause is audible.

Measured by `GaplessVlcRealTest.measuresTheGapTheDefaultPlayerLeavesBetweenSongs`, with libVLC's own play times (pts)
between four local 3 s FLAC tones:

| Where | libVLC | Gaps between songs |
|---|---|---|
| Mac (arm64), VLC.app's libVLC | 3.0.24 | 220, 246, 150 ms |
| Windows CI runner (windows-latest), bundled libVLC | 3.0.24 | 143, 253, 144 ms |

This is a lower bound. It leaves out the sound card restarting, and Subsonic streams over HTTP add the request time
and `--network-caching=1500`. Users report about 0.5–1 s ([forum](https://forum.videolan.org/viewtopic.php?p=495745)).

## Options

| | Option | Gapless? | Effort | Main risks |
|---|---|---|---|---|
| A | Tune libVLC 3 (lower caching, open sooner) | No, the gap only gets shorter | hours | Underruns on slow streams |
| B | libVLC 3 `media_list_player` | No | – | Same gap as today |
| C | Two libVLC players, start the next one early on the real output | No: overlap or gap, tens of ms of jitter | 1 day | Sounds like a bad crossfade |
| **D** | **libVLC 3 decodes, Yoin plays the PCM (amem callbacks → one Java Sound line, two decoders)** | **Yes, sample-exact** (prototype) | prototype done; 2–4 days to ship | 16-bit DirectSound output; device changes; MP3 padding |
| E | libVLC 4 gapless | Not released. Its MR covers file inputs only | 1–2 weeks plus waiting | Unreleased; API rewrite; Subsonic HTTP not covered |
| F | FFmpeg (libavformat / libavcodec) + own output | Yes, and it can trim MP3/AAC padding | 1–2 weeks | A second media stack; Yoin's own HTTP/TLS, seek and error handling |

### A, B, C: libVLC 3 alone can't do it

- libVLC 3.0.x has no gapless option. "gapless" appears nowhere in 3.0.x `src/libvlc-module.c` or `src/audio_output/`.
- `media_list_player` is "a very dummy implementation of playlist": it plays the next item on `media_player_reached_end`,
  on another thread, because "changing item in the media player requires the input thread to terminate"
  ([lib/media_list_player.c, 3.0.x](https://code.videolan.org/videolan/vlc/-/blob/3.0.x/lib/media_list_player.c)).
- VideoLAN developers say the same. J-B. Kempf, 2018: "Working on it for 4.0"
  ([forum](https://forum.videolan.org/viewtopic.php?p=495745)). fkuehne, 2021: "you need to decode two media with the full
  playback stack at the same time … you can't say for sure how long it will take to open the next"
  ([forum](https://forum.videolan.org/viewtopic.php?p=512926)). mfkl, 2024: "There is not much you can do at this point"
  ([forum](https://forum.videolan.org/viewtopic.php?p=546509)).
- C (two players on the sound card) can only hide the gap. Each player has its own output and clock, so the hand-over
  lands tens of ms early or late, and it isn't sample-accurate.

### D: libVLC as the decoder, Yoin as the output (recommended, prototyped)

libVLC 3 can hand decoded audio to the app instead of a sound card (`libvlc_audio_set_callbacks` and
`libvlc_audio_set_format_callbacks`, the `amem` output: LGPL-2.1+ like the rest, now in the bundle). The prototype,
`GaplessVlcBackend`:

- Uses two libVLC media players ("decks") and one continuous output (`PcmOutput`; `JavaSoundOutput` in the app).
- Learns the next song from `VlcPlayerNative`, which now always tells the backend the next song and its volume
  (`VlcBackend.preloadNext`; repeat one means the same song). The default backend ignores it.
- Starts the next song decoding 4 s before the current one ends, by libVLC's clock, or at the latest when the current
  one has drained. libVLC hands samples over about 2 s ahead of their play time (`AOUT_MAX_PREPARE_TIME`), so that is
  plenty for LAN streams.
- Writes the next song's first sample right after the last one's. To the engine it reports FINISHED for the old song.
  When the engine then loads the same URL, the backend adopts the deck that is already playing; nothing is reopened.
- Applies volume × ReplayGain per song as it writes, so the next song's gain starts exactly at its first sample. That
  is better than today, where the gain changes when the next song opens.
- Keeps everything above the engine as it is: the queue, play modes, skip-on-error and reconnect, the SMTC flyout and
  media keys, the streaming-quality caps, and every codec, `https://` (gnutls) and seeking libVLC already handles.

Tested:

- `GaplessVlcBackendTest`: 15 tests with fake decks covering the hand-over, the early start, gain at the boundary,
  seek, format change, a failed next song, pause, and the engine adopting the song.
- `GaplessVlcRealTest`: real libVLC 3.0.24 with a recording output. Two 3 s FLAC tones come out as exactly 132 300
  samples (6.000 s at 22 050 Hz), and the longest near-silent run is 1 sample, which is a zero crossing. It passes on
  the Mac with VLC.app's libVLC and on the Windows CI job (windows-latest) with the bundled one: the same 132 300
  samples and 1-sample longest quiet run on both.

Not yet verified: listening on a real Windows PC.

What is left before it can be the default (2–4 days, then a listening test by Leon on the Surface Pro):

- **Output**: OpenJDK's only Windows sound backend is DirectSound, with 8/16-bit and 1–2 channels
  ([libjsound/PLATFORM_API_WinOS_DirectSound.cpp](https://github.com/openjdk/jdk21u/tree/master/src/java.desktop/windows/native/libjsound)).
  So 24-bit FLAC is cut to 16 bits (no dither) and >2 channels are downmixed. libVLC's own WASAPI output is shared mode
  too, so in practice the Windows mixer resamples either way. A WASAPI output over JNA (float32, `IAudioClient`) would
  remove the 16-bit limit, at about 1–2 days.
- **Device changes**: the Java Sound line stays on the device it opened. libVLC's mmdevice output follows Windows'
  default device; the prototype doesn't yet. It would need a reopen on `IMMNotificationClient` or a periodic check.
- **Format changes** between songs (44.1 → 48 kHz) reopen the output, which still leaves a gap at that point only.
  Resampling everything to one rate (libVLC's speex resampler is bundled) would remove it at some cost to fidelity.
- **MP3 / AAC padding**: VLC 3's MP3 demuxer reads the LAME header's version and lowpass, not the encoder delay or
  padding (`modules/demux/mpeg/es.c`, `lame_extra_t`). So an MP3 album keeps about 25–50 ms of encoder silence per
  boundary. The prototype can't fix that, and Subsonic transcodes to MP3 when a streaming-quality cap is set. MP4 edit
  lists are applied (`MP4_TrackTimeApplyELST`). FLAC, WAV, ALAC and Opus are sample-exact.
- **Robustness**: there is no audio device at all on the CI runner, so `JavaSoundOutput` failing to open needs to
  become a player error. The self test (`--selftest`) still runs the default backend.
- Up to ~2 s of decoded audio sits in Yoin's buffer, because libVLC paces itself ahead of the output. Pause, volume and
  seek act on the output, whose buffer is 200 ms, so they stay immediate. Clock drift between libVLC and the sound card
  is ppm-level and resets at every song.

**How to try it**: set the environment variable `YOIN_GAPLESS=1` (or `-Dyoin.gapless=true`) before starting Yoin, e.g.
`$env:YOIN_GAPLESS=1; & "$env:LOCALAPPDATA\Yoin\Yoin.exe"`. yoin.log then says `gapless prototype on`, and logs
`handed over to the next song` at every gapless hand-over.

### E: libVLC 4

- It is not released. The newest tag is 3.0.24 (2026-09-17), and master's NEWS still reads "Changes between 3.0.x and
  4.0.0-dev" ([tags](https://code.videolan.org/videolan/vlc/-/tags), [NEWS](https://code.videolan.org/videolan/vlc/-/blob/master/NEWS)).
- Gapless is MR !94, "Add gapless support" (T. Guillem). It has been open since 2021-05 with milestone 4.0, and was last
  updated 2026-10. It handles "file, smb, nfs" inputs and a single audio track only, and "falls back to the current
  behavior" on a format change or when the next media isn't ready
  ([MR !94](https://code.videolan.org/videolan/vlc/-/merge_requests/94)). Subsonic's HTTP streams are not covered.
- Master has `libvlc_media_player_set_next_media()` (2026-06). Without !94 it only chains the next media.
- The API breaks are large ([CHANGES-v3-to-v4.md](https://code.videolan.org/videolan/vlc/-/blob/master/doc/libvlc/CHANGES-v3-to-v4.md)):
  - the event manager is gone (callbacks are passed to `libvlc_media_player_new`);
  - times are in µs;
  - there is a new parser API;
  - DirectSound is removed;
  - more breaks landed in 2026-06 and 2026-10.

  Yoin's JNA binding would need a rewrite.
- Windows nightlies exist (`vlc-4.0.0-dev-win64-*.zip`, [artifacts.videolan.org](https://artifacts.videolan.org/vlc/nightly-win64/)),
  but shipping a nightly isn't an option.
- The licence is unchanged: libVLC is LGPL-2.1+, and so are the audio modules Yoin uses.

Revisit when 4.0 ships. Even then, D's approach would still be needed for HTTP streams unless !94 grows network
support.

### F: FFmpeg and Yoin's own output

- Decoding with libavformat / libavcodec gives full control. Gapless metadata (LAME delay and padding, iTunSMPB, Opus
  pre-skip) can be trimmed sample-exactly, so MP3 would be gapless too.
- Options:
  - bytedeco's `org.bytedeco:ffmpeg` (8.1.2-1.5.14). Its default build is `--enable-version3` without `--enable-gpl`,
    so it is LGPL-3.0, which is covered now that Yoin ships the LGPL 3.0 and GPL 3.0 texts. The `-gpl` artifacts are
    GPL; don't use them ([cppbuild.sh](https://github.com/bytedeco/javacpp-presets/blob/1.5.14/ffmpeg/cppbuild.sh)).
    It is a large native jar per platform.
  - Yoin's own minimal LGPL build of the audio decoders.
- Cost:
  - a second media stack next to libVLC, or replacing it;
  - Yoin's own HTTP(S) input, reconnect, seek and error mapping (libVLC does all of these today);
  - the output still has to be written (same as D).
  - 1–2 weeks.
- Worth it only if D's MP3 padding turns out to matter, or if Yoin later wants one decoder across platforms.

## Recommendation

Go with **D**. It is the only option that is gapless with libVLC 3 today, it keeps the whole current stack (codecs,
HTTP/TLS, the LGPL plugin set, the engine, SMTC), and it is already prototyped and measured.

1. Have Leon listen with `YOIN_GAPLESS=1` on a real Windows PC: a live album, a classical album, FLAC and MP3.
2. If it sounds right, close the gaps above: device follow, an open failure becoming an error, and optionally a WASAPI
   float output. Then offer it as a Settings › Yoin Labs switch, and later make it the default.
3. Revisit libVLC 4 when 4.0 ships, and FFmpeg only if MP3 padding matters.
