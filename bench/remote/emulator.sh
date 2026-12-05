#!/usr/bin/env bash
# Usage: BENCH_REMOTE_WHO=name bench/remote/emulator.sh SCRIPT [arguments]
#
# Runs one script of bench/emulator on the machine of the remote bench, with that machine's
# values and under the lock: SCRIPT is its name without ".sh". For what run.sh does not
# cover, for instance
#
#   bench/remote/emulator.sh logcat --all            every line the receiver logged there
#   bench/remote/emulator.sh screenshots NAME 3 2    three screenshots, kept there, with
#                                                    their digests and the box of the picture
#   bench/remote/emulator.sh install --launch-only   the bench options again
#
# Files such a script names are files of that machine.
#
# Nothing of the remote bench listens on a network or sends to one (env.sh), and none of
# its measures goes without the load of that machine (run.sh): only the scripts that keep
# to the loopback of that machine are run, with the options that keep them there, and
# those that print measures do it through bench/remote/host.
#
#   install, clips, media    as they are
#   screenshots         NAME in letters, digits, . _ - only: the shots stay in the run
#                       directory of the bench
#   logcat, status      each measurement line with the load of the machine when it was
#                       written (bench/remote/host/logcat.sh, status.sh)
#   forward             with --remove or nothing: the ports of the machine's values only
#
# The others are refused. send, soak and play: a session played that way would be measured
# while nothing reads the load; bench/remote/run.sh plays the same sessions (mirror, play,
# photo) and reads it. relay listens on an address of the local network; safari-trial and
# safari-handoff do too and drive the Safari of a Mac. create, start and stop have their
# own commands here (bench/remote/start.sh makes the device, and stop.sh stops more than
# the emulator).
set -euo pipefail
source "$(dirname "$0")/env.sh"
if [ $# -lt 1 ]; then
    sed -n '2,32p' "$0" >&2
    exit 2
fi
name="$1"
shift
refuse() {
    echo "bench/remote/emulator.sh $name: $*" >&2
    exit 2
}
script="bench/emulator/$name.sh"
case "$name" in
    install | clips | media) ;;
    screenshots)
        case "${1:-}" in
            "" | *[!A-Za-z0-9._-]*)
                refuse "NAME is letters, digits, . _ - only: the shots are files of the run" \
                    "directory of the bench, and nothing is written elsewhere on that machine" ;;
        esac
        ;;
    logcat | status) script="bench/remote/host/$name.sh" ;;
    forward)
        for word in "$@"; do
            [ "$word" = "--remove" ] || refuse "only --remove is taken there: the ports are" \
                "those of the machine's values, chosen away from its other emulators"
        done
        ;;
    send | soak | play)
        refuse "refused: its session would be measured while nothing reads the load of the" \
            "machine. bench/remote/run.sh NAME mirror|play|photo ... plays the same and reads it" ;;
    relay | safari-trial | safari-handoff)
        refuse "refused, it listens on the local network: nothing of the remote bench does" ;;
    create | start | stop)
        refuse "refused: bench/remote/$([ "$name" = stop ] && echo stop || echo start).sh does that there" ;;
    *)
        refuse "not a script the remote bench runs (logcat, screenshots, status, install," \
            "clips, media, forward)" ;;
esac
remote_bench "$script" "$@"
