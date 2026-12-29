# Display policy and graphics probe for the 08 lab image

[简体中文](README.md)

This source accompanies FlutterUI branches from `exp/08-display` through `exp/08-graphics`. It sits outside the release build. Use only development environments you own or have permission to test. The archive excludes APKs, images, games, certificates, signing keys and captured results.

## Display policy

`guest/Android.bp` defines the optional Android 17 (API 37) platform module `ModAVDUnityRefresh`. It depends on platform APIs, system permissions and the system user. The manager expects a dedicated userdebug image, a matching ARM64 translation layer, the system app location and a running component. Installing an ordinary APK cannot meet those requirements.

The component selects a scheduling policy using foreground task identity, full-screen state, Unity IL2CPP file layout and display feedback. It expects one display, the primary user and an unambiguous foreground task. Check that it suspends adjustments on lock, battery saver, thermal pressure, multiple visible tasks or invalid readings. Verify recovery after focus changes, external edits, interruptions and reboots. Measure panel refresh, task presentation and application updates independently.

The manager applies `unity_refresh` at cold boot. Use 0 for off, 1 to follow the panel and 2 for automatic comparison. Older instances without the field follow the panel. Select 0 and reboot before reverting to the original development environment.

## Offline tests

Run with JDK 21 from this directory. The tests generate synthetic inputs in temporary directories and require no device.

```sh
bash tests/host.sh
bash tests/stress.sh
```

The stress test uses simulated Android interfaces to exercise events, policy and rollback. Verify platform signing, actual permissions, boot and frame timing separately in the matching AOSP environment before porting.

## Optional graphics probe

`probe/` contains the source of a separate test app using public Android APIs, EGL, GLES and JNI to check renderer information and pixel readback on x86_64 and ARM64. It requires API 31 or newer. Keep its local device logs private. They include the model, SoC, ABI, GL identifiers and pixel result. These values alone cannot establish physical GPU identity, complete Vulkan support or performance. This directory excludes signing and deployment steps.
