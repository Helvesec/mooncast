# Shared settings of the emulator bench. Sourced by the other scripts, never run.
#
# Everything the bench owns lives under BENCH_HOME (outside the repository): the virtual
# device, the PID of its emulator, logs. Nothing is written to ~/.android/avd.
#
# Every adb command of the bench names the bench's own emulator with -s. Other devices may
# be connected to the same adb server (a television, another project's emulator); they are
# never addressed, and the adb server is never restarted.
#
# The values below suit a Mac with Homebrew. Another machine gives its own in the
# environment, or in a file of assignments named by BENCH_ENV_FILE (see
# bench/remote/example.env):
#
#   BENCH_HOME               where the bench keeps what it owns (default: the directory
#                            that holds the repository; for a worktree, the one that holds
#                            its main checkout, so that all the worktrees share one bench)
#   ANDROID_SDK_ROOT         the Android SDK (emulator, platform-tools, system images);
#                            default: sdk.dir of the repository's local.properties, else
#                            $ANDROID_HOME, else ~/Library/Android/sdk
#   JAVA_HOME                the JDK that runs Gradle and the test senders
#   BENCH_AVD_HOME           the directory of the virtual device (default $BENCH_HOME/avd)
#   BENCH_AVD_NAME           the name of the virtual device
#   BENCH_SYSTEM_IMAGE       its system image, as system-images/TARGET/TAG/ABI under the SDK
#   BENCH_CONSOLE_PORT       the console port of the emulator (its adb name follows)
#   BENCH_CONTROL_PORT       the control port of the receiver; its five session ports follow
#   BENCH_GPU                the emulator's -gpu mode (default host)
#   BENCH_EMULATOR_OPTIONS   more options for the emulator (default none)
#   BENCH_ADB_SERVER_PORT    an adb server of the bench's own on this port; without it the
#                            machine's shared server is used, as on the Mac
#   BENCH_ANDROID_USER_HOME  where the emulator and adb keep their own files instead of
#                            ~/.android (default: left to them)
#   BENCH_GRADLE_OPTIONS     more options for Gradle, "--offline" for instance
#   BENCH_FFMPEG, BENCH_FFPROBE, BENCH_PYTHON   these three tools

BENCH_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$BENCH_DIR/../.." && pwd)"

if [ -n "${BENCH_ENV_FILE:-}" ]; then
    # shellcheck disable=SC1090
    source "$BENCH_ENV_FILE"
fi

# shellcheck source=../holder.sh
source "$BENCH_DIR/../holder.sh"

# The SDK Gradle is given: sdk.dir in local.properties (its escapes taken off), else
# $ANDROID_HOME, else where Android Studio puts it on a Mac.
bench_default_sdk() {
    local properties="$REPO_DIR/local.properties" dir=""
    if [ -f "$properties" ]; then
        dir="$(sed -n 's/^[[:space:]]*sdk\.dir[[:space:]]*[=:][[:space:]]*//p' "$properties" \
            | tail -n 1 | tr -d '\r' | sed 's/\\\(.\)/\1/g')"
    fi
    if [ -n "$dir" ]; then
        echo "$dir"
    elif [ -n "${ANDROID_HOME:-}" ]; then
        echo "$ANDROID_HOME"
    else
        echo "$HOME/Library/Android/sdk"
    fi
}

: "${BENCH_HOME:=$(bench_holder "$REPO_DIR")}"
: "${ANDROID_SDK_ROOT:=$(bench_default_sdk)}"
: "${JAVA_HOME:=/opt/homebrew/opt/openjdk@24/libexec/openjdk.jdk/Contents/Home}"
: "${BENCH_AVD_HOME:=$BENCH_HOME/avd}"
export ANDROID_SDK_ROOT JAVA_HOME
export ANDROID_AVD_HOME="$BENCH_AVD_HOME"
if [ -n "${BENCH_ANDROID_USER_HOME:-}" ]; then
    export ANDROID_USER_HOME="$BENCH_ANDROID_USER_HOME"
    export ANDROID_EMULATOR_HOME="$BENCH_ANDROID_USER_HOME"
fi
# Read by adb and by the emulator, which tells that server it has started. An adb server
# connects by itself to every emulator it finds on the ports 5555 to 5585 of the machine;
# the bench's own must not (they are other people's), so its search stops before the first.
if [ -n "${BENCH_ADB_SERVER_PORT:-}" ]; then
    export ANDROID_ADB_SERVER_PORT="$BENCH_ADB_SERVER_PORT"
    export ADB_LOCAL_TRANSPORT_MAX_PORT=5554
fi

