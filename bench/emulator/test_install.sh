#!/usr/bin/env bash
# Usage: bench/emulator/test_install.sh
#
# Tests of install.sh that need no emulator, no device and no build: which build of the
# app it makes and which APK it installs. It runs on a copy of the bench, under a bench
# home of its own in a temporary directory removed at the end, with stand-ins for adb,
# Gradle and the emulator that write down how they were called: no real device, emulator
# or adb server is ever addressed. Exit status: 0 when every test passed.
set -uo pipefail
# The values of a bench given in the environment (eval "$(banc.sh env X)") would send the
# script under test to that bench's directory and ports.
for name in $(compgen -e); do
    case "$name" in BENCH_*) unset "$name" ;; esac
done
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$(cd "$(mktemp -d "${TMPDIR:-/tmp}/install-test.XXXXXX")" && pwd)"
FAILED=0

check() { # what, expected, found
    if [ "$2" = "$3" ]; then
        echo "ok    $1"
    else
        echo "FAIL  $1: expected \"$2\", found \"$3\""
        FAILED=$((FAILED + 1))
    fi
}

# adb with the bench's one device, on Android 16; every call is written down. The build
# of the app installed is kept in $STUB_INSTALLED (debug, trial, or nothing for none): an
# APK installed replaces it, and "dumpsys package" gives its flags as Android 16 does (a
# permission's flags, further down, are not those of the package).
SDK="$WORK/sdk"
mkdir -p "$SDK/platform-tools"
cat > "$SDK/platform-tools/adb" <<'STUB'
#!/usr/bin/env bash
echo "adb $*" >> "$STUB_LOG"
case "$*" in
    *"getprop ro.build.version.sdk"*) echo 36 ;;
    *" install -r "*trial*) echo trial > "$STUB_INSTALLED" ;;
    *" install -r "*debug*) echo debug > "$STUB_INSTALLED" ;;
    *"dumpsys package"*)
        case "$(cat "$STUB_INSTALLED")" in
            debug) printf '    flags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ]\n    privateFlags=[ PRIVATE_FLAG_ACTIVITIES_RESIZE_MODE_RESIZEABLE_VIA_SDK_VERSION ]\n' ;;
            trial) printf '    flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]\n    privateFlags=[ PRIVATE_FLAG_ACTIVITIES_RESIZE_MODE_RESIZEABLE_VIA_SDK_VERSION ]\n      granted=true, flags=[ DEBUGGABLE ]\n' ;;
        esac ;;
