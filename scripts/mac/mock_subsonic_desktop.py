#!/usr/bin/env python3
"""A mock Navidrome / OpenSubsonic server with a small made-up library, for the Mac app (desktopApp).

Never point it at, or copy data from, a real server. Everything is invented: 15 albums by 6 artists,
5 playlists, generated covers (Pillow), synced lyrics for a few songs, and one generated tone as every
song's stream (ffmpeg; without it a WAV written by Python). It checks Subsonic token auth (t = md5(password + s)) and never logs
u / t / s.

    python3 scripts/mac/mock_subsonic_desktop.py --port 4534 --password <throwaway> --media /tmp/yoin-mock
    # sign in from the app with http://127.0.0.1:4534, user "demo", that password

Playlists take writes too: `updatePlaylist` (songIdToAdd, repeated) appends and songIndexToRemove (repeated) takes
out by position, `createPlaylist` (name, songId repeated) makes a new one owned by the user, `deletePlaylist` deletes
one of the user's; all are recorded with `--record` and refused with `--fail-writes`. A write moves the playlist's
`changed` to now, so the app's "Recently updated" order follows.
One playlist ("Shared by Mika") belongs to someone else, so the app's picker must leave it out.
`updatePlaylist` with `name` renames (removals run before additions, as Navidrome does), and `createShare` (id,
repeated; description) answers a made-up share URL on this server (`/share/<n>`; recorded too; refused with
`--fail-writes` or `--no-shares`, as a server with sharing off).

Hearts and ratings are kept like a real server's: `star` / `unstar` / `setRating` change what every song
reply carries (`starred`, `userRating`) and `getStarred2`. `--record <file>` appends each write as one JSON
line ({"at", "endpoint", "id", "albumId", "artistId", "rating"}) so a run can be checked afterwards;
`--fail-writes` refuses every write (Subsonic error 0), as a server that won't take them.

`--odd-formats` adds one album, "Odd Formats", for the Mac's playback checks: an Opus song and an Ogg Vorbis song
(formats AVFoundation can't play: their `stream` sends an Ogg file unless the app asks for `format=mp3`, which sends
the MP3 as a transcode would, without byte ranges), a song whose stream fails (404), and a FLAC song after them.
`--silent` makes every generated stream digital silence (`silence.mp3` / `.ogg` / `.opus`) instead of the tone, for
runs with the real player. `scrobble` and `reportPlayback` calls are recorded with `--record` too
({"endpoint": "scrobble", "id", "submission", "time"}).
"""
import argparse, hashlib, json, os, random, subprocess, sys, threading, time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

USER = "demo"
QUIET = False
NOW = datetime(2026, 12, 4, 0, 0, tzinfo=timezone.utc)

ARTISTS = [("ar-kiri", "Kiri Ono"), ("ar-meri", "The Meridians"), ("ar-lin", "林间"), ("ar-ada", "Ada Vale"),
           ("ar-sora", "Sora Hayama"), ("ar-neon", "Neon Saints")]
