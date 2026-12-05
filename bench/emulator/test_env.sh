#!/usr/bin/env bash
# Usage: bench/emulator/test_env.sh
#
# Tests of the helpers of env.sh that need no emulator and no device. adb is a stand-in in
# a temporary directory removed at the end: no real device, emulator or adb server is ever
# addressed. Exit status: 0 when every test passed.
set -uo pipefail
# The values of a bench given in the environment (eval "$(banc.sh env X)") are not those
# the tests suppose.
for name in $(compgen -e); do
    case "$name" in BENCH_*) unset "$name" ;; esac
done
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$(cd "$(mktemp -d "${TMPDIR:-/tmp}/env-test.XXXXXX")" && pwd)"
trap 'rm -rf "$WORK"' EXIT
FAILED=0

check() { # what, expected, found
    if [ "$2" = "$3" ]; then
        echo "ok    $1"
    else
        echo "FAIL  $1: expected \"$2\", found \"$3\""
        FAILED=$((FAILED + 1))
    fi
}

# adb whose run-as answers as $STUB_RUN_AS says: "debug" lists three open files, "trial"
# refuses as Android does for a build that is not debuggable (message apart, status 1),
# "merged" refuses as an adb without a separate error stream gives it (status 0).
SDK="$WORK/sdk"
mkdir -p "$SDK/platform-tools"
cat > "$SDK/platform-tools/adb" <<'STUB'
#!/usr/bin/env bash
case "$*" in
    *"run-as tv.mooncast.receiver ls /proc/2748/fd"*)
        case "$STUB_RUN_AS" in
            debug) printf '0\r\n1\r\n2\r\n' ;;
            trial) echo "run-as: package not debuggable: tv.mooncast.receiver" >&2; exit 1 ;;
            merged) echo "run-as: package not debuggable: tv.mooncast.receiver" ;;
        esac ;;
    *) exit 1 ;;
esac
exit 0
STUB
chmod +x "$SDK/platform-tools/adb"

fds() { # what run-as answers
    (
        export ANDROID_SDK_ROOT="$SDK" STUB_RUN_AS="$1"
        set -euo pipefail
        source "$HERE/env.sh"
        bench_app_fds 2748
    )
}

check "the open files of a debuggable build are counted" "3" "$(fds debug)"
check "a refused run-as is not counted as no open file" "?" "$(fds trial)"
check "a refusal given with the listing is not counted as one open file" "?" "$(fds merged)"

# The defaults of BENCH_HOME and ANDROID_SDK_ROOT, read from copies of env.sh: in the main
# checkout of a repository, in a worktree of it beside, and in a directory git does not
# know. Only the environment of each case is given; the home is a temporary one.
HOLDER="$WORK/holder"
MAIN="$HOLDER/repo"
mkdir -p "$MAIN/bench/emulator" "$WORK/plain/copy/bench/emulator" "$WORK/user"
for copy in "$MAIN" "$WORK/plain/copy"; do
    cp "$HERE/env.sh" "$copy/bench/emulator/env.sh"
    cp "$HERE/../holder.sh" "$copy/bench/holder.sh"
done
git -C "$MAIN" init -q
git -C "$MAIN" add bench
git -C "$MAIN" -c user.name=tester -c user.email=tester@example.invalid commit -q -m env
git -C "$MAIN" worktree add -q --detach "$HOLDER/worktrees/one" 2>/dev/null

defaults() { # repository, then NAME=VALUE of the environment; prints the two defaults
    local repo="$1"
    shift
    env -i PATH="$PATH" HOME="$WORK/user" "$@" bash -c 'set -euo pipefail
        source "$1/bench/emulator/env.sh"; echo "$BENCH_HOME|$ANDROID_SDK_ROOT"' bash "$repo"
}
physical() { (cd "$1" && pwd -P); }
home_of() { physical "$(defaults "$@" | cut -d'|' -f1)"; }
sdk_of() { defaults "$@" | cut -d'|' -f2; }

check "the main checkout keeps its bench in the directory that holds it" \
    "$(physical "$HOLDER")" "$(home_of "$MAIN")"
check "a worktree keeps it in the directory that holds the main checkout" \
    "$(physical "$HOLDER")" "$(home_of "$HOLDER/worktrees/one")"
check "a copy git does not know keeps it in the directory that holds the copy" \
    "$(physical "$WORK/plain")" "$(home_of "$WORK/plain/copy")"
check "a BENCH_HOME given is kept" "$WORK/given" \
    "$(defaults "$MAIN" BENCH_HOME="$WORK/given" | cut -d'|' -f1)"

check "without local.properties nor ANDROID_HOME, the SDK of Android Studio" \
    "$WORK/user/Library/Android/sdk" "$(sdk_of "$MAIN")"
check "without local.properties, ANDROID_HOME" "$WORK/sdk-home" \
    "$(sdk_of "$MAIN" ANDROID_HOME="$WORK/sdk-home")"
printf '# a comment\nsdk.dir=/opt/an sdk\\:1\r\n' > "$MAIN/local.properties"
check "sdk.dir of local.properties first, its escape and line end taken off" "/opt/an sdk:1" \
    "$(sdk_of "$MAIN" ANDROID_HOME="$WORK/sdk-home")"
check "an ANDROID_SDK_ROOT given is kept" "$WORK/given-sdk" \
    "$(sdk_of "$MAIN" ANDROID_SDK_ROOT="$WORK/given-sdk")"
printf '# no sdk.dir\n' > "$MAIN/local.properties"
check "a local.properties without sdk.dir is passed over" "$WORK/sdk-home" \
    "$(sdk_of "$MAIN" ANDROID_HOME="$WORK/sdk-home")"

if [ "$FAILED" != 0 ]; then
    echo "$FAILED failed"
    exit 1
fi
echo "All passed"
