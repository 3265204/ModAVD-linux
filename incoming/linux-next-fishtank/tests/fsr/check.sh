#!/usr/bin/env bash
# $1 is a patched QEMU checkout. $2 is the clean output of fsr/build.py.
set -euo pipefail
qt=$(realpath "$1/android/android-ui/modules/aemu-ui-qt/src/android/skin/qt")
src=$(realpath "$1/android/android-ui/apps/fishtank/linux/fsr")
out=$(realpath "$2")
cd "$(dirname "$0")"
mkdir -p "$out/lib64"
cp "$out/libmodavd-fsr.so" "$out/lib64/"
flags=(-std=c++20 -O3 -pthread -fPIC -ffunction-sections -Wl,--gc-sections -I"$src" -I"$qt" -I"$qt/../../.." -DMODAVD_LINUX_VULKAN_FSR=1)
read -ra libs <<<"$(pkg-config --cflags --libs Qt6Gui)"
g++ "${flags[@]}" test_frame_refresh.cpp -o "$out/refresh"
"$out/refresh"
g++ "${flags[@]}" test_latest_frame_mailbox.cpp -o "$out/mailbox"
g++ "${flags[@]}" qa.cpp "$out"/ffx_*.o "$out"/{shaders,provider}.o -lz -lvulkan -o "$out/qa"
for name in host-frame-generation host-frame-interpolator; do
    g++ "${flags[@]}" -c "$qt/$name.cpp" "${libs[@]}" -o "$out/$name.o"
done
for name in bench spatial; do
    g++ "${flags[@]}" "$name.cpp" "$out"/host-frame-*.o "${libs[@]}" -o "$out/$name"
done
unset MODAVD_HOST_SUPER_RESOLUTION MODAVD_HOST_FRAME_GENERATION MODAVD_HOST_FRAME_GENERATION_FSR MODAVD_HOST_FRAME_GENERATION_NVOF
"$out/mailbox"
"$out/qa"
for target in 1080p 1440p 2160p; do
    MODAVD_HOST_SUPER_RESOLUTION=$target "$out/spatial"
done
export MODAVD_HOST_FRAME_GENERATION=1 MODAVD_HOST_FRAME_GENERATION_FSR=1 MODAVD_HOST_FRAME_GENERATION_MULTIPLIER=2
MODAVD_HOST_SUPER_RESOLUTION=1080p "$out/spatial"
"$out/bench" 1080 72 144
"$out/bench" 1080 120 144 --repeat
"$out/bench" 1080 60 144
"$out/bench" 1080 60 60
# The controller deliberately bypasses interpolation at 90 Hz on a 144 Hz screen.
rc=0
"$out/bench" 1080 90 144 || rc=$?
test "$rc" = 3
# Exercise the multi-phase path and its adaptive output ceiling separately.
export MODAVD_HOST_FRAME_GENERATION_MULTIPLIER=6
for fps in 24 30 48 60 72; do "$out/bench" 1080 "$fps" 144; done
"$out/bench" 1080 120 144 --repeat
"$out/bench" 1080 60 60
for cap in 3 4 5; do
    MODAVD_HOST_FRAME_GENERATION_MULTIPLIER="$cap" "$out/bench" 1080 30 144
done
MODAVD_HOST_SUPER_RESOLUTION=1080p "$out/spatial"

# Preserve originals and fill only unused refresh slots above half refresh.
"$out/bench" 1080 90 144
"$out/bench" 1080 120 144
TEST_GUEST_165HZ=1 "$out/bench" 1080 120 144
TEST_VARIABLE_165HZ=1 "$out/bench" 1080 120 144
"$out/bench" 1080 120 120
TEST_SCENES_165HZ=1 "$out/bench" 1080 120 144
