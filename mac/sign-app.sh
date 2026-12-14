#!/bin/bash
# Signs the packaged Compose desktop app (Yoin.app) with a local "Apple Development" identity so that
# MusicKit derives the Apple Music developer token from the app's signature + bundle id
# (com.gpo.yoin.mac, team M75T74PTC4; see docs/mac-player.md). No provisioning profile, no
# entitlements, no hardened runtime: that combination is what the spike verified for a dev build.
#
#   mac/sign-app.sh [path/to/Yoin.app]       (default: desktopApp/build/compose/binaries/main/app/Yoin.app)
#   YOIN_SIGN_IDENTITY=<SHA-1 or name> mac/sign-app.sh …    to pick another identity
#
# Normally run through Gradle: ./gradlew :desktopApp:signMacApp -Pyoin.jpackageJdk=…
set -euo pipefail

APP="${1:-$(cd "$(dirname "$0")/.." && pwd)/desktopApp/build/compose/binaries/main/app/Yoin.app}"
[ -d "$APP/Contents" ] || { echo "sign-app: no app bundle at $APP" >&2; exit 1; }

IDENTITY="${YOIN_SIGN_IDENTITY:-}"
if [ -z "$IDENTITY" ]; then
  # By SHA-1: the keychain can hold several certificates with the same "Apple Development: …" name.
  IDENTITY="$(security find-identity -v -p codesigning | awk '/"Apple Development: /{ print $2; exit }')"
fi
[ -n "$IDENTITY" ] || { echo "sign-app: no valid Apple Development identity in the keychain" >&2; exit 1; }

BUNDLE_ID="$(/usr/libexec/PlistBuddy -c 'Print CFBundleIdentifier' "$APP/Contents/Info.plist")"
echo "sign-app: signing $(basename "$APP") ($BUNDLE_ID) with $(security find-identity -v -p codesigning | grep -F "$IDENTITY" | sed -E 's/.*"(.*)"/\1/' | head -1)"

sign() { codesign --force --timestamp=none --sign "$IDENTITY" "$@"; }

# Inside out: every Mach-O file (dylibs, jspawnhelper, the launcher), then the runtime bundle, then the app.
while IFS= read -r -d '' f; do
  if file -b "$f" | grep -q "Mach-O"; then sign "$f" 2>/dev/null; fi
done < <(find "$APP/Contents" -type f \( -name '*.dylib' -o -name '*.jnilib' -o -perm -u+x \) -print0)
[ -d "$APP/Contents/runtime" ] && sign "$APP/Contents/runtime"
sign "$APP"

codesign --verify --deep --strict "$APP"
codesign -dv "$APP" 2>&1 | grep -E '^(Identifier|TeamIdentifier|Signature)=' | sed 's/^/sign-app: /'
