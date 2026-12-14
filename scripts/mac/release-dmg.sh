#!/bin/bash
# Builds the notarizable Yoin for Mac DMG (Mac 0.8 WP8; docs/mac-ui.md "Release DMG"):
#
#   1. :desktopApp:patchMacInfoPlist (createDistributable, then CFBundleShortVersionString 0.8.0 / CFBundleVersion),
#      copied to a staging folder so the Gradle output stays as Gradle made it.
#   2. Signs inside out with the Developer ID Application identity, hardened runtime and a secure timestamp:
#      the native libraries inside jars (JNA's libjnidispatch; extracted, signed, put back), every loose Mach-O
#      (skiko, the Swift player, the runtime's dylibs and jspawnhelper), the runtime bundle, then the app with
#      mac/entitlements.plist. codesign --verify --deep --strict, spctl -a -t exec.
#   3. Pre-flight like Apple's: every Mach-O in the bundle and in its jars must be signed by the team, hardened and
#      timestamped (codesign -dv --verbose=4); the list goes to <out>/<name>.preflight.txt. Any miss stops the run.
#   4. With the notarytool keychain profile (yoin-notary): notarizes the zipped app and staples it, then the DMG.
#   5. DMG (hdiutil: Yoin.app + an Applications link, volume "Yoin <version>"), signed; stapled when notarized.
#
#   scripts/mac/release-dmg.sh [--out DIR] [--skip-build] [--no-notarize] [--copy-to DIR]
#
#   --out DIR       where the DMG and its logs go (default: <main checkout>/release/mac, git-ignored)
#   --skip-build    sign what desktopApp/build/compose/binaries/main/app/Yoin.app already holds
#   --no-notarize   stop before submitting, even when the profile exists
#   --copy-to DIR   also copy the finished DMG there
#
#   YOIN_SIGN_IDENTITY   SHA-1 or name of the identity (default: the Developer ID Application of team M75T74PTC4)
#   YOIN_NOTARY_PROFILE  keychain profile name (default: yoin-notary)
#   YOIN_JPACKAGE_JDK    JDK with jpackage (default: ~/.gradle/jdks/jbrsdk-25/Contents/Home, JBR SDK 25)
#
# The notary credentials stay in the login Keychain: the owner creates the profile once with
#   xcrun notarytool store-credentials yoin-notary --apple-id <Apple ID> --team-id M75T74PTC4
# (an app-specific password). This script only ever passes --keychain-profile; it never reads or prints them.
# Without the profile it builds and signs everything, writes <name>-unnotarized.dmg, says so and exits 2.
set -euo pipefail

TEAM_ID="M75T74PTC4"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
ENTITLEMENTS="$REPO/mac/entitlements.plist"
PROFILE="${YOIN_NOTARY_PROFILE:-yoin-notary}"
JPACKAGE_JDK="${YOIN_JPACKAGE_JDK:-$HOME/.gradle/jdks/jbrsdk-25/Contents/Home}"
BUILT_APP="$REPO/desktopApp/build/compose/binaries/main/app/Yoin.app"
WORK="$REPO/desktopApp/build/mac-release"

OUT=""; SKIP_BUILD=0; NOTARIZE=1; COPY_TO=""
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="$2"; shift 2 ;;
    --skip-build) SKIP_BUILD=1; shift ;;
    --no-notarize) NOTARIZE=0; shift ;;
    --copy-to) COPY_TO="$2"; shift 2 ;;
    -h|--help) sed -n '2,29p' "$0"; exit 0 ;;
    *) echo "release-dmg: unknown option $1" >&2; exit 64 ;;
  esac
done

say() { printf '\n== %s\n' "$*"; }
die() { echo "release-dmg: $*" >&2; exit 1; }

[ "$(uname -s)" = Darwin ] || die "macOS only"
[ -f "$ENTITLEMENTS" ] || die "no entitlements at $ENTITLEMENTS"
if [ -z "$OUT" ]; then
  # The main checkout's release/ (git-ignored), also from a linked worktree.
  OUT="$(cd "$(dirname "$(git -C "$REPO" rev-parse --path-format=absolute --git-common-dir)")" && pwd)/release/mac"
