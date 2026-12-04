#!/usr/bin/env python3
"""A fake Spotify (accounts service + Web API + a Connect player) for the Mac app (desktopApp). Never real Spotify.

Everything is invented — the albums, artists and playlists of mock_subsonic_desktop.py (same generated covers),
served as Spotify JSON — and nothing plays: the "player" is a clock. The app points at it with
-Pyoin.spotify.apiBase / -Pyoin.spotify.authBase (docs/mac-ui.md, "Spotify"), so a run never reaches Spotify,
never signs in to a real account, and never opens or drives the Spotify app: Open Spotify posts /_dev/open-spotify
here instead, which adds this Mac's "Spotify app" device.

    python3 scripts/mac/mock_spotify_desktop.py --port 4535 --media /tmp/yoin-mock
    ./gradlew :desktopApp:run -Pyoin.spotify.apiBase=http://127.0.0.1:4535 -Pyoin.spotify.authBase=http://127.0.0.1:4535 \
        -Pyoin.dev.spotify=fake-client-id -Pyoin.fakePlayer=1 -Pyoin.desktop.dataDir=/tmp/yoin-spotify-ui

PKCE is checked (S256 of the verifier against the challenge of /authorize). --free answers the player commands
403 PREMIUM_REQUIRED, as Spotify does for a free account; --no-device starts with no Connect device (only the
speaker, and this Mac's app after Open Spotify); --rate-limit N answers every Nth API call 429 (Retry-After 2);
--record <file> appends each request as a JSON line {"at", "method", "path", "query"} (never the Authorization header).
"""
import argparse, base64, hashlib, json, os, subprocess, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mock_subsonic_desktop as lib  # noqa: E402  (the made-up catalogue and its covers)

ARTIST_NAME = dict(lib.ARTISTS)
LOCK = threading.Lock()


def mac_name():
    try:
        return subprocess.run(["/usr/sbin/scutil", "--get", "ComputerName"], capture_output=True, text=True, timeout=3).stdout.strip() or "This Mac"
    except Exception:
        return "This Mac"


def track_id(aid, i):
    return f"{aid}-t{i + 1}"


def durations(al):
    return [s["duration"] * 1000 for s in lib.songs_of(al)]


class State:
    def __init__(self, base, no_device, free):
        self.base = base
        self.free = free
        self.access = "fake-at-1"
        self.refresh = "fake-rt-1"
        self.n = 1
        self.codes = {}
        self.devices = [{"id": "dev-speaker", "name": "Living Room", "type": "Speaker", "volume_percent": 35}]
        self.mac = {"id": "dev-mac", "name": mac_name(), "type": "Computer", "volume_percent": 60}
        if not no_device:
            self.devices.insert(0, self.mac)
        self.active = None
        self.playing = False
        self.track = None
        self.progress = 0
        self.at = time.time()
        self.shuffle = False
        self.repeat = "context"
        self.context = []
        self.queue = []
        self.saved = {"spotify:track:al-yehang-t1", "spotify:track:al-harbor-t2", "spotify:track:al-glass-t9",
                      "spotify:track:al-slow-t1", "spotify:track:al-north-t3"}

    # The player's clock: progress moves while playing; at a song's end the next one plays.
    def tick(self):
        now = time.time()
        if self.playing and self.track:
            self.progress += int((now - self.at) * 1000)
            while self.track and self.progress >= self.duration(self.track):
                self.progress -= self.duration(self.track)
                if self.repeat == "track":
                    continue
                self.advance(1, wrap=self.repeat == "context")
                if not self.track:
                    self.playing = False
                    break
        self.at = now

    def duration(self, uri):
        tid = uri.rsplit(":", 1)[-1]
        aid, _, n = tid.rpartition("-t")
        al = lib.ALBUM_BY_ID.get(aid)
        return durations(al)[int(n) - 1] if al else 200_000

    def advance(self, by, wrap=True):
        if by > 0 and self.queue:
            self.track = self.queue.pop(0)
        elif self.context:
            i = self.context.index(self.track) if self.track in self.context else -1
            j = i + by
            if 0 <= j < len(self.context):
                self.track = self.context[j]
            elif wrap:
                self.track = self.context[j % len(self.context)]
            else:
                self.track = None
        self.progress = 0


def album_obj(al, full=False, s=None):
    aid, name, arid, year, cols, motif, titles, added, played, plays = al
    d = {"id": aid, "name": name, "uri": f"spotify:album:{aid}", "album_type": "album", "total_tracks": len(titles),
         "release_date": f"{year}-03-01", "release_date_precision": "day",
         "images": [{"url": f"{s.base}/img/{aid}.png", "width": 600, "height": 600}],
         "artists": [{"id": arid, "name": ARTIST_NAME[arid], "uri": f"spotify:artist:{arid}"}]}
    if full:
        d["label"] = "Harbor Records"
        d["genres"] = ["indie"]
        d["tracks"] = page([track_obj(al, i, s, with_album=False) for i in range(len(titles))], 0, 50)
    return d


