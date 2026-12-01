#!/usr/bin/env python3
"""A tiny mock Subsonic / Navidrome server for testing Yoin on Wear OS streaming (docs/wear.md, P2).

Never point it at, or copy data from, a real server. It serves one album and one playlist of generated tones
(ffmpeg), checks Subsonic token auth (t = md5(password + s)), and logs every request with u / t / s redacted.

    python3 scripts/wear/mock_subsonic.py --port 4533 --password <throwaway> --media /tmp/mock-media
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

USER = "test"
SONGS = [
    {"id": "tr-1", "title": "Mock Tone A", "track": 1, "freq": 440},
    {"id": "tr-2", "title": "Mock Tone B", "track": 2, "freq": 554},
    {"id": "tr-3", "title": "Mock Tone C", "track": 3, "freq": 659},
]
DURATION = 40  # seconds: long enough to count (half the song, 20 s), short enough to test quickly


def song_json(s):
    return {
        "id": s["id"], "parent": "al-1", "isDir": False, "title": s["title"], "album": "Mock Album",
        "artist": "Mock Artist", "track": s["track"], "duration": DURATION, "albumId": "al-1",
        "artistId": "ar-1", "coverArt": "al-1", "suffix": "mp3", "contentType": "audio/mpeg", "type": "music",
    }


def make_media(folder):
    os.makedirs(folder, exist_ok=True)
    for s in SONGS:
        path = os.path.join(folder, s["id"] + ".mp3")
        if not os.path.exists(path):
            subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i",
                            f"sine=frequency={s['freq']}:duration={DURATION}", "-b:a", "128k", path], check=True)
    cover = os.path.join(folder, "cover.png")
    if not os.path.exists(cover):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i",
                        "gradients=s=454x454:c0=0x3F5079:c1=0xD6A63C:d=1", "-frames:v", "1", cover], check=True)


def redact(path):
    q = urlparse(path)
    params = parse_qs(q.query)
    shown = {k: ("REDACTED" if k in ("u", "t", "s", "p") else v[0]) for k, v in params.items()}
    return q.path + " " + json.dumps(shown, sort_keys=True)


def handler(password, media, log):
    class H(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def send_json(self, body):
            data = json.dumps({"subsonic-response": {"status": "ok", "version": "1.16.1", "type": "navidrome",
                                                     "serverVersion": "mock", "openSubsonic": True, **body}}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def fail(self, code, message):
            data = json.dumps({"subsonic-response": {"status": "failed", "version": "1.16.1",
                                                     "error": {"code": code, "message": message}}}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(data)

        def send_file(self, path, mime):
            size = os.path.getsize(path)
            start, end = 0, size - 1
            rng = self.headers.get("Range")
            if rng and rng.startswith("bytes="):
                a, _, b = rng[6:].partition("-")
                start = int(a) if a else 0
                end = int(b) if b else size - 1
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            else:
                self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            self.end_headers()
            with open(path, "rb") as f:
                f.seek(start)
                self.wfile.write(f.read(end - start + 1))

        def do_GET(self):
            log.write(redact(self.path) + "\n")
            log.flush()
            q = urlparse(self.path)
            p = {k: v[0] for k, v in parse_qs(q.query).items()}
            endpoint = q.path.rsplit("/", 1)[-1].removesuffix(".view")
            if "p" in p:
                return self.fail(41, "Plain passwords are not accepted by this mock")
            if p.get("u") != USER or p.get("t") != hashlib.md5((password + p.get("s", "")).encode()).hexdigest():
                return self.fail(40, "Wrong username or password")
            if endpoint == "ping":
                return self.send_json({})
            if endpoint == "getOpenSubsonicExtensions":
                return self.send_json({"openSubsonicExtensions": []})
            if endpoint == "getAlbum":
                if p.get("id") != "al-1":
                    return self.fail(70, "Album not found")
                return self.send_json({"album": {"id": "al-1", "name": "Mock Album", "artist": "Mock Artist",
                                                 "artistId": "ar-1", "coverArt": "al-1", "songCount": len(SONGS),
                                                 "duration": DURATION * len(SONGS),
                                                 "song": [song_json(s) for s in SONGS]}})
            if endpoint == "getPlaylist":
                return self.send_json({"playlist": {"id": "pl-1", "name": "Mock Playlist", "owner": USER,
                                                    "songCount": 2, "entry": [song_json(s) for s in SONGS[::-1][:2]]}})
            if endpoint == "getSong":
                s = next((s for s in SONGS if s["id"] == p.get("id")), None)
                return self.send_json({"song": song_json(s)}) if s else self.fail(70, "Song not found")
            if endpoint == "stream":
                s = next((s for s in SONGS if s["id"] == p.get("id")), None)
                if not s:
                    return self.fail(70, "Song not found")
                return self.send_file(os.path.join(media, s["id"] + ".mp3"), "audio/mpeg")
            if endpoint == "getCoverArt":
                return self.send_file(os.path.join(media, "cover.png"), "image/png")
            if endpoint in ("scrobble", "star", "unstar", "setRating"):
                return self.send_json({})
            return self.fail(0, "Not in the mock: " + endpoint)

    return H


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=4533)
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--password", required=True)
    parser.add_argument("--media", required=True)
    parser.add_argument("--log", default="-")
    args = parser.parse_args()
    make_media(args.media)
    log = sys.stdout if args.log == "-" else open(args.log, "a")
    server = ThreadingHTTPServer((args.bind, args.port), handler(args.password, args.media, log))
    print(f"mock subsonic on http://{args.bind}:{args.port} (user {USER})", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
