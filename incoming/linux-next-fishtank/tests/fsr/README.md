# Linux Next 的 Vulkan 补帧和超分辨率

Linux x86_64 的独立窗口通过 Vulkan 1.3 使用 AMD FidelityFX SDK 2.4.0。FSR 3.1.6 在两张 Android 画面之间生成一张，FSR1 用 EASU 和 RCAS 做空间放大。二者可独立开关。没有游戏深度和运动矢量，文字和快速运动可能出现伪影。Linux 路径没有接入 Windows 的 DLSS、XeSS 或多帧生成。

## 窗口源码

下面两种基线任选其一，使用干净的临时 QEMU 源码目录。在本目录下设置 `QEMU` 指向该目录。

* 已有 Linux 窗口基线 `f60cfcbaeafaff03ee5951680813fd868ed037aa` 依次应用本主题的 0001 到 0007。如已应用 0001 到 0006，只需追加 0007。可选的 [NVIDIA 光流](../nvof/README.md) 需继续应用 0008。
* release/0.56 的窗口基线 `18e9acf7eb071c51fc0ef6a37422844adc0d02ca` 按下方命令应用 Windows PR #806 的补丁和 Linux 适配。旧 Linux 补丁有七个文件与新版窗口重叠。`apply-806.sh` 在这些文件上改用 `after-806.diff`，保留 0.56 的画面尺寸接口、帧率协议和 Windows 原生窗口。该脚本会改动传入的临时目录。

```sh
git -C "$QEMU" apply "$PWD"/../../../windows-fishtank-fsr-frame-generation/*.patch
bash apply-806.sh "$QEMU"
```

## 构建和验证

按 Linux Fishtank 原有步骤配置 QEMU，给 CMake 增加 `-DMODAVD_LINUX_FSR=ON`，编译并暂存 fishtank 及其 Qt 运行库。单独构建插件需要 Python 3.11 以上、C++20、Vulkan 开发包、zlib、DXC 和 SPIRV-Tools。测试还需 Qt 6 Gui 和 pkg-config。

`SDK` 指向官方 [FidelityFX SDK](https://github.com/GPUOpen-LibrariesAndSDKs/FidelityFX-SDK/tree/7539ae8b6568ad29ed78a753404351daf3b5cca7) 的 Kits/FidelityFX。构建只修改复制到新目录 `OUT` 的源码。将 `STAGE` 设为新暂存根目录的 ui/fishtank，在所有 strip 和打包调整完成后写入校验文件。正式分发需随包保留 SDK 和依赖的许可证。

```sh
provider="$QEMU/android/android-ui/apps/fishtank/linux/fsr"
python3 "$provider/build.py" "$SDK" "$OUT"
bash check.sh "$QEMU" "$OUT"
install -Dm644 "$OUT/libmodavd-fsr.so" "$STAGE/lib64/libmodavd-fsr.so"
python3 "$provider/manifest.py" "$STAGE"
env -u DISPLAY "$STAGE/fishtank" --host-fg-capabilities-json
```

配套管理器基于 ModAVDManager #604，图形界面基于 ModAVD-FlutterUI #11。用该管理器的 `info` 检查实例可用选项。仅安装 FSR 时，可用补帧选项为 fsr 和倍率 2，超分辨率按独立探测结果提供 1080p、1440p、2160p。每次打开窗口重新校验程序和插件。丢失组件、校验失败或显卡不可用时仍能显示原画面。

`check.sh` 验证输入队列、合成运动、重复帧、尺寸变化、插帧顺序、独立超分与同时启用两项功能。离屏计数来自 Qt 回调。144 Hz 屏幕上约 72 FPS 的输入有空间做两倍补帧，90 FPS 输入会保留原帧。1920×1080 输入默认用 960×540 计算中间帧以降低延迟。实机测试还应检查游戏、旋转、窗口重开和显示器实际呈现。