def track_obj(al, i, s, with_album=True):
    aid, name, arid, *_ = al
    d = {"id": track_id(aid, i), "name": al[6][i], "uri": f"spotify:track:{track_id(aid, i)}", "type": "track",
         "duration_ms": durations(al)[i], "track_number": i + 1, "disc_number": 1, "is_local": False,
         "artists": [{"id": arid, "name": ARTIST_NAME[arid], "uri": f"spotify:artist:{arid}"}]}
    if with_album:
        d["album"] = album_obj(al, s=s)
    return d


def track_by_uri(uri, s):
    tid = uri.rsplit(":", 1)[-1]
    aid, _, n = tid.rpartition("-t")
    al = lib.ALBUM_BY_ID.get(aid)
    return track_obj(al, int(n) - 1, s) if al else None


def page(items, offset, limit):
    total = len(items)
    return {"items": items[offset:offset + limit], "total": total, "offset": offset, "limit": limit,
            "next": None if offset + limit >= total else f"offset={offset + limit}"}


def playlist_entries(p):
    return [(al, i) for aid in p[2] for al in [lib.ALBUM_BY_ID[aid]] for i in range(len(al[6]))][:24]


def playlist_obj(p, s):
    pid, name, albums = p
    return {"id": pid, "name": name, "uri": f"spotify:playlist:{pid}", "description": "",
            "images": [{"url": f"{s.base}/img/{albums[0]}.png", "width": 600}],
            "owner": {"id": "demo", "display_name": "Demo"}, "items": {"total": len(playlist_entries(p))}}


