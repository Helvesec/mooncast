#!/usr/bin/env bash
# Usage: bench/emulator/create.sh [--force]
#
# Creates the bench's virtual device by hand (this SDK has no avdmanager), 1920x1080, from
# the system image of env.sh: Android 16 (API 36) Android TV, arm64, unless
# BENCH_SYSTEM_IMAGE names another. It is written under $BENCH_AVD_HOME ($BENCH_HOME/avd),
# never under ~/.android/avd. --force replaces an existing one; the emulator must be
# stopped first.
set -euo pipefail
source "$(dirname "$0")/env.sh"

AVD_DIR="$ANDROID_AVD_HOME/$AVD_NAME.avd"
if [ ! -d "$ANDROID_SDK_ROOT/$SYSTEM_IMAGE" ]; then
    echo "No system image at $ANDROID_SDK_ROOT/$SYSTEM_IMAGE" >&2
    exit 1
fi
if [ -n "$(bench_emulator_pid)" ]; then
    echo "The bench emulator is running; stop it first (bench/emulator/stop.sh)." >&2
    exit 1
fi
if [ -d "$AVD_DIR" ]; then
    if [ "${1:-}" != "--force" ]; then
        echo "Already there: $AVD_DIR (use --force to make it again)"
        exit 0
    fi
    rm -rf "$AVD_DIR"
fi

# The image names its Android version, its kind and its processor: system-images/TARGET/TAG/ABI.
IFS=/ read -r _ IMAGE_TARGET IMAGE_TAG IMAGE_ABI <<< "$SYSTEM_IMAGE"
case "$IMAGE_ABI" in
    arm64-v8a) IMAGE_ARCH=arm64 ;;
    x86_64) IMAGE_ARCH=x86_64 ;;
    x86) IMAGE_ARCH=x86 ;;
    *) echo "No processor known for the image $SYSTEM_IMAGE" >&2; exit 1 ;;
esac
case "$IMAGE_TAG" in
    android-tv) IMAGE_TAG_NAME="Android TV" ;;
    google-tv) IMAGE_TAG_NAME="Google TV" ;;
    default) IMAGE_TAG_NAME="Default Android System Image" ;;
    *) IMAGE_TAG_NAME="$IMAGE_TAG" ;;
esac

mkdir -p "$AVD_DIR" "$RUN_DIR"
cat > "$ANDROID_AVD_HOME/$AVD_NAME.ini" <<INI
avd.ini.encoding=UTF-8
path=$AVD_DIR
target=$IMAGE_TARGET
INI
cat > "$AVD_DIR/config.ini" <<INI
AvdId=$AVD_NAME
PlayStore.enabled=false
abi.type=$IMAGE_ABI
avd.ini.displayname=MoonCast AirPlay bench
avd.ini.encoding=UTF-8
disk.dataPartition.size=2G
hw.accelerometer=no
hw.audioInput=no
hw.audioOutput=yes
hw.battery=no
hw.camera.back=none
hw.camera.front=none
hw.cpu.arch=$IMAGE_ARCH
hw.cpu.ncore=4
hw.dPad=yes
hw.gps=no
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.initialOrientation=landscape
hw.keyboard=yes
hw.lcd.density=320
hw.lcd.height=1080
hw.lcd.width=1920
hw.mainKeys=yes
hw.ramSize=2048
hw.sdCard=no
hw.sensors.orientation=no
hw.sensors.proximity=no
hw.trackBall=no
image.sysdir.1=$SYSTEM_IMAGE/
showDeviceFrame=no
skin.dynamic=yes
skin.name=1920x1080
skin.path=_no_skin
tag.display=$IMAGE_TAG_NAME
tag.id=$IMAGE_TAG
vm.heapSize=256
INI
echo "Created $AVD_DIR"
