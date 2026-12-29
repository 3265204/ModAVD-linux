#!/usr/bin/env bash
# Run after ../fsr/check.sh compiled the Qt test executables.
set -euo pipefail
out=$(realpath "$1")
install -m644 "$2/libmodavd-nvof.so" "$out/lib64/libmodavd-nvof.so"
unset MODAVD_HOST_SUPER_RESOLUTION MODAVD_HOST_FRAME_GENERATION_FSR
export MODAVD_HOST_FRAME_GENERATION=1 MODAVD_HOST_FRAME_GENERATION_NVOF=1
export MODAVD_HOST_FRAME_GENERATION_MULTIPLIER=6
for fps in 24 30 48 60 72; do "$out/bench" 1080 "$fps" 144; done
"$out/bench" 1080 120 144 --repeat
"$out/bench" 1080 60 60
for cap in 2 3 4 5; do
    MODAVD_HOST_FRAME_GENERATION_MULTIPLIER="$cap" "$out/bench" 1080 30 144
done
MODAVD_HOST_SUPER_RESOLUTION=1080p "$out/spatial"
TEST_GUEST_165HZ=1 "$out/bench" 1080 120 144
TEST_SCENES_165HZ=1 "$out/bench" 1080 120 144
