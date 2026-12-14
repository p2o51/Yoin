#!/usr/bin/env python3
"""Fake Google OAuth for the Mac app's cloud sync (development only; never Google).

Serves what the Mac's sign-in calls (desktopApp/.../sync/GoogleAuth.kt):
  GET  /authorize  -> 302 to the client's redirect (com.googleusercontent.apps.…:/oauthredirect) with a code
  POST /token      -> authorization_code (PKCE S256 checked) or refresh_token; access tokens are --access-token,
                      so iosApp/tools/sync/fake_drive.py (--token) accepts them

  python3 scripts/mac/mock_google_oauth.py --port 4536 --access-token x [--revoked]

Pair with: python3 iosApp/tools/sync/fake_drive.py --port 8765 --token x [--seed <file>] [--state <dir>]
and run the app with -Pyoin.google.authBase=http://127.0.0.1:4536 -Pyoin.google.driveBase=http://127.0.0.1:8765
(docs/mac-ui.md "Cloud sync").
"""
import argparse, base64, hashlib, json, secrets, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, quote, urlparse

CLIENT_ID = "747031130557-jc008vcot35888b7aj057fptkhd8lnkt.apps.googleusercontent.com"
REDIRECT = "com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt:/oauthredirect"
SCOPE = "https://www.googleapis.com/auth/drive.appdata"
CODES = {}
ARGS = None


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *a):
        sys.stderr.write("%s %s\n" % (self.command, urlparse(self.path).path))

    def reply(self, code, obj):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path)
        if u.path != "/authorize":
            return self.reply(404, {})
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        state = quote(q.get("state", ""))
        ok = (q.get("client_id") == CLIENT_ID and q.get("redirect_uri") == REDIRECT and q.get("scope") == SCOPE
              and q.get("code_challenge_method") == "S256" and q.get("code_challenge"))
        if ok:
            code = "code-" + secrets.token_hex(6)
            CODES[code] = q["code_challenge"]
            location = "%s?state=%s&code=%s&scope=%s" % (REDIRECT, state, code, quote(SCOPE, safe=""))
        else:
            location = "%s?error=invalid_request&state=%s" % (REDIRECT, state)
        self.send_response(302)
        self.send_header("Location", location)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_POST(self):
        if urlparse(self.path).path != "/token":
            return self.reply(404, {})
        n = int(self.headers.get("Content-Length") or 0)
        form = {k: v[0] for k, v in parse_qs(self.rfile.read(n).decode()).items()}
        if form.get("client_id") != CLIENT_ID or "client_secret" in form:
            return self.reply(401, {"error": "invalid_client"})
        grant = form.get("grant_type")
        if grant == "authorization_code":
            challenge = CODES.pop(form.get("code", ""), None)
            verifier = form.get("code_verifier", "").encode()
            expected = base64.urlsafe_b64encode(hashlib.sha256(verifier).digest()).rstrip(b"=").decode()
            if challenge is None or expected != challenge or form.get("redirect_uri") != REDIRECT:
                return self.reply(400, {"error": "invalid_grant", "error_description": "PKCE verification failed"})
            return self.reply(200, {"access_token": ARGS.access_token, "expires_in": 3599, "refresh_token": "fake-refresh",
                                    "scope": SCOPE, "token_type": "Bearer"})
        if grant == "refresh_token":
            if ARGS.revoked or form.get("refresh_token") != "fake-refresh":
                return self.reply(400, {"error": "invalid_grant", "error_description": "Token has been expired or revoked."})
            return self.reply(200, {"access_token": ARGS.access_token, "expires_in": 3599, "scope": SCOPE, "token_type": "Bearer"})
        self.reply(400, {"error": "unsupported_grant_type"})


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=4536)
    p.add_argument("--access-token", default="x")
    p.add_argument("--revoked", action="store_true")
    ARGS = p.parse_args()
    print("fake Google OAuth on 127.0.0.1:%d" % ARGS.port, flush=True)
    ThreadingHTTPServer(("127.0.0.1", ARGS.port), H).serve_forever()