AVD_NAME="${BENCH_AVD_NAME:-mooncast-airplay}"
SYSTEM_IMAGE="${BENCH_SYSTEM_IMAGE:-system-images/android-36/android-tv/arm64-v8a}"
CONSOLE_PORT="${BENCH_CONSOLE_PORT:-5700}"
SERIAL="emulator-$CONSOLE_PORT"
RUN_DIR="$ANDROID_AVD_HOME/run"
PID_FILE="$RUN_DIR/emulator.pid"
EMULATOR_LOG="$RUN_DIR/emulator.log"

ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
EMULATOR="$ANDROID_SDK_ROOT/emulator/emulator"
FFMPEG="${BENCH_FFMPEG:-/opt/homebrew/bin/ffmpeg}"
FFPROBE="${BENCH_FFPROBE:-/opt/homebrew/bin/ffprobe}"
PYTHON="${BENCH_PYTHON:-/opt/homebrew/bin/python3}"

PACKAGE="tv.mooncast.receiver"
LOG_TAG="MoonCast"

# Ports of the receiver inside the emulator (the bench options of the app): the control
# port, then event, video, audio data, audio control, timing.
CONTROL_PORT="${BENCH_CONTROL_PORT:-7100}"
SESSION_PORTS="$((CONTROL_PORT + 1)),$((CONTROL_PORT + 2)),$((CONTROL_PORT + 3)),$((CONTROL_PORT + 4)),$((CONTROL_PORT + 5))"
TCP_PORTS="$CONTROL_PORT $((CONTROL_PORT + 1)) $((CONTROL_PORT + 2))"
UDP_PORTS="$((CONTROL_PORT + 3)) $((CONTROL_PORT + 4)) $((CONTROL_PORT + 5))"
# For lan_relay.py, which relays the same six ports.
export BENCH_CONTROL_PORT="$CONTROL_PORT"

# adb, always on the bench's emulator.
bench_adb() { "$ADB" -s "$SERIAL" "$@"; }

# The number of files the app's process PID holds open, read through run-as; "?" when
# run-as is refused, as it is for a build that is not debuggable (the trial build): on an
# image without root ("user") nothing else may list them. Only the numbers of the listing
# are counted, and a process always holds some open: a listing without any is a refusal
# (whether adb gave its message apart or not), never zero.
bench_app_fds() { # pid
    local listing count
    listing="$(bench_adb shell run-as "$PACKAGE" ls /proc/"$1"/fd 2>/dev/null || true)"
    count="$(printf '%s\n' "$listing" | tr -d '\r' | grep -c '^[0-9][0-9]*$' || true)"
    if [ "$count" -gt 0 ]; then echo "$count"; else echo "?"; fi
}

# The status flags a receiver announces, read from its GET /info (served before any
# pairing; nothing else is read and nothing is written): 0x4, 0x204 when it requires the
# code, nothing when it does not answer. It never fails: its callers tell the empty answer
# apart themselves, and those that run under set -e would stop there without a word.
receiver_flags() { # host port
    "$PYTHON" "$BENCH_DIR/announce-lines.py" "$1" "$2" 2>/dev/null \
        | tr '\t' '\n' | sed -n 's/^flags=//p' | head -n 1 || true
}

# True when FLAGS say the receiver requires the code of every device it does not know
# (bit 9).
flags_require_code() { # flags
    [ -n "$1" ] && [ $(( $1 & 0x200 )) -ne 0 ]
}

# The PID of the bench's emulator if it is still that process, else nothing.
bench_emulator_pid() {
    [ -f "$PID_FILE" ] || return 0
    local pid
    pid="$(cat "$PID_FILE")"
    [ -n "$pid" ] || return 0
    # The PID may have been given to another process since: check what it runs.
    if ps -p "$pid" -o command= 2>/dev/null | grep -q -- "-avd $AVD_NAME"; then
        echo "$pid"
    fi
}

# Gradle in the repository, quietly and without a daemon left behind.
bench_gradle() {
    # shellcheck disable=SC2086
    (cd "$REPO_DIR" && ./gradlew --no-daemon -q ${BENCH_GRADLE_OPTIONS:-} "$@")
}

# The digest of a file, with the tool this machine has.
bench_md5() {
    if command -v md5 >/dev/null 2>&1; then md5 -q "$1"; else md5sum "$1" | cut -d' ' -f1; fi
}

# The load of this machine (1 min average), under the name the samples give it.
bench_host_load() {
    if [ -r /proc/loadavg ]; then
        echo "host_load=$(cut -d' ' -f1 /proc/loadavg)"
    else
        echo "mac_load=$(sysctl -n vm.loadavg | awk '{print $2}')"
    fi
}
