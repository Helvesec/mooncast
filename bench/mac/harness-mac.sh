#!/bin/bash
# Banc sur le Mac émetteur : le récepteur JVM (harness) tourne sur ce Mac et enregistre ce que
# la Recopie de l'écran de ce même Mac lui envoie.
#
# macOS ignore un récepteur AirPlay annoncé en mDNS par la machine émettrice elle-même. L'annonce
# part donc d'un autre hôte du réseau local, joint par ssh, qui n'envoie que des annonces
# répétées et n'a besoin de rien recevoir. Son alias ssh (BENCH_ANNOUNCE_HOST) et le dossier où
# il garde ce qu'il annonce (BENCH_ANNOUNCE_DIR) sont donnés dans l'environnement.
#
# Avant : ./gradlew :harness:installDist
# Usage : harness-mac.sh start [options du harnais] | stop | status | log [n]
#   puis  osascript mirror.applescript toggle <deviceid>   (démarre ou arrête la recopie)
# Les sessions sont enregistrées sous bench/mac/run/out/ ; voir ../analyze-session.py.
set -u
LAB="$(cd "$(dirname "$0")" && pwd)"
RUN="$LAB/run"; mkdir -p "$RUN"
DIST="$LAB/../../harness/build/install/harness/lib"
JAVA=/opt/homebrew/opt/openjdk@24/libexec/openjdk.jdk/Contents/Home/bin/java
REMOTE=${BENCH_ANNOUNCE_HOST:-}
REMOTE_RUN=${BENCH_ANNOUNCE_DIR:-}
annonceur() {
  [ -n "$REMOTE" ] && [ -n "$REMOTE_RUN" ] && return
  echo "Donner BENCH_ANNOUNCE_HOST (alias ssh de l'hôte qui annonce) et BENCH_ANNOUNCE_DIR" >&2
  exit 2
}
HOSTNAME_MDNS=mooncast-banc.local
PORT=7300
running() { [ -f "$RUN/harness.pid" ] && p=$(cat "$RUN/harness.pid") && ps -p "$p" -o command= 2>/dev/null | grep -q "tv.mooncast.receiver.harness.HarnessMain"; }
case "${1:-status}" in
  start)
    shift
    annonceur
    running && { echo "déjà lancé"; exit 0; }
    IP=$(ipconfig getifaddr en0)
    nohup "$JAVA" -cp "$DIST/*" tv.mooncast.receiver.harness.HarnessMain --port $PORT --state "$RUN/state" --out "$RUN/out" --announce print "$@" > "$RUN/harness.log" 2>&1 &
    echo $! > "$RUN/harness.pid"; sleep 1.5
    running || { echo "échec du harnais"; tail -20 "$RUN/harness.log"; exit 1; }
    grep '^ANNOUNCE' "$RUN/harness.log" > "$RUN/announce.tsv"
    ssh $REMOTE "mkdir -p $REMOTE_RUN" && scp -q "$RUN/announce.tsv" "$LAB/announce-remote.sh" "$LAB/announce-unsolicited.py" $REMOTE:$REMOTE_RUN/
    ssh $REMOTE "bash $REMOTE_RUN/announce-remote.sh start $HOSTNAME_MDNS $IP"
    echo "harnais PID $(cat "$RUN/harness.pid") sur $IP:$PORT" ;;
  stop)
    if running; then kill "$(cat "$RUN/harness.pid")"; sleep 0.5; fi; rm -f "$RUN/harness.pid"; echo "arrêté"
    annonceur
    ssh $REMOTE "bash $REMOTE_RUN/announce-remote.sh stop" 2>/dev/null ;;
  status) running && echo "actif PID $(cat "$RUN/harness.pid")" || echo "inactif"; annonceur; ssh $REMOTE "bash $REMOTE_RUN/announce-remote.sh status" ;;
  log) tail -n "${2:-40}" "$RUN/harness.log" ;;
esac
