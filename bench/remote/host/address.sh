# What a scenario of the remote bench may name without leaving the machine of the bench.
# Sourced by bench/remote/run.sh on the Mac and by bench/remote/host/run.sh on the machine,
# never run.
#
# Nothing of the remote bench listens on a network or sends to one (bench/remote/env.sh).
# A video is handed over by its address, and the receiver in the emulator fetches it: the
# address is therefore one of the machine itself, as the emulator names it.
#
#   10.0.2.2               the emulator's name for the loopback of the machine, where the
#                          media server of a scenario listens
#   127.0.0.1, localhost   the emulator itself (the receiver refuses such an address: the
#                          refusal is something to play too)

# True when the http or https URL names one of those hosts, with or without a port.
bench_url_stays() { # url
    local rest authority
    case "$1" in
        http://*) rest="${1#http://}" ;;
        https://*) rest="${1#https://}" ;;
        *) return 1 ;;
    esac
    # The authority ends at the first of / ? #; a name before an "@" is not the host.
    authority="${rest%%[/?#]*}"
    [[ "$authority" =~ ^(10\.0\.2\.2|127\.0\.0\.1|localhost)(:[0-9]{1,5})?$ ]]
}

# True for a path that stays under the directory it is read from.
bench_path_stays() { # path
    case "/$1/" in
        */../* | //*) return 1 ;;
    esac
    return 0
}
