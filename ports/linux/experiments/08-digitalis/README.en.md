# Digitalis translation patches for the 08 experiment

[简体中文](README.md)

These source changes target ARM64 translation in an older Linux x86_64 development image. They apply to this [DigitalisX64 revision](https://github.com/DigitalisX64/platform_frameworks_libs_binary_translation/tree/0fe085eb8d74cf19a4719718e9b243c423e403cf) under Apache 2.0. Retain the original copyright and license notices. The [license](../../../../LICENSE) is in the repository root. This directory is outside the window, SDK and package build manifests.

## Scope and order

1. `digitalis-0fe085eb-counted.patch` restores the counted-loop and translation tier experiment, including frontend and runtime tests.
2. `08-after-counted.patch` adds the V5 changes to output rollback, partial loops and register handling. Results that cannot be installed still need the Lite fallback.

Use only the pinned source tree. The current ModAVDDigitalis patches 0107 and 0108 belong to a separate series. Never mix the two. This archive excludes images, bridge libraries, device configuration, measurements and signing material. Microbenchmarks alone cannot establish application frame rates or correctness.

## Verification

Run these commands from the root of a clean, disposable translator checkout. Set `PATCH_DIR` to the absolute path of this directory. Stop on offsets, errors or rejects. Discard the checkout to revert.

```sh
set -eu
test "$(git rev-parse HEAD)" = 0fe085eb8d74cf19a4719718e9b243c423e403cf
test -z "$(git status --porcelain)"
for name in digitalis-0fe085eb-counted 08-after-counted; do
    patch --batch --forward --fuzz=0 -p1 --dry-run < "$PATCH_DIR/$name.patch"
    patch --batch --forward --fuzz=0 -p1 < "$PATCH_DIR/$name.patch"
done
```

With the matching Android build tree, validate the machine code buffer rollback, frontend and runtime translation tests before comparing stability and performance on isolated instances. Patch replay alone cannot establish bootability or translation equivalence.
