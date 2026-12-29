# Linux Next 的 Vulkan 补帧和超分辨率

Linux x86_64 的独立窗口通过 Vulkan 1.3 使用 AMD FidelityFX SDK 2.4.0。FSR 3.1.6 的原始两倍路径在两张 Android 画面之间生成一张。实验性多帧路径可生成最多五张。FSR1 用 EASU 和 RCAS 做空间放大。二者可独立开关。没有游戏深度和运动矢量，文字和快速运动可能出现伪影。Linux 路径没有接入 Windows 的 DLSS 或 XeSS。

## 窗口源码

下面两种基线任选其一，使用干净的临时 QEMU 源码目录。在本目录下设置 `QEMU` 指向该目录。

* 已有 Linux 窗口基线 `f60cfcbaeafaff03ee5951680813fd868ed037aa` 依次应用本主题的 0001 到 0013。0007 加入固定 ×2 的 FSR，0008 加入自适应调度以及可选的 [NVIDIA 光流](../nvof/README.md)，0009 在同一调度器上实现 FSR 多帧插值。0010 将补帧目标与窗口和实例的刷新率联动。0011 在原帧率波动时保持补帧节奏，并缩短窗口缩放用时。0012 让 55 FPS 和 120 FPS 输入共用显示时钟，缓解切换时的停顿。0013 缩短原帧排队时间，补帧稍晚时只调整同一对原帧之间的时间间隔。只使用 FSR 时无需构建 NVIDIA 插件。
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

配套管理器基于 ModAVDManager #604，图形界面基于 ModAVD-FlutterUI #11。用该管理器的 `info` 检查实例可用选项。FSR 自测会检查五个时间点的回读像素，成功后提供 ×2 到 ×6。仅支持单帧插值的旧窗口保持 ×2，超分辨率按独立探测结果提供 1080p、1440p、2160p。每次打开窗口重新校验程序和插件。丢失组件、校验失败或显卡不可用时仍能显示原画面。

## 实验性多帧插值

在干净的构建目录内，构建脚本为 SDK 的插值计算增加 Z 维分派。每对原帧只计算一次光流、更新一次历史。各层根据时间位置重采样中点运动场，使用前后帧的匹配误差降低遮挡区域的运动权重。场景切换、重复输出和已错过的绘制时间点会被跳过。刚开始建立光流历史时，运动补偿较弱，可能出现重影。×3 到 ×6 表示上限，属于本项目的 Vulkan 实验扩展。

`check.sh` 验证输入队列、合成运动、重复帧、尺寸变化、插帧顺序、独立超分与同时启用两项功能。离屏计数来自 Qt 回调。144 Hz 屏幕上约 72 FPS 的输入有空间做两倍补帧，固定两倍模式在 90 FPS 输入时保留原帧，自适应模式则按剩余的刷新次数插帧。1920×1080 输入默认用 960×540 计算中间帧以降低延迟。实机测试还应检查游戏、旋转、窗口重开和显示器实际呈现。


## 目标刷新率与帧间隔

沿用实例的“目标刷新率”滑块（`hw.lcd.vsync`）。在下次启动实例时读取这个值，每次调度时检查窗口所在屏幕。两者中较低的频率是补帧目标。若暂时无法读到屏幕刷新率，则使用实例值。原帧已达目标时不再补帧。该目标不会丢弃游戏原帧来强制限速。

以 165 Hz 实例和 144 Hz 显示器为例。输入约 120 FPS 时，自适应模式把原帧安排到固定的显示时间点，在空出的时间点每秒最多补约 24 张中间帧。倍率上限为 ×3 至 ×6 时，窗口依照原帧间隔调整缓冲，在 120 FPS 和 55 FPS 时分别预留约 13 和 20 毫秒。原帧率在两者间切换时，窗口沿用同一时钟。若补帧稍晚到达，仅在下一张原帧之前还有时间时才绘制。时间不足会跳过该补帧。实际延迟还受显示时钟取整和绘制时间影响。若画面中断或切换显示器，窗口清理旧帧以避免集中回放。FSR 的固定 ×2 仍保留原有策略。

`check.sh` 另测 120→144、120→120，以及将 120 FPS 输入量化到 165 Hz 时钟后的绘制间隔。还会在同一时钟下依次输入 120、90、80、60、90 和 120 FPS，检查原帧顺序和中间帧数量，并测量绘制间隔。另有 120、55、120、55 FPS 的切换测试，模拟 165 Hz 下原帧晚一至两个刷新周期的情况，统计超过 12 毫秒的绘制间隔，并检查从预定输入时刻到原帧绘制回调的耗时中位数和第 95 百分位。日志 `Host FG screen / instance / effective Hz` 可核对屏幕、实例和实际目标三项数值。显示器的物理呈现时间还受桌面合成器影响。