fi
mkdir -p "$OUT"

# ---- Identity ------------------------------------------------------------------------------------------------
IDENTITY="${YOIN_SIGN_IDENTITY:-}"
if [ -z "$IDENTITY" ]; then
  # By SHA-1, as mac/sign-app.sh: the name can be ambiguous.
  IDENTITY="$(security find-identity -v -p codesigning | awk -v t="($TEAM_ID)\"" '/"Developer ID Application: / && index($0, t) { print $2; exit }')"
fi
[ -n "$IDENTITY" ] || die "no valid 'Developer ID Application: … ($TEAM_ID)' identity in the keychain"
IDENTITY_NAME="$(security find-identity -v -p codesigning | grep -F "$IDENTITY" | sed -E 's/.*"(.*)"/\1/' | head -1)"
echo "release-dmg: signing as $IDENTITY_NAME"

# ---- 1. Build ------------------------------------------------------------------------------------------------
SHA="$(git -C "$REPO" rev-parse --short=9 HEAD)"
[ -z "$(git -C "$REPO" status --porcelain --untracked-files=no)" ] || SHA="$SHA-dirty"
if [ "$SKIP_BUILD" = 0 ]; then
  say "Build (createDistributable + patchMacInfoPlist)"
  [ -x "$JPACKAGE_JDK/bin/jpackage" ] || die "no jpackage in $JPACKAGE_JDK (set YOIN_JPACKAGE_JDK)"
  if [ -z "${JAVA_HOME:-}" ] || [ ! -x "${JAVA_HOME}/bin/java" ]; then
    # Gradle itself needs a JDK; Android Studio's JBR is the one docs/mac-ui.md uses.
    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  fi
  (cd "$REPO" && ./gradlew :desktopApp:patchMacInfoPlist -Pyoin.jpackageJdk="$JPACKAGE_JDK" --console=plain -q)
fi
[ -d "$BUILT_APP/Contents" ] || die "no app bundle at $BUILT_APP"
VERSION="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$BUILT_APP/Contents/Info.plist")"
BUILD_NO="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$BUILT_APP/Contents/Info.plist")"
case "$VERSION" in 1.0.0|"") die "Info.plist still says $VERSION: patchMacInfoPlist didn't run" ;; esac
NAME="Yoin-$VERSION-$SHA"
echo "release-dmg: Yoin $VERSION ($BUILD_NO), $NAME"

rm -rf "$WORK"; mkdir -p "$WORK/stage" "$WORK/jars"
APP="$WORK/stage/Yoin.app"
ditto "$BUILT_APP" "$APP"
# jpackage's ad-hoc signature and Finder metadata go; extended attributes would break the seal.
chmod -R u+w "$APP"   # the runtime's legal/ files come read-only
xattr -cr "$APP"

is_macho() { file -b "$1" | grep -q '^Mach-O'; }
sign() { # hardened runtime + secure timestamp; quiet unless codesign fails
  local out
  out="$(codesign --force --options runtime --timestamp --sign "$IDENTITY" "$@" 2>&1)" \
    || { echo "$out" >&2; die "codesign failed on ${*: -1}"; }
}

