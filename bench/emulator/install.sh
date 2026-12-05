#!/usr/bin/env bash
# Usage: bench/emulator/install.sh [--no-build] [--launch-only] [--no-media] [--hold-start=MS]
#                                  [--loaded-whole] [--no-track-info]
#                                  [--player=media3|platform] [--name=NAME]
#                                  [--require-code | --no-require-code] [--handheld]
#                                  [--paused-awake=MS] [--little-memory]
#                                  [--remote-screen=KIND] [--settings-package=PACKAGE]
#                                  [--build-type=debug|trial]
#
# Builds the debug app, installs it on the bench's emulator, allows it to open the mirror
# screen from the background ("Display over other apps") and to show its notification, and
# starts it with the bench options: the control port and the session ports of env.sh (7100
# and 7101-7105 unless BENCH_CONTROL_PORT names another), relay header trusted. The options last until the app's process dies; --launch-only gives them
# again without building or installing (after a "force-stop", for instance).
# --build-type=trial builds and installs the trial build instead (app/build.gradle): the
# debug build without its debuggable flag, signed with the same key, so that it replaces
# the debug build in place, keeping the files of the app, and the debug build replaces it
# the same way. It honours the bench options as the debug build does; run-as and a
# debugger are refused, so the files it holds open are counted on the debug build only
# (soak.sh writes "fds=?" on the trial build; the image of the bench has no root).
# --build-type=debug, or no option, is the debug build.
# Before it starts the app, install.sh says which build is installed, debuggable or not
# (the flags of its package): --launch-only starts the build installed last, by whoever
# installed it (the matrix installs the debug build). A --build-type that is not the build
# installed is refused then, with the command that installs it, and nothing is started.
# Take the trial build to judge a duration or the smoothness of anything, and to install
# the app on a television: Android runs no code compiled ahead of time in a debuggable app,
# and what is judged on the debug build is slower than the app is. Like the debug build,
# it honours the options of a bench on every device it is installed on, a television too:
# through MainActivity, which is exported, any app of that device or whoever has adb can
# lift the code there, have a relay header trusted or ask for a crash. The release build
# honours none of them; it is signed only with the upload key of Google Play that
# local.properties names (app/build.gradle), and this script does not install it.
# --no-media starts a receiver that only mirrors: it neither announces nor serves the video
# played from its address and the photos (features 0x803C280 instead of 0x803C293).
# Every video a web page hands over by its address is held as one that still loads, however
# fast it loads: its sender is told "loading" and reads "not ready", as while a slow video
# loads. Without --hold-start the receiver holds it as it does as a rule, for 1500 ms, and
# holds no video an app hands over. --hold-start=MS (0 to 10000) holds every video for MS
# milliseconds instead, and --hold-start=0 none at all: the receiver as it was before any
# video was held. A video that takes longer to load than its hold starts when it is loaded.
# For the trial of an iPhone whose page clock does not run when the video is ready at once,
# to look for how long the hold must be.
# The "Bench options" line of the app's log says which hold is in force.
# --loaded-whole reads every such video as loaded whole from the moment it is ready,
# whatever its player says. A held video differs in two things at the first reading that
# finds it ready: it was kept on "loading", and its player has said by then that all of it
# is loaded. This option gives the second; to have it without the first, give
# --hold-start=0 with it. The two go together as well.
# Without --no-track-info the receiver asks senders of music for the title, the cover and
# the progress of their track, as its rule: features 0x803C293 (0x803C280 with
# --no-media). --no-track-info starts one that does not: 0x8004293, what the app announced
# until 16 November 2026, to compare what a sender does without these bits. The "Bench
# options" line then says "senders of music not asked for their track".
# --player=platform plays every such video with the player of Android, as the receiver
# did before media3 became its player; --player=media3, or no option, plays it with
# media3. For a trial that compares the two on the same video. The "Bench options" line
# says which one plays.
# The receiver is announced as "MoonCast" whatever the emulator is called, which is the name
# the matrix and the Safari scripts look for; --name=NAME announces it as NAME instead.
# Without this option of the bench the app takes the name of its device; --name= (no name)
# starts it that way, to see what it then announces.
# Without --require-code or --no-require-code the app follows its own rule
# (AccessRule.CODE_REQUIRED), which is what a television does: the code on screen is
# required of every device it does not know. Such a device is refused whatever it asks
# (470) until it has paired by the code, is remembered from then on, and the receiver is
# announced with flags 0x204. --no-require-code starts a receiver that requires no code of
# anybody (flags 0x4): what every trial whose senders do not pair needs (send.sh and
# play.sh without --identity; the matrix gives it itself). --require-code imposes the
# rule, and the log then says a bench imposed it. The "Bench options" line says which of
# the two a bench imposed, and nothing of the code when it imposed neither. Like every
# option here it falls with the app's process: started again by the system, the receiver
# follows its own rule. The log says at every start of the receiver what it then
# requires, and who decided it ("Access: the code is required of every device not known
# (the rule of the app)"). The devices that paired are remembered in the files of the app
# (paired-senders.txt), across its starts; a test sender is one device as long as it
# gives the same --identity file.
# --handheld has the app take the emulator, which is a television, for a telephone or a
# tablet: its receiver then lives while the app is open. It stops a minute after no screen
# of the app is in front and no sender is served ("the receiver stops" in the log; the
# service is gone from "dumpsys activity services"), a sender served keeps it until it
# leaves, and coming back to the app starts it again under the same options, which the
# process keeps. The home screen says so in one line. Without the option the device says
# what it is, and the receiver of the bench lives on as that of a television does. What
# cannot be seen with it: a telephone does not start its receiver when the device starts
# or when the app was updated, and the option is gone by then, with the process.
# --paused-awake=MS (1000 to 300000) has a video left paused keep the device awake for MS
# milliseconds instead of the five minutes of the rule: after that its screen no longer
# holds the device awake, and does again the moment the video goes on. For the trial that
# looks at the window of the screen ("dumpsys window" names the window that holds the
# screen on) without waiting five minutes.
# --little-memory has the device taken for one of little memory, whatever its system
# says: media3 then holds 15 s of a video loaded ahead and 24 MB at the most, as on a
# stick that gives an app little, instead of its own 50 s. Each video writes the rule it
# follows in the log ("Player: media3 holds ...").
# --remote-screen=KIND has "Ouvrir les réglages" of the home card that offers the remote of
# the card open a screen of that kind, whatever the emulator answers: service-page (the page
# of the setting itself, com.android.tv.settings/.oemlink.AccessibilityServiceActivity, where
# the emulator has it, whatever the flavor of its settings), accessibility,
# android-settings ("Paramètres" of Android, com.android.tv.settings/.MainSettings),
# settings (the general settings) or none; the kinds after it as the emulator has them, once
# its screen was noted closed. --settings-package=PACKAGE takes the general settings of the
# device for those of PACKAGE: org.droidtv.settings for a Philips. Together they show on the
# emulator the cards of a television it is not: --remote-screen=android-settings
# --settings-package=org.droidtv.settings is the card of a Philips television, whose
# "Ouvrir les réglages" opens "Paramètres" of Android. The "Bench options" line says what
# was imposed.
set -euo pipefail
source "$(dirname "$0")/env.sh"

