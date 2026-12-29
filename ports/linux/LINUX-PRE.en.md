# Linux-pre review guide

[简体中文](LINUX-PRE.md)

The three personal forks each keep a separate starting point on `Linux-pre`. **Check out a PR's head branch to try its feature.** Each draft covers one review unit. Review cross-repository implementations separately. All PR links below point to personal forks.

## Current changes

| Draft | Change | Requirements | Verification and rollback |
| --- | --- | --- | --- |
| [FlutterUI #2](https://github.com/3265204/ModAVD-FlutterUI/pull/2) | More vCPUs · Linux bundle | Linux x64 Next defaults to 6. The limit is `min(32, max(6, N))` where N counts logical processors available at manager startup. The advanced switch needs backend support and a limit above 6. | Cold boot after saving. Set 1–6 vCPUs before downgrading. |
| [Manager #1](https://github.com/3265204/ModAVDManager/pull/1) | More vCPUs · standalone | Same limit for CLI, MCP, creation, edits and startup. Moving to a smaller host preserves out-of-range values and blocks startup. | Check both implementations with 4, 7, 12 and 32 threads. Classic and other platforms retain their own rules. |
| [FlutterUI #1](https://github.com/3265204/ModAVD-FlutterUI/pull/1) | Single CCD affinity | Linux amd64 Next on AMD with at least two verified shared L3 groups. Off by default. Auto and manual modes affect only the instance’s KVM vCPU threads. | Fall back to host scheduling on insufficient capacity. Restore only owned threads on disable. Independent of the vCPU limit. |
| [FlutterUI #12](https://github.com/3265204/ModAVD-FlutterUI/pull/12) | Refresh and restore | Linux Next stock image. On cold boot above 60 Hz, verify the policy, save the old values, write and read back. An Android-only reboot restores scheduling after matching this session. | Cold boot at 60 Hz or below. Preserve external or unattributed changes. |
| [FlutterUI #13](https://github.com/3265204/ModAVD-FlutterUI/pull/13) | Game performance mode | Depends on the preceding change. Linux Next Google Play x86_64, off by default. Requires a cold boot synced above 60 Hz and an eligible game in standard mode. | Disable or reduce to 60 Hz and cold boot. Restore only unchanged selections made by the manager for the same installation. |

- **Start with both vCPU changes.** Each repository implements its own limits. The FlutterUI port preserves newer profile and graphics settings. The standalone Manager keeps the original commit. Both upstream drafts and their head branches remain unchanged.
- **Review refresh before performance mode.** FlutterUI PR 13 compares against PR 12's `pre/next-refresh-restore` to show only the performance mode delta. Use Files changed to review each increment. The other four target their respective `Linux-pre` branches.
- **Preserve both sets of fields in combined tests.** Single CCD and game mode overlap in seven files covering CLI, instance updates, HTTP, three English catalogs and the Flutter instance form. Saving one option must preserve the other. Check actual scheduling when the vCPU count exceeds group capacity. Measure display refresh, generated window frames, foreground presentation and game logic rates independently.

## Repository responsibilities

| Personal fork and starting point | Responsibility |
| --- | --- |
| [ModAVD-linux · 8a57adf9](https://github.com/3265204/ModAVD-linux/tree/Linux-pre) | Linux window patches, packaging tools and [package registration](../../tools/pubrel/config/package-inputs.json). Release 0.61.2 pins Fishtank 0.1.1 and the FlutterUI Linux bundle. |
| [ModAVD-FlutterUI · 301b3ca4](https://github.com/3265204/ModAVD-FlutterUI/tree/Linux-pre) | Builds the Dart UI, Go backend and CLI for the Linux bundle. Pass the matching window and packaging checkout explicitly via `--modavd` when running [package.py](https://github.com/3265204/ModAVD-FlutterUI/blob/Linux-pre/ports/linux/package.py). |
| [ModAVDManager · 3d4a96a7](https://github.com/3265204/ModAVDManager/tree/Linux-pre) | Separately built GTK manager, CLI and MCP. Use linked PRs to compare shared behavior. |

Push and PR filters for the [Linux preview workflow](https://github.com/3265204/ModAVD-FlutterUI/blob/Linux-pre/.github/workflows/flutterui-linux.yml) cover only `main` and `flutterui-integration`. Run local Linux checks separately for these drafts. Release inputs, update sources and installed copies stay unchanged. Use a separate test directory and a fresh instance. Avoid overwriting the preview with an official update.

## Historical comparisons and experiments

**These drafts compare only `exp/*` branches.** Keep old baselines out of current integration. FlutterUI PRs 3 through 10 stack in numerical order. The 08 series requires a dedicated Linux x86_64 Next development environment. Its experimental controls require the `modavd_unity_lab` build tag and `MODAVD_UNITY_LAB=1`. No guest images, runtime data, signing material or application loaders are supplied. Each draft details its dependencies, settings and rollback.

| Drafts | Scope | Requirements and limits |
| --- | --- | --- |
| [Core #1](https://github.com/3265204/ModAVD-linux/pull/1), [FlutterUI #11](https://github.com/3265204/ModAVD-FlutterUI/pull/11), [Manager #2](https://github.com/3265204/ModAVDManager/pull/2) | Legacy window, FSR and NVIDIA optical flow | Per-repository `exp/framegen-base`. Requires legacy Fishtank, Vulkan 1.3 and matching plugins. FSR needs FidelityFX. Optical flow needs compatible hardware, driver and SDKs. ×2–×6 are ceilings. |
| [FlutterUI #15](https://github.com/3265204/ModAVD-FlutterUI/pull/15), [Manager #3](https://github.com/3265204/ModAVDManager/pull/3) | Legacy Android game rate policy | Based on each window branch. API 35+ changes the default policy automatically at boot. Keep separate from the current opt-in per-game setting. |
| [Manager #4](https://github.com/3265204/ModAVDManager/pull/4) | Legacy profile and ANGLE | Based on the Manager window branch. Dedicated Linux x64 Next image and system module for name compatibility tests only. |
| [Core #4](https://github.com/3265204/ModAVD-linux/pull/4), [FlutterUI #14](https://github.com/3265204/ModAVD-FlutterUI/pull/14) | Offline Unity refresh tests | C++ input policy and Dart state isolation on historical bases. Synthetic inputs only, no app process integration. |
| [Core #2](https://github.com/3265204/ModAVD-linux/pull/2), [Core #3](https://github.com/3265204/ModAVD-linux/pull/3) | 08 translation and display | V5 delta for DigitalisX64 `0fe085eb`. Do not stack on 0107/0108. The display component needs API 37 system privileges. The probe requires API 31+. |
| [FlutterUI #3](https://github.com/3265204/ModAVD-FlutterUI/pull/3), [FlutterUI #4](https://github.com/3265204/ModAVD-FlutterUI/pull/4) | 08 window, refresh and profiles | Starts at `e55c3a48` on `exp/08-base`. API 37 userdebug and matching translation layer. Validate each profile against the local variant. |
| [FlutterUI #5](https://github.com/3265204/ModAVD-FlutterUI/pull/5), [FlutterUI #6](https://github.com/3265204/ModAVD-FlutterUI/pull/6) | 08 virtual CPU and diagnosis | Guest policy or matching kernel frequency table. Diagnosis needs a running instance and readable counters. Nominal clocks do not predict host clocks or game FPS. |
| [FlutterUI #7](https://github.com/3265204/ModAVD-FlutterUI/pull/7), [FlutterUI #8](https://github.com/3265204/ModAVD-FlutterUI/pull/8) | 08 runtime and affinity | Extensions need KVM and host support. The swap limit needs systemd and cgroup v2. The CCD prototype also needs shared L3 topology and affinity permissions. |
| [FlutterUI #9](https://github.com/3265204/ModAVD-FlutterUI/pull/9), [FlutterUI #10](https://github.com/3265204/ModAVD-FlutterUI/pull/10) | 08 vCPU count and graphics | Up to 32 vCPUs on the old topology. Vulkan needs matching profile-specific ANGLE and hardware metadata. Cold boot to apply. |
| [Manager #5](https://github.com/3265204/ModAVDManager/pull/5), [FlutterUI #16](https://github.com/3265204/ModAVD-FlutterUI/pull/16) | Original workspace snapshots | 40 files for the standalone GTK manager and 57 for early Flutter layer readings and refresh settings. For provenance only, with overlap in current code. |

## Validation and future work

A temporary checkout combined the four FlutterUI changes, resolving the overlaps above by hand. Tests passed in 79 Go packages with Go 1.26.5. Flutter 3.50.2 analysis and 222 tests passed. A Linux desktop preview opened the empty instance list. The standalone Manager vCPU change passed tests in 91 packages when combined with its baseline. No live emulator, GPU, power, game FPS or bundle upgrade validation was performed. No release artifacts are included.

Eight full-suite Flutter failures match the respective historical baselines. Some older checks also flag script versions, workflow settings and architecture rules. Consult each PR's local test record and GitHub Checks separately. Results from current code only apply to that version.

1. Branch from the appropriate fork's `Linux-pre` into `pre/<feature>`. Use `exp/<experiment>` and a stated comparison base for experiments. Preserve the head branches of existing upstream drafts.
2. Make necessary commits on the feature branch and run local checks. Push only that branch to the matching repository under `3265204`. Specify the personal repository, head and base when creating a draft to avoid GitHub's upstream default.
3. Record defaults, activation conditions, fallback behavior, rollback, tests and outstanding validation. Link related PRs. Wait for individual review. Do not write directly to `main` or `Linux-pre`, or enable automatic merging. A later upstream port requires a separate decision.