# id, name, artist id, year, colours (c0, c1, accent), motif, song titles, days since added, days since played, plays
ALBUMS = [
    ("al-harbor", "Harbor Lights", "ar-kiri", 2021, ("#3B2D5C", "#1E1838", "#F4A259"), "sun",
     ["Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards", "Pier", "Low Tide"], 40, 0.7, 41),
    ("al-glass", "Glass Orchard", "ar-meri", 2019, ("#4A1F24", "#2A1215", "#E05A47"), "dots",
     ["Neon Saints", "Glass Orchard", "Copper Wire", "Paper Crowns", "Satellites", "Running Lights", "Coastline", "Wildfire Season", "Goodnight, Tokyo"], 120, 0.8, 63),
    ("al-yehang", "夜航", "ar-lin", 2023, ("#2F5D50", "#9CC9B0", "#F6EBC8"), "lamp",
     ["灯塔", "雾港", "回声", "夜航", "北方的信", "潮汐", "岸边"], 9, 0.05, 88),
    ("al-north", "Northern Field Recordings", "ar-ada", 2022, ("#7C8DB5", "#2E3A5C", "#E8EEF7"), "waves",
     ["Frost", "Field One", "Field Two", "Aurora", "Thaw", "Birches"], 300, 210, 23),
    ("al-soda", "午後のソーダ", "ar-sora", 2020, ("#F2B5C4", "#9ED9C9", "#FF7F6E"), "sun",
     ["午後のソーダ", "坂道", "夏の終わり", "レモン", "夕凪"], 25, 6, 17),
    ("al-blue", "Blue Hour", "ar-kiri", 2018, ("#2E5E9A", "#8AB6E8", "#F28C6B"), "waves",
     ["Blue Hour", "Window Seat", "Halation", "Streetlight", "Last Train"], 200, 130, 41),
    ("al-velvet", "Velvet Hours", "ar-meri", 2017, ("#3A1240", "#C8357A", "#FFD0E3"), "rings",
     ["Velvet Hours", "Slow Dance in a Falling House", "Matinee", "Satin"], 260, 3, 29),
    ("al-paper", "纸飞机", "ar-lin", 2021, ("#F5E7C6", "#E8A33D", "#2E4A7D"), "stripes",
     ["纸飞机", "白昼梦", "风筝", "放学路上", "晴"], 60, 20, 12),
    ("al-slow", "Slow Tide", "ar-kiri", 2024, ("#E07A3A", "#2A2350", "#FFC680"), "sun",
     ["Slow Tide", "Undertow", "Shoreline", "Driftwood"], 5, 1.2, 9),
    ("al-aurora", "V. Aurora", "ar-ada", 2025, ("#C9D3E8", "#5A6B9A", "#FFFFFF"), "waves",
     ["V. Aurora", "Polar", "Lumen", "Night Sky"], 3, None, 0),
    ("al-lowtide", "Low Tide Static", "ar-kiri", 2016, ("#4B7FB0", "#16324F", "#9FD3FF"), "stripes",
     ["Low Tide Static", "Signal", "Noise Floor"], 500, 0.4, 30),
    ("al-small", "Small Hours", "ar-ada", 2019, ("#1B2340", "#3E4F86", "#F5E29B"), "moon",
     ["Small Hours", "3 AM", "Insomnia", "Dawn Chorus"], 400, 260, 15),
    ("al-tide", "Tidepool", "ar-sora", 2022, ("#CFE7E2", "#3E8C83", "#F08A5D"), "rings",
     ["Tidepool", "Anemone", "Salt", "Rockpool"], 90, 70, 8),
    ("al-neon", "Neon Saints", "ar-neon", 2015, ("#151515", "#6B2EFF", "#FF4FD8"), "dots",
     ["Neon Saints", "Halo", "Chrome", "Afterglow", "Cathedral"], 700, 400, 52),
    ("al-dream", "白昼梦", "ar-lin", 2019, ("#F3D9A4", "#E57B54", "#3A3A68"), "sun",
     ["白昼梦", "午睡", "蝉", "汽水"], 150, 45, 19),
]
PLAYLISTS = [
    ("pl-rain", "雨天通勤", ["al-yehang", "al-blue", "al-lowtide", "al-north"]),
    ("pl-focus", "Deep Focus", ["al-north", "al-small", "al-aurora"]),
    ("pl-late", "Late Night Drive", ["al-velvet", "al-neon", "al-glass"]),
    ("pl-sunday", "周日早晨", ["al-soda", "al-paper", "al-tide"]),
    ("pl-harbor", "Harbor Mix", ["al-harbor", "al-slow", "al-blue"]),
]
LYRICS = {  # (album, track index) -> lines
    ("al-yehang", 0): ["雾从海面升起来", "灯塔数着每一艘船", "你说远方只是另一种近", "我把名字留在潮水里", "夜航的人不说再见",
                       "只把灯光留给岸边", "风翻过旧船票的背面", "那一行字还没有褪色", "北方的信还在路上", "我们在回声里等待", "灯亮了，又暗了"],
    ("al-harbor", 0): ["Static on the morning radio", "Gulls above the harbor wall", "Coffee going cold beside me",
                       "Waiting for the ferry call", "Brass and salt and early light", "Every boat a kind of song",
                       "I was never good at leaving", "Stay a little, stay a little long"],
    ("al-glass", 1): ["Intro, loud drums like rain", "Glass orchard in the summer", "Every branch a window pane",
                      "We were younger, we were louder", "Satellites above the lane", "Goodnight to the glass orchard"],
}

def iso(days):
    return None if days is None else (NOW - timedelta(days=days)).strftime("%Y-%m-%dT%H:%M:%SZ")

def now_iso():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

SONGS_CACHE = {}

