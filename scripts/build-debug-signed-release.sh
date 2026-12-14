#!/bin/bash
# Build a debug-signed release APK (R8 + shrink, debug keystore) for the
# current HEAD and drop it in release/ with the repo's established naming:
#   Yoin-<versionName>-release-debug-signed-<yyyymmdd>-<sha7>.apk
#
# Invoked in the background by .git/hooks/post-commit after every commit;
# safe to run by hand too. Logs to release/auto-build.log.
#
# The build runs in its own checkout, never in the worktree that committed: a
# detached git worktree beside the main one (<main worktree>-auto-build, e.g.
# ~/Developer/Yoin-auto-build), shared by all of this repo's worktrees and
# serialized with a lock in the git common dir. Each run checks out whatever
# HEAD is when it starts (an outdated queued run is skipped if its target sha
# already has an APK), with local.properties and the gitignored SDK AARs in
# app/libs copied from the committing worktree.
#
# Why not build in place: the commit's worktree usually has a Gradle build of
# its own going (an agent's assemble, tests or lint). Two builds writing the
# same app/build race each other, and this one's inputs differ (it bundles
# Sing's models, so BuildConfig differs and Kotlin recompiles every class
# that reads it). On 2026-12-07 the other build's ASM transform read the
# Kotlin classes while they were being rewritten, and Gradle stored its output
# without those ~300 classes in the shared build cache under a valid key: every
# later releaseDebugSigned build of that source, clean or not, failed in R8
# with "Missing class com.gpo.yoin.AppContainer".
set -u
# Git exports GIT_DIR / GIT_INDEX_FILE (and sometimes GIT_WORK_TREE / GIT_PREFIX) to
# hooks. Left set, every `git -C <auto-build worktree> ...` below would act on the
# committing worktree instead: on 2026-12-07 a run detached its HEAD and rewrote
# its index. Clear them so each git call resolves its repo from its own -C path.
unset GIT_DIR GIT_INDEX_FILE GIT_WORK_TREE GIT_PREFIX GIT_OBJECT_DIRECTORY GIT_COMMON_DIR
SRC="$(git rev-parse --show-toplevel)" || exit 1
cd "$SRC" || exit 1
COMMON="$(git rev-parse --path-format=absolute --git-common-dir)" || exit 1
MAIN="$(dirname "$COMMON")"
BUILD_WT="$MAIN-auto-build"

if [ -z "${JAVA_HOME:-}" ] || [ ! -d "${JAVA_HOME:-}" ]; then
    if [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
        export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    else
        JAVA_HOME="$(/usr/libexec/java_home 2>/dev/null)" && export JAVA_HOME
    fi
fi

mkdir -p release
LOG="$SRC/release/auto-build.log"
LOCK="$COMMON/yoin-auto-build.lock"

# Queue behind a running build (from this or any other worktree). A lock whose
# owner is gone is broken; give up after 60 minutes of waiting.
tries=0
while ! mkdir "$LOCK" 2>/dev/null; do
    owner="$(cat "$LOCK/pid" 2>/dev/null)"
    if [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; then
        rm -rf "$LOCK"
        continue
    fi
    if [ -z "$owner" ] && [ "$(find "$LOCK" -maxdepth 0 -mmin +1 2>/dev/null | wc -l)" -gt 0 ]; then
        rm -rf "$LOCK"
        continue
    fi
    tries=$((tries + 1))
    [ "$tries" -gt 720 ] && exit 0
    sleep 5
done
echo $$ > "$LOCK/pid"
trap 'rm -rf "$LOCK"' EXIT

SHA="$(git rev-parse HEAD)"
SHORT="$(git rev-parse --short=7 HEAD)"
DATE="$(date +%Y%m%d)"
VERSION="$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)"
OUT="$SRC/release/Yoin-${VERSION:-unknown}-release-debug-signed-${DATE}-${SHORT}.apk"

if [ -f "$OUT" ]; then
    echo "[$(date '+%F %T')] $SHORT already built ($OUT), skipping" >> "$LOG"
    exit 0
fi

echo "[$(date '+%F %T')] building $SHORT in $BUILD_WT -> $OUT" >> "$LOG"

fail() {
    echo "[$(date '+%F %T')] BUILD FAILED for $SHORT: $1" >> "$LOG"
    exit 1
}

if [ -e "$BUILD_WT/.git" ]; then
    git -C "$BUILD_WT" checkout -q --detach --force "$SHA" >> "$LOG" 2>&1 || fail "checkout in $BUILD_WT"
    git -C "$BUILD_WT" clean -q -fd >> "$LOG" 2>&1 || fail "clean in $BUILD_WT"
else
    git worktree add -q --detach "$BUILD_WT" "$SHA" >> "$LOG" 2>&1 || fail "git worktree add $BUILD_WT"
fi

# The untracked inputs the build reads, as the committing worktree has them.
rm -f "$BUILD_WT/local.properties"
[ -f local.properties ] && cp -p local.properties "$BUILD_WT/local.properties"
git -C "$BUILD_WT" ls-files -z --others --ignored --exclude-standard -- 'app/libs/*.aar' |
    (cd "$BUILD_WT" && xargs -0 rm -f)
git ls-files -z --others --ignored --exclude-standard -- 'app/libs/*.aar' |
    while IFS= read -r -d '' aar; do cp -p "$aar" "$BUILD_WT/$aar" || fail "copy $aar"; done || exit 1

# Sideloaded, so no Play AI Pack: bundle Sing's models in the APK.
#
# Heap: gradle.properties' 2 GB is sized for everyday debug builds. This one is
# a full R8 release build with Sing's models bundled, and on 2026-12-08 it
# failed run after run with "Gradle build daemon has been stopped: since the
# JVM garbage collector is thrashing"; a build with 10 GB went through. Only
# this script gets the bigger heap (a command-line -D overrides gradle.properties).
# --no-daemon: the build runs in a single-use JVM that exits with it, rather
# than leaving a 10 GB daemon idling for hours after every commit or reusing a
# daemon whose heap an earlier build left full.
if (cd "$BUILD_WT" && ./gradlew assembleReleaseDebugSigned -PyoinSingBundledModels=true \
        --no-daemon "-Dorg.gradle.jvmargs=-Xmx10g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" -q) >> "$LOG" 2>&1; then
    cp "$BUILD_WT/app/build/outputs/apk/releaseDebugSigned/app-releaseDebugSigned.apk" "$OUT" || fail "copy APK"
    echo "[$(date '+%F %T')] OK $OUT ($(du -h "$OUT" | cut -f1))" >> "$LOG"
else
    fail "see log above"
fi