def handler(s, media, record):
    class H(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        calls = [0]

        def log_message(self, *a):
            pass

        def reply(self, code, body=None, headers=None):
            data = b"" if body is None else (body if isinstance(body, bytes) else json.dumps(body).encode())
            self.send_response(code)
            for k, v in (headers or {}).items():
                self.send_header(k, v)
            if body is not None and not isinstance(body, bytes):
                self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def err(self, code, msg, reason=None):
            e = {"status": code, "message": msg}
            if reason:
                e["reason"] = reason
            self.reply(code, {"error": e})

        def do_GET(self): self.route("GET")
        def do_PUT(self): self.route("PUT")
        def do_POST(self): self.route("POST")
        def do_DELETE(self): self.route("DELETE")

        def route(self, m):
            u = urlparse(self.path)
            q = {k: v[0] for k, v in parse_qs(u.query).items()}
            n = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(n).decode() if n else ""
            p = u.path
            if p.startswith("/img/"):
                f = os.path.join(media, os.path.basename(p))
                if not os.path.exists(f):
                    return self.reply(404, b"")
                return self.reply(200, open(f, "rb").read(), {"Content-Type": "image/png"})
            if p == "/authorize":
                code = f"code-{len(s.codes) + 1}"
                s.codes[code] = q.get("code_challenge", "")
                return self.reply(302, b"", {"Location": f"{q['redirect_uri']}?code={code}&state={q.get('state', '')}"})
            if p == "/api/token":
                f = {k: v[0] for k, v in parse_qs(body).items()}
                if f.get("grant_type") == "authorization_code":
                    ch = s.codes.pop(f.get("code"), None)
                    verifier = f.get("code_verifier", "").encode()
                    if ch is None or base64.urlsafe_b64encode(hashlib.sha256(verifier).digest()).rstrip(b"=").decode() != ch:
                        return self.reply(400, {"error": "invalid_grant", "error_description": "code_verifier was incorrect"})
                elif f.get("grant_type") == "refresh_token":
                    if f.get("refresh_token") != s.refresh:
                        return self.reply(400, {"error": "invalid_grant", "error_description": "Refresh token revoked"})
                    s.n += 1
                    s.access, s.refresh = f"fake-at-{s.n}", f"fake-rt-{s.n}"
                return self.reply(200, {"access_token": s.access, "token_type": "Bearer", "expires_in": 3600,
                                        "refresh_token": s.refresh, "scope": " ".join([
                                            "user-read-private", "user-library-read", "user-library-modify", "playlist-read-private",
                                            "user-follow-read", "user-modify-playback-state", "user-read-playback-state",
                                            "user-read-recently-played"])})
            if p == "/_dev/open-spotify":
                with LOCK:
                    if s.mac not in s.devices:
                        s.devices.insert(0, s.mac)
                print("fake: 'Spotify' opened on this Mac (device added)", flush=True)
                return self.reply(204)
            if not p.startswith("/v1/"):
                return self.reply(404, b"")
            if record:
                with open(record, "a") as fh:
                    fh.write(json.dumps({"at": time.time(), "method": m, "path": p, "query": q}) + "\n")
            H.calls[0] += 1
            if s.rate_every and H.calls[0] % s.rate_every == 0:
                return self.reply(429, {"error": {"status": 429, "message": "API rate limit exceeded"}}, {"Retry-After": "2"})
            if self.headers.get("Authorization") != f"Bearer {s.access}":
                return self.err(401, "The access token expired")
            with LOCK:
                s.tick()
                return self.api(m, p[4:], q, body)

        def api(self, m, p, q, body):
            off, lim = int(q.get("offset", 0)), int(q.get("limit", 20))
            if p == "me":
                return self.reply(200, {"id": "demo", "display_name": "Demo Listener", "product": "free" if s.free else "premium"})
            if p == "me/albums":
                items = [{"added_at": lib.iso(al[7]), "album": album_obj(al, True, s)} for al in sorted(lib.ALBUMS, key=lambda a: a[7])]
                return self.reply(200, page(items, off, lim))
            if p == "me/tracks":
                items = [{"added_at": lib.iso(i + 1), "track": track_by_uri(u, s)} for i, u in enumerate(sorted(s.saved))]
                return self.reply(200, page(items, off, lim))
            if p == "me/playlists":
                return self.reply(200, page([playlist_obj(pl, s) for pl in lib.PLAYLISTS], off, lim))
            if p == "me/following":
                arts = [{"id": a, "name": nm, "uri": f"spotify:artist:{a}", "images": [{"url": f"{s.base}/img/{a}.png", "width": 600}]} for a, nm in lib.ARTISTS[:4]]
                return self.reply(200, {"artists": {"items": arts, "next": None}})
            if p == "me/player/recently-played":
                items = [{"track": track_obj(al, 0, s), "played_at": lib.iso(al[8])} for al in lib.ALBUMS if al[8] is not None]
                items.sort(key=lambda x: x["played_at"], reverse=True)
                return self.reply(200, {"items": items[:lim], "next": None})
            if p.startswith("albums/"):
                parts = p.split("/")
                al = lib.ALBUM_BY_ID.get(parts[1])
                if not al:
                    return self.err(404, "Non existing id")
                if len(parts) == 3:
                    return self.reply(200, page([track_obj(al, i, s, False) for i in range(len(al[6]))], off, lim))
                return self.reply(200, album_obj(al, True, s))
            if p.startswith("artists/"):
                parts = p.split("/")
                name = ARTIST_NAME.get(parts[1])
                if not name:
                    return self.err(404, "Non existing id")
                if len(parts) == 3:
                    return self.reply(200, page([album_obj(al, s=s) for al in lib.ALBUMS if al[2] == parts[1]], off, lim))
                return self.reply(200, {"id": parts[1], "name": name, "uri": f"spotify:artist:{parts[1]}",
                                        "images": [{"url": f"{s.base}/img/{parts[1]}.png", "width": 600}]})
            if p.startswith("playlists/"):
                parts = p.split("/")
                pl = next((x for x in lib.PLAYLISTS if x[0] == parts[1]), None)
                if not pl:
                    return self.err(404, "Not found")
                entries = [{"added_at": lib.iso(3), "item": track_obj(al, i, s)} for al, i in playlist_entries(pl)]
                if len(parts) == 3:
                    return self.reply(200, page(entries, off, lim))
                d = playlist_obj(pl, s)
                d["items"] = page(entries, 0, 50)
                return self.reply(200, d)
            if p == "search":
                t = q.get("q", "").lower()
                als = [al for al in lib.ALBUMS if t in al[1].lower() or t in ARTIST_NAME[al[2]].lower()]
                trs = [(al, i) for al in lib.ALBUMS for i, n in enumerate(al[6]) if t in n.lower()]
                return self.reply(200, {
                    "tracks": page([track_obj(al, i, s) for al, i in trs][:10], 0, 10),
                    "albums": page([album_obj(al, s=s) for al in als][:10], 0, 10),
                    "artists": page([{"id": a, "name": nm, "images": []} for a, nm in lib.ARTISTS if t in nm.lower()], 0, 10),
                    "playlists": page([playlist_obj(pl, s) for pl in lib.PLAYLISTS if t in pl[1].lower()], 0, 10)})
            if p == "me/library/contains":
                return self.reply(200, [u in s.saved for u in q.get("uris", "").split(",")])
            if p == "me/library":
                for u in q.get("uris", "").split(","):
                    (s.saved.add if m == "PUT" else s.saved.discard)(u)
                print(f"fake: {'saved' if m == 'PUT' else 'removed'} {q.get('uris')}", flush=True)
                return self.reply(200, b"")
            return self.player(m, p, q, body)

        def player(self, m, p, q, body):
            dev = lambda d: {**d, "is_active": d["id"] == s.active, "is_restricted": False, "is_private_session": False}
            if p == "me/player/devices":
                return self.reply(200, {"devices": [dev(d) for d in s.devices]})
            if p == "me/player" and m == "GET":
                d = next((x for x in s.devices if x["id"] == s.active), None)
                if not d:
                    return self.reply(204)
                return self.reply(200, {"device": dev(d), "is_playing": s.playing, "progress_ms": s.progress,
                                        "shuffle_state": s.shuffle, "repeat_state": s.repeat,
                                        "item": track_by_uri(s.track, s) if s.track else None,
                                        "context": None})
            if p == "me/player/queue" and m == "GET":
                i = s.context.index(s.track) if s.track in s.context else -1
                nxt = s.queue + s.context[i + 1:]
                return self.reply(200, {"currently_playing": track_by_uri(s.track, s) if s.track else None,
                                        "queue": [track_by_uri(u, s) for u in nxt[:20]]})
            if s.free:
                return self.err(403, "Player command failed: Premium required", "PREMIUM_REQUIRED")
            target = q.get("device_id") or s.active
            if p == "me/player" and m == "PUT":
                b = json.loads(body or "{}")
                s.active = b.get("device_ids", [None])[0]
                if b.get("play"):
                    s.playing = True
                print(f"fake: playback moved to {s.active}", flush=True)
                return self.reply(204)
            if not target or not any(d["id"] == target for d in s.devices):
                return self.err(404, "Player command failed: No active device found", "NO_ACTIVE_DEVICE")
            s.active = target
            if p == "me/player/play":
                if body:
                    b = json.loads(body)
                    ctx = b.get("context_uri")
                    if ctx and ctx.startswith("spotify:album:"):
                        al = lib.ALBUM_BY_ID[ctx.rsplit(":", 1)[-1]]
                        s.context = [f"spotify:track:{track_id(al[0], i)}" for i in range(len(al[6]))]
                    elif ctx and ctx.startswith("spotify:playlist:"):
                        pl = next(x for x in lib.PLAYLISTS if x[0] == ctx.rsplit(":", 1)[-1])
                        s.context = [f"spotify:track:{track_id(al[0], i)}" for al, i in playlist_entries(pl)]
                    elif ctx == "spotify:collection:tracks":
                        s.context = sorted(s.saved)
                    else:
                        s.context = b.get("uris", [])
                    off = b.get("offset") or {}
                    s.track = off.get("uri") or s.context[off.get("position", 0)]
                    s.progress = b.get("position_ms", 0)
                    print(f"fake: play {ctx or 'uris'} at {s.track} on {target}", flush=True)
                s.playing = True
            elif p == "me/player/pause":
                s.playing = False
            elif p == "me/player/next":
                s.advance(1)
            elif p == "me/player/previous":
                s.advance(-1)
            elif p == "me/player/seek":
                s.progress = int(q["position_ms"])
            elif p == "me/player/shuffle":
                s.shuffle = q["state"] == "true"
            elif p == "me/player/repeat":
                s.repeat = q["state"]
            elif p == "me/player/volume":
                next(d for d in s.devices if d["id"] == target)["volume_percent"] = int(q["volume_percent"])
            elif p == "me/player/queue" and m == "POST":
                s.queue.append(q["uri"])
                print(f"fake: queued {q['uri']}", flush=True)
            else:
                return self.err(404, "Service not found")
            return self.reply(204)
    return H


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=4535)
    ap.add_argument("--bind", default="127.0.0.1")
    ap.add_argument("--media", required=True)
    ap.add_argument("--free", action="store_true", help="a free account: player commands answer 403 PREMIUM_REQUIRED")
    ap.add_argument("--no-device", action="store_true", help="no Spotify app on this Mac until /_dev/open-spotify")
    ap.add_argument("--rate-limit", type=int, default=0, help="answer every Nth API call 429 (Retry-After 2)")
    ap.add_argument("--record", help="append each API request (method, path, query) as a JSON line")
    a = ap.parse_args()
    lib.make_media(a.media)
    base = f"http://{a.bind}:{a.port}"
    s = State(base, a.no_device, a.free)
    s.rate_every = a.rate_limit
    srv = ThreadingHTTPServer((a.bind, a.port), handler(s, a.media, a.record))
    print(f"fake spotify on {base} (devices: {', '.join(d['name'] for d in s.devices)})", flush=True)
    srv.serve_forever()


if __name__ == "__main__":
    main()