def songs_of(al):
    cached = SONGS_CACHE.get(al[0])
    if cached is not None:
        return cached
    aid, name, arid, year, cols, motif, titles, added, played, plays = al
    artist = ARTIST_NAME[arid]
    cover = COVER_OF.get(aid, aid)
    out = []
    for i, t in enumerate(titles):
        rnd = random.Random(f"{aid}{i}")
        dur = rnd.randint(150, 290)
        out.append({
            "id": f"{aid}-t{i+1}", "parent": aid, "isDir": False, "title": t, "album": name, "artist": artist,
            "track": i + 1, "discNumber": 1, "year": year, "genre": "Indie", "coverArt": cover, "size": dur * 40000,
            "contentType": "audio/flac", "suffix": "flac", "duration": dur, "bitRate": 980, "samplingRate": 48000,
            "bitDepth": 24, "channelCount": 2, "albumId": aid, "artistId": arid, "type": "music",
            "playCount": max(0, plays // len(titles) + rnd.randint(-2, 3)) if plays else 0,
            "created": iso(added), **({"played": iso(played)} if played is not None else {}),
            "displayComposer": artist,
        })
    SONGS_CACHE[aid] = out
    return out

def album_json(al, with_songs=False):
    aid, name, arid, year, cols, motif, titles, added, played, plays = al
    ss = songs_of(al)
    d = {"id": aid, "name": name, "artist": ARTIST_NAME[arid], "artistId": arid, "coverArt": COVER_OF.get(aid, aid),
         "songCount": len(titles), "duration": sum(s["duration"] for s in ss), "year": year, "genre": "Indie",
         "created": iso(added), "playCount": plays, "releaseTypes": ["Album"],
         "recordLabels": [{"name": "Harbor Records"}], **({"played": iso(played)} if played is not None else {})}
    if with_songs:
        d["song"] = live_all(ss)
    if aid in STARRED_ALBUMS:
        d["starred"] = iso(1)
    return d

ARTIST_NAME = dict(ARTISTS)
COVER_OF = {}  # generated albums share a few generated covers (--scale)
ALL_SONGS = []
ALBUM_BY_ID = {}
SONG_BY_ID = {}
SORTED = {}  # getAlbumList2 orders, computed once

# --odd-formats: song id -> (suffix, content type, bit rate); None = the stream fails (404).
ODD_ALBUM = ("al-odd", "Odd Formats", "ar-neon", 2024, ("#20323A", "#5FB3A1", "#F2E3BC"), "rings",
             ["Opus Song", "Vorbis Song", "Missing File", "Plain FLAC"], 2, None, 0)
ODD_FORMATS = {"al-odd-t1": ("opus", "audio/ogg", 128), "al-odd-t2": ("ogg", "audio/ogg", 160), "al-odd-t3": None}
SILENT = False

def odd_formats():
    ALBUMS.append(ODD_ALBUM)
    index_library()
    for sid, fmt in ODD_FORMATS.items():
        song = SONG_BY_ID[sid]
        if fmt is not None:
            song["suffix"], song["contentType"], song["bitRate"] = fmt
            song["size"] = song["duration"] * fmt[2] * 125

def index_library():
    """(Re)builds the lookups after the library is made (and after --scale adds to it)."""
    ARTIST_NAME.clear(); ARTIST_NAME.update(dict(ARTISTS))
    SONGS_CACHE.clear(); SORTED.clear()
    ALL_SONGS[:] = [s for al in ALBUMS for s in songs_of(al)]
    ALBUM_BY_ID.clear(); ALBUM_BY_ID.update({a[0]: a for a in ALBUMS})
    SONG_BY_ID.clear(); SONG_BY_ID.update({x["id"]: x for x in ALL_SONGS})

index_library()

WORDS = ["Amber", "Blue", "Cinder", "Delta", "Echo", "Fern", "Glass", "Harbor", "Iris", "Juniper", "Kite", "Lumen",
         "Moss", "North", "Opal", "Paper", "Quiet", "River", "Salt", "Tide", "Umber", "Velvet", "Willow", "Yonder",
         "Zephyr", "Night", "Static", "Garden", "Signal", "Hours", "Lanterns", "Field", "Coast", "Morning", "Ferry",
         "灯塔", "雾港", "夜航", "纸飞机", "白昼", "潮汐", "午後", "ソーダ", "夕凪", "坂道"]
MOTIFS = ["sun", "dots", "waves", "rings", "stripes", "moon"]
SCALE_COVERS = 48

def scale_library(albums, seed=7):
    """--scale: [albums] more made-up albums (about 5 songs each: 20,000 albums ≈ 100,000 songs), one artist per ten
    albums, 200 more playlists (one with 450 songs), sharing [SCALE_COVERS] generated covers. Deterministic."""
    rnd = random.Random(seed)
    artists = max(6, albums // 10)
    for i in range(artists):
        ARTISTS.append((f"ar-g{i:05d}", f"{rnd.choice(WORDS)} {rnd.choice(WORDS)} {i}"))
    for i in range(albums):
        aid = f"al-g{i:06d}"
        title = " ".join(rnd.choice(WORDS) for _ in range(rnd.randint(1, 3))) + f" {i}"
        arid = f"ar-g{rnd.randrange(artists):05d}"
        n = rnd.randint(3, 7)
        titles = [f"{rnd.choice(WORDS)} {rnd.choice(WORDS)}" for _ in range(n)]
        added = rnd.uniform(0, 3000)
        played = rnd.choice([None, None, rnd.uniform(0, 900)])
        ALBUMS.append((aid, title, arid, rnd.randint(1960, 2026), None, None, titles, added, played, rnd.randint(0, 80)))
        COVER_OF[aid] = f"cv-{i % SCALE_COVERS:02d}"
    for i in range(artists):
        COVER_OF[f"ar-g{i:05d}"] = f"cv-{(i * 7) % SCALE_COVERS:02d}"
    gen = [a[0] for a in ALBUMS if a[0].startswith("al-g")]
    for i in range(200):
        PLAYLISTS.append((f"pl-g{i:03d}", f"{rnd.choice(WORDS)} Mix {i}", [rnd.choice(gen) for _ in range(rnd.randint(2, 12))]))
    PLAYLISTS.append(("pl-long", "Four Hundred Fifty", gen[:120]))
    LONG_PLAYLISTS["pl-long"] = 450
    index_library()

# What the user starred and rated on this "server" (the app's writes change it).
STATE_LOCK = threading.Lock()
STARRED = {"al-yehang-t1", "al-harbor-t2", "al-harbor-t5", "al-glass-t9"}
STARRED_ALBUMS = {"al-yehang"}
STARRED_ARTISTS = set()
RATINGS = {}

def live(song):
    """A song reply as the server knows it now: its star and rating."""
    with STATE_LOCK:
        out = dict(song)
        if song["id"] in STARRED:
            out["starred"] = iso(1)
        r = RATINGS.get(song["id"])
        if r:
            out["userRating"] = r
        return out

def live_all(songs):
    return [live(x) for x in songs]

# Playlist contents as the app's writes left them (id -> [song ids], filled from the albums on first use), when each
# was last changed (id -> ISO time), and one playlist owned by another user.
PLAYLIST_ENTRIES = {}
LONG_PLAYLISTS = {}  # playlist id -> how many songs it keeps (default 24)
SHARES = []  # createShare calls' id lists, in order
PLAYLIST_CHANGED = {"pl-rain": iso(0.2), "pl-focus": iso(1), "pl-late": iso(3), "pl-sunday": iso(9), "pl-harbor": iso(40)}
OTHER_OWNER = {"pl-shared": "mika"}
PLAYLISTS.append(("pl-shared", "Shared by Mika", ["al-soda", "al-dream"]))

def playlist_ids(p):
    """The playlist's song ids now (call with STATE_LOCK held)."""
    pid, name, albums = p
    if pid not in PLAYLIST_ENTRIES:
        PLAYLIST_ENTRIES[pid] = [s["id"] for aid in albums for s in songs_of(ALBUM_BY_ID[aid])][:LONG_PLAYLISTS.get(pid, 24)]
    return PLAYLIST_ENTRIES[pid]

def playlist_json(p, with_entries=False):
    pid, name, albums = p
    by_id = SONG_BY_ID
    with STATE_LOCK:
        entries = [by_id[i] for i in playlist_ids(p) if i in by_id]
        changed = PLAYLIST_CHANGED.get(pid, iso(2))
    d = {"id": pid, "name": name, "owner": OTHER_OWNER.get(pid, USER), "public": pid in OTHER_OWNER, "songCount": len(entries),
         "duration": sum(s["duration"] for s in entries), "created": iso(30), "changed": changed,
         "coverArt": COVER_OF.get(albums[0], albums[0]) if albums else (entries[0]["coverArt"] if entries else pid)}
    if with_entries:
        d["entry"] = live_all(entries)
    return d

def make_cover(path, cols, motif, seed):
    from PIL import Image, ImageDraw, ImageFilter
    W = 600
    c0, c1, acc = [tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) for c in cols]
    img = Image.new("RGB", (W, W), c0)
    d = ImageDraw.Draw(img)
    for y in range(W):
        t = y / W
        d.line([(0, y), (W, y)], fill=tuple(int(c0[k] * (1 - t) + c1[k] * t) for k in range(3)))
    rnd = random.Random(seed)
    if motif == "sun":
        d.ellipse([170, 170, 430, 430], fill=acc)
        for k in range(5):
            y = 330 + k * 22
            d.rectangle([150, y, 450, y + 8], fill=c1)
    elif motif == "dots":
        for gy in range(6):
            for gx in range(6):
                col = rnd.choice([acc, c1, (245, 240, 230), c0])
                d.ellipse([60 + gx * 82, 60 + gy * 82, 60 + gx * 82 + 70, 60 + gy * 82 + 70], fill=col)
    elif motif == "lamp":
        glow = Image.new("RGB", (W, W), (0, 0, 0))
        ImageDraw.Draw(glow).ellipse([200, 100, 400, 300], fill=acc)
        img = Image.blend(img, glow.filter(ImageFilter.GaussianBlur(60)), 0.35)
        d = ImageDraw.Draw(img)
        d.ellipse([270, 170, 330, 230], fill=acc)
        d.rounded_rectangle([290, 200, 310, 470], 10, fill=acc)
    elif motif == "waves":
        for k in range(7):
            y = 260 + k * 45
            pts = [(x, y + 18 * __import__("math").sin(x / 60 + k)) for x in range(0, W + 10, 10)]
            d.polygon(pts + [(W, W), (0, W)], fill=tuple(int(c1[i] * (0.6 + k * 0.06)) % 256 for i in range(3)))
        d.ellipse([430, 90, 480, 140], fill=acc)
    elif motif == "rings":
        for k in range(6, 0, -1):
            r = k * 45
            d.ellipse([300 - r, 560 - r, 300 + r, 560 + r], outline=acc if k % 2 else c1, width=18)
    elif motif == "stripes":
        for k in range(4):
            d.rounded_rectangle([110, 180 + k * 70, 490 - k * 40, 220 + k * 70], 20, fill=[acc, c1, (60, 60, 90), acc][k])
    elif motif == "moon":
        for _ in range(40):
            x, y = rnd.randint(0, W), rnd.randint(0, W)
            d.ellipse([x, y, x + 4, y + 4], fill=(240, 230, 200))
        d.ellipse([350, 110, 470, 230], fill=acc)
        d.ellipse([385, 95, 495, 205], fill=c0)
    img.save(path, "PNG")

def make_media(folder):
    os.makedirs(folder, exist_ok=True)
    for al in ALBUMS:
        if al[0] in COVER_OF:
            continue
        p = os.path.join(folder, al[0] + ".png")
        if not os.path.exists(p):
            make_cover(p, al[4], al[5], al[0])
    for aid, _ in ARTISTS:
        if aid in COVER_OF:
            continue
        p = os.path.join(folder, aid + ".png")
        if not os.path.exists(p):
            al = next(a for a in ALBUMS if a[2] == aid)
            make_cover(p, (al[4][2], al[4][0], al[4][1]), "sun", aid)
    if COVER_OF:
        rnd = random.Random(11)
        for k in range(SCALE_COVERS):
            p = os.path.join(folder, f"cv-{k:02d}.png")
            if not os.path.exists(p):
                cols = tuple("#%02X%02X%02X" % (rnd.randrange(256), rnd.randrange(256), rnd.randrange(256)) for _ in range(3))
                make_cover(p, cols, MOTIFS[k % len(MOTIFS)], f"cv-{k}")
    # The streams: a quiet tone, or digital silence with --silent (runs with the real player). Ogg / Opus copies for
    # --odd-formats.
    if SILENT:
        src, files = "anullsrc=r=48000:cl=stereo", [("silence.mp3", ["-b:a", "96k"]), ("silence.ogg", ["-c:a", "vorbis", "-strict", "-2", "-ac", "2"]),
                                                   ("silence.opus", ["-c:a", "libopus", "-b:a", "96k"])]
    else:
        src, files = "sine=frequency=330", [("tone.mp3", ["-af", "volume=0.05", "-b:a", "96k"]), ("tone.ogg", ["-af", "volume=0.05", "-c:a", "vorbis", "-strict", "-2", "-ac", "2"]),
                                            ("tone.opus", ["-af", "volume=0.05", "-c:a", "libopus", "-b:a", "96k"])]
    for name, args in files:
        out = os.path.join(folder, name)
        if os.path.exists(out):
            continue
        try:
            subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", src, "-t", "300", *args, out], check=True)
        except Exception as e:
            print(f"no ffmpeg {name}:", e, file=sys.stderr)
    # No ffmpeg (the Windows CI runner): the same 300 s as a WAV written here, which `stream` sends instead of the MP3.
    stem = "silence" if SILENT else "tone"
    wav = os.path.join(folder, stem + ".wav")
    if not os.path.exists(os.path.join(folder, stem + ".mp3")) and not os.path.exists(wav):
        write_wav(wav, silent=SILENT)

def write_wav(path, silent, seconds=300, rate=22050):
    import array, math, wave
    # One second holds exactly 330 periods of the 330 Hz tone, so it repeats seamlessly.
    second = array.array("h", (0 if silent else int(32767 * 0.05 * math.sin(2 * math.pi * 330 * i / rate)) for i in range(rate)))
    if sys.byteorder == "big":
        second.byteswap()
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(second.tobytes() * seconds)

def lrc_lines(lines, dur):
    step = dur * 1000 // (len(lines) + 2)
    return [{"start": (i + 1) * step, "value": l} for i, l in enumerate(lines)]

def handler(password, media, record=None, fail_writes=False, delay_ms=0, no_shares=False):
    class H(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send_json(self, body):
            data = json.dumps({"subsonic-response": {"status": "ok", "version": "1.16.1", "type": "navidrome",
                                                     "serverVersion": "mock-desktop", "openSubsonic": True, **body}}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def fail(self, code, msg):
            data = json.dumps({"subsonic-response": {"status": "failed", "version": "1.16.1", "error": {"code": code, "message": msg}}}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(data)

        def send_file(self, path, mime, ranges=True):
            if not os.path.exists(path):
                self.send_response(404); self.end_headers(); return
            size = os.path.getsize(path)
            start, end = 0, size - 1
            rng = self.headers.get("Range") if ranges else None
            if rng and rng.startswith("bytes="):
                a, _, b = rng[6:].partition("-")
                start = int(a) if a else 0
                end = int(b) if b else size - 1
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            else:
                self.send_response(200)
            self.send_header("Content-Type", mime)
            if ranges:
                self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            self.end_headers()
            with open(path, "rb") as f:
                f.seek(start)
                self.wfile.write(f.read(end - start + 1))

        def do_GET(self):
            q = urlparse(self.path)
            p = {k: v[0] for k, v in parse_qs(q.query).items()}
            ep = q.path.rsplit("/", 1)[-1].removesuffix(".view")
            if "p" in p:
                return self.fail(41, "Plain passwords are not accepted by this mock")
            if p.get("u") != USER or p.get("t") != hashlib.md5((password + p.get("s", "")).encode()).hexdigest():
                return self.fail(40, "Wrong username or password")
            if not QUIET:
                sys.stdout.write(f"{time.strftime('%H:%M:%S')} {ep} {p.get('id', '')} {p.get('type', '')} {p.get('offset', '')}"
                                 f"{' ' + p.get('format', '') + '@' + p.get('maxBitRate', '') if 'format' in p or 'maxBitRate' in p else ''}\n"); sys.stdout.flush()
            if delay_ms and ep != "getCoverArt":
                time.sleep(delay_ms / 1000)
            if ep == "ping":
                return self.send_json({})
            if ep == "getOpenSubsonicExtensions":
                return self.send_json({"openSubsonicExtensions": [{"name": "songLyrics", "versions": [1]}]})
            if ep == "getAlbumList2":
                t = p.get("type", "newest"); size = int(p.get("size", 10)); off = int(p.get("offset", 0))
                size = min(size, 500)  # Navidrome's (and the spec's) largest page
                if t == "random":
                    al = random.sample(ALBUMS, min(len(ALBUMS), off + size))
                else:
                    al = SORTED.get(t)
                    if al is None:
                        al = list(ALBUMS)
                        if t == "newest": al.sort(key=lambda a: a[7])
                        elif t == "recent": al = sorted([a for a in al if a[8] is not None], key=lambda a: a[8])
                        elif t == "frequent": al.sort(key=lambda a: -a[9])
                        elif t == "alphabeticalByName": al.sort(key=lambda a: a[1].lower())
                        SORTED[t] = al
                return self.send_json({"albumList2": {"album": [album_json(a) for a in al[off:off + size]]}})
            if ep == "getAlbum":
                a = ALBUM_BY_ID.get(p.get("id"))
                return self.send_json({"album": album_json(a, True)}) if a else self.fail(70, "Album not found")
            if ep == "getArtists":
                idx = {}
                counts = {}
                for a in ALBUMS:
                    counts[a[2]] = counts.get(a[2], 0) + 1
                for aid, name in ARTISTS:
                    n = counts.get(aid, 0)
                    idx.setdefault(name[0].upper(), []).append({"id": aid, "name": name, "albumCount": n, "coverArt": COVER_OF.get(aid, aid)})
                return self.send_json({"artists": {"index": [{"name": k, "artist": v} for k, v in sorted(idx.items())]}})
            if ep == "getArtist":
                name = ARTIST_NAME.get(p.get("id"))
                if not name: return self.fail(70, "Artist not found")
                al = [album_json(a) for a in ALBUMS if a[2] == p["id"]]
                return self.send_json({"artist": {"id": p["id"], "name": name, "coverArt": COVER_OF.get(p["id"], p["id"]), "albumCount": len(al), "album": al}})
            if ep == "getPlaylists":
                return self.send_json({"playlists": {"playlist": [playlist_json(x) for x in PLAYLISTS]}})
            if ep == "getPlaylist":
                x = next((x for x in PLAYLISTS if x[0] == p.get("id")), None)
                return self.send_json({"playlist": playlist_json(x, True)}) if x else self.fail(70, "Playlist not found")
            if ep == "search3":
                s = p.get("query", "").lower().strip('"')
                ar = [{"id": a, "name": n, "coverArt": COVER_OF.get(a, a)} for a, n in ARTISTS if s in n.lower()]
                al = [album_json(a) for a in ALBUMS if s in a[1].lower() or s in ARTIST_NAME[a[2]].lower()]
                so = live_all([x for x in ALL_SONGS if s in x["title"].lower() or s in x["artist"].lower()])
                return self.send_json({"searchResult3": {"artist": ar[:int(p.get("artistCount", 20))], "album": al[:int(p.get("albumCount", 20))], "song": so[:int(p.get("songCount", 20))]}})
            if ep == "getStarred2":
                with STATE_LOCK:
                    songs, albums, artists = set(STARRED), set(STARRED_ALBUMS), set(STARRED_ARTISTS)
                return self.send_json({"starred2": {
                    "artist": [{"id": a, "name": n, "coverArt": COVER_OF.get(a, a), "starred": iso(1)} for a, n in ARTISTS if a in artists],
                    "album": [album_json(a) for a in ALBUMS if a[0] in albums],
                    "song": live_all([SONG_BY_ID[x] for x in sorted(songs) if x in SONG_BY_ID])}})
            if ep == "getRandomSongs":
                return self.send_json({"randomSongs": {"song": live_all(random.sample(ALL_SONGS, min(int(p.get("size", 10)), len(ALL_SONGS))))}})
            if ep == "getSong":
                x = SONG_BY_ID.get(p.get("id"))
                return self.send_json({"song": live(x)}) if x else self.fail(70, "Song not found")
            if ep == "getLyricsBySongId":
                x = SONG_BY_ID.get(p.get("id"))
                key = (x["albumId"], x["track"] - 1) if x else None
                if not x or key not in LYRICS:
                    return self.send_json({"lyricsList": {"structuredLyrics": []}})
                return self.send_json({"lyricsList": {"structuredLyrics": [{"lang": "xxx", "synced": True, "line": lrc_lines(LYRICS[key], x["duration"])}]}})
            if ep == "getLyrics":
                return self.send_json({"lyrics": {"value": ""}})
            if ep == "getCoverArt":
                return self.send_file(os.path.join(media, p.get("id", "") + ".png"), "image/png")
            if ep == "stream":
                stem = "silence" if SILENT else "tone"
                sid = p.get("id", "")
                if sid in ODD_FORMATS and sid in SONG_BY_ID:
                    fmt = ODD_FORMATS[sid]
                    if fmt is None:
                        self.send_response(404); self.send_header("Content-Length", "0"); self.end_headers(); return
                    if p.get("format", "raw") == "raw" and "maxBitRate" not in p:
                        return self.send_file(os.path.join(media, f"{stem}.{fmt[0]}"), fmt[1])
                    # A transcode: the MP3, streamed whole (no byte ranges), as Navidrome sends one.
                    return self.send_file(os.path.join(media, f"{stem}.mp3"), "audio/mpeg", ranges=False)
                if not os.path.exists(os.path.join(media, f"{stem}.mp3")) and os.path.exists(os.path.join(media, f"{stem}.wav")):
                    return self.send_file(os.path.join(media, f"{stem}.wav"), "audio/wav")
                return self.send_file(os.path.join(media, f"{stem}.mp3"), "audio/mpeg")
            if ep in ("star", "unstar", "setRating"):
                entry = {"at": time.strftime("%Y-%m-%dT%H:%M:%S"), "endpoint": ep, "id": p.get("id"),
                         "albumId": p.get("albumId"), "artistId": p.get("artistId"),
                         "rating": int(p["rating"]) if "rating" in p else None}
                entry["refused"] = fail_writes
                if record:
                    with STATE_LOCK, open(record, "a") as f:
                        f.write(json.dumps(entry, ensure_ascii=False) + "\n")
                if fail_writes:
                    return self.fail(0, "This mock refuses writes (--fail-writes)")
                known = SONG_BY_ID
                with STATE_LOCK:
                    if ep == "setRating":
                        if p.get("id") not in known:
                            return self.fail(70, "Song not found")
                        r = max(0, min(5, int(p.get("rating", 0))))
                        if r == 0:
                            RATINGS.pop(p["id"], None)
                        else:
                            RATINGS[p["id"]] = r
                    else:
                        add = ep == "star"
                        for key, target in (("id", STARRED), ("albumId", STARRED_ALBUMS), ("artistId", STARRED_ARTISTS)):
                            if p.get(key):
                                (target.add if add else target.discard)(p[key])
                return self.send_json({})
            if ep in ("updatePlaylist", "createPlaylist", "deletePlaylist"):
                multi = parse_qs(q.query)
                songs = multi.get("songIdToAdd" if ep == "updatePlaylist" else "songId", [])
                removed = [int(x) for x in multi.get("songIndexToRemove", [])]
                entry = {"at": time.strftime("%Y-%m-%dT%H:%M:%S"), "endpoint": ep, "id": p.get("playlistId") or p.get("id"),
                         "name": p.get("name"), "songs": songs, "removed": removed, "refused": fail_writes}
                if record:
                    with STATE_LOCK, open(record, "a") as f:
                        f.write(json.dumps(entry, ensure_ascii=False) + "\n")
                if fail_writes:
                    return self.fail(0, "This mock refuses writes (--fail-writes)")
                known = SONG_BY_ID
                if any(x not in known for x in songs):
                    return self.fail(70, "Song not found")
                if ep == "deletePlaylist":
                    pid = p.get("id")
                    if not any(x[0] == pid for x in PLAYLISTS):
                        return self.fail(70, "Playlist not found")
                    if pid in OTHER_OWNER:
                        return self.fail(50, "Not the playlist's owner")
                    with STATE_LOCK:
                        PLAYLISTS[:] = [x for x in PLAYLISTS if x[0] != pid]
                        PLAYLIST_ENTRIES.pop(pid, None)
                    return self.send_json({})
                if ep == "updatePlaylist":
                    pid = p.get("playlistId")
                    pl = next((x for x in PLAYLISTS if x[0] == pid), None)
                    if not pl:
                        return self.fail(70, "Playlist not found")
                    if pid in OTHER_OWNER:
                        return self.fail(50, "Not the playlist's owner")
                    with STATE_LOCK:
                        ids = playlist_ids(pl)
                        for i in sorted(set(removed), reverse=True):
                            if 0 <= i < len(ids):
                                ids.pop(i)
                        ids.extend(songs)
                        new_name = (p.get("name") or "").strip()
                        if new_name:
                            i = next(k for k, x in enumerate(PLAYLISTS) if x[0] == pid)
                            PLAYLISTS[i] = (pid, new_name) + tuple(PLAYLISTS[i][2:])
                        PLAYLIST_CHANGED[pid] = now_iso()
                    return self.send_json({})
                name = p.get("name", "").strip()
                if not name:
                    return self.fail(10, "Missing name")
                with STATE_LOCK:
                    pid = f"pl-new-{int(time.time() * 1000) % 10_000_000}"
                    PLAYLISTS.append((pid, name, []))
                    PLAYLIST_ENTRIES[pid] = list(songs)
                    PLAYLIST_CHANGED[pid] = now_iso()
                return self.send_json({"playlist": playlist_json(PLAYLISTS[-1], True)})
            if ep == "createShare":
                ids = parse_qs(q.query).get("id", [])
                entry = {"at": time.strftime("%Y-%m-%dT%H:%M:%S"), "endpoint": ep, "ids": ids,
                         "description": p.get("description"), "refused": fail_writes or no_shares}
                if record:
                    with STATE_LOCK, open(record, "a") as f:
                        f.write(json.dumps(entry, ensure_ascii=False) + "\n")
                if fail_writes or no_shares:
                    return self.fail(50, "Sharing is not enabled")
                if not ids:
                    return self.fail(10, "Missing id")
                with STATE_LOCK:
                    SHARES.append(ids)
                    n = len(SHARES)
                host = self.headers.get("Host", "127.0.0.1")
                return self.send_json({"shares": {"share": [{"id": f"sh-{n}", "url": f"http://{host}/share/{n}",
                                                             "description": p.get("description", ""), "username": "demo",
                                                             "created": now_iso(), "visitCount": 0}]}})
            if ep in ("scrobble", "reportPlayback"):
                if record:
                    entry = {"at": time.strftime("%Y-%m-%dT%H:%M:%S"), "endpoint": ep, "id": p.get("id") or p.get("mediaId"),
                             "submission": p.get("submission"), "time": int(p["time"]) if "time" in p else None,
                             "state": p.get("state")}
                    with STATE_LOCK, open(record, "a") as f:
                        f.write(json.dumps(entry, ensure_ascii=False) + "\n")
                if ep == "scrobble" and p.get("id") not in SONG_BY_ID:
                    return self.fail(70, "Song not found")
                return self.send_json({})
            return self.fail(0, "Not in the mock: " + ep)
    return H

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=4534)
    ap.add_argument("--bind", default="127.0.0.1")
    ap.add_argument("--password", required=True)
    ap.add_argument("--media", required=True)
    ap.add_argument("--record", help="append each star / unstar / setRating as a JSON line to this file")
    ap.add_argument("--fail-writes", action="store_true", help="refuse every star / unstar / setRating")
    ap.add_argument("--scale", type=int, default=0, help="add this many made-up albums (~5 songs each), for large-library checks")
    ap.add_argument("--delay", type=int, default=0, help="answer every API call (not covers) this many ms late, like a server across a network")
    ap.add_argument("--quiet", action="store_true", help="don't print each request")
    ap.add_argument("--odd-formats", action="store_true", help="add an album with Opus / Ogg songs and a song whose stream fails")
    ap.add_argument("--silent", action="store_true", help="every stream is digital silence (for runs with the real player)")
    ap.add_argument("--no-shares", action="store_true", help="refuse createShare (a server with sharing off)")
    a = ap.parse_args()
    global QUIET, SILENT
    QUIET = a.quiet
    SILENT = a.silent
    if a.odd_formats:
        odd_formats()
    if a.scale:
        t0 = time.time()
        scale_library(a.scale)
        print(f"scaled library: {len(ALBUMS)} albums, {len(ALL_SONGS)} songs, {len(ARTISTS)} artists, {len(PLAYLISTS)} playlists "
              f"({time.time() - t0:.1f} s)", flush=True)
    make_media(a.media)
    # A deep accept queue: the app opens several cover connections at once, and Windows refuses a connection outright
    # once the default queue of 5 is full (Windows CI: most covers empty, ConnectException).
    class Server(ThreadingHTTPServer):
        request_queue_size = 128
    srv = Server((a.bind, a.port), handler(a.password, a.media, a.record, a.fail_writes, a.delay, a.no_shares))
    print(f"mock navidrome on http://{a.bind}:{a.port} (user {USER})", flush=True)
    srv.serve_forever()

if __name__ == "__main__":
    main()
