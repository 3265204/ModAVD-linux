#!/usr/bin/env bash
# Apply to a disposable release/0.56 QEMU tree already containing Windows PR 806.
# The legacy Linux patches have overlapping hunks in these seven files. Use the
# combined changes for them, retaining 0.56's existing GuestScreenImage API.
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")" && pwd)
cd -- "${1:?expected a disposable QEMU directory}"
qt=android/android-ui/modules/aemu-ui-qt/src/android/skin/qt
test -f "$qt/host-native-frame-window.h"
test ! -e "$qt/host-frame-generation.cpp"
exclude=(--exclude=android/android-ui/apps/fishtank/main.cpp)
for name in emulator-qt-window.{h,cpp} guest-screen-image.h modavd-keymap.{h,cpp} modavd-keymap-save.cpp; do
    exclude+=("--exclude=$qt/$name")
done
git apply --check "$here/after-806.diff"
for patch in "$here"/../../000[1-9]-*.patch "$here"/../../001[0-3]-*.patch; do
    git -c core.whitespace=cr-at-eol apply "${exclude[@]}" "$patch"
done
git apply "$here/after-806.diff"
