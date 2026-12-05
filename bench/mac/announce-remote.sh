#!/bin/bash
# Lance ou arrête, sur cet hôte, l'annonce répétée d'un récepteur qui tourne ailleurs.
# Usage : announce-remote.sh start <nom d'hôte mDNS> <IPv4 du récepteur> [période] | stop | status
set -u
DIR="$(cd "$(dirname "$0")" && pwd)"; cd "$DIR"
mine() { [ -d /proc/$1 ] && tr '\0' ' ' < /proc/$1/cmdline | grep -q "announce-unsolicited.py"; }
stop_all() { if [ -f pid ] && mine "$(cat pid)"; then kill "$(cat pid)"; for i in 1 2 3 4 5 6 7 8; do mine "$(cat pid)" || break; sleep 0.25; done; fi; rm -f pid; }
case "${1:-status}" in
  start)
    stop_all
    LOCAL=$(ip -4 -o addr show eno1 | awk '{print $4}' | cut -d/ -f1)
    nohup python3 "$DIR/announce-unsolicited.py" "$DIR/announce.tsv" "$2" "$3" "$LOCAL" "${4:-5}" > announce.log 2>&1 &
    echo $! > pid; sleep 0.8; mine "$(cat pid)" && tail -1 announce.log || { echo "échec de l'annonce"; cat announce.log; exit 1; } ;;
  stop) stop_all; echo "annonces retirées" ;;
  status) [ -f pid ] && mine "$(cat pid)" && echo "annonce active (PID $(cat pid))" || echo "aucune annonce" ;;
esac