# ---- 2. Sign -------------------------------------------------------------------------------------------------
say "Sign native libraries inside jars"
# Every Mach-O inside a jar (not only by name): extracted, signed, written back at the same path, so JNA still
# finds libjnidispatch where it looks. Classes aren't extracted (they're never Mach-O).
jar_machos() { # <jar> <dir>: extracts the jar's non-class files into <dir>, prints its Mach-O entries
  rm -rf "$2"; mkdir -p "$2"
  unzip -q -o "$1" -x '*.class' -d "$2" 2>/dev/null || true
  (cd "$2" && find . -type f -exec file {} + | grep -v '(for architecture' | grep -E ':[[:space:]]+Mach-O' | sed -E 's|^\./||; s|:[[:space:]]+Mach-O.*$||') || true
}
for jar in "$APP"/Contents/app/*.jar; do
  dir="$WORK/jars/$(basename "$jar" .jar)"
  changed=()
  while IFS= read -r e; do
    [ -n "$e" ] || continue
    sign "$dir/$e"
    changed+=("$e")
  done < <(jar_machos "$jar" "$dir")
  if [ ${#changed[@]} -gt 0 ]; then
    (cd "$dir" && zip -q -X "$jar" "${changed[@]}")
    echo "  $(basename "$jar"): ${changed[*]}"
  fi
done

say "Sign loose Mach-O files (inside out)"
# Everything but the launcher, which is signed with the bundle (and its entitlements) last.
while IFS= read -r -d '' f; do
  if [ "$f" = "$APP/Contents/MacOS/Yoin" ]; then continue; fi
  if is_macho "$f"; then sign "$f"; echo "  ${f#"$APP"/}"; fi
done < <(find "$APP/Contents" -type f -print0)
# The jlinked runtime is a bundle of its own (Contents/runtime/Contents/Info.plist): sealed before the app.
sign "$APP/Contents/runtime"
sign --entitlements "$ENTITLEMENTS" "$APP"

say "Verify"
codesign --verify --deep --strict --verbose=2 "$APP"
codesign -d --entitlements - --xml "$APP" 2>/dev/null | plutil -p - || true
# Before notarization spctl says "rejected (Unnotarized Developer ID)"; afterwards "accepted, Notarized Developer ID".
spctl -a -t exec -vv "$APP" 2>&1 || true

# ---- 3. Pre-flight -------------------------------------------------------------------------------------------
say "Pre-flight: every Mach-O signed by $TEAM_ID, hardened, timestamped"
REPORT="$OUT/$NAME.preflight.txt"
CHECK="$WORK/check"; rm -rf "$CHECK"; mkdir -p "$CHECK"
problems=0; count=0
check_one() { # <file> <label>
  local info flags
  info="$(codesign -dv --verbose=4 "$1" 2>&1)" || { echo "UNSIGNED      $2" | tee -a "$REPORT"; problems=$((problems + 1)); return; }
  flags="$(sed -n 's/^CodeDirectory .*flags=\([^ ]*\).*/\1/p' <<< "$info")"
  local miss=""
  grep -q "^TeamIdentifier=$TEAM_ID$" <<< "$info" || miss="$miss team"
  grep -q '^Authority=Developer ID Application' <<< "$info" || miss="$miss developer-id"
  grep -q 'runtime' <<< "$flags" || miss="$miss hardened-runtime"
  grep -q '^Timestamp=' <<< "$info" || miss="$miss secure-timestamp"
  if [ -n "$miss" ]; then
    echo "MISSING:$miss  $2 ($flags)" | tee -a "$REPORT"; problems=$((problems + 1))
  else
    echo "ok  $flags  $2" >> "$REPORT"
  fi
  count=$((count + 1))
}
{ echo "Pre-flight for $NAME ($(date -u +%Y-%m-%dT%H:%M:%SZ)), identity: $IDENTITY_NAME"; } > "$REPORT"
check_one "$APP" "Yoin.app (bundle)"
while IFS= read -r -d '' f; do
  if is_macho "$f"; then check_one "$f" "${f#"$APP"/}"; fi