PLAYER=""
BUILD=1
INSTALL=1
MEDIA=true
HOLD=""
WHOLE=false
TRACK=""
NAME="MoonCast"
CODE=""
KIND=""
AWAKE=""
LITTLE=false
REMOTE_SCREEN=""
SETTINGS_PACKAGE=""
BUILD_TYPE=debug
TYPE_GIVEN=0
for option in "$@"; do
    case "$option" in
        --no-build) BUILD=0 ;;
        --launch-only) BUILD=0; INSTALL=0 ;;
        --no-media) MEDIA=false ;;
        --hold-start=*) HOLD="${option#*=}" ;;
        --loaded-whole) WHOLE=true ;;
        --no-track-info) TRACK=false ;;
        --player=*) PLAYER="${option#*=}" ;;
        --name=*) NAME="${option#*=}" ;;
        --require-code) CODE=true ;;
        --no-require-code) CODE=false ;;
        --handheld) KIND=handheld ;;
        --paused-awake=*) AWAKE="${option#*=}" ;;
        --little-memory) LITTLE=true ;;
        --remote-screen=*) REMOTE_SCREEN="${option#*=}" ;;
        --settings-package=*) SETTINGS_PACKAGE="${option#*=}" ;;
        --build-type=*) BUILD_TYPE="${option#*=}"; TYPE_GIVEN=1 ;;
        *) echo "Unknown option $option" >&2; exit 2 ;;
    esac