esac
exit 0
STUB
# Gradle "builds" the APK of the task it is given, as the real one would name it.
REPO="$WORK/repo"
mkdir -p "$REPO"
cp -R "$HERE/.." "$REPO/bench"
cat > "$REPO/gradlew" <<'STUB'
#!/usr/bin/env bash
echo "gradle $*" >> "$STUB_LOG"
for word in "$@"; do
    case "$word" in
        :app:assemble*)
            type="$(echo "${word#:app:assemble}" | tr '[:upper:]' '[:lower:]')"
            mkdir -p "app/build/outputs/apk/$type"
            echo apk > "app/build/outputs/apk/$type/app-$type.apk" ;;
    esac
done
STUB
chmod +x "$SDK/platform-tools/adb" "$REPO/gradlew"
# An emulator that bench_emulator_pid takes for the bench's own, killed at the end by its
# PID once it is seen to run that still.
mkdir -p "$WORK/home/avd/run"
(exec -a "stand-in -avd mooncast-airplay" sleep 120) &
fake=$!
echo "$fake" > "$WORK/home/avd/run/emulator.pid"
cleanup() {
    if ps -p "$fake" -o command= 2>/dev/null | grep -q -- "-avd mooncast-airplay"; then
        kill "$fake"
        wait "$fake" 2>/dev/null
    fi
    rm -rf "$WORK"
}
trap cleanup EXIT

install() { # options of install.sh; the build installed before is $BEFORE (debug if unset)
    rm -f "$WORK/calls.log"
    echo "${BEFORE-debug}" > "$WORK/installed"
    SAID="$(BENCH_HOME="$WORK/home" ANDROID_SDK_ROOT="$SDK" STUB_LOG="$WORK/calls.log" \
        STUB_INSTALLED="$WORK/installed" "$REPO/bench/emulator/install.sh" "$@" 2>&1)"
    STATUS=$?
    BUILT="$(sed -n 's/^gradle .*\(:app:assemble[A-Za-z]*\).*/\1/p' "$WORK/calls.log" 2>/dev/null)"
    INSTALLED="$(sed -n 's/^adb .* install -r //p' "$WORK/calls.log" 2>/dev/null)"
    INSTALLED="${INSTALLED#"$REPO/"}"
    STARTED="$(cat "$WORK/calls.log" 2>/dev/null | grep -c "am start")"
}

install --no-require-code
check "without an option the debug build is made and installed" \
    "0 :app:assembleDebug app/build/outputs/apk/debug/app-debug.apk 1" \
    "$STATUS $BUILT $INSTALLED $STARTED"

install --build-type=debug
check "--build-type=debug is the same" \
    "0 :app:assembleDebug app/build/outputs/apk/debug/app-debug.apk 1" \
    "$STATUS $BUILT $INSTALLED $STARTED"

install --build-type=trial --no-require-code
check "--build-type=trial makes and installs the trial build" \
    "0 :app:assembleTrial app/build/outputs/apk/trial/app-trial.apk 1" \
    "$STATUS $BUILT $INSTALLED $STARTED"

# The release build honours no option of a bench: started with them, it would be a
# receiver of the television's rule on ports nothing redirects.
install --build-type=release
check "--build-type=release is refused before anything is built" \
    "2   0" "$STATUS $BUILT $INSTALLED $STARTED"

install --build-type=Trial
check "a build type is named as Gradle names it" "2   0" "$STATUS $BUILT $INSTALLED $STARTED"

install --no-build --build-type=trial
check "--no-build installs the trial APK already built, building nothing" \
    "0  app/build/outputs/apk/trial/app-trial.apk 1" "$STATUS $BUILT $INSTALLED $STARTED"

said() { case "$SAID" in *"$1"*) echo yes ;; *) echo no ;; esac; }

install --build-type=trial
check "the trial build installed is named before it starts" \
    "0 yes" "$STATUS $(said "Installed: a build that is not debuggable (trial)")"

BEFORE=trial install --launch-only --build-type=trial
check "--launch-only builds and installs nothing whatever the build type" \
    "0   1" "$STATUS $BUILT $INSTALLED $STARTED"

# After the matrix, which installs the debug build, a trial of the trial build would
# measure the debug build.
BEFORE=debug install --launch-only --build-type=trial
check "--launch-only --build-type=trial refuses a debuggable build and starts nothing" \
    "1   0 yes yes" "$STATUS $BUILT $INSTALLED $STARTED \
$(said "not the trial build") $(said "install.sh --build-type=trial")"

BEFORE=trial install --launch-only --build-type=debug
check "--launch-only --build-type=debug refuses the trial build" "1 0" "$STATUS $STARTED"

BEFORE= install --launch-only --build-type=trial
check "--launch-only --build-type=trial refuses when no build is installed" "1 0" \
    "$STATUS $STARTED"

BEFORE=debug install --launch-only
check "--launch-only without a type starts the debug build installed and names it" \
    "0 1 yes" "$STATUS $STARTED $(said "Installed: the debuggable build (debug)")"

BEFORE=trial install --launch-only
check "--launch-only without a type starts the trial build installed and names it" \
    "0 1 yes" "$STATUS $STARTED $(said "Installed: a build that is not debuggable (trial)")"

started() { grep "am start" "$WORK/calls.log" 2>/dev/null; }
has() { case "$(started)" in *"$1"*) echo yes ;; *) echo no ;; esac; }

BEFORE=debug install --launch-only --remote-screen=android-settings \
    --settings-package=org.droidtv.settings
check "--remote-screen and --settings-package go to the app as they are given" \
    "0 yes yes" "$STATUS $(has "--es tv.mooncast.receiver.bench.REMOTE_SCREEN android-settings") \
$(has "--es tv.mooncast.receiver.bench.SETTINGS_PACKAGE org.droidtv.settings")"

BEFORE=debug install --launch-only
check "without them the emulator says which screen it has" "0 no no" \
    "$STATUS $(has "REMOTE_SCREEN") $(has "SETTINGS_PACKAGE")"

if [ "$FAILED" != 0 ]; then
    echo "$FAILED failed"
    exit 1
fi
echo "All passed"