done < <(find "$APP/Contents" -type f -print0)
# Natives inside every jar, read back from the repacked jars (what ships, not the copies signed above).
for jar in "$APP"/Contents/app/*.jar; do
  d="$CHECK/$(basename "$jar" .jar)"
  while IFS= read -r e; do
    [ -n "$e" ] || continue
    check_one "$d/$e" "Contents/app/$(basename "$jar")!$e"
  done < <(jar_machos "$jar" "$d")
done
echo "Pre-flight: $count Mach-O checked, $problems problem(s); entitlements: $(plutil -p "$ENTITLEMENTS" | grep -oE '"com\.apple\.[^"]+"' | tr -d '"' | tr '\n' ' ')" | tee -a "$REPORT"
[ "$problems" = 0 ] || die "pre-flight found $problems problem(s): $REPORT"

# ---- 4. Notarization available? -------------------------------------------------------------------------------
HAVE_PROFILE=0
if [ "$NOTARIZE" = 1 ]; then
  if xcrun notarytool history --keychain-profile "$PROFILE" >/dev/null 2>&1; then HAVE_PROFILE=1; fi
fi

json_field() { /usr/bin/python3 -I -c 'import json,sys; v=json.load(sys.stdin).get(sys.argv[1]); print("" if v is None else v)' "$1"; }
notarize() { # <file> <log json>: submit, wait, save Apple's log; fails unless Accepted
  local result id status
  result="$(xcrun notarytool submit "$1" --keychain-profile "$PROFILE" --wait --output-format json)" || true
  id="$(json_field id <<< "$result" 2>/dev/null || true)"
  status="$(json_field status <<< "$result" 2>/dev/null || true)"
  [ -n "$id" ] || { echo "$result" >&2; die "notarytool submit of $(basename "$1") failed"; }
  xcrun notarytool log "$id" --keychain-profile "$PROFILE" "$2" >/dev/null 2>&1 || true
  echo "  submission $id: $status (log: $2)"
  # Issues (errors, and warnings an Accepted submission can still carry), one per line.
  [ -f "$2" ] && /usr/bin/python3 -I -c 'import json,sys
for i in json.load(open(sys.argv[1])).get("issues") or []:
    print("  %s: %s (%s)" % (i.get("severity"), i.get("message"), i.get("path")))' "$2" || true
  [ "$status" = Accepted ] || die "notarization of $(basename "$1") was ${status:-unknown}: fix the issues above and run again"
}

if [ "$HAVE_PROFILE" = 1 ]; then
  say "Notarize the app"
  ditto -c -k --keepParent "$APP" "$WORK/Yoin.zip"
  notarize "$WORK/Yoin.zip" "$OUT/$NAME.notary-app.json"
  xcrun stapler staple -q "$APP"
  xcrun stapler validate "$APP"
  spctl -a -t exec -vv "$APP"
fi

# ---- 5. DMG --------------------------------------------------------------------------------------------------
say "DMG"
SRC="$WORK/dmg"; rm -rf "$SRC"; mkdir -p "$SRC"
ditto "$APP" "$SRC/Yoin.app"
ln -s /Applications "$SRC/Applications"
DMG_NAME="$NAME"; [ "$HAVE_PROFILE" = 1 ] || DMG_NAME="$NAME-unnotarized"
DMG="$WORK/$DMG_NAME.dmg"
hdiutil create -quiet -volname "Yoin $VERSION" -srcfolder "$SRC" -fs HFS+ -format UDZO -imagekey zlib-level=9 -ov "$DMG"
codesign --timestamp --sign "$IDENTITY" "$DMG"
codesign --verify --strict --verbose=2 "$DMG"

if [ "$HAVE_PROFILE" = 1 ]; then
  say "Notarize the DMG"
  notarize "$DMG" "$OUT/$NAME.notary-dmg.json"
  xcrun stapler staple -q "$DMG"
  xcrun stapler validate "$DMG"
fi
spctl -a -t open --context context:primary-signature -vv "$DMG" 2>&1 || true

cp -f "$DMG" "$OUT/"
FINAL="$OUT/$DMG_NAME.dmg"
[ -z "$COPY_TO" ] || { mkdir -p "$COPY_TO"; cp -f "$DMG" "$COPY_TO/"; }
say "Done"
echo "DMG:     $FINAL"
echo "SHA-256: $(shasum -a 256 "$FINAL" | cut -d' ' -f1)"
echo "Size:    $(du -h "$FINAL" | cut -f1)"
echo "Report:  $REPORT"
if [ "$HAVE_PROFILE" = 0 ]; then
  if [ "$NOTARIZE" = 1 ]; then
    echo
    echo "NOT NOTARIZED: no notarytool keychain profile \"$PROFILE\". The owner creates it once (the password stays"
    echo "in the Keychain):  xcrun notarytool store-credentials $PROFILE --apple-id <Apple ID> --team-id $TEAM_ID"
    echo "then runs this script again. Don't hand out $DMG_NAME.dmg: Gatekeeper blocks it on other Macs."
    exit 2
  fi
  echo "NOT NOTARIZED (--no-notarize)."
fi