done
# The builds that honour the bench options (BenchBuilds): any other would start a receiver
# of the television's rule, on ports nothing redirects.
case "$BUILD_TYPE" in
    debug) TASK=:app:assembleDebug ;;
    trial) TASK=:app:assembleTrial ;;
    *) echo "Unknown build type $BUILD_TYPE (debug or trial)" >&2; exit 2 ;;
esac
if [ -z "$(bench_emulator_pid)" ]; then
    echo "The bench emulator is not running." >&2
    exit 1
fi
# A word the shell of the device reads back as it was given, spaces and quotes included:
# adb hands that shell one line made of its arguments.
device_word() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }
APK="$REPO_DIR/app/build/outputs/apk/$BUILD_TYPE/app-$BUILD_TYPE.apk"
if [ "$BUILD" = 1 ]; then
    bench_gradle "$TASK"
fi
if [ "$INSTALL" = 1 ]; then
    bench_adb install -r "$APK"
    bench_adb shell appops set "$PACKAGE" SYSTEM_ALERT_WINDOW allow
    # Android asks for this permission from version 13 (API 33); before, there is none to give.
    if [ "$(bench_adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then
        bench_adb shell pm grant "$PACKAGE" android.permission.POST_NOTIFICATIONS
    fi
fi
# The build installed, as the flags of its package say ("flags=[ DEBUGGABLE ... ]" in
# "dumpsys package" on Android 16, "pkgFlags=" on older versions): debug when it is
# debuggable, trial when it is not (a release build installed by hand, signed with the
# upload key, reads as trial too).
flags="$(bench_adb shell dumpsys package "$PACKAGE" 2>/dev/null | tr -d '\r' \
    | awk '/^ *(pkgF|f)lags=\[/ { if (!seen) print; seen = 1 }' || true)"
case "$flags" in
    "") RUNNING="" ; echo "Installed: no build of $PACKAGE that dumpsys tells" ;;
    *" DEBUGGABLE "*) RUNNING=debug; echo "Installed: the debuggable build (debug)" ;;
    *) RUNNING=trial; echo "Installed: a build that is not debuggable (trial)" ;;
esac
if [ "$TYPE_GIVEN" = 1 ] && [ "$RUNNING" != "$BUILD_TYPE" ]; then
    echo "The app on $SERIAL is not the $BUILD_TYPE build: nothing was started." \
        "bench/emulator/install.sh --build-type=$BUILD_TYPE builds and installs it." >&2
    exit 1
fi
bench_adb shell am start -n "$PACKAGE/.MainActivity" \
    --ei "$PACKAGE.bench.CONTROL_PORT" "$CONTROL_PORT" \
    --es "$PACKAGE.bench.SESSION_PORTS" "$SESSION_PORTS" \
    --ez "$PACKAGE.bench.TRUST_PROXY_HEADER" true \
    --ez "$PACKAGE.bench.MEDIA_PLAYBACK" "$MEDIA" \
    ${HOLD:+--ei "$PACKAGE.bench.START_HOLD_MS" "$HOLD"} \
    ${PLAYER:+--es "$PACKAGE.bench.PLAYER" "$PLAYER"} \
    ${AWAKE:+--ei "$PACKAGE.bench.PAUSED_AWAKE_MS" "$AWAKE"} \
    --ez "$PACKAGE.bench.READ_AS_LOADED" "$WHOLE" \
    ${TRACK:+--ez "$PACKAGE.bench.TRACK_INFO" "$TRACK"} \
    --ez "$PACKAGE.bench.LITTLE_MEMORY" "$LITTLE" \
    ${CODE:+--ez "$PACKAGE.bench.REQUIRE_CODE" "$CODE"} \
    ${KIND:+--es "$PACKAGE.bench.DEVICE_KIND" "$KIND"} \
    ${REMOTE_SCREEN:+--es "$PACKAGE.bench.REMOTE_SCREEN" "$REMOTE_SCREEN"} \
    ${SETTINGS_PACKAGE:+--es "$PACKAGE.bench.SETTINGS_PACKAGE" "$SETTINGS_PACKAGE"} \
    ${NAME:+--es "$PACKAGE.bench.NAME" "$(device_word "$NAME")"}
